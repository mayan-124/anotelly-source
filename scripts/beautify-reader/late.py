# late.py set a b...: words right after the first 50 of each writer, all and those never written before
import sys,collections; from rate import rows
s,*K=sys.argv[1:]
for k in K:
    g=collections.defaultdict(lambda:[0,0,0,0]); seen=collections.defaultdict(set); lv=[]
    for x,a in rows(s,k):
        w=x["writer"]; i=int(x["id"].split("~")[2]); t=x["text"].lower(); ok=a[2].lower()==t
        if i>=50:
            for q in (w[-7:],"ALL"): v=g[q]; v[0]+=1; v[1]+=ok; v[2]+=t not in seen[w]; v[3]+=ok and t not in seen[w]
            for p in a[4].split("\x1e"): p=p.split("\x1f"); lv.append((float(p[0]),len(p)>2 and p[2].lower()==t))
        seen[w].add(t)
    print(k," ".join(f"{q}:{100*v[1]/v[0]:.1f}/{100*v[3]/max(1,v[2]):.1f}" for q,v in g.items()),"| changes/right",*[f"{100*len(z)/len(lv):.0f}/{100*sum(z)/max(1,len(z)):.1f}" for c in (.93,.8,.5) for z in [[o for v,o in lv if v>=c]]])
