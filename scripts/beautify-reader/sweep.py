# How much the ink, the words and the platform's reading weigh against each other. sweep.py m1 : caches every candidate once, then tries many mixtures.
import sys,json,pickle,itertools,numpy as np,os,random
from judge2 import *; from concurrent.futures import ProcessPoolExecutor
SETS=("tune","plutune","unipen")
def cands(a):
    L,plat=a; own=beam(L,8); c=[x for _,x in own]; pl=[]
    for x in plat:
        x=" ".join(x.split())
        if x and x not in pl: pl.append(x)
    al=list(dict.fromkeys(c+pl+[x.lower() for x in pl])); n=len(L); low=[x.lower() for x in pl]
    return [(x,forward(L,x),sum(lm(w) for w in x.split()),pl.index(x) if x in pl else -1,low.index(x.lower()) if x.lower() in low else -1,c.index(x) if x in c else -1,len(x)) for x in al]
def cache(n):
    f=n+".cand"
    if os.path.exists(f): return pickle.load(open(f,"rb"))
    out={}
    with ProcessPoolExecutor(7) as x:
        for s in SETS:
            ref=json.load(open(f"../bench/{s}.json")); 
            ref=ref[::max(1,len(ref)//450)]; P=pickle.load(open(f"{n}.{s}.post","rb")); w=win("../bench/"+s); out[s]=[(q["text"],q["writer"],c) for q,c in zip(ref,x.map(cands,[(P[q["id"]],w[q["id"]]["whole"]) for q in ref],chunksize=5))]
    pickle.dump(out,open(f,"wb")); return out
def pick(c,p):
    ti,al,b0,b1,dec,cap=p; best=None
    for x,f,l,k,j,o,n in c:
        s=ti*f+al*l+(b0-dec*k if k>=0 else (b0-cap-dec*j if j>=0 else 0))
        if best is None or s>best[0]: best=(s,x)
    return best[1]
def acc(d,p): return [sum(pick(c,p).lower()==t.lower() for t,_,c in d[s])/len(d[s])*100 for s in SETS]
if __name__=="__main__":
    d=cache(sys.argv[1]); print({s:len(d[s]) for s in SETS}); print("a perfect judge",[round(sum(any(x[0].lower()==t.lower() for x in c) for t,_,c in d[s])/len(d[s])*100,1) for s in SETS])
    R=[]
    for p in itertools.product((.15,.25,.35,.5,.7,1),(.15,.3,.45,.6,.8),(0,2,4,6,8,11),(0,),(.3,.8,1.5),(.3,)): a=acc(d,p); R.append((sum(a)/3,min(a),p,[round(v,1) for v in a]))
    R.sort(reverse=True); [print(round(r[0],1),r[2],r[3]) for r in R[:8]]; print("now",acc(d,(1,.55,2.4,0,1.6,.5)))
