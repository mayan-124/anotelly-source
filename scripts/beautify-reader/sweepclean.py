# sweep2 with only the sets whose licence allows it: tune (UJI), plutune (PluColl), names (UJI)
import sweep2 as S, itertools, numpy as np
from concurrent.futures import ProcessPoolExecutor
S.SETS=("tune","plutune","names")
def init(n):
    S.SETS=("tune","plutune","names"); S.init(n)
if __name__=="__main__":
    S.init("m1"); G=list(itertools.product((.2,.35,.5),(.3,.45,.6),(-99,),(3,4,4.5,6),(1.5,2.5)))
    with ProcessPoolExecutor(5,initializer=init,initargs=("m1",)) as x: R=list(x.map(S.job,G,chunksize=4))
    R.sort(key=lambda r:-sum(r[1])); [print(p,[round(v,1) for v in a],round(sum(a)/3,2)) for p,a in R[:8]]
    [print("in the app",p,[round(v,1) for v in a],round(sum(a)/3,2)) for p,a in R if p==(.35,.3,-99,4.5,2.5)]
