from first import *
M=re.compile(r'\[([^\]|]+)\|([^\]]+)\]')
def marked(p):
    """Lines with marked numbers, as (text, whole, tokens, numbers, labels). Says what doesn't fit."""
    good=[];bad=[]
    for l in open(p):
        l=l.strip()
        if '[' not in l: 
            if l: bad.append(('no mark',l))
            continue
        t=[];n=[];lab=[];at=0;ok=True
        for m in M.finditer(l):
            t+=toks(l[at:m.start()]); w=toks(m[1]); v=nums(w)
            if m[2] not in 'EITLRBPDCNeiX+-' or not v and m[2]!='X': ok=False; bad.append((m[0],l)); break
            if v:
                a,b,x=v[0]; n.append((len(t)+a,len(t)+b,x)); lab.append(m[2])
            t+=w; at=m.end()
        if not ok: continue
        t+=toks(l[at:])
        free=[x for x in nums(t) if not any(a<=x[0]<=b for a,b,_ in n) and x[2]!=1]
        if free: bad.append(('unmarked %s'%[x[2] for x in free],l)); continue
        good.append((M.sub(r'\1',l),l,t,n,lab))
    return good,bad
if __name__=='__main__':
    import sys,random
    from collections import Counter
    for p in sys.argv[1:]:
        g,b=marked(p); print(p,len(g),'usable',len(b),'not;',len({x[0].lower() for x in g}),'different;',dict(Counter(k for x in g for k in x[4])))
        for x in b[:12]: print('  ?',x[0],'|',x[1][:120])
        random.seed(4)
        for x in random.sample(g,45): print('  ',x[1][:190])
