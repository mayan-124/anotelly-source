# Makes the atlas' models from the open collections (docs/features/atlas-3d.md). python pack.py <folder with bp3d/ and hra/> <resources/atlas/models> body|organs
import sys,os,re,json,zipfile,struct,gzip,subprocess,collections,numpy as np,torch
from concurrent.futures import ProcessPoolExecutor
M,OUT=sys.argv[1],sys.argv[2]; HERE=os.path.dirname(os.path.abspath(__file__)); TMP=M+"/tmp"; os.makedirs(TMP,exist_ok=True)
def weld(V,F,eps):
    q=np.round(V/eps).astype(np.int64); _,i,inv=np.unique(q,axis=0,return_index=True,return_inverse=True); inv=inv.reshape(-1); F=inv[F]; V=V[i]
    F=F[(F[:,0]!=F[:,1])&(F[:,1]!=F[:,2])&(F[:,0]!=F[:,2])]; s=np.sort(F,1); _,k=np.unique(s,axis=0,return_index=True); F=F[np.sort(k)]; use=np.unique(F); m=np.full(len(V),-1); m[use]=np.arange(len(use)); return V[use].astype(np.float32),m[F].astype(np.uint32)
def area(V,F): return float(np.linalg.norm(np.cross(V[F[:,1]]-V[F[:,0]],V[F[:,2]]-V[F[:,0]]),axis=1).sum()/2) if len(F) else 0.
def outward(V,F):
    v=np.einsum('ij,ij->i',V[F[:,0]],np.cross(V[F[:,1]],V[F[:,2]])).sum(); return F[:,[0,2,1]] if v<0 else F
def thin(meshes):
    """[(V,F,target,tol)] through simplify.mjs, eight at a time"""
    n=len(meshes); order=sorted(range(n),key=lambda i:-len(meshes[i][1])); lots=[order[k::8] for k in range(8)]; P=[]
    for k,l in enumerate(lots):
        with open(f"{TMP}/in{k}.bin","wb") as f:
            f.write(struct.pack("<I",len(l)))
            for i in l: V,F,t,e=meshes[i]; f.write(struct.pack("<IIIf",len(V),len(F),max(4,int(t)),e)); f.write(np.asarray(V,np.float32).tobytes()); f.write(np.asarray(F,np.uint32).tobytes())
        P.append(subprocess.Popen(["node","--max-old-space-size=3000",HERE+"/simplify.mjs",f"{TMP}/in{k}.bin",f"{TMP}/out{k}.bin"]))
    assert all(p.wait()==0 for p in P); out=[None]*n
    for k,l in enumerate(lots):
        b=open(f"{TMP}/out{k}.bin","rb").read(); o=4
        for i in l: nv,nt=struct.unpack_from("<II",b,o); o+=8; V=np.frombuffer(b,np.float32,nv*3,o).reshape(-1,3).copy(); o+=nv*12; F=np.frombuffer(b,np.uint32,nt*3,o).reshape(-1,3).copy(); o+=nt*12; out[i]=(V,F)
    return out
