# Which version is best? Exams 9, 10 and 11 held back together, so that nothing of them is learned. Exam 12 is left out: its mistakes were seen.
import warnings,sys,struct,time; warnings.filterwarnings('ignore')
import first
def app():
    b=open(first.R+'core/src/main/resources/meanings.bin','rb').read(); c,s,l=struct.unpack('>iii',b[:12]); names=b[12:12+l].decode().split('\n'); at=12+l+c
    v=np.frombuffer(b[at:at+c*s],np.int8).reshape(c,s).astype(np.float32); return {w:i for i,w in enumerate(names)},v/(np.linalg.norm(v,axis=1,keepdims=True)+1e-9)
import numpy as np
first.ix,first.V=app()
import try_; from try_ import *; from mine import marked
new=[(a,w,t,n,l) for f in sorted(glob.glob('data/*.txt')) for a,w,t,n,l in marked(f)[0]]; try_.K+=new
OLD=('S:','L:','R:'); CL=('P:','B:','with:','c:')
real=first.feats
def variant(name):
    def f(t,n,i):
        a,v=real(t,n,i)
        if name=='near': a={k:z for k,z in a.items() if not k.startswith(CL)}
        if name=='part': a={k:z for k,z in a.items() if not k.startswith(('L:','R:'))}
        return a,v
    return f
for name in sys.argv[1:]:
    t0=time.time(); try_.feats=variant(name); te,P,C=run(['exam9','exam10','exam11']); r=0; res={}
    for k,x in te:
        p=P[r:r+len(x[3])]; r+=len(x[3]); g=[str(C[i]) for i in p.argmax(1)]; s=res.setdefault(k[:4],[0,0,0,0]); s[1]+=1; s[0]+=g==x[4]; s[2]+=sum(a==b for a,b in zip(g,x[4])); s[3]+=len(g)
    print(name,{k:f'sentences {a}/{b}, numbers {c}/{e}' for k,(a,b,c,e) in res.items()},round(time.time()-t0),'s',flush=True)
