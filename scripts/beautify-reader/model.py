import torch,torch.nn as nn
from feat import NF
class Reader(nn.Module):
    def __init__(s,nc,c1=96,c2=160,h=192,layers=4,drop=.2):
        super().__init__(); s.a=nn.Conv1d(NF,c1,5,2,2); s.b=nn.Conv1d(c1,c2,5,2,2); s.n1=nn.BatchNorm1d(c1); s.n2=nn.BatchNorm1d(c2); s.r=nn.LSTM(c2,h,layers,bidirectional=True,batch_first=True,dropout=drop); s.d=nn.Dropout(drop); s.o=nn.Linear(2*h,nc)
    def forward(s,x,n):
        x=x.transpose(1,2); x=torch.relu(s.n1(s.a(x))); x=torch.relu(s.n2(s.b(x))).transpose(1,2); m=((n+1)//2+1)//2; m=torch.clamp(m,max=x.shape[1])
        p=nn.utils.rnn.pack_padded_sequence(s.d(x),m.cpu(),batch_first=True,enforce_sorted=False); y,_=nn.utils.rnn.pad_packed_sequence(s.r(p)[0],batch_first=True,total_length=x.shape[1]); return s.o(s.d(y)),m
