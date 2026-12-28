import json,os,re,collections,numpy as np,warnings; warnings.filterwarnings('ignore')
R=os.path.expanduser('~/.cache/hishab-train/')
from nltk.corpus import wordnet as wn
S=wn.synset
roots={'F':['food.n.01','food.n.02','beverage.n.01','fruit.n.01','vegetable.n.01','meal.n.01','restaurant.n.01','foodstuff.n.02','nutriment.n.01','herb.n.02','edible_fruit.n.01','bakery.n.01','cooking_oil.n.01'],
'T':['vehicle.n.01','public_transport.n.01','journey.n.01','fuel.n.01','motor_fuel.n.01','hotel.n.01','fare.n.01'],
'S':['clothing.n.01','footwear.n.01','furniture.n.01','kitchen_utensil.n.01','tableware.n.01','jewelry.n.01','electronic_equipment.n.01','home_appliance.n.01','toy.n.01','cosmetic.n.01','toiletry.n.01','bedclothes.n.01','bag.n.01','bag.n.04','fabric.n.01','hand_tool.n.01','lamp.n.01','writing_implement.n.01','stationery.n.01','book.n.01','computer.n.01','telephone.n.01','timepiece.n.01','battery.n.02','detergent.n.01','headdress.n.01','cutlery.n.02','cleaning_implement.n.01','power_tool.n.01','camera.n.01','perfume.n.02','curtain.n.01','rug.n.01','container.n.01','accessory.n.01'],
'H':['medicine.n.02','drug.n.01','dressing.n.01','medical_procedure.n.01','doctor.n.01','therapy.n.01','hospital.n.01','hairdressing.n.01','exercise.n.01','vitamin.n.01','eyeglass.n.02','spectacles.n.01','haircut.n.02'],
'U':['game.n.01','sport.n.01','show.n.03','musical_instrument.n.01','movie.n.01','game_equipment.n.01','sports_equipment.n.01','party.n.02','concert.n.01','amusement_park.n.01']}
rs={}
for c,l in roots.items():
    for r in l:
        try: rs[S(r)]=c
        except Exception as e: print('no',r)
def wnlabel(w):
    ss=wn.synsets(w,'n')
    if not ss: return None
    cnt=[sum(l.count() for l in s.lemmas() if l.name().lower()==w) for s in ss]
    vs=sum(l.count() for s in wn.synsets(w) if s.pos()!='n' for l in s.lemmas() if l.name().lower()==w)
    got=collections.Counter()
    for s,k in zip(ss,cnt):
        best=None
        for p in s.hypernym_paths():
            for d,h in enumerate(reversed(p)):
                if h in rs and (best is None or d<best[0]): best=(d,rs[h])
        got[best[1] if best else None]+=k+.5
    got[None]+=vs*.6
    c,n=got.most_common(1)[0]
    return c if c and n/sum(got.values())>.55 else None
from sklearn.linear_model import LogisticRegression
from sklearn.model_selection import StratifiedKFold
exec('d=np.load'+open(''+R+'lex2.py').read().split("m=LogisticRegression")[0].split("d=np.load",1)[1])
m=LogisticRegression(C=12,max_iter=3000,class_weight='balanced').fit(X,L); q=m.predict_proba(V); cl=list(m.classes_)
from nltk.stem import WordNetLemmatizer
out={}; rej=[]
for i,w in enumerate(W):
    if w in n: continue
    base=wn.morphy(w,'n') or w
    a=wnlabel(base)
    if not a: continue
    p=q[i][cl.index(a)]
    if p>.30 or (p>.12 and i>15000 and q[i].argmax()==cl.index(a)): out[w]=a
    else: rej.append(w+':'+a)
print(len(out),len(rej)); print('rejected',' '.join(rej[:60]))
for c in 'FTSHU':
    ws=[w for w in out if out[w]==c]; print(c,len(ws),' '.join(ws[:90]),'...',' '.join(ws[-25:]))
json.dump(out,open(R+'words.json','w'))