def vnormals(V,F): N=np.zeros_like(V); c=np.cross(V[F[:,1]]-V[F[:,0]],V[F[:,2]]-V[F[:,0]]); [np.add.at(N,F[:,k],c) for k in range(3)]; return N/(np.linalg.norm(N,axis=1,keepdims=True)+1e-9)
def shade(parts,groups,px,dirs=128):
    """How much of the sky each corner sees past its own group: soft shadows that need no light. Also how much of a part is seen from outside of everything."""
    dev="cuda"; g=torch.Generator().manual_seed(1); k=torch.arange(dirs)+.5; ph=torch.acos(1-2*k/dirs); th=np.pi*(1+5**.5)*k; D=torch.stack([torch.cos(th)*torch.sin(ph),torch.sin(th)*torch.sin(ph),torch.cos(ph)],1)
    def samples(p):
        V,F=p["V"],p["F"]; a=np.linalg.norm(np.cross(V[F[:,1]]-V[F[:,0]],V[F[:,2]]-V[F[:,0]]),axis=1)/2; n=int(min(400000,a.sum()/(px*px)*2.5))+8; f=np.random.choice(len(F),n,p=a/a.sum()); r=np.random.rand(n,2); s=np.sqrt(r[:,:1]); return (1-s)*V[F[f,0]]+s*(1-r[:,1:])*V[F[f,1]]+s*r[:,1:]*V[F[f,2]]
    S=[np.concatenate([p["V"],samples(p)]).astype(np.float32) for p in parts]
    def run(occ,qry,key):
        O=torch.tensor(np.concatenate([S[i] for i in occ]),device=dev); Q=torch.tensor(np.concatenate([parts[i]["V"] for i in qry]),device=dev); N=torch.tensor(np.concatenate([vnormals(parts[i]["V"],parts[i]["F"]) for i in qry]),device=dev); hit=torch.zeros(len(Q),device=dev); tot=torch.zeros(len(Q),device=dev)+1e-6; Q=Q+N*px*.8
        for d in D.to(dev).float():
            u=torch.linalg.cross(d,torch.tensor([.3,.5,.81],device=dev)); u=u/u.norm(); v=torch.linalg.cross(d,u); a=torch.stack([O@u,O@v],1)/px; lo=a.amin(0); a=(a-lo).round().long(); w,h=(a.amax(0)+1).tolist(); z=O@d; Z=torch.full((w*h,),-1e9,device=dev).scatter_reduce(0,a[:,0]*h+a[:,1],z,"amax"); b=torch.stack([Q@u,Q@v],1)/px-lo; b=b.round().long(); b[:,0].clamp_(0,w-1); b[:,1].clamp_(0,h-1); c=(N@d).clamp(min=0); see=(Q@d+px*1.6>=Z[b[:,0]*h+b[:,1]]).float(); hit+=c*see; tot+=c
        r=(hit/tot).cpu().numpy(); o=0
        for i in qry: n=len(parts[i]["V"]); parts[i][key]=r[o:o+n]; o+=n
    for occ,qry in groups: run(occ,qry,"ao")
    run(list(range(len(parts))),list(range(len(parts))),"sky")
def write(name,parts,meta):
    """name.atm.gz: [length][header json][planes of numbers]. Places are 16 bit within each part's box, corners in order of first use, both as differences."""
    head=[]; P=[];I=[];A=[]; pack=lambda x:np.concatenate([(x&255).astype(np.uint8),(x>>8&255).astype(np.uint8),(x>>16&255).astype(np.uint8)])
    for p in parts:
        V,F=p["V"],p["F"]; f=F.reshape(-1); _,first=np.unique(f,return_index=True); order=f[np.sort(first)]; m=np.empty(len(V),np.int64); m[order]=np.arange(len(order)); V=V[order]; f=m[f]; lo=V.min(0); sz=np.maximum(V.max(0)-lo,1e-6); q=np.round((V-lo)/sz*65535).astype(np.int64)
        d=np.diff(q,axis=0,prepend=0); P.append(((d<<1)^(d>>63))&0x1FFFF); hi=np.maximum.accumulate(np.concatenate([[-1],f]))[:-1]; I.append(hi+1-f); A.append(np.round(np.clip(p["ao"][order],0,1)*255).astype(np.uint8)); h={k:v for k,v in p.items() if k not in("V","F","ao","sky")}; h.update(v=len(V),t=len(F),lo=[round(float(x),3) for x in lo],sz=[round(float(x),3) for x in sz],e=round(float(p["sky"].mean()),3)); head.append(h)
    P=np.concatenate(P); I=np.concatenate(I); A=np.concatenate(A); b=json.dumps(dict(meta,parts=head),separators=(",",":"),ensure_ascii=False).encode(); body=b"".join([struct.pack("<I",len(b)),b]+[pack(P[:,k]).tobytes() for k in range(3)]+[pack(I).tobytes(),np.diff(A,prepend=np.uint8(0)).astype(np.uint8).tobytes()]); z=gzip.compress(body,9,mtime=0); open(f"{OUT}/{name}.atm","wb").write(z); print(name,"parts",len(parts),"triangles",sum(h["t"] for h in head),"MB",round(len(z)/1e6,2),flush=True)

