# Turns the features ReadBench prints into "how sure": tune.py <suffix> <sets...>. Prints the weights for InkReader.SURE and what each level lets through.
import sys,json,numpy as np
def rows(sfx,s):
    ref={x["id"]:x for x in json.load(open(s+".json"))}; R=[]
    for l in open(f"{s}.{sfx}.tsv",encoding="utf8"):
        a=l.rstrip("\r\n").split("\t"); x=ref[a[0]]; T=x["text"].lower().split(); W=[w.split("\x1f") for w in a[4].split("\x1e")]
        if len(W)!=len(T):
            # words were joined or cut: those that match nothing are wrong
            left=list(T); 
            for w in W:
                h=w[2].lower() if len(w)>2 else ""; ok=h in left; 
                if ok: left.remove(h)
                R.append(([float(v) for v in w[1].split(",")],ok,s,x["writer"]))
        else:
            for w,t in zip(W,T): R.append(([float(v) for v in w[1].split(",")],(w[2].lower() if len(w)>2 else "")==t,s,x["writer"]))
    return R
if __name__=="__main__":
    sfx,*sets=sys.argv[1:]; R=[r for s in sets for r in rows(sfx,s)]; X=np.array([r[0] for r in R]); y=np.array([r[1] for r in R],float); S=np.array([r[2] for r in R]); Z=np.c_[np.ones(len(X)),X]
    w8=np.array([1/ (S==s).sum() for s in S]); w8/=w8.mean()
    def fit(Z,y,g,l=.02):
        w=np.zeros(Z.shape[1])
        for _ in range(60): p=1/(1+np.exp(-Z@w)); G=Z.T@(g*(p-y))/len(y)+l*np.r_[0,w[1:]]; H=(Z*(g*p*(1-p))[:,None]).T@Z/len(y)+l*np.eye(len(w)); w-=np.linalg.solve(H,G)
        return w
    # judged on writers that were left out of the fitting
    wr=np.array([hash(r[3])%5 for r in R]); P=np.zeros(len(y))
    for k in range(5): m=wr!=k; P[~m]=1/(1+np.exp(-Z[~m]@fit(Z[m],y[m],w8[m])))
    print("words",len(y),"right",round(100*y.mean(),1))
    for s in sets: print(s,round(100*y[S==s].mean(),1),end="  ")
    print()
    for t in (.5,.7,.8,.85,.9,.93,.95,.97,.98): 
        m=P>=t; print(f"sure>={t}: changes {100*m.mean():5.1f}% of words, right {100*y[m].mean():5.2f}%  |",*[f"{s} {100*m[S==s].mean():.0f}%/{100*y[(S==s)&m].mean():.1f}%" for s in sets])
    print("SURE",", ".join(f"{v:.4f}f" for v in fit(Z,y,w8)))
