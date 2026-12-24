import sys,json,pickle,collections,numpy as np; sys.path.insert(0,"../bench"); from score import ed,win; from synth2 import CH
from judge2 import beam,joint
from concurrent.futures import ProcessPoolExecutor
if __name__=="__main__":
    n,s=sys.argv[1:3]; ref=json.load(open(f"../bench/{s}.json")); ref=ref[::max(1,len(ref)//int(sys.argv[3]))]; P=pickle.load(open(f"{n}.{s}.post","rb")); w=win("../bench/"+s)
    with ProcessPoolExecutor(6) as x: o=list(x.map(beam,[P[q["id"]] for q in ref],chunksize=6)); j=list(x.map(joint,[(P[q["id"]],b,w[q["id"]]["whole"]) for q,b in zip(ref,o)],chunksize=6))
    g=collections.defaultdict(lambda:[0,0,0,0,0]); bad=[]
    for q,b,k in zip(ref,o,j):
        t=q["text"]; a=P[q["id"]].argmax(1); raw="".join(CH[c-1] for i,c in enumerate(a) if c and (i==0 or c!=a[i-1])); W=w[q["id"]]["whole"][0]
        for key in ("ALL",q["writer"]) if s.startswith("plu") else ("ALL",q["kind"] if s=="icrow" else q["level"]): v=g[key]; v[0]+=1; v[1]+=raw.lower()==t.lower(); v[2]+=(b[0][1] if b else "").lower()==t.lower(); v[3]+=W.lower()==t.lower(); v[4]+=k[0][1].lower()==t.lower()
        if k[0][1].lower()!=t.lower(): bad.append((q["writer"][-9:],t,raw,b[0][1] if b else "",W,k[0][1]))
    print(s,"exact, capitals ignored: net / net+words / windows / both"); [print(f"  {k:16} n={v[0]:4} "+" ".join(f"{100*x/v[0]:5.1f}" for x in v[1:])) for k,v in g.items()]; [print("   ",*b,sep=" | ") for b in bad[:int(sys.argv[4])]]