# ---------------- the body ----------------
def obj(a):
    fn,=a; z=zipfile.ZipFile(M+"/bp3d/isa_BP3D_4.0_obj_99.zip"); t=z.read(fn).decode("latin-1"); v=[];f=[]
    for l in t.split("\n"):
        if l.startswith("v "): v.append(l[2:])
        elif l.startswith("f "): f.append(" ".join(x.split("/")[0] for x in l[2:].split()[:3]))
    V=np.array(" ".join(v).split(),np.float64).reshape(-1,3); F=np.array(" ".join(f).split(),np.int64).reshape(-1,3)-1; return weld(V,F,1e-3)
def tables():
    T=lambda f:[l.rstrip("\n").split("\t") for l in open(f"{M}/bp3d/{f}",encoding="utf8")][1:]; nm={}; I=collections.defaultdict(list); W=collections.defaultdict(list)
    for U,f in ((I,"isa_inclusion_relation_list.txt"),(W,"partof_inclusion_relation_list.txt")):
        for a,an,b,bn in T(f): U[b].append(a); nm[a]=an; nm[b]=bn
    def anc(x,U):
        o=[];q=[x];s={x}
        while q:
            for p in U[q.pop(0)]:
                if p not in s: s.add(p); o.append(nm[p].lower()); q.append(p)
        return o
    return lambda x:anc(x,I),lambda x:anc(x,W)
