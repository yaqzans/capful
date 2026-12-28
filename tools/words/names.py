"""First names, found by meaning: words that are used the way known first names are. Makes names.txt."""
import numpy as np,os,re
from sklearn.linear_model import LogisticRegression
import nltk; nltk.data.path.insert(0,os.path.expanduser('~/.cache/hishab-train/nltk_data'))
from nltk.corpus import wordnet as wn
R=os.path.expanduser('~/.cache/hishab-train/'); d=np.load(R+'g.npz'); W=[str(w) for w in d['W']]; V=d['V']; ix={w:i for i,w in enumerate(W)}
yes='''sam leo maya anna ana john maria david sarah michael emma james lisa peter mark paul laura kevin brian rachel daniel alex jessica amy emily olivia sophia liam noah lucas mia zoe chloe ella grace jack harry george oliver charlie thomas william robert richard steven karen susan linda nancy betty helen diana julia kate katie megan hannah abigail ethan mason logan jacob aiden ryan tyler jason justin eric adam aaron nathan
rahim karim hasan hussein ali omar ahmed mohamed muhammad mahmoud khalid tariq bilal imran salman farhan nadia fatima ayesha aisha zainab maryam layla noor sana hina rafiq jamal rashid kamal nasrin shirin sultana rahul priya amit neha ravi anil sunil deepak sanjay vijay anjali pooja kavita rohan arjun vikram suresh ramesh rajesh meera lakshmi krishna
tunde emeka chidi ngozi amina fatou kwame kofi ama abena adwoa chinedu ifeoma bola segun yemi wanjiku kamau otieno achieng njeri juma mwangi zanele thabo sipho nomsa
jose carlos juan luis miguel pedro diego pablo javier fernando sofia isabella valentina camila lucia elena rosa carmen ana paolo marco giulia francesca luca giovanni pierre jean marie claire sophie camille antoine hans klaus greta ingrid lars sven astrid bjorn ivan dmitri olga natasha svetlana yuri anastasia
mei wei ling jun hiroshi yuki kenji sakura haruka takashi minh linh nguyen thuy somchai siti budi dewi putri jun jay carlo jomar tito maricel paolo rizal'''.split()
import random; random.seed(1)
no=random.sample([w for w in W[:45000] if any(l.name().lower()==w and l.name()[0].islower() and not x.instance_hypernyms() for x in wn.synsets(w) for l in x.lemmas()) or wn.morphy(w)],7000)+[w for w in 'smith jones brown garcia lopez clinton bush obama putin merkel lagos nairobi manila mumbai karachi oxford cambridge texas ohio kellogg pfeiffer radcliffe alvarez jimenez gonzalez mckinnon ong hecht nokia sony panasonic reuters hezbollah hamas taliban chelsea arsenal liverpool juventus'.split()]+'london paris dhaka india china japan germany texas california toyota honda sony google microsoft january monday islam christian english french spanish arabic bengali smith johnson williams brown jones obama clinton bush reuters'.split()
y=[w for w in dict.fromkeys(yes) if w in ix]; X=np.array([V[ix[w]] for w in y+no]); X/=np.linalg.norm(X,axis=1,keepdims=True)
m=LogisticRegression(C=20,max_iter=3000,class_weight='balanced').fit(X,[1]*len(y)+[0]*len(no))
A=V[:45000]/np.linalg.norm(V[:45000],axis=1,keepdims=True); p=m.predict_proba(A)[:,1]
def common(w):
    s=[x for x in wn.synsets(w)]
    return any(l.name()==w and (l.count()>0 or not x.instance_hypernyms()) for x in s for l in x.lemmas() if l.name()[0].islower())
out=sorted({w for w,q in zip(W[:45000],p) if q>.93 and re.fullmatch('[a-z]{3,}',w) and not common(w)}|(set(y)-set('mark grace jack mason jean may bola jay'.split())))
open(os.path.expanduser('~/Projects/hishab/core/src/main/resources/names.txt'),'w').write('\n'.join(out)+'\n')
import random; random.seed(2); print(len(out),random.sample(out,120)); print('left out',[w for w in y if w not in out])
