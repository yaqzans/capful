# What does each number in a sentence mean? Learned from the older exams, judged on the ones it never saw.
import re,sys,glob,itertools,numpy as np,os
R=os.path.expanduser('~/Projects/hishab/'); T=R+'core/src/test/resources/'
d=np.load(os.path.expanduser('~/.cache/hishab-train/g.npz')); ix={str(w):i for i,w in enumerate(d['W'])}; V=d['V'].astype(np.float32); V/=np.linalg.norm(V,axis=1,keepdims=True)+1e-9
ONES={w:i for i,w in enumerate('zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen'.split())}
TENS={w:10*(i+2) for i,w in enumerate('twenty thirty forty fifty sixty seventy eighty ninety'.split())}
def toks(s): return re.findall(r"\d+(?:,\d{2,3})*(?:\.\d+)?|\.\d+|[a-z']+|[^\sa-z\d]",s.lower().replace('’',"'"))
def nums(t):
    out=[];i=0
    while i<len(t):
        w=t[i]
        if w[0].isdigit() or len(w)>1 and w[0]=='.':
            try: v=float(w.replace(',','').rstrip('.'))
            except: i+=1; continue
            out.append((i,i,v)); i+=1; continue
        if w in ONES or w in TENS or w=='hundred' or w in('a','couple') and i+1<len(t) and t[i+1]=='hundred':
            j=i;tot=0;cur=0;ok=False
            while j<len(t):
                x=t[j]
                if x in ONES: cur+=ONES[x]
                elif x in TENS:
                    if cur and cur<20 and cur>0 and tot==0 and not ok: cur=cur+TENS[x]/100
                    else: cur+=TENS[x]
                elif x=='hundred': cur=max(cur,1)*100
                elif x=='thousand': tot+=max(cur,1)*1000;cur=0
                elif x=='a' and j==i: pass
                elif x=='and' and j+1<len(t) and (t[j+1] in ONES or t[j+1] in TENS) and cur>=100: pass
                else: break
                j+=1
            if tot+cur>0: out.append((i,j-1,float(tot+cur)))
            i=max(j,i+1); continue
        i+=1
    return out
KIND='EITLRBPDC'
def gold(w):
    es=[]
    for p in w.split(' + '):
        f=p.split()
        if not f or f[0][0].upper() not in KIND or len(f)<2: return None
        try: es.append((f[0][0].upper(),float(f[1].replace(',','')),f[3] if len(f)>3 else '~'))
        except: return None
    return es
def label(s,w):
    es=gold(w)
    if not es: return None
    t=toks(s); n=nums(t)
    if not n: return None
    lab=['X']*len(n); used=set()
    for k,a,c in es:
        i=next((i for i,x in enumerate(n) if i not in used and abs(x[2]-a)<.005),None)
        if i is not None: lab[i]=k; used.add(i); continue
        got=False
        for i,j in itertools.combinations([i for i in range(len(n)) if i not in used],2):
            if abs(n[i][2]*n[j][2]-a)<.006:
                # the count is whole, and mostly the smaller or the first
                c1=i if n[i][2]==int(n[i][2]) and (n[j][2]!=int(n[j][2]) or i<j) else j; lab[c1]='N'; lab[j if c1==i else i]=k.lower(); used|={i,j}; got=True; break
            if abs(n[i][2]+n[j][2]-a)<.006: lab[i]=k; lab[j]='+'; used|={i,j}; got=True; break
        if not got: return None
    return t,n,lab
def feats(t,n,i):
    a,b,v=n[i]; f={}
    w=lambda j:t[j] if 0<=j<len(t) else ('<s>' if j<0 else '</s>')
    isn={k for x in n for k in range(x[0],x[1]+1)}
    g=lambda j:'#' if j in isn else w(j)
    for k in range(1,5): f[f'-{k}:{g(a-k)}']=1; f[f'+{k}:{g(b+k)}']=1
    f[f'-21:{g(a-2)} {g(a-1)}']=1; f[f'+12:{g(b+1)} {g(b+2)}']=1; f[f'x:{g(a-1)}_{g(b+1)}']=1; f[f'-321:{g(a-3)} {g(a-2)} {g(a-1)}']=1
    for j in range(max(0,a-9),a): f['L:'+g(j)]=1
    for j in range(b+1,min(len(t),b+10)): f['R:'+g(j)]=1
    # Only its own part of the story says what a number is: from the last stop to the next, and never past another sum on the far side of a comma.
    cut={',','.',';',':','!','?','/','-'}
    lo=a
    while lo>0 and not (t[lo-1] in cut or t[lo-1] in('then','and') and any(lo<=k<a for k in isn)): lo-=1
    hi=b+1
    while hi<len(t) and not (t[hi] in cut or t[hi] in('then','and') and any(b<k<hi for k in isn)): hi+=1
    for j in range(lo,hi):
        if j not in isn: f['P:'+t[j]]=1
    inside=sum(1 for x in n if lo<=x[0]<hi); f['with:%d'%min(inside,3)]=1
    if lo>1:
        for j in range(max(0,lo-7),lo-1):
            if j not in isn: f['B:'+t[j]]=.6
    if len(n)<3:
        for j in range(len(t)):
            if j not in isn: f['S:'+t[j]]=.5
    f['c:%s %s'%(t[lo] if lo not in isn else '#', g(b+1))]=1
    # the first word that does something
    f['i:%d'%min(i,4)]=1; f['last' if i==len(n)-1 else 'more']=1; f['of:%d'%min(len(n),5)]=1
    f['whole' if v==int(v) else 'cents']=1; f['size:%d'%(0 if v<=3 else 1 if v<=12 else 2 if v<=60 else 3 if v<=300 else 4)]=1
    f['spelled' if t[a][0].isalpha() else 'digits']=1
    o=[x[2] for j,x in enumerate(n) if j!=i]
    if o: f['biggest' if v>max(o) else 'smallest' if v<min(o) else 'middle']=1
    vec=[]
    for lo,hi in ((a-3,a),(lo,a),(b+1,b+4),(b+1,hi),(0,len(t)) if len(n)<3 else (lo,hi)):
        m=[V[ix[t[j]]] for j in range(max(0,lo),min(len(t),hi)) if j not in isn and t[j] in ix and len(t[j])>2]
        vec.append(np.mean(m,0) if m else np.zeros(V.shape[1],np.float32))
    return f,np.concatenate(vec)
def read(p):
    out=[]
    for l in open(p):
        if '=>' not in l or l.startswith('#'): continue
        s,w=[x.strip() for x in l.split('=>')[:2]]; w=re.sub(r' @\d+','',w)
        r=label(s,w)
        if r: out.append((s,w)+r)
    return out
def kinds():
    out=[]
    for p in sorted(glob.glob(R+'tools/words/sentences/*.txt')):
        for l in open(p):
            x=l.strip().split(' | ',2)
            if len(x)==3:
                t=toks(x[2]); n=nums(t)
                if len(n)==1: out.append((x[2],x[0],t,n,[x[0][0]]))
    return out
