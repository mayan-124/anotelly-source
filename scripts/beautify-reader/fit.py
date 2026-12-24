# Learns ReaderWeights from what ReadBench wrote. fit.py judge <weights.txt> <key> <suffix> sets... | fit.py sure <weights.txt> <key> <suffix> sets...
import sys,json,re,collections,zlib,numpy as np; from rate import rows
N=("fit","price","words","has","rank","case","hint","inside","follows","new","newtop","ours")
def groups(s,sfx):
    for x,a in rows(s,sfx):
        T=x["text"].lower().split(); G=a[5].split("\x1e") if len(a)>5 else []
        if len(G)!=len(T): continue
        for t,g in zip(T,G):
            c=[q.split("\x1d") for q in g.split("\x1f")]; y=np.array([q[0].lower()==t for q in c]); X=np.array([[float(v) for v in q[1].split(",")] for q in c],float)
            if y.any(): yield X,y,s,x["writer"]
def readw(p): return {l.split("=")[0]:np.array([float(v) for v in l.split("=")[1].split()]) for l in open(p) if "=" in l and l[0]!="#"}
def writew(p,k,v):
    L=open(p).read().split("\n"); L=[f"{k}="+" ".join(f"{x:.4f}".rstrip("0").rstrip(".") for x in v) if l.startswith(k+"=") else l for l in L]; open(p,"w",newline="\n").write("\n".join(L))
def right(D,w): 
    r=collections.defaultdict(list)
    for X,y,s,_ in D: r[s].append(bool(y[np.argmax(X@w)]))
    return {s:round(100*np.mean(v),1) for s,v in r.items()}
def learn(D,w0,free,l2=.004,steps=400):
    n=collections.Counter(d[2] for d in D); w=w0.copy(); m=np.zeros_like(w); v=np.zeros_like(w); sc=np.array([.05,.05,.5,1,.5,.5,1,.5,.3,1,1,1])
    big=max(len(d[1]) for d in D); A=np.zeros((len(D),big,len(w))); M=np.full((len(D),big),-1e9); Y=np.zeros((len(D),big))
    for i,(X,y,s,_) in enumerate(D): A[i,:len(y)]=X; M[i,:len(y)]=0; Y[i,:len(y)]=y
    g8=np.array([1/n[d[2]] for d in D]); g8/=g8.sum()
    for t in range(1,steps+1):
        z=A@w+M; z-=z.max(1,keepdims=True); p=np.exp(z); p/=p.sum(1,keepdims=True); q=p*Y; q/=q.sum(1,keepdims=True)+1e-12
        g=((p-q)[:,:,None]*A).sum(1); g=(g*g8[:,None]).sum(0)+l2*(w-w0)/sc**2*sc; g*=free; m=.9*m+.1*g; v=.99*v+.01*g*g; w=w-.6*sc*.1*(m/(1-.9**t))/(np.sqrt(v/(1-.99**t))+1e-9)*(1-t/steps*.9)
    return w
if __name__=="__main__":
    what,path,key,sfx,*S=sys.argv[1:]; W=readw(path); fold=lambda d:zlib.crc32(d[3].encode())%4
    if what=="judge":
        D=[d for s in S for d in groups(s,sfx)]; w0=W[key]; free=np.ones(12); free[0]=0 # the ink's weight sets the scale
        if key=="alone": free[3:6]=0; free[10]=0
        out=[]
        for k in range(4):
            tr=[d for d in D if fold(d)!=k]; te=[d for d in D if fold(d)==k]
            if te and tr: w=learn(tr,w0,free); out+=[(d[2],bool(d[1][np.argmax(d[0]@w)]),bool(d[1][np.argmax(d[0]@w0)])) for d in te]
        print("words",len(D)); 
        for s in S: v=[o for o in out if o[0]==s]; print(f"  {s:12} before {100*np.mean([o[2] for o in v]):.1f}  left-out writers {100*np.mean([o[1] for o in v]):.1f}  (of those where the right word was among the candidates)")
        w=learn(D,w0,free); print("all",right(D,w)); print(dict(zip(N,w.round(3)))); writew(path,key,w)
    else:
        R=[]
        for s in S:
            for x,a in rows(s,sfx):
                left=x["text"].lower().split()
                for w in a[4].split("\x1e"):
                    w=w.split("\x1f")
                    if len(w)<3: continue
                    ok=w[2].lower() in left; ok and left.remove(w[2].lower()); R.append(([float(v) for v in w[1].split(",")],ok,s,x["writer"]))
        X=np.array([r[0] for r in R]); y=np.array([r[1] for r in R],float); c=collections.Counter(r[2] for r in R); g=np.array([1/c[r[2]] for r in R]); g/=g.mean(); Z=np.c_[np.ones(len(X)),X]
        def fit(Z,y,g,l=.01):
            w=np.zeros(Z.shape[1])
            for _ in range(60): p=1/(1+np.exp(-Z@w)); G=Z.T@(g*(p-y))/len(y)+l*np.r_[0,w[1:]]; H=(Z*(g*p*(1-p))[:,None]).T@Z/len(y)+l*np.eye(len(w)); w-=np.linalg.solve(H,G)
            return w
        f=np.array([zlib.crc32(r[3].encode())%5 for r in R]); P=np.zeros(len(y))
        for k in set(f): m=f!=k; P[~m]=1/(1+np.exp(-Z[~m]@fit(Z[m],y[m],g[m])))
        for t in (.5,.8,.93): m=P>=t; print(f"  sure>={t}: changes {100*m.mean():.0f}%, right {100*y[m].mean():.1f}%")
        writew(path,key,fit(Z,y,g))
