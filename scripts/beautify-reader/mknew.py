# New kinds of writing. "fresh" is practice, "freshx" the exam: other words, other people (UJI writers no reader was trained on, in two halves).
import json,random,gen,collections; from unipen import tsv
A=dict(
 chat="gonna wanna lol btw omg selfie emoji hashtag vlog unfollow brb idk DM wifi app login signup meme podcast",
 modern="smartphone blockchain covid startup crowdfunding chatbot Bluetooth touchscreen livestream ebook paywall drone hoodie sudoku",
 names="Fatima Hiroshi Olga Nguyen Zainab Yusuf Ingrid Mateo Chloe Svetlana Kwame Ayesha Lorenzo Saoirse Reykjavik Nairobi Lisbon Warsaw Bogota Kathmandu Dhaka Colombo Hanoi Tbilisi",
 science="mitochondria photosynthesis chlorophyll ribosome polymerase isotope covalent enthalpy hypotenuse asymptote logarithm determinant polynomial centripetal refraction diffraction capacitor inductance electrolyte catalyst titration osmosis",
 studies="amortisation debenture fiscal jurisprudence tort bourgeoisie feudalism hegemony onomatopoeia metonymy stratosphere archipelago tectonic diaphragm tibia aorta neuron cerebellum algorithm recursion compiler hashmap",
 everyday="umbrella breakfast kitchen neighbour yesterday beautiful necessary receive environment government February Wednesday restaurant tomorrow schedule",
 short="a I is it in on at to of be we he me my by or an as if so no up go do us am",
 caps="NOTES CHAPTER IMPORTANT EXAM NASA DNA HTML TODO UNIT PART")
AS="""What is the speed of light?|Don't forget the homework!|Mix 5 ml of acid with water|I have to go in a minute|It is a way of life|Is it on or in the box?|We're late, let's go!|See page 12, line 7|Call Fatima at 6 pm|He's from Nairobi, she's from Lisbon|The mitochondria make energy|A hashmap is fast to search|If a is odd, so is b|To be or not to be|Buy eggs, tea, rice and soap|That's all I know so far|One of us has to do it|Can you send me the notes?|It was a cold, dark night|Neurons carry signals to the brain""".split("|")
B=dict(
 chat="gotta kinda lmao thx pls tbh ikr FYI ASAP screenshot retweet influencer unboxing playlist username hotspot",
 modern="laptop robotics cryptocurrency cyberbullying webinar freelancer smartwatch powerbank earbuds telehealth biryani jacuzzi karaoke",
 names="Mohammed Yuki Ekaterina Tran Amina Omar Astrid Diego Zoe Dmitri Kofi Farida Giovanni Niamh Helsinki Kampala Porto Krakow Caracas Lhasa Karachi Jaffna Phuket Yerevan",
 science="endoplasmic stomata cytoplasm lysosome enzyme helium ionic entropy tangent parabola exponent matrix binomial kinematics buoyancy resonance transistor solenoid cathode alkaline precipitate plasma",
 studies="depreciation equity monetary plaintiff statute proletariat monarchy sovereignty alliteration synecdoche troposphere peninsula seismic trachea femur ventricle synapse hippocampus pseudocode iteration debugger bytecode",
 everyday="calendar vegetable library daughter medicine important separate believe temperature vehicle January Thursday pharmacy evening appointment",
 short="I a of is as it he on in us we to no me by at do or go an my be so if up am",
 caps="SUMMARY REVISION HOMEWORK LAB WHO RNA JSON FAQ TEST GOALS")
BS="""Why does ice float on water?|I can't find my keys!|Add 20 g of salt to it|She is in a hurry as usual|It is a matter of time|Do we go by bus or on foot?|They're here, open the door!|Read chapter 3, page 41|Meet Omar at 5 pm|She's in Helsinki, he's in Porto|Enzymes speed up a reaction|A matrix has rows and columns|If n is even, so is n + 2|Up to now it is fine|Pack socks, soap, a towel and a map|I'd like to see it as well|Go to the lab at noon|Did you do the last sum?|It's a long, slow road|The femur is the longest bone""".split("|")
W=gen.load(); ws=sorted(w for w in W if w.startswith("tst")); half=[ws[::2],ws[1::2]]
def make(name,words,sents,ws,seed,per):
    r=random.Random(seed); GS={w:gen.glyphs(W[w]) for w in ws}; out=[]
    # sentences also with words close together and far apart
    def put(k,t,kind):
        for _ in range(12):
            w=r.choice(ws); lv=r.choice(list(gen.LEVELS)); p=dict(gen.LEVELS[lv]); s=write(t,GS[w],p,r,(.62 if kind=="tight" else 1.))
            if s: out.append(dict(id=f"{k}{len(out)}",level=k,kind="line" if " " in t else "word",writer=w,text=t,strokes=[x[:-1] for x in s],starts=[x[-1] for x in s])); return
    for k,v in words.items():
        v=v.split(); n=per if k!="short" else per*2//3
        for i in range(n): put(k,v[i%len(v)],k)
    for i,t in enumerate(sents*2): put("tight" if i>=len(sents) else "sentence",t,"tight" if i>=len(sents) else "")
    tsv(name,out); print(name,len(out),dict(collections.Counter(x["level"] for x in out)))
def write(t,G,p,r,k):
    if k==1.: return gen.write(t,G,p,r)
    # words nearer to each other than usual, as in hurried notes
    class R:
        def __getattr__(s,n): return getattr(r,n)
        def gauss(s,m,d): return r.gauss(m,d)*(k if m==1.0 else 1)
    return gen.write(t,G,p,R())
make("fresh",A,AS,half[0],101,30); make("freshx",B,BS,half[1],202,40)
