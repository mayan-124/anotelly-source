# RESEARCH ONLY: UNIPEN words for the experiment "what would more writers bring". Not used for the shipped reader.
import sys,glob,json,pickle,random,os,numpy as np,collections
sys.path.insert(0,"../bench"); from unipen import parse,strokes; from synth2 import CH
from feat import scale_of
from concurrent.futures import ProcessPoolExecutor
U="../raw/unipen/x/unipen/CDROM/train_r01_v07"; HELD=("att","kar","rim","sta","apd","sie","lex","hpb")
def one(f):
    g=f.replace("\\","/").split("/data/")[1].split("/"); out=[]
    try: c,s,i=parse(f,U+"/include")
    except Exception: return out
    for lv,d,q,t in s:
        if lv not in ("WORD","TEXT","LINE") or not t or q=="BAD" or len(t)>40: continue
        t=" ".join(t.split())
        if not t or any(ch not in CH for ch in t) or lv=="WORD" and len(t)<2: continue
        try: st=strokes(c,d,i)
        except Exception: continue
        n=sum(map(len,st))
        if not st or n<6*len(t) or n>3000: continue
        st=[np.column_stack([s_[:,0],-s_[:,1]]) for s_ in st]; a=np.concatenate(st); w,h=np.ptp(a[:,0]),np.ptp(a[:,1])
        if h<=0 or w/h>1.4*len(t)+4 or w/h<.12*len(t)-.3: continue
        u,k,m=scale_of(st); out.append((g[1]+"/"+str(i.get("WRITER_ID",g[-1])),t,[((q_-[a[:,0].min(),m+k*q_.mean()])/u).astype(np.float32) for q_ in st] if False else [((q_-[a[:,0].min(),np.median(a[:,1])])/u).astype(np.float32) for q_ in st]))
    return out
if __name__=="__main__":
    F=glob.glob(U+"/data/[678]/**/*.dat",recursive=True); print(len(F),"files")
    with ProcessPoolExecutor(7) as x: R=[r for l in x.map(one,F,chunksize=30) for r in l]
    tr=[r for r in R if r[0].split("/")[0] not in HELD]; print(len(R),"words",len({r[0] for r in R}),"writers; train",len(tr),len({r[0] for r in tr})); print(collections.Counter(r[0].split("/")[0] for r in tr).most_common(40))
    hold=set(json.load(open("../bench/holdwords.json"))); tr=[r for r in tr if r[1].lower() not in hold]; pickle.dump(tr,open("unipen.pkl","wb"),4)
    # the check set: only sources that are not trained on
    d=[x for x in json.load(open("../bench/unipen.json")) if x["id"].split("/")[0] in HELD]; json.dump(d,open("../bench/uniheld.json","w")); L={l.split("\t")[0]:l for l in open("../bench/unipen.tsv")}; open("../bench/uniheld.tsv","w",newline="\n").writelines(L[x["id"]] for x in d); W={l.split("\t")[0]:l for l in open("../bench/unipen.win.tsv",encoding="utf8")}; open("../bench/uniheld.win.tsv","w",encoding="utf8",newline="").writelines(W[x["id"]] for x in d); print("held",len(d))
