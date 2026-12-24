# what one more word should earn: on sentences, alone and with the engine
import sys,json,pickle,itertools; import judge2 as J; from judge2 import *; from score import ed
from concurrent.futures import ProcessPoolExecutor
def cand(a):
    L,plat,wb=a; J.WB=wb; own=[x for _,x in J.beam(L,8)]; return own
def feats(a):
    L,c=a; return [(x,forward(L,x),sum(lm(w) for w in x.split()),len(x.split())) for x in c]
if __name__=="__main__":
    n=sys.argv[1]; T=[]
    for s in ("tune","test"):
        ref=[q for q in json.load(open(f"../bench/{s}.json")) if q["kind"]=="line"][::2]; P=pickle.load(open(f"{n}.{s}.post","rb")); w=win("../bench/"+s); T+=[(s,q["text"],P[q["id"]],[" ".join(x.split()) for x in w[q["id"]]["whole"]]) for q in ref]
    with ProcessPoolExecutor(6) as x:
        own={wb:list(x.map(cand,[(t[2],t[3],wb) for t in T],chunksize=4)) for wb in (0,3,6)}
        C=[list(dict.fromkeys(sum((own[wb][i] for wb in own),[])+t[3])) for i,t in enumerate(T)]; F=list(x.map(feats,[(t[2],c) for t,c in zip(T,C)],chunksize=4))
    def score(ti,al,wb,b0,dec,use):
        r={"tune":[0,0],"test":[0,0]}
        for t,f in zip(T,F):
            if not use: f=[q for q in f if any(q[0] in own[k][T.index(t)] for k in ())] or f
            pl=t[3]; b=max(f,key=lambda q:ti*q[1]+al*q[2]+wb*q[3]+((b0-dec*pl.index(q[0])) if use and q[0] in pl else 0))[0]; r[t[0]][0]+=len(t[1].split()); r[t[0]][1]+=ed(t[1].lower().split(),b.lower().split())
        return [round(100*(1-v[1]/v[0]),1) for v in r.values()]
    print("windows",[round(100*(1-sum(ed(t[1].lower().split(),t[3][0].lower().split()) for t in T if t[0]==s)/sum(len(t[1].split()) for t in T if t[0]==s)),1) for s in ("tune","test")])
    for wb in (0,1,2,3,4,5,6,8): print("alone",wb,score(1,.55,wb*.55,0,0,False)," both",[(b0,score(.35,.6,wb*.6,b0,1.5,True)) for b0 in (2,4)])