UNNAMED=dict(FJ1451="Right external intercostal muscle",FJ1454="Right internal intercostal muscle",FJ1455="Right innermost intercostal muscle",FJ1525="Right thoracic rotator",FJ1543="Right spinalis",FJ1547="Right lateral lumbar intertransversarius",FJ1548="Right medial lumbar intertransversarius",FJ1549="Set of right anterior cervical intertransversarii",FJ1550="Set of right interspinales lumborum",FJ1552="Set of right interspinales cervicis",FJ1553="Set of right posterior cervical intertransversarii")
NO=re.compile(r"^cavity of|penis|glans|scrot|foreskin|hair of head|pubic|interventricular foramen|interpeduncular fossa|lacrimal lake|artificial",re.I)
def system(n,isa,part):
    n=n.lower(); s=" | ".join(isa); w=" | ".join(part); has=lambda r,t=None:re.search(r,(n+" | "+s) if t is None else t)
    if re.search(r"^skin$|eyebrow|^lip|external ear|integument",n): return "skin","skin"
    if has(r"tooth"): return "bones","bone"
    if re.search(r"hepatovenous|taenia|mesocolon|mesentery of|mesoappendix",n): return "digestion","fat" if "mes" in n else "organ"
    if re.search(r"adrenal|thyroid gland|lobe of thyroid|parathyroid",n): return "glands","organ"
    if re.search(r"bone$|bone\b.*(left|right)|tarsal bone|metatars",n) or re.search(r"\bbone organ\b",s): return "bones","bone"
    if re.search(r"retinaculum",n): return "muscles","tendon"
    if re.search(r"arter|aorta|celiac trunk|coeliac trunk|brachiocephalic trunk|thyrocervical|costocervical|palmar arch|arch of aorta|pulmonary trunk|circle of willis",n) or re.search(r"arterial tree organ|\bartery\b",s): return "arteries","artery"
    if re.search(r"vein|venous|vena|sinus (?!of)|azygos|dural sinus",n) or re.search(r"venous tree organ|\bvein\b",s): return "veins","vein"
    if re.search(r"cochlea|semicircular|tympan|malleus|incus|stapes",n) and "bone" not in s: return "senses","cartilage"
    if re.search(r"eyeball|sclera|cornea|\biris\b|\blens\b|retina|choroid$|choroid\b(?! plexus)|vitreous|lacrimal|ciliaris|ciliary body|tendinous ring|conjunctiva|tarsal|check ligament",n) and not re.search("nerve|ganglion",n): return "senses","organ"
    if re.search(r"rectus$|oblique|levator palpebrae",n) and "muscle" in s and ("eye" in s or "orbit" in s or "extra-ocular" in s): return "muscles","muscle"
    if re.search(r"trapezius|rotator|spinalis|intertransvers|interspinal",n): return "muscles","muscle"
    if re.search(r"iliotibial|tendon|fascia|aponeuros|linea alba|raphe|retinac|interosseous membrane|tendinous|calcaneal tendon|plantar ligament",n): return "muscles","tendon"
    if re.search(r"musc|musculature|interosse|lumbrical|diaphragm",s+" "+n) and "neur" not in n and "nerve" not in n and "muscular part" not in n: return "muscles","muscle"
    if re.search(r"nerve|ganglion",n): return "nerves","nerve"
    if re.search(r"neuraxis|brain|cerebr|spinal cord|ventricular system|falx|tentorium|choroid plexus|septum of telen|commissure|fornix|optic (tract|chiasm)|lamina term",n+" | "+s): return "brain","brain"
    if re.search(r"heart|atrium|ventricle|valve|cusp|papillary|pericard|coronary sinus",n+" | "+s+" | "+w) and not re.search("lung|bronch",n): return "heart","muscle"
    if re.search(r"larynx|laryn|glottis|glottic|cricoid|thyroid cart|arytenoid|cuneiform cart|corniculate|epiglott|conus elast|thyrohyoid|hyo-|stylohyoid lig|vocal",n): return "airways","cartilage"
    if re.search(r"bronch|trache|lung|pleura|nasal (cavity|septum)|nasopharynx|respiratory",n+" | "+s) : return "airways","cartilage" if re.search("bronch|trache",n) else "organ"
    if re.search(r"bone|vertebra|\brib\b|sternum|sacrum|coccyx|skull|mandible|maxilla|phalanx|sesamoid|hyoid",n+" | "+s): return "bones","bone"
    if re.search(r"xiphoid|cartilage|disc|disk|menisc|ligament|symphysis|labrum",n+" | "+s): return "joints","cartilage"
    if re.search(r"kidney|ureter|urinary|bladder(?!.*gall)|urethra|renal|calyx",n) and "gall" not in n: return "urinary","organ"
    if re.search(r"testis|epididym|deferent|seminal|prostat|ejacul",n): return "repro","organ"
    if re.search(r"thyroid gland|thyroid$|lobe of thyroid|isthmus of thyroid|parathyroid|adrenal|pituitary|thymus|spleen|pineal|lymph|tonsil",n): return "glands","organ"
    if re.search(r"stomach|intestin|ileocecal|ileum|jejunum|duoden|colon|caec|cecum|appendix|rectum|anal|liver|hepat|gallbladder|bile|cystic duct|pancrea|oesoph|esoph|pharyn|tongue|gingiva|mouth|palate|salivary|parotid|submandib|sublingual|omentum|mesent|perito|biliary|uvula",n+" | "+s): return "digestion","organ"
    return None,None
