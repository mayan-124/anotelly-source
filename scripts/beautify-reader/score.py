import json,sys,collections
def ed(a,b):
    r=list(range(len(b)+1))
    for i,x in enumerate(a,1):
        p=r[0]; r[0]=i
        for j,y in enumerate(b,1): p,r[j]=r[j],min(r[j]+1,r[j-1]+1,p+(x!=y))
    return r[-1]
def score(ref,hyp,name,show=0):
    """ref: samples, hyp: id->text. Word accuracy = 1 - word edits / words; case ignored in the second figure."""
    L=tuple(k for k in ("neat","messy","joined","fast","bad","print","mixed","cursive") if any(x["level"]==k for x in ref)); g=collections.defaultdict(lambda:[0]*5)
    for s in ref:
        h=hyp.get(s["id"],"") or ""; t=s["text"]; 
        for k in (s["level"],"ALL",s["kind"]):
            q=g[k]; q[0]+=len(t.split()); q[1]+=ed(t.split(),h.split()); q[2]+=ed(t.lower().split(),h.lower().split()); q[3]+=len(t); q[4]+=ed(t,h)
    print(f"{name:26}"+" ".join(f"{k}:{100*(1-g[k][1]/g[k][0]):5.1f}/{100*(1-g[k][2]/g[k][0]):5.1f}" for k in L+tuple(sorted({x["kind"] for x in ref}))+("ALL",))+f"  CER {100*g['ALL'][4]/g['ALL'][3]:.1f}")
def win(sp):
    out={}
    for l in open(sp+".win.tsv",encoding="utf8").read().split("\n"):
        if l: a=l.rstrip("\r").split("\t"); out[a[0]]=dict(ms=float(a[1]),app=a[2],whole=a[3].split("\x1f"),words=[w.split("\x1f") for w in a[4].split("\x1e")])
    return out
if __name__=="__main__":
    for sp in ("tune","test","plutune","plutest"):
        ref=json.load(open(sp+".json")); w=win(sp); print(sp,"ms",round(sum(x["ms"] for x in w.values())/len(w),1))
        score(ref,{k:x["app"] for k,x in w.items()},"app today"); score(ref,{k:x["whole"][0] for k,x in w.items()},"windows whole line")
