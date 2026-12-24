# rate.py <suffix> sets... : words right without capitals, by kind, and what the three care levels do
import sys,json,collections; from score import ed
def rows(s,sfx):
    ref={x["id"]:x for x in json.load(open(s.replace("@h","")+".json"))}
    for l in open(f"{s}.{sfx}.tsv",encoding="utf8"): a=l.rstrip("\r\n").split("\t"); yield ref[a[0]],a
sfx,*S=sys.argv[1:] if __name__=="__main__" else [""]; tot=[]
for s in S:
    g=collections.defaultdict(lambda:[0,0]); sure=[]; ms=0;n=0
    for x,a in rows(s,sfx):
        t=x["text"].lower().split(); h=a[2].lower().split(); e=ed(t,h); ms+=float(a[1]); n+=1; k="line" if len(t)>1 and s not in("fresh","freshx") else x["level"]
        for q in ("ALL",k) if s.startswith("fresh") else ("ALL",): g[q][0]+=len(t); g[q][1]+=e
        left=list(t)
        for w in a[4].split("\x1e"):
            w=w.split("\x1f")
            if len(w)<3: continue
            ok=w[2].lower() in left; ok and left.remove(w[2].lower()); sure.append((float(w[0]),ok))
    lv=[]
    for c in (.93,.8,.5): p=[o for v,o in sure if v>=c]; lv.append(f"{100*len(p)/len(sure):.0f}/{100*sum(p)/max(1,len(p)):.1f}")
    tot.append(100*(1-g["ALL"][1]/g["ALL"][0])); print(f"{s:10} {tot[-1]:5.1f}  careful/normal/eager change/right {' '.join(lv)}  {ms/n:.0f} ms  "+" ".join(f"{k}:{100*(1-v[1]/v[0]):.0f}" for k,v in g.items() if k!="ALL"))
if tot: print(f"mean {sum(tot)/len(tot):.2f}")