COL=dict(fat="#e3c994",bone="#e8dcc0",cartilage="#c9d6d8",muscle="#a8483f",tendon="#e6dccb",artery="#c8322b",vein="#3d5a9e",nerve="#e5c65a",organ="#c08a78",brain="#d9b3a6",skin="#d9a98a")
NAMED=[(r"tooth","#f6f1e4"),(r"cartilage|disc","#b9cfd6"),(r"pulmonary (artery|trunk)|pulmonary arter","#4a63a8"),(r"pulmonary vein","#c23a34"),(r"portal|mesenteric vein|splenic vein","#6b5aa0"),(r"liver|hepatovenous|segment [iv]+","#7d3228"),(r"gallbladder|bile|cystic duct|hepatic duct","#5f8a4a"),(r"pancrea","#d9a56c"),(r"stomach","#c97f74"),(r"ileum|jejunum|duoden","#d8968a"),(r"colon|caec|rectum|appendix","#b98270"),(r"oesoph","#c98b80"),(r"kidney|renal","#8f3b34"),(r"ureter|urethra|bladder","#d9b48f"),(r"spleen","#6d2b3a"),(r"adrenal","#d9a441"),(r"thyroid gland|lobe of thyroid","#a33f3a"),(r"thymus","#d8b7a0"),(r"pituitary|pineal","#d98f6a"),(r"lung","#d79a98"),(r"trache|bronch","#cfd9da"),(r"tongue","#c9635f"),(r"gingiva|palate","#d98785"),(r"parotid|submandib|sublingual","#dcae8a"),(r"testis|epididym|semin|deferent|prostat","#d9b69a"),(r"sclera","#f2efe8"),(r"cornea","#cfe3ea"),(r"\biris","#5a7a5c"),(r"\blens","#e8eef0"),(r"vitreous|chamber","#dcebf0"),(r"retina","#d98a5a"),(r"choroid","#7a3b30"),(r"spinal cord","#ecd9a8"),(r"cerebellum|cerebell","#cf9f92"),(r"thalam|putamen|pallid|caudate|amygd|hippoc","#c78f7e")]
def body():
    H=json.load(open(M+"/bp3d/isa.json")); isa,part=tables(); L=[];bad=[]
    for k,h in H.items():
        h["n"]=UNNAMED.get(k,h["n"])
        if NO.search(h["n"]) or not h["n"].strip(): continue
        a,b=isa(h["c"]),part(h["c"]); s,kind=system(h["n"],a,b)
        if s is None: bad.append(h["n"]); continue
        L.append((k,h,s,kind,a,b))
    print("left out:",len(bad),bad[:80]); print(collections.Counter(l[2] for l in L))
    with ProcessPoolExecutor(10) as x: G=list(x.map(obj,[(l[1]["f"],) for l in L],chunksize=12))
    print("triangles before",sum(len(g[1]) for g in G)); g0=[(g[0].min(0).tolist()+g[0].max(0).tolist()) for g in map(obj,[(H[k]["f"],) for k in H if re.search("penis|glans",H[k]["n"].lower())])]; print("masked box",np.round(g0,0).tolist()[:3]); lo=np.min([b[:3] for b in g0],0)-12; hi=np.max([b[3:] for b in g0],0)+12
    TOL=dict(bones=.32,joints=.4,muscles=.55,arteries=.3,veins=.35,nerves=.22,brain=.3,heart=.35,airways=.35,digestion=.4,urinary=.35,repro=.3,glands=.3,senses=.15,skin=1.6); J=[];keep=[]
    for l,(V,F) in zip(L,G):
        if l[2]=="skin" and l[1]["n"].lower()=="skin": c=V[F].mean(1); F=F[~((c>lo)&(c<hi)).all(1)]; V,F=weld(V,F,1e-3)
        if len(F)<8: continue
        F=outward(V,F); a=area(V,F); cap=dict(skin=26000,muscles=900,bones=2600,arteries=420,veins=420,brain=1500,nerves=300,digestion=1600).get(l[2],1800); J.append((V,F,min(cap,max(60,a/dict(skin=60,arteries=5,veins=6,nerves=3,senses=1.5).get(l[2],14))),TOL[l[2]])); keep.append(l)
    R=thin(J); P=[]
    for (k,h,s,kind,a,b),(V,F) in zip(keep,R):
        if len(F)<4: continue
        n=h["n"][0].upper()+h["n"][1:]; col=next((c for r,c in NAMED if re.search(r,n.lower())),COL[kind]); side="L" if re.search(r"\bleft\b",n.lower()) else "R" if re.search(r"\bright\b",n.lower()) else ""
        up=[x for x in b if x not in("human body","body proper","trunk","body compartment")][:3]; cls=next((x for x in a if not re.search(r"^(anatomical|material|physical|cardinal|organ|segment|region|subdivision|zone|set of|left|right)|entity|organ part",x)),"")
        P.append(dict(id=k,n=n,s=s,k=kind,c=col,up=up,is_=cls,side=side,V=V,F=F,**({"a":.16} if s=="skin" else {})))
    P+=lobes(P)
    ix=lambda *s:[i for i,p in enumerate(P) if p["s"] in s]; bones=ix("bones","joints"); org=ix("heart","airways","digestion","urinary","repro","glands"); shade(P,[(bones,bones),(bones+ix("muscles"),ix("muscles")),(org,org),(ix("arteries"),ix("arteries")),(ix("veins"),ix("veins")),(ix("nerves"),ix("nerves")),(ix("brain"),ix("brain")),(ix("senses"),ix("senses")),(ix("skin"),ix("skin"))],1.3)
    write("body",P,dict(unit="mm",name="Human body",source="BodyParts3D, © The Database Center for Life Science licensed under CC Attribution 4.0 International. Lobes of the lung: Human Reference Atlas (HuBMAP), CC BY 4.0, fitted"))

