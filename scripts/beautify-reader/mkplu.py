import json,random,numpy as np
from plu import load
m,P,S,T,C=load(); words=sorted({x["text"].lower() for x in m}); r=random.Random(77); hold=set(r.sample(words,100)); json.dump(sorted(hold),open("holdwords.json","w"))
def strokes(i,k=.024):
    n=m[i]["n_points"]; p=P[i,:n]*k+[60,120]; t=np.nan_to_num(T[i,:n])*1000; s=S[i,:n]; out=[];st=[]
    # the file cuts strokes at letters; the pen went on without a lift where the next one starts at once
    for q in np.split(np.arange(n),np.flatnonzero(np.diff(s))+1):
        if out and t[q[0]]-t[q[0]-1]<=25 and np.hypot(*(p[q[0]]-p[q[0]-1]))<3: out[-1]+=[[round(float(p[j,0]),2),round(float(p[j,1]),2),int(t[j]-st[-1])] for j in q]
        else: st.append(int(t[q[0]])); out.append([[round(float(p[j,0]),2),round(float(p[j,1]),2),int(t[j]-t[q[0]])] for j in q])
    return out,[1_700_000_000_000+x for x in st]
if __name__=="__main__":
    pd=[len(strokes(i)[0])-m[i]["pen_downs"] for i in range(0,31000,311)]; print("lift check",np.unique(pd,return_counts=True))
    for sp,k in (("val","plutune"),("test","plutest")):
        idx=[i for i,x in enumerate(m) if x["split"]==sp]; a=[i for i in idx if m[i]["text"].lower() in hold]; b=[i for i in idx if m[i]["text"].lower() not in hold]; out=[]
        for i in r.sample(a,min(250,len(a)))+r.sample(b,250):
            s,t=strokes(i); out.append(dict(id=f"p{i}",level=m[i]["style"].lower(),kind="new" if m[i]["text"].lower() in hold else "seen",writer=m[i]["writer"],text=m[i]["text"],strokes=s,starts=t))
        json.dump(out,open(k+".json","w")); print(k,len(out),{x["writer"] for x in out})
        with open(k+".tsv","w",newline="\n") as f:
            for x in out: f.write(x["id"]+"\t"+",".join(map(str,x["starts"]))+"\t"+";".join(" ".join(f"{a},{b},{t}" for a,b,t in st) for st in x["strokes"])+"\n")
