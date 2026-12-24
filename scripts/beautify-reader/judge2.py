# Exactly what the app does (WordJudge.kt), in a form that is easy to tune.
import numpy as np,json,pickle,math,sys,bisect
sys.path.insert(0,"../bench"); from synth2 import CH,IDX; from score import win,score,ed
from judge import forward,lse
W=[];F=[]
for l in sorted(open("../lex/en82k.txt",encoding="utf-8-sig")):
    w,c=l.split(); 
    if w.isascii() and w.isalpha(): W.append(w); F.append(float(c))
F=np.array(F)**.6; F/=F.sum(); CUM=np.r_[0,np.cumsum(F)]; POS={w:i for i,w in enumerate(W)}
# four letter habits, dense: 27 signs (0 = edge)
N4=np.full((27,27,27,27),0,np.float32); C=lambda ch:ord(ch)-96
for w,f in zip(W,F):
    k=(f*len(W))**.5; a=[0,0,0]+[C(x) for x in w]+[0]
    for i in range(3,len(a)): N4[a[i-3],a[i-2],a[i-1],a[i]]+=k
N3=N4.sum(0);N2=N3.sum(0);N1=N2.sum(0); P1=N1/N1.sum(); P2=(N2+20*P1)/(N2.sum(-1,keepdims=True)+20); P3=(N3+20*P2[None])/(N3.sum(-1,keepdims=True)+20); P4=np.log((N4+20*P3[None])/(N4.sum(-1,keepdims=True)+20))
def rng(p):
    return bisect.bisect_left(W,p),bisect.bisect_left(W,p+"{")
class Cfg: al=.55; ga=1.6; own=.05; new=.02; caps=.8; up=1.6; mixed=9.; width=24
USER={}
def habit(l):
    a=[0,0,0]+[C(x) for x in l]+[0]; return float(sum(P4[a[i-3],a[i-2],a[i-1],a[i]] for i in range(3,len(a))))
M={}
def lm(w):
    if w in M: return M[w]
    core=w.strip(".,!?;:\"'()"); l=core.lower()
    if not core: r=-6.
    elif not any(c.isalpha() for c in core): r=-3.5-1.6*len(core)
    else:
        z="".join(c for c in l if "a"<=c<="z"); plain=z==l; i=POS.get(l); p=(F[i]*Cfg.own if i is not None else 0)+Cfg.new*math.exp(habit(z)) if z else 1e-9
        if not plain:
            q=[t for t in l.replace("'","-").split("-")]
            p=.02*min((F[POS[t]]*Cfg.own if t in POS else Cfg.new*math.exp(habit("".join(c for c in t if "a"<=c<="z"))) if t else .05) for t in q) if all(q) else p*1e-3
        r=math.log(p+1e-30)
        if core!=l: r-=Cfg.caps if core[1:]==l[1:] else Cfg.up if core.isupper() else Cfg.mixed
    r-=.9*(len(w)-len(core)); M[w]=r; return r
WB=0.
PC={}
def part(w,ch):
    """price of one more letter while the word is not finished"""
    k=(w,ch); v=PC.get(k)
    if v is None:
        c=ch.lower(); z="".join(x for x in w.lower() if "a"<=x<="z")
        if not "a"<=c<="z": v=-2.
        else:
            a=[0,0,0]+[C(x) for x in z]; h=math.exp(P4[a[-3],a[-2],a[-1],C(c)]); lo,hi=rng(z); m=CUM[hi]-CUM[lo]; t=0.
            if m>0: lo,hi=rng(z+c); t=(CUM[hi]-CUM[lo])/m
            v=math.log(.75*t+.25*h+1e-9)
        PC[k]=v
    return v
def beam(L,top=6):
    al=Cfg.al; B={("",""):(0.,-1e30,0.,0.)} # (finished words, open word) -> ends in nothing, in a letter, price of finished, price of open
    for t in range(len(L)):
        row=L[t]
        if row[0]>-.002:  # surely nothing new here
            B={k:(lse(v[0],v[1])+row[0],-1e30,v[2],v[3]) for k,v in B.items()}; continue
        c=[k for k in np.argpartition(-row,12)[:12] if row[k]>-9 and k]; N={}
        for (d,w),(pb,pn,pd,pw) in B.items():
            tot=lse(pb,pn); last=w[-1] if w else (" " if d else "")
            def add(k,a,b,x,y):
                o=N.get(k); N[k]=(lse(o[0],a),lse(o[1],b),o[2],o[3]) if o else (a,b,x,y)
            add((d,w),tot+row[0],-1e30,pd,pw)
            for k in c:
                ch=CH[k-1]
                if ch==last: add((d,w),-1e30,pn+row[k],pd,pw)
                q=pb if ch==last else tot
                if q<-1e20: continue
                if ch==" ":
                    if w: add((d+w+" ",""),-1e30,q+row[k],pd+lm(w)+WB,0.)
                else: add((d,w+ch),-1e30,q+row[k],pd,pw+part(w,ch))
        B=dict(sorted(N.items(),key=lambda i:-(lse(i[1][0],i[1][1])+al*(i[1][2]+i[1][3])))[:Cfg.width])
    r={}
    for (d,w),(pb,pn,pd,pw) in B.items():
        x=(d+w).strip()
        if x: r[x]=max(r.get(x,-1e30),lse(pb,pn)+al*(pd+(lm(w) if w else 0)))
    return sorted(((s,x) for x,s in r.items()),reverse=True)[:top]
def joint(a):
    """our guesses and the platform's, all judged by the ink, the language and who said it"""
    L,own,plat=a; c={x:s for s,x in own}
    for x in plat:
        x=x.strip()
        if x and x not in c:
            f=forward(L,x); c[x]=f+Cfg.al*sum(lm(w) for w in x.split())
    pl=[x.strip() for x in plat]; lo=[x.lower() for x in pl]; r=[]
    for x,s in c.items():
        k=pl.index(x) if x in pl else None; j=lo.index(x.lower()) if x.lower() in lo else None; b=Cfg.ga*(1.5 if k==0 else 1.2 if j==0 else .45 if j is not None else 0); r.append((s+b,x))
    return sorted(r,reverse=True)
if __name__=="__main__":
    from concurrent.futures import ProcessPoolExecutor
    n,*sets=sys.argv[1:]
    with ProcessPoolExecutor(5) as x:
        for s in sets:
            ref=json.load(open(f"../bench/{s}.json")); P=pickle.load(open(f"{n}.{s}.post","rb")); ref=ref[::max(1,len(ref)//300)]; w=win("../bench/"+s); o=list(x.map(beam,[P[q["id"]] for q in ref],chunksize=6)); j=list(x.map(joint,[(P[q["id"]],b,w[q["id"]]["whole"]) for q,b in zip(ref,o)],chunksize=6))
            for q in ref: q["kind"]="x"
            score(ref,{q["id"]:(b[0][1] if b else "") for q,b in zip(ref,o)},s+" AI"); score(ref,{q["id"]:w[q["id"]]["whole"][0] for q in ref},s+" windows"); score(ref,{q["id"]:b[0][1] for q,b in zip(ref,j)},s+" BOTH"); pickle.dump((o,j),open(f"{n}.{s}.j","wb"))