def lobes(P):
    """The body collection has airways but no lungs: the lobes of the organ atlas are fitted around them."""
    box=lambda s:(lambda V:(V.min(0),V.max(0)))(np.concatenate([p["V"] for p in P if "bronchial tree" in p["n"].lower() and (np.mean(p["V"][:,0])>0)==s])); G=collections.defaultdict(list)
    for nm,up,V,F in glb(M+"/hra/lung-male.glb"):
        n,_=words(nm); n=n.lower()
        if "bronchopulmonary segment" in n: G[("Left" if "left" in n else "Right","middle" if re.search("right (lateral|medial) broncho",n) else "lower" if re.search("basal|(left|right) superior",n) else "upper")].append((np.c_[V[:,0],-V[:,2],V[:,1]]*1000,F))
    side=np.mean([V[:,0].mean() for V,_ in G[("Left","upper")]])>np.mean([V[:,0].mean() for V,_ in G[("Right","upper")]]); out=[];J=[];K=[]
    left=np.mean([p["V"][:,0].mean() for p in P if p["side"]=="L"])>0
    for S in("Left","Right"):
        A=np.concatenate([V for (a,_),l in G.items() if a==S for V,_ in l]); lo,hi=A.min(0),A.max(0); tl,th=box((S=="Left")==left); m=np.array([7,10,12]); tl,th=tl-m,th+m; k=(th-tl)/(hi-lo); mir=side!=left
        for (a,b),l in G.items():
            if a!=S: continue
            o=0;Vs=[];Fs=[]
            for V,F in l: q=(V-lo)/(hi-lo); q[:,0]=1-q[:,0] if mir else q[:,0]; Vs.append(tl+q*(th-tl)); Fs.append(F+o); o+=len(V)
            V,F=weld(np.concatenate(Vs),np.concatenate(Fs),5e-2); K.append((S,b)); J.append((V,outward(V,F),3000,.6))
    for (S,b),(V,F) in zip(K,thin(J)): out.append(dict(id=f"LUNG-{S[0]}-{b}",n=f"{b.capitalize()} lobe of {S.lower()} lung",s="airways",k="organ",c="#d6979a",up=["respiratory system"],is_="lobe of lung",side=S[0],V=V,F=F))
    print("lobes",[(p["n"],len(p["F"])) for p in out]); return out

