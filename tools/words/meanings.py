import numpy as np,os,re,collections,json,warnings; warnings.filterwarnings('ignore')
from sklearn.linear_model import LogisticRegression
from sklearn.decomposition import PCA
from sklearn.model_selection import StratifiedKFold
R=os.path.expanduser('~/.cache/hishab-train/'); P=os.path.expanduser('~/Projects/hishab/core/src/main/')
d=np.load(R+'g.npz'); W=list(d['W']); V=d['V'].astype('f4'); ix={w:i for i,w in enumerate(W)}
src=open(R+'lex2.py').read(); a=src.index("seeds={"); b=src.index("labels,X,L"); exec(src[a:b])
c=collections.Counter(w for k in seeds for w in set(seeds[k].split()))
lab={w:k for k in seeds for w in seeds[k].split() if c[w]==1 and w in ix}
kt=open(P+'kotlin/app/hishab/core/Words.kt').read()
for name,k in dict(FOOD='F',TRANSPORT='T',SHOPPING='S',BILLS='B',HEALTH='H',FUN='U',GIVING='G').items():
    m=re.search(r'Category\.%s,\s+"""(.*?)"""'%name,kt,re.S)
    for w in (m.group(1) if m else '').split():
        if w in ix and c[w]==0: lab.setdefault(w,k)
for l in open(P+'resources/words.txt'):
    if l.startswith('words '):
        _,k,ws=l.strip().split(' ',2)
        for w in ws.split('|'):
            if w in ix and k in 'FTSBHUG' and c[w]==0: lab.setdefault(w,k)
T=list(lab); y=np.array([lab[w] for w in T]); print(len(T),collections.Counter(y))
EXTRA=dict(S="novel novels electronics accessories accessory ssd textbook textbooks headset adapter router webcam cookware bedding pillow blanket mattress vase candle candles stroller necklace bracelet",T="airlines airline airways transit cruise uber railways tolls garage",B="utility utilities premium premiums dues tuition paperwork visa fees broadband",U="tickets ticket festival theater streaming videogame videogames gaming",H="pharmacy checkup dermatologist clinic",F="snack snacks dessert desserts takeaway groceries eatery bistro",N="other another first second purchase purchases amount details expense expenses thing things total item items receipt payment transaction account money dollars stuff cost price charge charges")
EXTRA['B']=EXTRA['B'].replace('visa ',''); EXTRA['U']=EXTRA['U'].replace('tickets ticket ','')
for k,ws in EXTRA.items():
    for w in ws.split():
        if w in ix: lab[w]=k
import struct
M=V/np.linalg.norm(V,axis=1,keepdims=True); M=PCA(48).fit(M[:30000]).transform(M); M/=np.linalg.norm(M,axis=1,keepdims=True); q=np.clip(np.round(M*300),-127,127).astype('i1')
keep=[i for i,w in enumerate(W) if re.fullmatch('[a-z]{2,}',w) and (i<28000 or w in lab)]
with open(P+'resources/meanings.bin','wb') as f:
    names='\n'.join(W[i] for i in keep).encode()
    f.write(struct.pack('>iii',len(keep),48,len(names))+names); f.write(bytes(ord(lab.get(W[i],'?')) for i in keep)); f.write(q[keep].tobytes())
print(len(keep),os.path.getsize(P+'resources/meanings.bin'),W[:5],W[27990:28000])
