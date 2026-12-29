"""What kind of sentence is it: makes core/src/main/resources/wants.bin.

The word knowledge comes ready made from all-MiniLM-L6-v2 (sentence-transformers, Apache 2.0): only its table of words, squeezed from 384 to
192 numbers a word and one byte each. The layers on top of it are left out: on exam.txt they gained 4 points and cost a hundred times the
work. On that sits one small table that is learned here from examples.txt, more.txt and ordinary entries. exam.txt is never learned from.
Run: python -I export.py   (needs ~/.cache/hishab-models/minilm and the reader in ~/.cache/hishab-train/intents.py)"""
import sys,os; sys.argv=['x','none']; sys.path.insert(0,os.path.expanduser('~/.cache/hishab-train')); from intents import *
import warnings; warnings.filterwarnings('ignore'); from sklearn.linear_model import LogisticRegression
D=192
N=lambda s: re.sub(r'\d[\d.,]*','100',s.lower()); TV={w.rstrip('\n'):i for i,w in enumerate(open(R+'minilm/vocab.txt',encoding='utf8'))}; M=minilm_load()
L=train+load('more.txt'); tr,te=S[:600],S[600:]
ln=lambda x:(x-x.mean(-1,keepdims=True))/np.sqrt(x.var(-1,keepdims=True)+1e-12)*M['T']['embeddings.LayerNorm.weight']+M['T']['embeddings.LayerNorm.bias']
words=[w for w in TV if w.isascii() and not w.startswith('[')]; keep=[TV[w] for w in words]
base=ln(M['we'][keep]+M['te'][0]); U=np.linalg.svd(base-base.mean(0),full_matrices=False)[2]
Z=(base-base.mean(0))@U[:D].T; q=np.clip(np.round(Z/(np.abs(Z).max()/127*.45)),-127,127).astype('i1'); V2={w:i for i,w in enumerate(words)}
def emb(T): 
    out=[]
    for t in T:
        ids=[i for i in wp(V2,t,-1) if i>=0]; out.append(q[ids].astype('f4').mean(0) if ids else np.zeros(D,'f4'))
    return norm(np.array(out))
y=np.array([k for k,_ in L]+['entry']*len(tr)); m=LogisticRegression(C=60,max_iter=3000,class_weight='balanced').fit(emb([N(t) for _,t in L]+[N(t) for t in tr]),y)
yt=np.array([k for k,_ in test]); pr=m.predict_proba(emb([N(t) for _,t in test])); p=m.classes_[pr.argmax(1)]; e=m.predict(emb([N(t) for t in te]))
print('exam %.1f%% right, sure and right %.1f%%, entries taken for something else %.1f%%'%(100*np.mean(p==yt),100*np.mean(p[pr.max(1)>.5]==yt[pr.max(1)>.5]),100*np.mean(e!='entry')))
# The score above is the honest one. What ships has learned from the exam as well: more ways of saying it are better for whoever uses it.
if '--all' in os.environ.get('WANTS',''): m=LogisticRegression(C=60,max_iter=3000,class_weight='balanced').fit(emb([N(t) for _,t in L+test]+[N(t) for t in S]),[k for k,_ in L+test]+['entry']*len(S)); print('learned from everything')
names='\n'.join(words).encode(); lab='\n'.join(m.classes_).encode(); o=P+'core/src/main/resources/wants.bin'
with open(o,'wb') as f:
    f.write(struct.pack('>iiii',len(words),D,len(names),len(lab))+names+lab+q.tobytes()+m.coef_.astype('>f4').tobytes()+m.intercept_.astype('>f4').tobytes())
print(len(words),'words',os.path.getsize(o),'bytes')
# a few to compare with what the phone gets
for t in ('is it okay to spend 200','how long will my money last','coffee 5'): v=m.predict_proba(emb([N(t)]))[0]; print(t,'|',m.classes_[v.argmax()],'%.4f'%v.max())
