import os,re,glob,json,random,numpy as np,collections
def parse(path,inc):
    """components (down?, points), segments (level, delineation, quality, label), info"""
    comp=[];seg=[];info={}; seen=0
    def rd(p):
        nonlocal seen
        try: L=open(p,encoding="latin-1").read().split("\n")
        except OSError: return
        cur=None; pend=None
        for l in L:
            if l.startswith("."):
                k=l.split(None,1); key=k[0]; val=k[1].strip() if len(k)>1 else ""; cur=None
                if key==".INCLUDE":
                    q=os.path.join(inc,*val.split("/")); rd(q)
                elif key in (".PEN_DOWN",".PEN_UP"): comp.append((key==".PEN_DOWN",[])); cur=comp[-1][1]
                elif key==".SEGMENT":
                    m=re.match(r'(\S+)\s+(\S+)\s+(\S+)\s*(?:"(.*?)")?',val)
                    if m: seg.append((m[1],m[2],m[3],m[4]))
                elif key in (".COORD",".X_DIM",".Y_DIM",".STYLE",".WRITER_ID",".COUNTRY",".X_POINTS_PER_MM",".Y_POINTS_PER_MM",".POINTS_PER_SECOND",".DATA_ID"): info[key[1:]]=val
            elif cur is not None and l.strip():
                try: v=[float(x) for x in l.split()]; cur.append(v)
                except ValueError: cur=None
    rd(path); return [c for c in comp if c[1]],seg,info
def strokes(comp,deli,info):
    out=[]; names=info.get("COORD","X Y").split(); ix,iy=names.index("X"),names.index("Y")
    for part in deli.split(","):
        a,_,b=part.partition("-"); b=b or a; ca,_,pa=a.partition(":"); cb,_,pb=b.partition(":")
        for c in range(int(ca),int(cb)+1):
            if c>=len(comp) or not comp[c][0]: continue
            p=comp[c][1]
            if c==int(cb) and pb: p=p[:int(pb)+1]
            if c==int(ca) and pa: p=p[int(pa):]
            q=[(v[ix],v[iy]) for v in p if len(v)>max(ix,iy)]
            if q: out.append(np.array(q))
    return out
def sample(id,text,st,style,writer,kind,up=True):
    a=np.vstack(st); y=-1 if up else 1; h=max(np.ptp(a[:,1]),np.ptp(a[:,0])*.05,1); k=26/h; mn=np.array([a[:,0].min(),(y*a[:,1]).min()]); t0=1_700_000_000_000; S=[];T=[]
    for s in st:
        q=(np.column_stack([s[:,0],y*s[:,1]])-mn)*k+[60,120]; keep=np.r_[True,np.any(np.diff(q,axis=0)!=0,axis=1)]; q=q[keep]; S.append([[round(float(x),2),round(float(z),2),i*10] for i,(x,z) in enumerate(q)]); T.append(t0); t0+=len(q)*10+120
    return dict(id=id,level=style,kind=kind,writer=writer,text=text,strokes=S,starts=T)
def tsv(name,out):
    json.dump(out,open(name+".json","w"))
    with open(name+".tsv","w",newline="\n") as f:
        for x in out: f.write(x["id"]+"\t"+",".join(map(str,x["starts"]))+"\t"+";".join(" ".join(f"{a},{b},{t}" for a,b,t in st) for st in x["strokes"])+"\n")
if __name__=="__main__":
    r=random.Random(9); en=set(l.split()[0] for l in open("../lex/en82k.txt",encoding="utf-8-sig")); R="../raw/icrow/x/unipen-ICROW-2003"; by=collections.defaultdict(list); bad=0
    for f in glob.glob(R+"/**/*.dat",recursive=True):
        c,s,i=parse(f,R); w=os.path.basename(f)[:-4]
        for lv,d,q,t in s:
            if lv!="WORD" or not t: continue
            st=strokes(c,d,i)
            if st: by[w].append((t,st,(i.get("STYLE") or "MIXED").split()[0].lower()))
            else: bad+=1
    print(len(by),"writers",sum(map(len,by.values())),"words; empty",bad); print(sorted(by)); plu=json.load(open("../raw/penstroke/words_plucoll.json",encoding="utf8"))["manifest"]["writers"]; print("pluCOLL people",plu)
    out=[]
    for w,v in by.items():
        for k,(t,st,sy) in enumerate(r.sample(v,min(14 if w.split('-')[-1] in plu['train'] else 26,len(v)))): out.append(sample(f"{w}/{k}",t,st,sy if sy in ("mixed","cursive","print") else "mixed",w,"known" if w.split('-')[-1] in plu['train'] else "unseen"))
    tsv("icrow",out); print("icrow",len(out),collections.Counter(x["kind"] for x in out),collections.Counter(x["level"] for x in out))
    # UNIPEN: only a research check, never trained on
    U="../raw/unipen/x/unipen/CDROM/train_r01_v07"; out=[]; cnt=collections.Counter()
    for f in glob.glob(U+"/data/[678]/**/*.dat",recursive=True): cnt[f.replace("\\","/").split("/")[-3 if len(f.replace("\\","/").split("/"))>9 else -2]]+=1
    F=glob.glob(U+"/data/[67]/**/*.dat",recursive=True); r.shuffle(F); per=collections.Counter()
    for f in F:
        g=f.replace("\\","/").split("/data/")[1].split("/"); src=g[1]
        if per[src]>=40: continue
        c,s,i=parse(f,U+"/include"); w=[x for x in s if x[0]=="WORD" and x[3] and x[3].isalpha() and x[3].lower() in en and len(x[3])>2]
        for lv,d,q,t in r.sample(w,min(3,len(w))):
            st=strokes(c,d,i)
            if st and sum(map(len,st))>8: out.append(sample(f"{src}/{os.path.basename(f)}/{d}",t,st,"cursive" if g[0]=="7" else "mixed",src+i.get("WRITER_ID",os.path.basename(f)),src)); per[src]+=1
    tsv("unipen",out); print("unipen",len(out),per)
