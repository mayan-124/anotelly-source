import numpy as np,json,pickle,math,sys,collections,re
sys.path.insert(0,"../bench"); from synth2 import CH,IDX; from score import win,score,ed
LEX={}
for l in open("../lex/en82k.txt",encoding="utf-8-sig"): w,c=l.split(); LEX[w]=float(c)
TOT=sum(LEX.values())
# letters after letters: gives names and new words a fair price
class CharLM:
    def __init__(s,n=5):
        s.n=n; s.c=[collections.Counter() for _ in range(n)]; s.t=[collections.Counter() for _ in range(n)]
        for w,c in LEX.items():
            k=c**.3/1000**.3; x="^"+w+"$"
            for i in range(1,len(x)):
                for o in range(n): 
                    if i-o>=0: h=x[i-o:i]; s.c[o][h+x[i]]+=k; s.t[o][h]+=k
        s.u=[collections.Counter() for _ in range(n)]
        for o in range(n):
            for g in s.c[o]: s.u[o][g[:-1]]+=1
        s.m={}
    def p(s,h,ch):
        h=h[-(s.n-1):]; k=(h,ch)
        if k in s.m: return s.m[k]
        p=1/40.
        for o in range(0,len(h)+1):
            g=h[len(h)-o:]; t=s.t[o].get(g,0.)
            if t<=0: break
            u=s.u[o][g]*.8; p=(s.c[o].get(g+ch,0.)+u*p)/(t+u)
        s.m[k]=p; return p
    def word(s,w):
        x="^"; r=0.
        for ch in w+"$": r+=math.log(s.p(x,ch)); x+=ch
        return r
CLM=CharLM()
MEM={}
def lm(w):
    """how likely a word is before looking at the ink; a mixture of the dictionary and letter habits"""
    if w in MEM: return MEM[w]
    core=w.strip(".,!?;:\"'()"); l=core.lower(); 
    if not core: r=-6.
    elif not any(c.isalpha() for c in core): r=-3.5-1.6*len(core)
    else:
        d=LEX.get(l,0.)/TOT; a=math.log(.93*(d**.6)*.05+.02*math.exp(CLM.word(l)) if all(c.isalpha() for c in l) else .001*math.exp(CLM.word(re.sub("[^a-z]","",l)))*.05+1e-30); r=a
        if core!=l: r-= .8 if core[1:]==l[1:] else 1.6 if core.isupper() else 9.
    r-= .9*(len(w)-len(core)); MEM[w]=r; return r
def lse(a,b): 
    if a<b: a,b=b,a
    return a if b<-1e20 else a+math.log1p(math.exp(b-a))
def forward(L,text):
    """log P(ink | text) under the network"""
    y=[IDX.get(c,0) for c in text]; 
    if 0 in y: return -1e9
    n=len(y); T=len(L); S=2*n+1; a=np.full(S,-1e30); ids=np.zeros(S,int); ids[1::2]=y; a[0]=L[0,0]; 
    if n: a[1]=L[0,ids[1]]
    skip=np.zeros(S,bool)
    for i in range(3,S,2): skip[i]=ids[i]!=ids[i-2]
    for t in range(1,T):
        b=a.copy(); b[1:]=np.logaddexp(b[1:],a[:-1]); q=np.full(S,-1e30); q[2:]=a[:-2]; b=np.where(skip,np.logaddexp(b,q),b); a=b+L[t,ids]
    return float(np.logaddexp(a[-1],a[-2]) if n else a[-1])
def beam(L,width=24,al=.55,top=6,spacep=0.):
    """prefix search; letters are priced as they come, whole words when they end"""
    B={"":(0.,-1e30,0.)} # text -> (ends in nothing, ends in letter, price)
    for t in range(len(L)):
        row=L[t]; c=[k for k in np.argpartition(-row,12)[:12] if row[k]>-9]; N={}
        def add(tx,pb,pn,pr):
            o=N.get(tx); N[tx]=(lse(o[0],pb),lse(o[1],pn),pr) if o else (pb,pn,pr)
        for tx,(pb,pn,pr) in B.items():
            tot=lse(pb,pn); add(tx,tot+row[0],-1e30,pr); last=tx[-1] if tx else ""
            for k in c:
                if k==0: continue
                ch=CH[k-1]
                if ch==last: add(tx,-1e30,pn+row[k],pr)
                q=pb if ch==last else tot
                if ch==" ":
                    if not tx or last==" ": continue
                    w=tx.rsplit(" ",1)[-1]; add(tx+ch,-1e30,q+row[k],BASE(tx[:-len(w)])+lm(w)+spacep)
                else:
                    w=tx.rsplit(" ",1)[-1]; add(tx+ch,-1e30,q+row[k],pr+PART(w,ch))
        B=dict(sorted(N.items(),key=lambda i:-(lse(i[1][0],i[1][1])+al*i[1][2]))[:width])
    r=[]
    for tx,(pb,pn,pr) in B.items():
        x=tx.strip(); w=x.rsplit(" ",1)[-1]; r.append((lse(pb,pn)+al*(BASE(x[:-len(w)] if w else x)+lm(w)),x))
    r.sort(reverse=True); seen=[]; 
    for s,x in r:
        if x and x not in [q[1] for q in seen]: seen.append((s,x))
    return seen[:top]
def BASE(tx): return sum(lm(w) for w in tx.split())
def PART(w,ch):
    if not ch.isalpha(): return -2.
    x="^"+"".join(c for c in w.lower() if c.isalpha()); return math.log(CLM.p(x,ch.lower()))*.6
if __name__=="__main__":
    from concurrent.futures import ProcessPoolExecutor
    n,*sets=sys.argv[1:]
    for s in sets:
        ref=json.load(open(f"../bench/{s}.json")); P=pickle.load(open(f"{n}.{s}.post","rb")); ref=ref[::max(1,len(ref)//250)]; w=win("../bench/"+s)
        with ProcessPoolExecutor(5) as x: r=dict(zip([q["id"] for q in ref],x.map(beam,[P[q["id"]] for q in ref],chunksize=8)))
        for q in ref: q["kind"]="x"
        g={q["id"]:" ".join("".join(CH[k-1] for i,k in enumerate(P[q["id"]].argmax(1)) if k and (i==0 or k!=P[q["id"]][i-1].argmax())).split()) for q in ref}
        score(ref,g,s+" net alone"); score(ref,{k:(v[0][1] if v else "") for k,v in r.items()},s+" net+words"); score(ref,{q["id"]:w[q["id"]]["whole"][0] for q in ref},s+" windows"); pickle.dump(r,open(f"{n}.{s}.beam","wb"))
