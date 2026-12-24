# Ink -> numbers. The app does exactly the same (StrokeFeatures.kt); a test compares the two.
import numpy as np
STEP=.09; NF=9
def resample(s,step):
    if len(s)<2: return np.repeat(s[:1],2,0)
    d=np.hypot(*(s[1:]-s[:-1]).T); c=np.concatenate([[0],np.cumsum(d)]); L=c[-1]
    n=max(2,int(L/step+.5)+1)
    if L<1e-6: return np.repeat(s[:1],2,0)
    t=np.linspace(0,L,n); return np.stack([np.interp(t,c,s[:,0]),np.interp(t,c,s[:,1])],1)
def scale_of(strokes):
    """about one letter height, whatever is written: the spread of the ink around its line"""
    a=np.concatenate(strokes); H=max(a[:,1].max()-a[:,1].min(),(a[:,0].max()-a[:,0].min())*.02,1e-3); q=np.concatenate([resample(s,H/30) for s in strokes]); x,y=q[:,0],q[:,1]; k=0.
    if x.max()-x.min()>3*H:
        dx=x-x.mean(); k=float(np.clip((dx*(y-y.mean())).sum()/max((dx*dx).sum(),1e-9),-.15,.15))
    r=y-k*x; m=r.mean(); sd=max(float(np.sqrt(((r-m)**2).mean())),H*.12); return sd*1.7,k,float(m)
def features(strokes,scale=None):
    u,k,m=scale or scale_of(strokes); out=[]; px=py=None; far=-1e9
    for s in strokes:
        q=np.stack([s[:,0]/u,(s[:,1]-k*s[:,0]-m)/u],1); q=resample(q,STEP); n=len(q); f=np.zeros((n,NF),np.float32); d=np.zeros((n,2)); d[1:]=(q[1:]-q[:-1])/STEP; d[0]=d[1] if n>1 else 0
        f[:,0:2]=np.clip(d,-2,2); f[:,2]=np.clip(q[:,1],-4,4); f[0,3]=1; f[-1,4]=1
        if px is not None: f[0,5]=np.clip(q[0,0]-px,-6,6)*.5; f[0,6]=np.clip(q[0,1]-py,-4,4)*.5
        r=np.maximum.accumulate(q[:,0]); r=np.maximum(r,far); f[:,7]=np.clip(q[:,0]-r,-6,0)*.5; far=max(far,float(r[-1])); f[:,8]=min(n*STEP,6)*.3
        px,py=q[-1]; out.append(f)
    return np.concatenate(out)
