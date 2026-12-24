import json,random,math,sys,os,re
import numpy as np
RAW=os.path.join(os.environ["LOCALAPPDATA"],"AnotellyEvaluation","raw","uji2","ujipenchars2.txt")
def load():
    W={}; cur=None
    for l in open(RAW,encoding="utf8"):
        l=l.strip()
        if l.startswith("WORD "):
            _,ch,s=l.split()[:3]; w,rep=s.rsplit("-",1); cur=W.setdefault(w,{}).setdefault(ch,[]); cur.append([])
        elif l.startswith("POINTS"):
            v=list(map(float,l.split("#")[1].split())); cur[-1].append(np.array(v).reshape(-1,2))
    return W
DESC=set("gjpqy"); 
def glyphs(w):
    """every letter in units of this writer's x height, its baseline at 0"""
    base=np.median([max(s[:,1].max() for s in g) for c in "aehmnorsuvwxz" for g in w.get(c,[])]); top=np.median([min(s[:,1].min() for s in g) for c in "acemnorsuvwxz" for g in w.get(c,[])])
    xh=max(base-top,1.); out={}
    for c,gs in w.items():
        for g in gs:
            a=np.vstack(g); lo=a[:,1].max(); sh=base
            # letters that stood off the line are put back on it: only their shape is the writer's
            if c not in DESC and c not in "Q,;'\"-" and abs(lo-base)>.35*xh: sh=lo
            out.setdefault(c,[]).append([np.column_stack([(s[:,0]-a[:,0].min())/xh,(s[:,1]-sh)/xh]) for s in g])
    return out
LEVELS={"neat":dict(jy=.03,js=.03,rot=1,slant=(0,.05),gap=(.16,.05),warp=0,cut=0,join=0),
 "messy":dict(jy=.10,js=.10,rot=5,slant=(.12,.2),gap=(.10,.09),warp=.05,cut=1,join=.15),
 "joined":dict(jy=.05,js=.06,rot=3,slant=(.25,.15),gap=(.05,.06),warp=.03,cut=1,join=.95),
 "fast":dict(jy=.10,js=.12,rot=5,slant=(.2,.2),gap=(.03,.08),warp=.07,cut=3,join=.6),
 "bad":dict(jy=.16,js=.18,rot=8,slant=(.1,.3),gap=(.02,.12),warp=.12,cut=4,join=.45)}
def smooth(s,k):
    # fast writing cuts corners
    for _ in range(k):
        if len(s)>4: t=s.copy(); t[1:-1]=(s[:-2]+2*s[1:-1]+s[2:])/4; s=t
    return s
def resample(s,step=.05):
    d=np.r_[0,np.cumsum(np.hypot(*np.diff(s,axis=0).T))]
    if d[-1]<1e-6: return s[:1]
    n=max(2,int(d[-1]/step)+1); t=np.linspace(0,d[-1],n); return np.column_stack([np.interp(t,d,s[:,0]),np.interp(t,d,s[:,1])])
def write(text,G,p,rng,xh=11.):
    strokes=[];x=0;drift=0;slant=rng.gauss(*p["slant"])*.6
    for wi,word in enumerate(text.split(" ")):
        prev=None
        for c in word:
            if c not in G: return None
            g=rng.choice(G[c]); s=1+rng.gauss(0,p["js"]); a=math.radians(rng.gauss(0,p["rot"])); drift+=rng.gauss(0,p["jy"]*.4); drift*=.85; dy=drift+rng.gauss(0,p["jy"]*.6)
            R=np.array([[math.cos(a),-math.sin(a)],[math.sin(a),math.cos(a)]]); q=[]
            for st in g: st=resample(np.array(st)); st=smooth(st,p["cut"]*4); st=(st*s)@R.T; q.append(st)
            wd=max(t[:,0].max() for t in q); mn=min(t[:,0].min() for t in q); q=[t+[x-mn,dy] for t in q]
            if prev is not None and c.islower() and rng.random()<p["join"]:
                e=prev[-1];b=q[0][0]
                if 0<b[0]-e[0]+.4<1.6:
                    m=np.array([(e[0]+b[0])/2,max(e[1],b[1])+.05]); t=np.linspace(0,1,8)[:,None]; q[0]=np.vstack([prev,((1-t)**2*e+2*t*(1-t)*m+t*t*b),q[0]]); strokes.pop()
            strokes+=q; main=max(q,key=len) if len(q)==1 else q[-1]; prev=q[-1] if len(q)==1 and c.islower() else None
            x+=wd-mn+max(-.12,rng.gauss(*p["gap"]))
        x+=max(.55,rng.gauss(1.0,.18 if p["jy"]>.05 else .1))
    A=np.vstack(strokes); W=p["warp"]; ph=[rng.random()*6.28 for _ in range(4)]; fx=1.3+rng.random(); out=[]; t0=1_700_000_000_000; slope=rng.gauss(0,.01 if W==0 else .025)
    for st in strokes:
        X=st[:,0];Y=st[:,1]; dx=W*np.sin(fx*X+ph[0])+W*.6*np.sin(2.9*Y+ph[1]); dyy=W*np.sin(fx*1.3*X+ph[2])+W*.5*np.sin(3.7*Y+X+ph[3])
        P=np.column_stack([X-slant*Y+dx,Y+dyy+slope*X]); P=resample(smooth(P,1),.09)*xh+[60,120]; t0+=int(120+80*rng.random()); out.append([[round(float(a),2),round(float(b),2),int(i*9)] for i,(a,b) in enumerate(P)]+[t0]); t0+=len(P)*9
    return out
def main(split,seed,nw,ns):
    rng=random.Random(seed); W=load(); ws=sorted(w for w in W if w.startswith("tst" if split=="test" else "trn")); GS={w:glyphs(W[w]) for w in ws}
    lex=[l.split()[0].lstrip("\ufeff") for l in open("../lex/en82k.txt",encoding="utf8")][:6000]; lex=[w for w in lex if len(w)>1]; extra=open("words_extra.txt").read().split(); sent=[l.strip() for l in open("sentences.txt")]
    out=[]
    for lv,p in LEVELS.items():
        for k in range(nw+ns):
            for _ in range(20):
                w=rng.choice(ws); t=rng.choice(sent) if k>=nw else (rng.choice(extra) if rng.random()<.25 else rng.choice(lex)); 
                if k<nw and rng.random()<.1: t=t[0].upper()+t[1:]
                s=write(t,GS[w],p,rng)
                if s: out.append(dict(id=f"{lv}-{'s' if k>=nw else 'w'}{k}",level=lv,kind="line" if k>=nw else "word",writer=w,text=t,strokes=[x[:-1] for x in s],starts=[x[-1] for x in s])); break
    json.dump(out,open(f"{split}.json","w")); print(split,len(out),len(ws),"writers")
if __name__=="__main__": main("tune",1,120,40); main("test",2,120,40)
