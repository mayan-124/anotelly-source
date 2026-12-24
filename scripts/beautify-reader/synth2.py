import pickle,random,math,numpy as np,json
from feat import resample
CH=" !\"#$%&'()*+,-./0123456789:;<=>?@ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz\u00a1\u00bf\u00c1\u00c9\u00cd\u00d1\u00d3\u00da\u00dc\u00e1\u00e9\u00ed\u00f1\u00f3\u00fa\u00fc\u20ac"
IDX={c:i+1 for i,c in enumerate(CH)}
ON=["b","bh","c","ch","d","dh","f","g","gh","h","j","k","kh","l","m","n","p","ph","r","s","sh","t","th","v","w","y","z","st","tr","kr","pr","sr","br","gr","dr","fl","gl","sk","sn","str","sch","qu","x","vy","ny","hy"]
VO=["a","a","a","e","i","i","o","u","aa","ee","ai","au","ei","ou","oo","ia","io","ya","y"]
CO=["n","n","r","s","l","m","t","sh","k","d","p","nd","nt","rt","x","ck","ng","st","ff","ll"]
def smooth(s,k):
    for _ in range(k):
        if len(s)>4: t=s.copy(); t[1:-1]=(s[:-2]+2*s[1:-1]+s[2:])/4; s=t
    return s
