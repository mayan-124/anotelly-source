# log probabilities of a checkpoint for the bench sets: post.py m1 set...
import sys,json,torch,numpy as np,pickle; from model import Reader; from feat import features; from synth2 import CH
def load(n,dev="cuda"):
    d=torch.load(n+".pt",map_location=dev); m=Reader(len(CH)+1,h=d["h"],layers=d["layers"]).to(dev); m.load_state_dict(d["ema"]); return m.eval(),d["step"]
if __name__=="__main__":
    m,st=load(sys.argv[1])
    for s in sys.argv[2:]:
        ref=json.load(open(f"../bench/{s}.json")); out={}
        with torch.no_grad():
            for x in ref:
                f=features([np.array(q)[:,:2] for q in x["strokes"]]); y,n=m(torch.tensor(f[None],device="cuda"),torch.tensor([len(f)])); out[x["id"]]=y[0].float().log_softmax(-1).cpu().numpy().astype(np.float32)
        pickle.dump(out,open(f"{sys.argv[1]}.{s}.post","wb")); print(s,st,len(out))
