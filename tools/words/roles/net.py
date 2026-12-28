# A small network that reads the sentence both ways and says what each number is. python3 net.py cv | python3 net.py export
import os,sys,glob,random,re,struct,time,math
sys.argv,mode=[sys.argv[0]],(sys.argv[1] if len(sys.argv)>1 else 'cv')
src=open(os.path.dirname(os.path.abspath(__file__))+'/export.py').read().split("rows=[")[0]; os.chdir(os.path.dirname(os.path.abspath(__file__))); exec(src)
import torch,torch.nn as nn; torch.set_num_threads(int(os.environ.get('THREADS','1'))); torch.manual_seed(3); random.seed(3)
CLS='EITLRBPDCNeiX+-'; CI={c:i for i,c in enumerate(CLS)}
def data(p): return [(a,w,t,n,l) for f in p for a,w,t,n,l in marked(f)[0]]
def braced(p):
    """Stories where the things are marked as well: `a {cab} for [13|E]`."""
    out=[]
    for a,w,t,n,l in marked(p)[0]:
        if t.count('{')!=t.count('}'): continue
        mp=[];keep=[];th=[];on=False
        for x in t:
            mp.append(len(keep))
            if x=='{': on=True
            elif x=='}': on=False
            else: keep.append(x); th.append(int(on))
        mp.append(len(keep)); num={q for i,j,_ in n for q in range(i,j+1)}
        out.append((re.sub('[{}]','',a),'#',keep,[(mp[i],mp[j],v) for i,j,v in n],l,th))
    return out
TH=[x for f in sorted(glob.glob('things-*.txt')) for x in braced(f)]
exams=[x for f in glob.glob(T+'phrases*.txt')+glob.glob(T+'days-exam*.txt') for x in read(f)]
one=kinds(); hand=data(sorted(glob.glob('[a-z].txt')))
WORDS=[w for w,c in sorted(Counter(w for x in exams+one+hand+TH for w in set(x[2])).items(),key=lambda z:(-z[1],z[0])) if c>2][:2500]; WI={w:i+2 for i,w in enumerate(WORDS)}
NF=12
def folded(w,n):
    if w is None: return None
    skip={q for a,b,_ in n for q in range(a+1,b+1)}; return [z for i,z in enumerate(w) if i not in skip]
def look(t,n):
    """Token ids for the learned words, rows in the word map, and what a number looks like."""
    ids=[];vec=[];ft=[];at={a:(b,v) for a,b,v in n}; pos=[];i=0
    big=max([v for _,_,v in n],default=0); small=min([v for _,_,v in n],default=0)
    while i<len(t):
        if i in at:
            b,v=at[i]; pos.append(len(ids)); ids.append(1); vec.append(-1)
            ft.append([1,v==int(v),v<=3,3<v<=12,12<v<=60,60<v<=300,v>300,t[i][0].isalpha(),v==big,v==small,len(n)==1,min(len(n),8)/8]); i=b+1
        else: ids.append(WI.get(t[i],0)); vec.append(ix.get(t[i],-1)); ft.append([0]*NF); i+=1
    return ids,vec,ft,pos
VT=torch.tensor(np.vstack([V,np.zeros((1,V.shape[1]),np.float32)]))
class Net(nn.Module):
    def __init__(s,h=72,e=20):
        super().__init__(); s.e=nn.Embedding(len(WORDS)+2,e); s.i=nn.Linear(e+V.shape[1]+NF,h); s.a=nn.GRU(h,h,bidirectional=True,batch_first=True); s.b=nn.GRU(2*h,h,bidirectional=True,batch_first=True); s.o=nn.Linear(4*h,len(CLS)); s.w=nn.Linear(4*h,1); s.d=nn.Dropout(.35)
    def forward(s,ids,vec,ft,ln):
        x=torch.cat([s.e(ids),VT[vec]*1.0,ft],-1); x=s.d(torch.tanh(s.i(s.d(x))))
        p=lambda y:nn.utils.rnn.pack_padded_sequence(y,ln,batch_first=True,enforce_sorted=False); u=lambda y:nn.utils.rnn.pad_packed_sequence(y,batch_first=True)[0]
        y=u(s.a(p(x))[0]); z=u(s.b(p(s.d(y)))[0]); q=s.d(torch.cat([y,z],-1)); return s.o(q),s.w(q)[...,0]
