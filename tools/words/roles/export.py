# Learns from everything there is and writes roles.bin for the app, plus sentences to check that the app reads it the same way.
import warnings,struct,json,random; warnings.filterwarnings('ignore')
import first,numpy as np
def app():
    b=open(first.R+'core/src/main/resources/meanings.bin','rb').read(); c,s,l=struct.unpack('>iii',b[:12]); names=b[12:12+l].decode().split('\n'); at=12+l+c
    v=np.frombuffer(b[at:at+c*s],np.int8).reshape(c,s).astype(np.float32); return {w:i for i,w in enumerate(names)},v/(np.linalg.norm(v,axis=1,keepdims=True)+1e-9)
first.ix,first.V=app()
from first import *; from mine import marked
from sklearn.linear_model import LogisticRegression; from sklearn.feature_extraction import DictVectorizer; from scipy.sparse import hstack,csr_matrix; from collections import Counter
CL=('P:','B:','with:','c:')
def F(t,n,i):
    a,v=feats(t,n,i); return {k:z for k,z in a.items() if not k.startswith(CL)},v
rows=[x for f in glob.glob(T+'phrases*.txt')+glob.glob(T+'days-exam*.txt') for x in read(f)]+kinds()+[(a,w,t,n,l) for f in sorted(glob.glob(os.path.expanduser('~')+'/Projects/hishab/tools/words/roles/[a-d].txt')) for a,w,t,n,l in marked(f)[0]]
f,v,y=[],[],[]
for x in rows:
    for i in range(len(x[3])): a,b=F(x[2],x[3],i); f.append(a); v.append(b); y.append(x[4][i])
c=Counter(k for a in f for k in a); f=[{k:z for k,z in a.items() if c[k]>1} for a in f]; dv=DictVectorizer(); v=np.array(v)
X=hstack([dv.fit_transform(f),csr_matrix(v*1.5)]).tocsr(); m=LogisticRegression(C=3,max_iter=400).fit(X,y)
W=m.coef_.copy(); C=''.join(m.classes_); nf=len(dv.feature_names_); names=dv.feature_names_
keep=[i for i in range(nf) if np.abs(W[:,i]).max()>.06]; sw=np.abs(W[:,keep]).max()/127; sd=np.abs(W[:,nf:]).max()/127
Q=np.clip(np.round(W[:,keep]/sw),-127,127).astype(np.int8); QD=np.clip(np.round(W[:,nf:]/sd),-127,127).astype(np.int8)
nb='\n'.join(names[i] for i in keep).encode(); cb=C.encode()
out=struct.pack('>iiii',len(cb),len(keep),W.shape[1]-nf,len(nb))+cb+nb+struct.pack('>ff',sw,sd)+Q.T.tobytes()+QD.T.tobytes()+struct.pack('>%df'%len(C),*m.intercept_)
open(first.R+'core/src/main/resources/roles.bin','wb').write(out); print(len(rows),'sentences',nf,'->',len(keep),'clues',len(out)//1024,'KB',C)
ki={names[i]:j for j,i in enumerate(keep)}
def say(t,n):
    r=[]
    for i in range(len(n)):
        a,b=F(t,n,i); s=m.intercept_+sum((Q[:,ki[k]]*sw*z for k,z in a.items() if k in ki),np.zeros(len(C)))+(QD*sd)@(b*1.5); p=np.exp(s-s.max()); p/=p.sum(); r.append((C[p.argmax()],float(p.max())))
    return r
random.seed(9); pick=random.sample([x for x in rows if len(x[3])],240)
open(first.R+'core/src/test/resources/roles-check.txt','w').write('\n'.join(x[0].replace('\n',' ')+' => '+' '.join(f'{n[2]:g}:{l}:{p:.3f}' for n,(l,p) in zip(x[3],say(x[2],x[3]))) for x in pick)+'\n')
