# Trained weights -> the app's reader.bin; the word list -> words.txt; one worked example for the test. export.py m1 <resources/ink> <test resources>
import sys,struct,json,numpy as np,math,torch; from synth2 import CH; from post import load; from feat import features
def matrix(w): # rows x columns, written column by column in whole numbers -127..127
    b=b""
    for j in range(w.shape[1]): c=w[:,j]; s=max(float(np.abs(c).max())/127,1e-9); b+=struct.pack("<f",s)+np.clip(np.round(c/s),-127,127).astype(np.int8).tobytes()
    return b
vec=lambda v:np.asarray(v,"<f4").tobytes()
def main():
    m,step=load(sys.argv[1],"cpu"); d={k:v.numpy() for k,v in m.state_dict().items()}; out=open(sys.argv[2]+"/reader.bin","wb"); L=CH.encode("utf8"); h=m.r.hidden_size; n=m.r.num_layers
    out.write(b"INK1"+struct.pack("<i",len(L))+L+struct.pack("<6i",m.a.in_channels,m.a.out_channels,m.b.out_channels,h,n,len(CH)+1))
    for c,b in (("a","n1"),("b","n2")):
        g=d[b+".weight"]/np.sqrt(d[b+".running_var"]+1e-5); w=d[c+".weight"]*g[:,None,None]; o=(d[c+".bias"]-d[b+".running_mean"])*g+d[b+".bias"]; out.write(matrix(w.transpose(0,2,1).reshape(w.shape[0],-1))+vec(o))
    for l in range(n):
        for r in ("","_reverse"): out.write(matrix(d[f"r.weight_ih_l{l}{r}"])+matrix(d[f"r.weight_hh_l{l}{r}"])+vec(d[f"r.bias_ih_l{l}{r}"]+d[f"r.bias_hh_l{l}{r}"]))
    out.write(matrix(d["o.weight"])+vec(d["o.bias"])); print(sys.argv[1],"step",step,"bytes",out.tell()); out.close()
    with open(sys.argv[2]+"/words.txt","w",encoding="ascii",newline="\n") as f:
        for l in sorted(open("../lex/en82k.txt",encoding="utf-8-sig")):
            w,c=l.split()
            if w.isascii() and w.isalpha(): f.write(w+chr(33+max(0,min(90,round(math.log(float(c))/.28))))+"\n")
    x=[q for q in json.load(open("../bench/tune.json")) if q["kind"]=="line" and q["level"]=="messy"][0]; f=features([np.array(q)[:,:2] for q in x["strokes"]])
    with torch.no_grad(): y=m(torch.tensor(f[None]),torch.tensor([len(f)]))[0][0].log_softmax(-1).numpy()
    with open(sys.argv[3]+"/reader-example.txt","w",newline="\n") as o:
        o.write(x["text"]+"\n"+";".join(" ".join(f"{a},{b},{t}" for a,b,t in s) for s in x["strokes"])+"\n"+f"{len(f)} {len(y)}\n"+" ".join(f"{v:.4f}" for v in f[::37].ravel())+"\n"+" ".join(f"{v:.3f}" for v in y[::9,:].max(-1))+"\n"+" ".join(str(v) for v in y.argmax(-1))+"\n")
main()
