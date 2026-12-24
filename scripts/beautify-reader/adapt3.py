# Letters remembered from a person's earlier words: do they help with words that person never wrote before?
import re; src=open("adapt2.py").read(); exec(src[:src.index("tot=collections")]); 
def align(lp,t):
    y=[IDX[c] for c in t]; n=len(lp); s=2*len(y)+1; L=[0 if i%2==0 else y[i//2] for i in range(s)]; A=np.full(s,-1e9); A[0]=lp[0,0]; A[1]=lp[0,y[0]]; B=np.zeros((n,s),int)
    for k in range(1,n):
        N=np.full(s,-1e9)
        for i in range(s):
            c=[(A[i],0)]; i and c.append((A[i-1],1)); i>1 and i%2 and y[i//2]!=y[i//2-1] and c.append((A[i-2],2)); v,b=max(c); N[i]=v+lp[k,L[i]]; B[k,i]=b
        A=N
    i=s-1 if A[s-1]>A[s-2] else s-2; at=[[] for _ in y]
    for k in range(n-1,-1,-1):
        if i%2: at[i//2].append(k)
        i-=B[k,i]
    return [max(a,key=lambda k:lp[k,y[j]]) for j,a in enumerate(at)]
rng=np.random.default_rng(0); P=None; tot=collections.defaultdict(list)
for w,ix in by.items():
    ix=r.sample(ix,min(260,len(ix))); T=[META[i]["text"] for i in ix]; O=run([features([np.array(s)[:,:2].astype(float) for s in strokes(i)[0]]) for i in ix]); U=[o[1]/np.linalg.norm(o[1],axis=1,keepdims=True) for o in O]; row=[]
    late=list(range(60,len(ix))); new=[i for i in late if T[i].lower() not in {t.lower() for t in T[:i]}]
    mem=[ (np.array([U[i][k] for k in a]),np.array([IDX[c] for c in T[i]])) for i in range(len(ix)) for a in [align(O[i][0],T[i])]]
    for lam,tau in ((0,.05),(.3,.05),(.5,.05),(.7,.05),(.5,.03),(.5,.1)):
        ok=okn=0
        for i in late:
            lp=O[i][0]
            if lam:
                V=np.concatenate([m[0] for m in mem[:i]]); Y=np.concatenate([m[1] for m in mem[:i]]); act=np.flatnonzero(lp[:,0]<np.log(.9)); p=np.exp(lp)
                if len(act):
                    q=U[i][act]@V.T; top=np.argpartition(-q,12,axis=1)[:,:12]; z=np.take_along_axis(q,top,1); g=np.exp((z-z.max(1,keepdims=True))/tau); g/=g.sum(1,keepdims=True); K=np.zeros((len(act),p.shape[1])); np.add.at(K,(np.arange(len(act))[:,None],Y[top]),g); nb=1-p[act,0]; near_=np.clip((z.max(1)-.4)/.4,0,1)*lam
                    p[act,1:]=(1-near_[:,None])*p[act,1:]+near_[:,None]*nb[:,None]*K[:,1:]
                lp=np.log(p+1e-9)
            t=greedy(lp)[0].lower(); h=t==T[i].lower(); ok+=h; okn+=h and i in new
        row.append(f"{lam}/{tau}: {100*ok/len(late):.1f} new {100*okn/len(new):.1f}"); tot[(lam,tau)].append((100*ok/len(late),100*okn/len(new)))
    print(w,len(new),*row,sep=" | ",flush=True)
print({k:tuple(np.mean(v,0).round(1)) for k,v in tot.items()})
