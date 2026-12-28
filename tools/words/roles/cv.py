# How good is it on sentences it has not learned from? python3 cv.py : old data only, all data, and all data in two passes.
import warnings,os,glob,random; warnings.filterwarnings('ignore')
import numpy as np
from collections import Counter
src=open('export.py').read().split("rows=[")[0]; exec(src)
from sklearn.model_selection import KFold
def data(p): return [(a,w,t,n,l) for f in p for a,w,t,n,l in marked(f)[0]]
old=[x for f in glob.glob(T+'phrases*.txt')+glob.glob(T+'days-exam*.txt') for x in read(f)]+kinds()+data(sorted(glob.glob('[a-d].txt')))
new=data(['e.txt','f.txt','g.txt']); print(len(old),'old',len(new),'new')
def near(ls,i):  # what the numbers around it seem to be
    g=lambda j:ls[j] if 0<=j<len(ls) else '_'
    return {f'p1:{g(i-1)}':1,f'p2:{g(i-2)}':1,f'n1:{g(i+1)}':1,f'n2:{g(i+2)}':1,f'pn:{g(i-1)}{g(i+1)}':1,**{f'has:{k}':1 for k in set(ls[:i]+ls[i+1:])},f'me:{ls[i]}':1}
def rowsof(rs,guess=None):
    f=[];v=[];y=[]
    for r,x in enumerate(rs):
        for i in range(len(x[3])):
            a,b=F(x[2],x[3],i)
            if guess: a={**a,**near(guess[r],i)}
            f.append(a); v.append(b); y.append(x[4][i])
    return f,np.array(v),y
def fit(rs,guess=None,C=3):
    f,v,y=rowsof(rs,guess); c=Counter(k for a in f for k in a); f=[{k:z for k,z in a.items() if c[k]>1} for a in f]; dv=DictVectorizer(); X=hstack([dv.fit_transform(f),csr_matrix(v*1.5)]).tocsr()
    m=LogisticRegression(C=C,max_iter=110).fit(X,y); return lambda rs,guess=None:out(m,dv,rs,guess)
def out(m,dv,rs,guess):
    f,v,y=rowsof(rs,guess); p=list(m.predict(hstack([dv.transform(f),csr_matrix(v*1.5)]).tocsr())); r=[]
    for x in rs: r.append(p[:len(x[3])]); p=p[len(x[3]):]
    return r
def score(name,ps,rs):
    whole=sum(a==list(b[4]) for a,b in zip(ps,rs)); num=sum(x==y for a,b in zip(ps,rs) for x,y in zip(a,b[4])); n=sum(len(b[4]) for b in rs); print(f'{name:28s} sentences {whole/len(rs):.3f}  numbers {num/n:.3f}',flush=True)
random.seed(5); random.shuffle(new); base=fit(old)
P=[];Q=[];O=[]
for tr,te in list(KFold(4).split(new))[:1]:
    a=old+[new[i] for i in tr]; b=[new[i] for i in te]; m=fit(a); p=m(b); P+=p; score('old data',base(b),b)
    # the second pass learns from guesses that were made without having seen the sentence
    g=[None]*len(a)
    for x,y in KFold(2,shuffle=True,random_state=1).split(a):
        for i,z in zip(y,fit([a[i] for i in x])([a[i] for i in y])): g[i]=z
    Q+=fit(a,g)(b,p); O+=b
score('all data',P,O); score('all data, two passes',Q,O)
