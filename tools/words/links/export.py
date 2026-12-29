"""Makes core/src/main/resources/links.bin: for every common noun what it is and what its definition mentions (WordNet 3.0).
Run with the training environment: python export.py"""
import os,sys,struct,numpy as np
sys.path.insert(0,os.path.dirname(os.path.abspath(__file__)))
from links import links,wn,lemma,STOP
d=np.load(os.path.expanduser('~/.cache/hishab-train/g.npz'),allow_pickle=True); rank={str(w):i for i,w in enumerate(d['W'])}
nouns=[w for w in rank if w.isalpha() and len(w)>2 and wn.synsets(w,'n') and lemma(w)==w]
# Rarer things people buy have no place on the map of meanings, but the dictionary knows them.
roots=[s for n in ('artifact.n.01','food.n.01','food.n.02','plant.n.02','animal.n.01','drug.n.01','fabric.n.01','game.n.01','sport.n.01','clothing.n.01','music.n.01') for s in wn.synset(n).closure(lambda s:s.hyponyms(),depth=9)]
more=sorted({l.lower() for s in roots for l in s.lemma_names() if l.isalpha() and l.islower() and len(l)>3}-set(nouns)); nouns+=more
at={w:i for i,w in enumerate(nouns)}; print(len(nouns),'nouns,',len(more),'rare'); assert len(nouns)<65536
body=bytearray(); total=0
for w in nouns:
    out=[(at[t],v) for t,v in links(w).items() if t in at and t!=w and v>=0.3 and t not in STOP]
    out=sorted(out,key=lambda x:-x[1])[:24]; total+=len(out)
    body+=struct.pack('B',len(out))
    for i,v in out: body+=struct.pack('>HB',i,int(v*100))
names='\n'.join(nouns).encode()
f=os.path.join(os.path.dirname(os.path.abspath(__file__)),'../../../core/src/main/resources/links.bin'); open(f,'wb').write(struct.pack('>i',len(names))+names+bytes(body)); print(total,'links',os.path.getsize(f)//1024,'KB')
