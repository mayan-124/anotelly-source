import json,numpy as np,collections,random
D="../raw/penstroke/"
def load():
    m=json.load(open(D+"words_plucoll.json",encoding="utf8"))["words"]; d=np.load(D+"words_plucoll.npz"); P,S,T,C=d["pts"],d["stroke_ids"],d["t"],d["char_of_point"]; return m,P,S,T,C
if __name__=="__main__":
    m,P,S,T,C=load(); print(collections.Counter(x["style"] for x in m),collections.Counter(x["split"] for x in m)); w=collections.defaultdict(collections.Counter)
    for x in m: w[x["split"]][x["writer"]]+=1
    for k in w: print(k,len(w[k]))
    print(collections.Counter(len(x["text"]) for x in m)); t=[x["text"] for x in m]; print(len(set(t)),random.Random(1).sample(t,60))
    en=set(l.split()[0] for l in open("../lex/en82k.txt",encoding="utf-8-sig")); print("english",sum(x.lower() in en for x in t)/len(t)); print(collections.Counter(c for x in t for c in x).most_common(80))
    import cv2; from render import render; rows=[]; r=random.Random(3)
    for st in ("CURSIVE","MIXED","PRINT"):
        q=[i for i,x in enumerate(m) if x["style"].upper().startswith(st[:4])]
        for _ in range(2):
            row=[]
            for i in r.sample(q,5):
                n=m[i]["n_points"]; ss=[P[i,:n][S[i,:n]==k] for k in np.unique(S[i,:n]) if k>=0]; im=render(ss,80)[:,:300]; row.append(np.hstack([im,np.full((80,300-im.shape[1]),255,np.uint8)])); 
            rows.append(np.hstack(row))
    cv2.imwrite("plu.png",np.vstack(rows))