# ---------------- the organs ----------------
def glb(f):
    b=open(f,"rb").read(); n=struct.unpack("<I",b[12:16])[0]; j=json.loads(b[20:20+n]); B=b[28+n:]; T={5120:np.int8,5121:np.uint8,5122:np.int16,5123:np.uint16,5125:np.uint32,5126:np.float32}
    def acc(i): a=j["accessors"][i]; v=j["bufferViews"][a["bufferView"]]; k={"SCALAR":1,"VEC2":2,"VEC3":3,"VEC4":4}[a["type"]]; t=np.dtype(T[a["componentType"]]); st=v.get("byteStride",t.itemsize*k); o=v.get("byteOffset",0)+a.get("byteOffset",0); return np.ndarray((a["count"],k),t,B,o,(st,t.itemsize)).copy() if a["count"] else np.zeros((0,k))
    def mat(x):
        if "matrix" in x: return np.array(x["matrix"],float).reshape(4,4).T
        m=np.eye(4); q=x.get("rotation",[0,0,0,1]); X,Y,Z,W=q; m[:3,:3]=np.array([[1-2*(Y*Y+Z*Z),2*(X*Y-Z*W),2*(X*Z+Y*W)],[2*(X*Y+Z*W),1-2*(X*X+Z*Z),2*(Y*Z-X*W)],[2*(X*Z-Y*W),2*(Y*Z+X*W),1-2*(X*X+Y*Y)]])*np.array(x.get("scale",[1,1,1])); m[:3,3]=x.get("translation",[0,0,0]); return m
    out=[]
    def go(i,m,up):
        x=j["nodes"][i]; m=m@mat(x); nm=x.get("name","")
        if "mesh" in x:
            Vs=[];Fs=[];o=0
            for p in j["meshes"][x["mesh"]]["primitives"]: V=acc(p["attributes"]["POSITION"]).astype(float); F=acc(p["indices"]).reshape(-1,3).astype(np.int64) if "indices" in p else np.arange(len(V)).reshape(-1,3); Vs.append(V); Fs.append(F+o); o+=len(V)
            V=np.concatenate(Vs); V=(np.c_[V,np.ones(len(V))]@m.T)[:,:3]; out.append((nm,up,V,np.concatenate(Fs)))
        for c in x.get("children",[]): go(c,m,up+[nm])
    for r in j["scenes"][j.get("scene",0)]["nodes"]: go(r,np.eye(4),[])
    return out
def words(n): n=re.sub(r"^(VH_[MF]|Allen|Yao|SBU_[MF]|VH)_","",n); side=(re.search(r"_([LR])(_[a-z0-9]+)?$",n) or [0,""])[1]; n=re.sub(r"_([LR])(?=(_[a-z0-9]{1,2})?$)","",n); n=re.sub(r"_([a-z]|\d{1,2})$","",n); return n.replace("_"," ").strip(),side
from organs import ORGANS
def organs():
    for key,(files,rules,extra) in ORGANS.items():
        P=[];J=[];seen=collections.Counter()
        for f in files:
            for nm,up,V,F in glb(f"{M}/hra/{f}.glb"):
                n,side=words(nm)
                if re.search(extra.get("drop",r"^$"),n,re.I): continue
                V=np.c_[V[:,0],-V[:,2],V[:,1]]*1000; V,F=weld(V,F,2e-3)
                if len(F)<8: continue
                kind,col,al=next(((k,c,a) for r,k,c,a in rules if re.search(r,n,re.I)),("organ","#c08a78",1)); seen[n]+=1; P.append(dict(id=f"{nm}",n=n[0].upper()+n[1:],s=key,k=kind,c=col,side=side,**({"a":al} if al<1 else {}))); a=area(V,F); J.append([V,outward(V,F),a,extra.get("tol",.12)])
        tot=sum(j[2] for j in J); B=extra.get("tris",90000); s=sum(j[2]**.6 for j in J); R=thin([(V,F,min(len(F),max(150,B*a**.6/s)),t) for V,F,a,t in J]); P=[dict(p,V=V,F=F) for p,(V,F) in zip(P,R) if len(F)>=4]
        ids=collections.Counter(); 
        for p in P: ids[p["id"]]+=1; p["id"]+=("#"+str(ids[p["id"]]) if ids[p["id"]]>1 else "")
        size=max(np.ptp(np.concatenate([p["V"] for p in P]),axis=0)); shade(P,[([i for i,p in enumerate(P) if p.get("a",1)>=1],[i for i in range(len(P))])],max(.12,size/420),96); write(key,P,dict(unit="mm",name=extra["name"],source="Human Reference Atlas 3D Reference Object Library (HuBMAP), CC BY 4.0"+extra.get("by","; made from the Visible Human data of the National Library of Medicine")))
if __name__=="__main__": {"body":body,"organs":organs}[sys.argv[3]]()
