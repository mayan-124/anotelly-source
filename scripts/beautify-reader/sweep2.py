import sys,json,pickle,itertools,numpy as np,os; from judge2 import *; from sweep import cands; from concurrent.futures import ProcessPoolExecutor
SETS=("tune","plutune","unipen","names","oov")
def lw(x): return [lm(w) for w in x.split()]
def cache(n):
    f=n+".cand2"
    if os.path.exists(f): return pickle.load(open(f,"rb"))
    out={}
    with ProcessPoolExecutor(7) as x:
        for s in SETS:
            ref=json.load(open(f"../bench/{s}.json")); ref=ref[::max(1,len(ref)//260)]; P=pickle.load(open(f"{n}.{s}.post","rb")); w=win("../bench/"+s); C=list(x.map(cands,[(P[q["id"]],w[q["id"]]["whole"]) for q in ref],chunksize=5))
            out[s]=[(q["text"].lower(),[(t.lower(),f_,np.array(lw(t)),k,j) for t,f_,l,k,j,o,n_ in c]) for q,c in zip(ref,C)]
    pickle.dump(out,open(f,"wb")); return out
def acc(d,ti,al,fl,b0,dec,wb=5,cap=.3):
    r=[]
    for s in SETS:
        ok=0
        for t,c in d[s]:
            b=max(c,key=lambda q:ti*q[1]+al*float((np.maximum(q[2],fl)+wb).sum())+(b0-dec*q[3] if q[3]>=0 else b0-cap-dec*q[4] if q[4]>=0 else 0)); ok+=b[0]==t
        r.append(100*ok/len(d[s]))
    return r
def job(p): return p,acc(D,*p)
def init(n): global D; D=cache(n)
if __name__=="__main__":
    n=sys.argv[1]; cache(n); D=cache(n); print("perfect judge",[round(100*np.mean([any(q[0]==t for q in c) for t,c in D[s]]),1) for s in SETS]); print("now",[round(v,1) for v in acc(D,.35,.6,-99,4,1.5)])
    G=list(itertools.product((.2,.35,.5,.7),(.3,.45,.6),(-99,-19,-17,-15,-13),(3,4.5,6,8),(.8,1.5,2.5)))
    with ProcessPoolExecutor(8,initializer=init,initargs=(n,)) as x: R=list(x.map(job,G,chunksize=8))
    w=np.array([1,1,1,.7,.7]); R.sort(key=lambda r:-(np.array(r[1])*w).sum()); [print(p,[round(v,1) for v in a]) for p,a in R[:9]]
    print("best that keeps the known ones:"); base=np.array(acc(D,.35,.6,-99,4,1.5))[:3]; Q=[r for r in R if (np.array(r[1])[:3]>=base-.9).all()]; [print(p,[round(v,1) for v in a]) for p,a in Q[:5]]
