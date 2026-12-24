import random,json,glob,os,collections,numpy as np,gen
from unipen import parse,strokes,sample,tsv
N="""Aarav Aditi Aishwarya Akshay Amrita Ananya Anjali Arjun Ayaan Bhavna Chirag Deepika Devansh Dhruv Diya Farhan Gaurav Harshita Ishaan Jaya Kabir Karthik Kavya Kiran Lakshmi Madhuri Mahesh Manish Meera Mihir Mohit Nandini Neha Nikhil Pooja Pranav Priyanka Rahul Rajesh Ramesh Ravi Rohan Rohit Sahil Sakshi Sanjay Shreya Siddharth Sneha Suresh Swati Tanvi Varun Vedant Vikram Vivek Yash Zara
Bengaluru Chennai Hyderabad Jaipur Kolkata Lucknow Mumbai Nagpur Patna Pune Surat Varanasi Kerala Gujarat Punjab Rajasthan Diwali Holi Eid Ganesha Ganga Himalaya Yamuna Swachh Namaste Paneer Biryani Dosa Chapati Masala
Schrodinger Heisenberg Ramanujan Avogadro Euler Fermat Fibonacci Kepler Boltzmann Mendeleev Kotlin Anotelly Zoomli Zeno GitHub YouTube WhatsApp Instagram Goodnotes Procreate
eigenvalue codomain bijective allele phenotype glycolysis mitosis xylem phloem stoichiometry hydroxide valency anode cathode thermistor photodiode""".split()
r=random.Random(31); W=gen.load(); ws=sorted(w for w in W if w.startswith("trn")); GS={w:gen.glyphs(W[w]) for w in ws}; out=[]
for i,t in enumerate(N*3):
    lv=r.choice(list(gen.LEVELS)); w=r.choice(ws); s=gen.write(t,GS[w],gen.LEVELS[lv],r)
    if s: out.append(dict(id=f"n{i}",level=lv,kind="word",writer=w,text=t,strokes=[x[:-1] for x in s],starts=[x[-1] for x in s]))
tsv("names",out); print("names",len(out))
en=set(l.split()[0] for l in open("../lex/en82k.txt",encoding="utf-8-sig")); U="../raw/unipen/x/unipen/CDROM/train_r01_v07"; F=glob.glob(U+"/data/[67]/**/*.dat",recursive=True); r.shuffle(F); per=collections.Counter(); out=[]
for f in F:
    g=f.replace("\\","/").split("/data/")[1].split("/"); src=g[1]
    if per[src]>=14: continue
    c,s,i=parse(f,U+"/include"); w=[x for x in s if x[0]=="WORD" and x[3] and x[3].isascii() and x[3].isalpha() and x[3].lower() not in en and len(x[3])>3]
    for lv,d,q,t in r.sample(w,min(2,len(w))):
        st=strokes(c,d,i); n=sum(map(len,st))
        if st and n>10*len(t): out.append(sample(f"{src}/{os.path.basename(f)}/{d}",t,st,"cursive" if g[0]=="7" else "mixed",src+i.get("WRITER_ID","?"),src)); per[src]+=1
tsv("oov",out); print("oov",len(out),r.sample([x["text"] for x in out],25))
