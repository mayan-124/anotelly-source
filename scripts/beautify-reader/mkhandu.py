# Writers of UNIPEN sources no reader was trained on, word after word: practice (DEV) and exam
import sys,glob,random,collections,json; sys.path.insert(0,"../train"); from unipen import parse,strokes,sample,tsv
U="../raw/unipen/x/unipen/CDROM/train_r01_v07"; r=random.Random(3)
for name,src in (("handu",("att","kar","rim","sta")),("handux",("apd","sie","lex","hpb"))):
    by=collections.defaultdict(list)
    for s in src:
        F=glob.glob(U+f"/data/[67]/{s}/**/*.dat",recursive=True); r.shuffle(F)
        for f in F[:400]:
            try: c,S,i=parse(f,U+"/include")
            except Exception: continue
            for lv,d,q,t in S:
                if lv!="WORD" or not t or q=="BAD" or not t.isascii() or not t.isalpha() or len(t)<2: continue
                try: st=strokes(c,d,i)
                except Exception: continue
                if st and sum(map(len,st))>8*len(t): by[s+"-"+str(i.get("WRITER_ID",f.replace("\\","/").split("/")[-2]))].append((t,st))
    big=sorted(by,key=lambda k:-len(by[k])); print(name,[(k,len(by[k])) for k in big][:14]); out=[]; per=collections.Counter()
    for k in big:
        if len(by[k])<100 or per[k[:3]]>=2 or len({x["writer"] for x in out})>=5: continue
        per[k[:3]]+=1
        for n,(t,st) in enumerate(by[k][:120]): out.append(sample(f"{k}~{t}~{n}",t,st,"x",k,"word"))
    tsv(name,out); print(name,len(out),len({x["writer"] for x in out}),"writers, repeated words",round(1-len({(x["writer"],x["text"].lower()) for x in out})/max(1,len(out)),2))