SMALL={'a','an','the','some','my','of','for','on','at'}
def things(x):
    """Which words are what was bought, by the answers of the older exams. None where nobody wrote that down."""
    if ' ~ ' not in x[1] and not re.match(r'[EITLRBPDC!] ',x[1]) or x[0]=='': return None
    t=x[2]; out=[0]*len(t); used=set(); want=0; got=0
    for p in x[1].split(' + '):
        f=p.split()
        if len(f)<5 or f[0]!='E' or f[4] in('~','-','_'): 
            if len(f)>4 and f[0]=='E': return None
            continue
        note=[q for q in re.findall(r"[a-z']+",f[4].lower().replace('_',' '))]
        if not note: continue
        want+=1
        try: amt=float(f[1].replace(',',''))
        except: return None
        near=next((a for a,b,v in x[3] if abs(v-amt)<.006),len(t)//2)
        spots=[i for i in range(len(t)-len(note)+1) if all(t[i+k]==note[k] or t[i+k].rstrip('s')==note[k].rstrip('s') for k in range(len(note))) and not used&set(range(i,i+len(note)))]
        if not spots: return None
        i=min(spots,key=lambda i:abs(i-near)); got+=1
        for k in range(len(note)): out[i+k]=1; used.add(i+k)
    return out if want and got==want else None
def batch(xs):
    m=max(len(x[0]) for x in xs); ids=torch.zeros(len(xs),m,dtype=torch.long); vec=torch.full((len(xs),m),len(V)); ft=torch.zeros(len(xs),m,NF); y=torch.full((len(xs),m),-100); th=torch.full((len(xs),m),-1.)
    for i,(a,b,c,p,l,w) in enumerate(xs):
        k=len(a); ids[i,:k]=torch.tensor(a); vec[i,:k]=torch.tensor([v if v>=0 else len(V) for v in b]); ft[i,:k]=torch.tensor(c,dtype=torch.float)
        for q,z in zip(p,l): y[i,q]=CI[z]
        if w is not None: th[i,:len(w)]=torch.tensor(w,dtype=torch.float)
    return ids,vec,ft,torch.tensor([len(x[0]) for x in xs]),y,th
# ---- the same sentence, said a little differently
def vary(x):
    t,n,l=list(x[2]),list(x[3]),list(x[4])
    if random.random()<.5:   # other sums, but counts stay counts and what adds up is left alone
        k=random.choice([.5,2,3,1.5,10]) if len(n)<3 else random.choice([2,3,10])
        n=[(a,b,round(v*k,2) if z in 'EITLRBPDCei+-' else v) for (a,b,v),z in zip(n,l)]
    r=random.random(); keep=[True]*len(t); isn={q for a,b,_ in n for q in range(a,b+1)}
    for i,w in enumerate(t):
        if i in isn: continue
        if r<.35 and w in ',.;:!?-': keep[i]=False
        elif random.random()<.03 and w not in ('not','no','back','each','for','to','from'): keep[i]=False
    mp=[0]*(len(t)+1)
    for i in range(len(t)): mp[i+1]=mp[i]+keep[i]
    return x[0],x[1],[w for w,k in zip(t,keep) if k],[(mp[a],mp[b],v) for a,b,v in n],l,None if x[5] is None else [w for w,k in zip(x[5],keep) if k]
def join(x,y):  # two people's sentences in one breath
    s=random.choice([[','],['and'],['then'],['.'],[',','and'],[]]); o=len(x[2])+len(s)
    return '','',x[2]+s+y[2],list(x[3])+[(a+o,b+o,v) for a,b,v in y[3]],list(x[4])+list(y[4]),None if x[5] is None or y[5] is None else list(x[5])+[0]*len(s)+list(y[5])
def train(rows,epochs=14,seed=0,h=72,log=None):
    torch.manual_seed(seed); random.seed(seed); net=Net(h); opt=torch.optim.AdamW(net.parameters(),2.2e-3,weight_decay=.01); short=[x for x in rows if len(x[3])<4]
    per=(len(rows)*5//4)//32+1; sched=torch.optim.lr_scheduler.OneCycleLR(opt,4e-3,total_steps=epochs*per+5)
    for ep in range(epochs):
        net.train(); xs=[vary(x) if random.random()<.7 else x for x in rows]+[join(vary(random.choice(short)),vary(random.choice(short))) for _ in range(len(rows)//4)]
        random.shuffle(xs); xs=[x for x in xs if x[3]]; xs.sort(key=lambda x:len(x[2])//6+random.random()*1.5); bs=[xs[i:i+32] for i in range(0,len(xs),32)]; random.shuffle(bs); tot=0
        for b in bs:
            ids,vec,ft,ln,y,th=batch([look(x[2],x[3])+(x[4],folded(x[5],x[3])) for x in b]); o,wo=net(ids,vec,ft,ln); mk=th>=0; loss=(nn.functional.binary_cross_entropy_with_logits(wo[mk],th[mk]) if mk.any() else 0)+nn.functional.cross_entropy(o.reshape(-1,len(CLS)),y.reshape(-1),ignore_index=-100,label_smoothing=.05)
            opt.zero_grad(); loss.backward(); nn.utils.clip_grad_norm_(net.parameters(),1); opt.step(); sched.step(); tot+=float(loss)
        if log: print(f'  round {ep+1} loss {tot/len(bs):.3f}',log(net) if ep%3==2 or ep==epochs-1 else '',flush=True)
    return net.eval()
def guess(nets,rows):
    out=[]
    with torch.no_grad():
        for i in range(0,len(rows),64):
            r=rows[i:i+64]; q=[look(x[2],x[3])+(x[4],None) for x in r]; ids,vec,ft,ln,_,_=batch(q); o=sum(torch.softmax(n.eval()(ids,vec,ft,ln)[0],-1) for n in nets)
            for j,x in enumerate(q): out.append([CLS[int(o[j,p].argmax())] for p in x[3]])
    return out
def named(net,rows):
    """How often exactly the right words are found."""
    ok=0;all_=0
    with torch.no_grad():
        for x in rows:
            if x[5] is None: continue
            q=[look(x[2],x[3])+(x[4],folded(x[5],x[3]))]; ids,vec,ft,ln,_,th=batch(q); w=net.eval()(ids,vec,ft,ln)[1][0]>0; all_+=1; ok+=bool((w==(th[0]>.5)).all())
    return 'things %d of %d'%(ok,all_)
def score(ps,rs): return 'sentences %.3f numbers %.3f'%(sum(p==list(r[4]) for p,r in zip(ps,rs))/len(rs),sum(a==b for p,r in zip(ps,rs) for a,b in zip(p,r[4]))/sum(len(r[4]) for r in rs))
plus=lambda rs:[tuple(x[:5])+(things(x),) for x in rs if x[3]]
if __name__=='__main__' and mode=='cv':
    new=data(['e.txt','f.txt','g.txt']); random.seed(5); random.shuffle(new); from sklearn.model_selection import KFold
    tr,te=list(KFold(4).split(new))[0]; test=plus([new[i] for i in te]); held=exams[::12]; rows=plus([x for i,x in enumerate(exams) if i%12]+one+data(sorted(glob.glob('[a-d].txt')))*2+[new[i] for i in tr]*2); held=plus(held)
    print(len(rows),'to learn from,',sum(x[5] is not None for x in rows),'with their things;',len(test),'and',len(held),'to be judged on',flush=True); t0=time.time()
    net=train(rows,epochs=int(os.environ.get('ROUNDS','14')),log=lambda n:score(guess([n],test),test)+' | exams '+score(guess([n],held),held)+' '+named(n,held)); print('one','%d s'%(time.time()-t0),sum(p.numel() for p in net.parameters())//1000,'k numbers',flush=True)
if __name__=='__main__' and mode=='export':
    rows=plus(exams+one+data(sorted(glob.glob('[a-z].txt')))*2)+TH*3; print(len(rows),'sentences',flush=True); net=train(rows,epochs=int(os.environ.get('ROUNDS','16')),log=lambda n:''); torch.save((net.state_dict(),WORDS),os.path.expanduser('~/.cache/hishab-train/net.pt')); print('saved')
def pack(net):
    """The network as small whole numbers, for the app. Also gives back a copy that computes with exactly those."""
    import copy; q=copy.deepcopy(net); out=[]
    def grid(w):
        w=w.detach(); st=w.abs().amax(1).clamp(min=1e-8)/127; z=torch.clamp(torch.round(w/st[:,None]),-127,127); out.append(struct.pack('>ii',*w.shape)+st.numpy().astype('>f4').tobytes()+z.numpy().astype(np.int8).tobytes()); w.copy_(z*st[:,None])
    def layer(w,b): grid(w); out.append(b.detach().numpy().astype('>f4').tobytes())
    with torch.no_grad():
        grid(q.e.weight.data); layer(q.i.weight.data,q.i.bias)
        for g in (q.a,q.b):
            for d in ('','_reverse'): layer(getattr(g,'weight_ih_l0'+d).data,getattr(g,'bias_ih_l0'+d)); layer(getattr(g,'weight_hh_l0'+d).data,getattr(g,'bias_hh_l0'+d))
        layer(q.o.weight.data,q.o.bias); layer(q.w.weight.data,q.w.bias)
    w='\n'.join(WORDS).encode(); return struct.pack('>i',len(CLS))+CLS.encode()+struct.pack('>i',len(w))+w+b''.join(out),q
if __name__=='__main__' and mode in('export','pack'):
    st,W2=torch.load(os.path.expanduser('~/.cache/hishab-train/net.pt')); assert W2==WORDS; net=Net(); net.load_state_dict(st); raw,q=pack(net.eval())
    open(os.environ.get('OUT',first.R+'core/src/main/resources')+'/net.bin','wb').write(raw); print(len(raw)//1024,'KB')
    rows=plus(exams+data(sorted(glob.glob('[a-z].txt'))))+TH; random.seed(9); pick=random.sample(rows,200); lines=[]
    with torch.no_grad():
        for x in pick:
            if '\n' in x[0] or '=>' in x[0] or x[0].lower()!=x[0].lower().strip(): continue
            l=look(x[2],x[3]); ids,vec,ft,ln,_,_=batch([l+(x[4],None)]); o,w=q.eval()(ids,vec,ft,ln); p=torch.softmax(o,-1)[0]
            lines.append(x[0]+' => '+' '.join('%g:%s:%.3f'%(n[2],CLS[int(p[k].argmax())],float(p[k].max())) for n,k in zip(x[3],l[3]))+' | '+' '.join('%.2f'%float(torch.sigmoid(v)) for v in w[0]))
    open(os.environ.get('OUT',first.R+'core/src/test/resources')+'/net-check.txt','w').write('\n'.join(lines)+'\n'); print(len(lines),'to check')
