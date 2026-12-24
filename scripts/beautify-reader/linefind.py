import json,random,numpy as np,os,sys
B=os.path.dirname(os.path.abspath(__file__))+"/"; D={s:json.load(open(B+s+".json")) for s in ("plutune","unipen","tune")}
def arr(x): return [np.array(q)[:,:2] for q in x["strokes"]]
def med(v): v=sorted(v); return v[len(v)//2]
def lines(st,share0=.35,join=.8,tail=.35,mark=1.9,reach=1.0):
    bx=[(s[:,0].min(),s[:,1].min(),s[:,0].max(),s[:,1].max()) for s in st]; h=med([b[3]-b[1] for b in bx if b[3]-b[1]>3] or [8.]); L=[]
    body=[i for i,b in enumerate(bx) if b[3]-b[1]>.45*h]; small=[i for i in range(len(st)) if i not in set(body)]
    def band(l,b,n=5):
        near=sorted(l,key=lambda i:max(bx[i][0]-b[2],b[0]-bx[i][2],0))[:n]; return med([bx[i][1] for i in near]),med([bx[i][3] for i in near])
    for i in sorted(body,key=lambda i:bx[i][0]):
        b=bx[i]; best=None
        for l in L:
            t,bo=band(l,b); s=(min(bo,b[3])-max(t,b[1]))/max(min(bo-t,b[3]-b[1]),1e-3)
            if s>share0 and (best is None or s>best[0]): best=(s,l)
        if best: best[1].append(i)
        else: L.append([i])
    ext=lambda l:(min(bx[i][0] for i in l),max(bx[i][2] for i in l))
    def tails():
        for l in sorted(L,key=len):
            if len(l)>max(2,.34*len(body)): continue
            for i in list(l):
                b=bx[i]; best=None
                for m in L:
                    if m is l or len(m)<len(l) or not m: continue
                    t,bo=band(m,b); H=max(bo-t,.6*h); a,z=ext(m)
                    if b[0]>z+3*H or b[2]<a-3*H: continue
                    far=max(t-b[3],b[1]-bo,0)/H
                    if (b[3]<bo and far<reach or b[1]>t and far<tail) and (best is None or far<best[0]): best=(far,m)
                if best and not (len(l)>1 and best[0]>.6): best[1].append(i); l.remove(i)
    tails(); L[:]=[l for l in L if l]
    # pieces of one line that climbs or wobbles: end to end, and at about the same height where they meet
    while join and len(L)>1:
        best=None
        for p in range(len(L)):
            for q in range(len(L)):
                if p==q: continue
                a,b=L[p],L[q]; (a0,a1),(b0,b1)=ext(a),ext(b)
                if a0>b0: continue
                over=min(a1,b1)-max(a0,b0); short=min(a1-a0,b1-b0)
                if over>.35*max(short,1): continue
                end=(a1,0,a1,0); beg=(b0,0,b0,0); ta,ba=band(a,(b0,0,b0,0),4); tb,bb=band(b,(a1,0,a1,0),4); H=max(min(ba-ta,bb-tb),.7*h)
                d=abs((ta+ba)/2-(tb+bb)/2)/H
                if b0-a1<6*H and d<join and (best is None or d<best[0]): best=(d,a,b)
        if not best: break
        best[1].extend(best[2]); L=[l for l in L if l is not best[2]]
    for i in small:
        b=bx[i]; c=(b[1]+b[3])/2; best=None
        for l in L:
            t,bo=band(l,b); H=max(bo-t,.6*h); a,z=ext(l); dx=max(a-b[2],b[0]-z,0)/H; d=(t-c)/H if c<t else (c-bo)/H*1.8 if c>bo else 0; d+=.25*max(dx-1.5,0)
            if best is None or d<best[0]: best=(d,l)
        if best and best[0]<mark: best[1].append(i)
        else: L.append([i])
    return L
def pages():
    r=random.Random(4); out=[]
    for sp in (2.6,3.2,4.0):
        for _ in range(110):
            s=r.choice(("tune","unipen","plutune")); by={}
            for x in D[s]:
                if x["kind"]!="line" or s=="tune" and r.random()<.3: by.setdefault(x["writer"],[]).append(x)
            w=r.choice([v for v in by.values() if len(v)>=3]); st=[];own=[]
            for k in range(4):
                X=r.choice((0,0,30,120))
                for _ in range(r.randint(1,4)):
                    a=arr(r.choice(w)); q=np.concatenate(a); xh=max(med([np.ptp(p[:,1]) for p in a]),1); f=10/xh; base=med([p[:,1].max() for p in a])
                    for p in a: st.append((p-[q[:,0].min(),base])*f+[X,k*sp*10]); own.append(k)
                    X+=(q[:,0].max()-q[:,0].min())*f+r.uniform(8,16)
            out.append((sp,st,own))
    return out
def judge(**k):
    one=[round(100*np.mean([len(lines(arr(x),**k))==1 for x in D[s]]),1) for s in D]; pg={}
    for sp,st,own in PG:
        L=lines(st,**k); v=pg.setdefault(sp,[0,0]); v[0]+=len(st); v[1]+=sum(max(np.bincount([own[i] for i in l])) for l in L)-max(0,len(L)-4)
    return one,{k:round(100*v[1]/v[0],1) for k,v in pg.items()}
if __name__=="__main__":
    for s in D: D[s]=D[s][::3]
    PG=pages(); print("without joining",judge(join=0))
    for k in (dict(join=.6),dict(join=.8),dict(join=1.0),dict(join=1.2),dict(join=1.,share0=.25),dict(join=1.,share0=.45),dict(join=1.,reach=1.3),dict(join=1.,tail=.5),dict(join=1.,mark=2.3)): print(k,*judge(**k))