class Synth:
    def __init__(s,seed,path="data.pkl"):
        d=pickle.load(open(path,"rb")); s.words=d["words"]; s.L=d["letters"]; s.U=d["uji"]; s.D=d["digits"]; s.r=random.Random(seed); s.n=np.random.default_rng(seed); s.lw=list(s.L); s.uw=list(s.U)
        hold=set(json.load(open("../bench/holdwords.json"))); lex=[]
        for l in open("../lex/en82k.txt",encoding="utf-8-sig"):
            w,c=l.split(); 
            if w not in hold: lex.append((w,float(c)))
        s.lex=[w for w,_ in lex]; p=np.array([c for _,c in lex])**.35; s.cum=np.cumsum(p/p.sum()); s.by={}
        for w,t,st in s.words: s.by.setdefault(w,[]).append((t,st))
        s.xb={}
        import os
        if os.environ.get('EXTRA'):
            for w,t,st in pickle.load(open(os.environ['EXTRA'],'rb')): s.xb.setdefault(w,[]).append((t,st))
            s.xw=list(s.xb); s.xp=np.cumsum([len(v)**.5 for v in s.xb.values()]); s.xp/=s.xp[-1]
    def word(s):
        r=s.r; x=r.random()
        import os
        if os.environ.get("NAMES"):
            # names and new words: syllables of many languages, whole new words, words of the dictionary equally often
            if x<.28:
                k=r.choice([2,2,3,3,4]); w="".join(r.choice(ON)+r.choice(VO)+(r.choice(CO) if r.random()<.35 else "") for _ in range(k))
                if r.random()<.25: w=w[1:] if w[0] not in "aeiou" else w
                w=w[:12]; y=r.random(); return w.capitalize() if y<.6 else w.upper() if y<.68 else w
            if x<.40: return r.choice(s.lex)
            x=.4+(x-.4); x=(x-.4)/.6
        if x<.80: w=s.lex[min(int(np.searchsorted(s.cum,r.random())),len(s.lex)-1)]
        elif x<.90: w="".join(r.choice("aaabcdeeefghiiijklmnooopqrrsstttuuvwxyz") for _ in range(r.randint(2,8)))
        else: # name like: joined halves of two words
            a=r.choice(s.lex)[:r.randint(2,4)]; b=r.choice(s.lex)[-r.randint(2,4):]; w=a+b
        y=r.random(); return w.capitalize() if y<.24 else w.upper() if y<.34 else w
    def number(s):
        r=s.r; d=lambda n:"".join(r.choice("0123456789") for _ in range(n)); k=r.randint(0,9)
        return [d(r.randint(1,5)),d(2)+"/"+d(2)+"/"+d(4),d(r.randint(1,2))+"."+d(r.randint(1,3)),"$"+d(r.randint(1,4)),d(r.randint(1,2))+":"+d(2),d(r.randint(1,3))+"%",d(1)+"+"+d(1)+"="+d(2),d(4),r.choice("abcxyn")+"="+d(r.randint(1,2)),"("+d(1)+")"][k]
    def token(s):
        r=s.r; x=r.random()
        if x<.12: return s.number()
        w=s.word(); x=r.random(); return w if x<.82 else w+r.choice([",",".","?","!",":",";",",","."]) if x<.93 else "("+w+")" if x<.95 else "\""+w+"\"" if x<.965 else w+"-"+r.choice(s.lex)[:6] if x<.98 else w+"'s"
    # ---- one letter or sign in the hand of [w] ----
    def glyph(s,c,w,kind):
        if kind=="plu":
            v=s.L[w].get(c)
            if v: return [list(p) for p in s.r.choice(v)],True
        if c.isdigit() and s.r.random()<.6: return [(q,False,False) for q in s.r.choice(s.D[c])],False
        g=s.U[w if kind=="uji" else s.mate].get(c)
        if not g:
            g={"=":None}.get(c); 
            if c=="=": a=np.array([[0,-.75],[.8,-.75]]); return [(a,False,False),(a+[0,.35],False,False)],False
            if c=="+": return [(np.array([[0,-.55],[.8,-.55]]),False,False),(np.array([[.4,-.95],[.4,-.15]]),False,False)],False
            if c=="/": return [(np.array([[.6,-1.7],[0,.1]]),False,False)],False
            if c=="*": return [(np.array([[0,-1.3],[.5,-.8]]),False,False),(np.array([[.5,-1.3],[0,-.8]]),False,False)],False
            if c=="#": return [(np.array([[.3,-1.6],[.1,0]]),False,False),(np.array([[.7,-1.6],[.5,0]]),False,False),(np.array([[0,-1.1],[.9,-1.1]]),False,False),(np.array([[0,-.5],[.9,-.5]]),False,False)],False
            if c=="&": g=[[np.array([[.9,0],[.2,-1.1],[.35,-1.55],[.6,-1.4],[.5,-1.05],[.1,-.6],[.05,-.2],[.35,0],[.7,-.2],[.95,-.7]])]]
        return ([(q,False,False) for q in s.r.choice(g)],False) if g else (None,False)
    def compose(s,text):
        r=s.r; kind="plu" if r.random()<.6 else "uji"; w=r.choice(s.lw if kind=="plu" else s.uw); s.mate=r.choice(s.uw); lv=r.random()
        jy,js,rot,gm,gs,join,cut=[(.03,.03,1.5,.15,.05,.1,0),(.07,.07,3,.10,.07,.4,1),(.10,.11,5,.05,.08,.7,3),(.15,.16,7,.02,.11,.5,4)][min(3,int(lv*4))]
        out=[];x=0.;drift=0.; open_=None; gm+=r.gauss(0,.05); sp=max(.5,r.gauss(1.05,.3)); late=[]
        for c in text:
            if c==" ": x+=max(.42,r.gauss(sp,.15)); open_=None; out+=late; late=[]; continue
            g,cur=s.glyph(c,w,kind)
            if g is None: return None
            k=1+r.gauss(0,js); a=math.radians(r.gauss(0,rot)); R=np.array([[math.cos(a),-math.sin(a)],[math.sin(a),math.cos(a)]]).T*k; drift=drift*.85+r.gauss(0,jy*.4); dy=drift+r.gauss(0,jy*.6)
            P=[smooth(resample(np.asarray(q[0],np.float64),.07),cut)@R for q in g]; mn=min(p[:,0].min() for p in P); wd=max(p[:,0].max() for p in P)-mn
            if cur and open_ is not None and g[0][1]: # both were joined when they were written: join them again
                o=out[open_][-1]; b=P[0][0]; sh=np.array([o[0]+.10+.1*r.random()-b[0],0]); P=[p+sh+[0,dy] for p in P]; b=P[0][0]; t=np.linspace(0,1,5)[1:-1,None]; out[open_]=np.vstack([out[open_],o*(1-t)+b*t,P[0]]); first=open_; rest=P[1:]
            else:
                P=[p+[x-mn,dy] for p in P]; first=None; rest=P[1:]
                if open_ is not None and c.islower() and r.random()<join and not cur:
                    e=out[open_][-1]; b=P[0][0]
                    if -.4<b[0]-e[0]<1.3: m=np.array([(e[0]+b[0])/2,max(e[1],b[1])+.05]); t=np.linspace(0,1,7)[1:-1,None]; out[open_]=np.vstack([out[open_],(1-t)**2*e+2*t*(1-t)*m+t*t*b,P[0]]); first=open_
                if first is None: out.append(P[0]); first=len(out)-1
            marks=[p for p in rest]
            if marks and r.random()<.5 and all(np.ptp(p[:,1])<.8 for p in marks): late+=marks; open_=first if (g[0][2] or not cur) and c.islower() else None  # dots and bars after the word
            else:
                if marks: out+=marks; open_=len(out)-1 if (g[-1][2] if cur else c.islower() and len(P)==1) else None
                else: open_=first if (g[0][2] if cur else c.islower()) else None
            x=max(x,max(p[:,0].max() for p in P))+max(-.15,r.gauss(gm,gs))
        return out+late
    def real(s):
        r=s.r; ex=s.xb and r.random()<.72
        w=s.xw[int(np.searchsorted(s.xp,r.random()))] if ex else r.choice(list(s.by)); v=s.xb[w] if ex else s.by[w]; n=1 if r.random()<.65 else r.randint(2,4); out=[];tx=[];x=0.
        for _ in range(n):
            t,st=r.choice(v); mn=min(q[:,0].min() for q in st); y=r.gauss(0,.08); out+=[q+[x-mn,y] for q in st]; x=max(q[:,0].max() for q in out)+max(.45,r.gauss(1.1,.35)); tx.append(t)
        return " ".join(tx),out
    def augment(s,st):
        r=s.r; hard=r.random()<.6; W=abs(r.gauss(0,.09 if hard else .045)); a=math.radians(r.gauss(0,3. if hard else 1.4)); sl=r.gauss(.05,.33 if hard else .18); sx=math.exp(r.gauss(0,.27 if hard else .14)); ph=[r.random()*6.28 for _ in range(4)]; fx=.7+r.random()*1.6; nz=abs(r.gauss(0,.012 if hard else .006)); cut=r.choice([0,0,1,2,3] if hard else [0,0,1]); ca,sa=math.cos(a),math.sin(a); out=[]
        desc=math.exp(r.gauss(0,.22)); asc=math.exp(r.gauss(0,.18)); grid=r.choice([0,0,0,.03,.05,.08]); drop=r.random()<.25
        cy=np.median(np.concatenate([q[:,1] for q in st]))
        # the pen lifts where another writer would not, and does not lift where one would
        q2=[]
        for q in st:
            if hard and len(q)>14 and r.random()<.07: k=r.randint(5,len(q)-5); q2+=[q[:k],q[k:]]
            elif hard and q2 and r.random()<.10 and len(q)>5 and np.hypot(*(q[0]-q2[-1][-1]))<.7: t=np.linspace(0,1,5)[1:-1,None]; q2[-1]=np.vstack([q2[-1],q2[-1][-1]*(1-t)+q[0]*t,q])
            else: q2.append(q)
        for q in q2:
            q=smooth(q,cut); X=q[:,0]; Y=q[:,1]-cy; Y=np.where(Y>.6,.6+(Y-.6)*desc,np.where(Y<-.7,-.7+(Y+.7)*asc,Y))
            x2=X*sx-sl*Y+W*np.sin(fx*X+ph[0])+W*.5*np.sin(2.7*Y+ph[1]); y2=Y+W*np.sin(fx*1.2*X+ph[2])+W*.4*np.sin(3.3*Y+X+ph[3]); p=np.stack([x2*ca-y2*sa,x2*sa+y2*ca],1)
            if drop and len(p)>8: p=p[np.unique(np.r_[np.arange(0,len(p),r.randint(2,3)),len(p)-1])]
            if nz>.004: p=p+s.n.normal(0,nz,p.shape)
            if grid: p=np.round(p/grid)*grid
            if hard and r.random()<.12 and len(p)>4: h=r.random()*6.28; k=.08+.14*r.random(); p=np.vstack([p[:1]+k*np.array([math.cos(h),math.sin(h)]),p]) # a hook where the pen lands
            out.append(p)
        if r.random()<.04 and len(out)>2: i=r.randrange(len(out)); out.append(out.pop(i))
        return out
    def sample(s):
        while True:
            if s.r.random()<(.6 if s.xb else .38): t,st=s.real()
            else:
                x=s.r.random(); t=s.token() if x<.5 else " ".join(s.token() for _ in range(s.r.randint(2,6))) if x<.95 else s.r.choice(CH[1:]); st=s.compose(t)
                if st is None or not st: continue
            return t,s.augment(st)
