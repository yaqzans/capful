import os,re,sys,collections
import nltk; nltk.data.path.insert(0,os.path.expanduser('~/.cache/hishab-train/nltk_data'))
from nltk.corpus import wordnet as wn
STOP=set('the a an of for in on with to by or and from used that is are as at its it which one having made usually especially being person someone something thing things any other small large long short very type kind form part piece group set use such into over under after before during when where who whom not no more most than also be been was were has have had can may out up off between through against about each some their his her your people place time way work act area unit state amount number quality condition process activity event substance material object device equipment instrument container structure body line point side end top color water white black red green blue light hard soft old new'.split())
GENERAL={s for w in ('entity','physical_entity','abstraction','object','whole','artifact','matter','substance','thing','instrumentality','group','relation','attribute','act','event','psychological_feature','measure','organism','living_thing','causal_agent','person','device','covering','structure','unit','part','substance','food','solid','commodity','container','equipment','implement','conveyance','material','fluid','liquid','animal','creation','communication','content','cognition','state','location','region') for s in wn.synsets(w,'n')[:2]}
def lemma(w): return wn.morphy(w,'n') or w
def links(word,k=3):
    """what a thing is, and what its definition mentions"""
    out={}
    for n,s in enumerate(wn.synsets(word.replace(' ','_'),'n')[:k]):
        w0=1-0.15*n
        for l in s.lemma_names(): out[l.lower().replace('_',' ')]=max(out.get(l.lower().replace('_',' '),0),w0)
        up=[(s,0)]; seen=set()
        while up:
            x,d=up.pop()
            if d>4: continue
            for h in x.hypernyms()+x.instance_hypernyms()+(x.part_holonyms()+x.substance_holonyms()+x.topic_domains() if d<2 else []):
                if h in seen or h in GENERAL: continue
                seen.add(h); up.append((h,d+1))
                for l in h.lemma_names(): l=l.lower().replace('_',' '); out[l]=max(out.get(l,0),w0*(0.95-0.08*d))
        for t in re.findall(r"[a-z]{3,}",s.definition().lower()):
            t=lemma(t)
            if t not in STOP: out[t]=max(out.get(t,0),w0*0.7)
    return out
if __name__=='__main__':
    P=[l.split() for l in '''chess rook|karate dojo|barbecue charcoal|barbecue grill|drones propeller|wine merlot|wine corkscrew|cheese cheddar|cheese parmesan|cheese gouda|pottery clay|pottery kiln|pottery glaze|telescope eyepiece|truck lorry|church hymn|church offering|violin rosin|archery arrow|archery bowstring|yoga asana|golf putter|horse saddle|beer lager|garden shovel|garden rake|sushi nigiri|boat anchor|tennis racket|cricket bat|fishing lure|sewing thimble|knitting yarn|painting easel|dog leash|dog kennel|cat catnip|baby bib|car windshield|makeup lipstick|jewelry bracelet|furniture ottoman|tools pliers|meat brisket|fish salmon|fruit papaya|drinks lemonade|dessert tiramisu|bread baguette|shoes loafer|clothes cardigan'''.split('|') for l in [l]]
    N=[l.split() for l in '''cheese milk|cheese bread|wine coffee|sneakers shirt|truck bus|church school|violin guitar|barbecue pizza|chess book|tea coffee|pottery shoe|telescope glasses|golf football|garden rent|boat car|dog cat|baby lunch|car phone|makeup shampoo|jewelry shirt|tools pen|drinks bread|dessert steak|fish chicken'''.split('|') for l in [l]]
    def sc(a,b):
        x=links(b); A=lemma(a); y=links(A); return max(x.get(A,0),x.get(a,0),0.8*y.get(lemma(b),0))
    for Q,n in ((P,'should'),(N,'should not')): print(n,sum(sc(a,b)>=0.45 for a,b in Q),'of',len(Q),[ (a,b,round(sc(a,b),2)) for a,b in Q if (sc(a,b)>=0.45)!=(n=='should')])
