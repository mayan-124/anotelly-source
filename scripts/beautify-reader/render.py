import numpy as np,cv2
def render(strokes,h=96,pad=.18,thick=.045,W=None):
    A=np.vstack([np.array(s)[:,:2] for s in strokes]); mn=A.min(0); mx=A.max(0); H=max(mx[1]-mn[1],1e-3); k=h*(1-2*pad)/H; w=int((mx[0]-mn[0])*k+2*pad*h)+1
    im=np.full((h*2,w*2),255,np.uint8)
    for s in strokes:
        p=((np.array(s)[:,:2]-mn)*k+pad*h)*2; cv2.polylines(im,[np.round(p*16).astype(np.int32)],False,0,max(1,int(round(thick*h*2))),cv2.LINE_AA,4)
    return cv2.resize(im,(w,h),interpolation=cv2.INTER_AREA)
