import pickle,collections,json,numpy as np,sys; sys.path.insert(0,"../bench")
R=pickle.load(open("unipen.pkl","rb")); by=collections.defaultdict(list)
for w,t,s in R: by[w.split("/")[0]].append((t.lower(),len(s),sum(map(len,s))))
V={x["text"].lower() for s in ("plutune","plutest") for x in json.load(open(f"../bench/{s}.json"))}; rare={"mazurka","czerny","amanuensis","bauhaus","huxley","zwei"}|{w for w in V if len(w)>7}
for k,v in sorted(by.items(),key=lambda q:-len(q[1])): T=[t for t,_,_ in v]; print(k,len(v),len({w for w,_,_ in R if w.split('/')[0]==k}),"writers; words of the test's list",f"{100*np.mean([t in V for t in T]):.0f}%","rare ones",f"{100*np.mean([t in rare for t in T]):.0f}%")
print([w for w in {w for w,_,_ in R} if any(n in w.lower() for n in ("klaas","anton","teun","saskia","joost","corrie","klaart","klazien"))][:9])
