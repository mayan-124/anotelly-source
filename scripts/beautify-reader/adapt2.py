# What helps the reader get used to one person? Writers it never saw write one word after another, as in the app.
import sys,random,collections,numpy as np,torch; sys.path.insert(0,"../bench")
from post import load; from feat import features; from synth2 import CH,IDX; from score import ed; from mkplu import strokes,m as META
torch.set_num_threads(8); net,_=load(sys.argv[1],"cuda"); r=random.Random(4); by=collections.defaultdict(list)
for i,x in enumerate(META):
    if x["split"]=="val": by[x["writer"]].append(i)
def warp(S,sl,sx):
    y0=np.median(np.concatenate([s[:,1] for s in S])); return [np.column_stack([s[:,0]*sx-sl*(s[:,1]-y0),s[:,1]]) for s in S]
def run(L):
    out=[None]*len(L); o=sorted(range(len(L)),key=lambda i:len(L[i]))
    with torch.no_grad():
        for k in range(0,len(o),48):
            ix=o[k:k+48]; x=np.zeros((len(ix),len(L[ix[-1]]),L[0].shape[1]),np.float32)
            for j,i in enumerate(ix): x[j,:len(L[i])]=L[i]
            h=[]; hk=net.r.register_forward_hook(lambda a,b,c:h.append(c[0])); y,n=net(torch.tensor(x,device="cuda"),torch.tensor([len(L[i]) for i in ix])); hk.remove()
            H=h[0]; H=torch.nn.utils.rnn.pad_packed_sequence(H,batch_first=True)[0] if not torch.is_tensor(H) else H
            for j,i in enumerate(ix): out[i]=(y[j,:n[j]].float().log_softmax(-1).cpu().numpy(),H[j,:n[j]].float().cpu().numpy())
    return out
def greedy(lp): a=lp.argmax(1); return "".join(CH[c-1] for i,c in enumerate(a) if c and (i==0 or c!=a[i-1])),float(lp.max(1).mean())
def spikes(o):
    lp,h=o; a=lp.argmax(1); ix=[i for i,c in enumerate(a) if c and (i==0 or c!=a[i-1])]; v=h[ix] if ix else h[:1]; return v/np.linalg.norm(v,axis=1,keepdims=True)
def near(a,b):
    # distance of two words: letters matched in order
    D=1-a@b.T; n,k=D.shape; C=np.full((n+1,k+1),1e9); C[0]=np.arange(k+1)*.7; C[:,0]=np.arange(n+1)*.7
    for i in range(1,n+1):
        for j in range(1,k+1): C[i,j]=min(C[i-1,j-1]+D[i-1,j-1],C[i-1,j]+.7,C[i,j-1]+.7)
    return C[n,k]/max(n,k)
SL=(-.45,-.3,-.15,0,.15,.3,.45); SX=(.8,1.,1.25); tot=collections.defaultdict(list)
for w,ix in by.items():
    ix=r.sample(ix,min(260,len(ix))); S=[[np.array(s)[:,:2].astype(float) for s in strokes(i)[0]] for i in ix]; T=[META[i]["text"].lower() for i in ix]
    R={(a,b):run([features(warp(s,a,b)) for s in S]) for a in SL for b in SX}; G={k:[greedy(o[0]) for o in v] for k,v in R.items()}; base=G[(0,1.)]; late=range(60,len(ix)); acc=lambda f:100*np.mean([f(i) for i in late])
    b=acc(lambda i:base[i][0].lower()==T[i])
    # 1: the way to straighten that made the last 40 words clearest, chosen without knowing what they say
    def pick(i,n=40): return max(R,key=lambda k:np.mean([G[k][j][1] for j in range(max(0,i-n),i)])+(.004 if k==(0,1.) else 0))
    K={i:pick(i) for i in range(60,len(ix),20)}; k=lambda i:K[60+(i-60)//20*20]; one=acc(lambda i:G[k(i)][i][0].lower()==T[i])
    best=max(acc(lambda i:G[q][i][0].lower()==T[i]) for q in R)
    # 2: the shapes of words written before
    V=[spikes(o) for o in R[(0,1.)]]; res=[]
    for th in (.10,.16,.22):
        ok=0;use=0;rep=0
        for i in late:
            d=[(near(V[i],V[j]),T[j]) for j in range(i)]; q=min(d); rep+=T[i] in T[:i]
            t=base[i][0].lower()
            if q[0]<th: t=q[1]; use+=1
            ok+=t==T[i]
        res.append(f"{th}:{100*ok/len(late):.1f} (used {100*use//len(late)}%)")
    print(w,f"alone {b:.1f} | straightened {one:.1f} (best possible {best:.1f}) {collections.Counter(K.values()).most_common(2)} | shapes",*res,f"| repeated words {100*rep//len(late)}%",flush=True)
    tot["alone"].append(b); tot["straight"].append(one); tot["best"].append(best)
print({k:round(float(np.mean(v)),1) for k,v in tot.items()})
