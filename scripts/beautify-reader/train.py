import torch,torch.nn as nn,numpy as np,sys,time,json,math,os,multiprocessing as mp
def worker(q,seed,size):
    import torch,ctypes; torch.set_num_threads(1); ctypes.windll.kernel32.SetPriorityClass(ctypes.windll.kernel32.GetCurrentProcess(),0x4000)
    from synth2 import Synth,IDX; from feat import features,scale_of
    s=Synth(seed)
    while True:
        B=[]
        while len(B)<size*6:
            t,st=s.sample(); f=features(st)
            if s.r.random()<.5: u,k,m=scale_of(st); f=features(st,(u*math.exp(s.r.gauss(0,.16)),k,m))
            if len(f)<=2400 and len(f)//4>len(t)+2: B.append((f.astype(np.float16),[IDX[c] for c in t]))
        B.sort(key=lambda b:len(b[0])); out=[];cur=[]
        for b in B:
            if cur and (len(cur)+1)*len(b[0])>size*620: out.append(cur); cur=[]
            cur.append(b)
        out.append(cur); s.r.shuffle(out)
        for c in out:
            L=max(len(b[0]) for b in c); x=np.zeros((len(c),L,c[0][0].shape[1]),np.float16)
            for i,b in enumerate(c): x[i,:len(b[0])]=b[0]
            q.put((x,np.array([len(b[0]) for b in c]),np.array([len(b[1]) for b in c]),np.concatenate([b[1] for b in c])))
def greedy(lp,m,CH):
    a=lp.argmax(-1).cpu().numpy(); r=[]
    for i,n in enumerate(m.tolist()):
        o="";l=0
        for c in a[i,:n]:
            if c!=l and c: o+=CH[c-1]
            l=c
        r.append(" ".join(o.split()))
    return r
def evalset(model,name,dev,limit=400):
    from feat import features; sys.path.insert(0,"../bench"); from score import ed; from synth2 import CH
    ref=json.load(open(f"../bench/{name}.json")); ref=ref[::max(1,len(ref)//limit)]; F=[features([np.array(s)[:,:2] for s in x["strokes"]]) for x in ref]; o=sorted(range(len(ref)),key=lambda i:len(F[i])); hyp={}
    model.eval()
    with torch.no_grad():
        for k in range(0,len(o),32):
            ix=o[k:k+32]; L=max(len(F[i]) for i in ix); x=np.zeros((len(ix),L,F[0].shape[1]),np.float32)
            for j,i in enumerate(ix): x[j,:len(F[i])]=F[i]
            y,m=model(torch.tensor(x,device=dev),torch.tensor([len(F[i]) for i in ix]))
            for i,t in zip(ix,greedy(y,m,CH)): hyp[ref[i]["id"]]=t
    model.train(); n=e=ei=c=ce=0
    for x in ref: h=hyp[x["id"]];t=x["text"]; n+=len(t.split()); e+=ed(t.split(),h.split()); ei+=ed(t.lower().split(),h.lower().split()); c+=len(t); ce+=ed(t,h)
    return f"{name} {100*(1-e/n):.1f}/{100*(1-ei/n):.1f} cer {100*ce/c:.1f}",hyp,ref
def main():
    torch.set_num_threads(2)
    from model import Reader; from synth2 import CH
    a=dict(x.split("=") for x in sys.argv[1:]); out=a.get("out","m1"); steps=int(a.get("steps",40000)); size=int(a.get("size",48)); h=int(a.get("h",192)); layers=int(a.get("layers",4)); lr=float(a.get("lr",1.5e-3)); dev="cuda"
    torch.backends.cudnn.benchmark=False; q=mp.Queue(60); P=[mp.Process(target=worker,args=(q,1000+i+int(a.get("seed",0))*100,size),daemon=True) for i in range(int(a.get("workers",7)))]; [p.start() for p in P]
    model=Reader(len(CH)+1,h=h,layers=layers,drop=float(a.get('drop',.2))).to(dev); ema=None; step0=0
    if "init" in a: model.load_state_dict(torch.load(a["init"]+".pt",map_location=dev)["ema"])
    print(sum(p.numel() for p in model.parameters())/1e6,"M parameters",flush=True)
    opt=torch.optim.AdamW(model.parameters(),lr=lr,weight_decay=1e-2,betas=(.9,.99)); sch=torch.optim.lr_scheduler.OneCycleLR(opt,lr,total_steps=steps,pct_start=.06,final_div_factor=50); ctc=nn.CTCLoss(zero_infinity=True); ema={k:v.detach().clone() for k,v in model.state_dict().items()}; t=time.time(); run=[]; every=int(a.get("every",2000)); scaler=torch.amp.GradScaler("cuda")
    for i in range(1,steps+1):
        x,n,l,y=q.get(); x=torch.from_numpy(x.astype(np.float32)).to(dev,non_blocking=True)
        with torch.autocast("cuda",dtype=torch.float16): o,m=model(x,torch.from_numpy(n))
        loss=ctc(o.float().log_softmax(-1).transpose(0,1),torch.from_numpy(y).long(),m.cpu(),torch.from_numpy(l)); opt.zero_grad(set_to_none=True); scaler.scale(loss).backward(); scaler.unscale_(opt); nn.utils.clip_grad_norm_(model.parameters(),2.); scaler.step(opt); scaler.update(); sch.step(); run.append(loss.detach())
        with torch.no_grad():
            if i%5==0:
                d=min(.9975,(1+i/5)/(10+i/5)); a_=[];b_=[]
                for k,v in model.state_dict().items():
                    if v.dtype.is_floating_point: a_.append(ema[k]); b_.append(v)
                    else: ema[k]=v.clone()
                torch._foreach_lerp_(a_,b_,1-d)
        if i%200==0: print(i,f"loss {torch.stack(run).mean().item():.3f} {i/(time.time()-t):.1f} it/s queue {q.qsize()} mem {torch.cuda.max_memory_allocated()/1e9:.1f}",flush=True); run=[]
        if i%every==0 or i==steps:
            keep={k:v.clone() for k,v in model.state_dict().items()}; model.load_state_dict(ema); print("==",i," | ".join(evalset(model,s,dev)[0] for s in ("plutune","tune","uniheld")),flush=True); torch.save(dict(ema=ema,h=h,layers=layers,step=i),out+".pt"); model.load_state_dict(keep)
if __name__=="__main__": main()
