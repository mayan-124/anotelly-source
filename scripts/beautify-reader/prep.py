# Cuts everything the trainer needs into small pickles. Writers of the tests, and the 100 held-out words, never get in.
import json,pickle,numpy as np,collections,sys
sys.path.insert(0,"../bench")
from plu import load
import gen
hold=set(json.load(open("../bench/holdwords.json")))
m,P,S,T,C=load(); K=1/480. # their units (cap height 700) to about one x height
words=[]; letters=collections.defaultdict(lambda:collections.defaultdict(list))
for i,x in enumerate(m):
    if x["split"]!="train": continue
    n=x["n_points"]; p=(P[i,:n]*K).astype(np.float32); s=S[i,:n]; t=np.nan_to_num(T[i,:n]); c=C[i,:n]; tx=x["text"]
    # pen lifts: a new stroke number after a pause or a jump
    cut=[0]+[j for j in range(1,n) if s[j]!=s[j-1] and (t[j]-t[j-1]>.025 or np.hypot(*(p[j]-p[j-1]))>.25)]+[n]
    down=np.zeros(n,np.int16)
    for a,b in enumerate(zip(cut[:-1],cut[1:])): down[b[0]:b[1]]=a
    if tx.lower() not in hold: words.append((x["writer"],tx,[p[a:b] for a,b in zip(cut[:-1],cut[1:]) if b>a]))
    # single letters with what they are joined to
    for k,ch in enumerate(tx):
        j=np.flatnonzero(c==k)
        if len(j)<3: continue
        parts=[]; 
        for q in np.split(j,np.flatnonzero((np.diff(j)>1)|(np.diff(down[j])!=0))+1):
            if len(q)>1: parts.append((p[q],q[0]>0 and down[q[0]-1]==down[q[0]],q[-1]<n-1 and down[q[-1]+1]==down[q[-1]]))
        if parts and len(parts)<=4: letters[x["writer"]][ch].append(parts)
letters={w:{c:v[:60] for c,v in d.items()} for w,d in letters.items()}
W=gen.load(); uji={w:gen.glyphs(W[w]) for w in W if w.startswith("trn")}
# more writers and signs (penstroke compilation): train writers only, not UJI or digits' test people
d=np.load("../raw/penstroke/v2_extra.npz"); e=json.load(open("../raw/penstroke/v2_extra.json",encoding="utf8")); print({k:(str(v)[:120]) for k,v in e.items()}); print({k:d[k].shape for k in d})
f=np.load("../raw/penstroke/v2_chars-2.2.npz"); fm=json.load(open("../raw/penstroke/v2_chars-2.2.json",encoding="utf8")); own=f["own"]; ch=f["char"]; wr=f["writer"]; n=f["n"]; PT=f["pts"]; SI=f["sids"]; digits=collections.defaultdict(list)
for i in np.flatnonzero(own):
    c=fm["chars"][ch[i]]; w=fm["writers"][wr[i]]
    if len(c)==1 and c in "0123456789" and w.startswith("PD_tra"):
        p=PT[i,:n[i]]*K; s_=SI[i,:n[i]]; p=p-[p[:,0].min(),0]; digits[c].append([p[s_==k].astype(np.float32) for k in np.unique(s_)])
print({c:len(v) for c,v in digits.items()})
digits={c:v[:700] for c,v in digits.items()}
pickle.dump(dict(words=words,letters=letters,uji=uji,digits=digits),open("data.pkl","wb"),4)
print(len(words),"words",len(letters),"writers with letters",len(uji),"uji writers"); print(sorted({c for g in uji.values() for c in g}).__repr__()); print({w:len(d) for w,d in list(letters.items())[:6]}, np.mean([len(v) for d in letters.values() for v in d.values()]))
