"""Names from everywhere, from the free Wikidata (men, women, either), without the ones that are ordinary words. Makes rare-names.txt; those only count when written with a capital."""
import os,re,unicodedata
import nltk; nltk.data.path.insert(0,os.path.expanduser('~/.cache/hishab-train/nltk_data'))
from nltk.corpus import wordnet as wn
R=os.path.expanduser('~/Projects/hishab/core/src/main/resources/'); D=os.path.expanduser('~/.cache/hishab-tools/data/wikidata/')
plain=lambda s:''.join(c for c in unicodedata.normalize('NFD',s) if not unicodedata.combining(c)).lower()
old=set(open(R+'names.txt').read().split())
things=set(); dishes=set()
for f in ('words.txt','more-words.txt','world.txt'):
    for l in open(R+f):
        # Whatever is known as a thing or a shop stays one.
        (dishes if f=='world.txt' else things).update({w for e in re.split(r'[\t|;,=]',l.lower()) for w in [e.strip()] if ' ' not in w})
dishes-=things; things|=dishes
def common(w): return any(l.name().lower()==w and l.name()[0].islower() for x in wn.synsets(w) for l in x.lemmas()) or bool(wn.morphy(w)) and any(l.name()[0].islower() for x in wn.synsets(wn.morphy(w)) for l in x.lemmas() if l.name().lower()==wn.morphy(w))
new=set(); left=[]
for k in ('men','women','either'):
    for l in open(D+k+'.tsv'):
        w=l.split('\t')[0]
        if not re.fullmatch(r"[^\W\d_]{3,}",w): continue
        w=plain(w)
        if not re.fullmatch('[a-z]{3,}',w) or w in old: continue
        # A dish or a shop that is a well-known name as well ("Ada") counts as a name after another word: "gave Ada 5".
        (left.append if common(w) or w in things and int(l.split('\t')[1])<8 else new.add)(w)
# Three letters are too easily something else.
new={w for w in new if len(w)>3 or w in things}
if __name__=='__main__':
    import random; random.seed(3)
    print(len(old),'known,',len(new),'new; e.g.',random.sample(sorted(new),60)); print('left out',len(left),random.sample(left,60))
    open(R+'rare-names.txt','w').write('\n'.join(sorted(new))+'\n')
