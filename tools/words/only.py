import json,os,re,warnings; warnings.filterwarnings('ignore')
from nltk.corpus import wordnet as wn
import numpy as np
R=os.path.expanduser('~/.cache/hishab-train/')
src=open(''+R+'lex3.py').read(); exec(src[src.index('S=wn.synset'):src.index('def wnlabel')])
W=set(map(str,np.load(R+'g.npz')['W']))
hyp={}
for r,c in rs.items():
    for s in r.closure(lambda x:x.hyponyms()): hyp.setdefault(s,c)
    hyp[r]=c
cand={}
for s,c in hyp.items():
    for l in s.lemma_names():
        l=l.lower()
        if re.fullmatch('[a-z]{4,}',l) and l in W: cand.setdefault(l,set()).add(c)
one={w:next(iter(c)) for w,c in cand.items() if len(c)==1 and all(s in hyp for s in wn.synsets(w))}
json.dump(one,open(R+'one.json','w')); print(len(one)); import random; random.seed(1)
for c in 'FTSHU': ws=[w for w in one if one[w]==c]; print(c,len(ws),' '.join(random.sample(ws,min(45,len(ws)))))
