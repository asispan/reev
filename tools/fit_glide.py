"""Calibrate the first 14 candidates, using a session-disjoint subset of FUTO validation."""
import numpy as np,torch
from torch import nn

torch.set_num_threads(4)
torch.manual_seed(111)
def read(split):
    z=torch.tensor(np.loadtxt(split+'.features',dtype=np.float32).reshape(-1,14,25))
    y=z[:,:,0]
    x=z[:,:,1:].clamp(-120,500)
    return torch.cat([x,(x-x[:,0:1,:]).clamp(-25,25)],-1),y
x,y=read('ranktrain');d,v=read('dev')
mask=y.sum(1)>0
x=x[mask];y=y[mask].argmax(1)
mu=x.mean((0,1));scale=x.std((0,1)).clamp_min(.01)
x=(x-mu)/scale;d=(d-mu)/scale
print(x.shape,d.shape,v[:,0].sum(),v.sum())
model=nn.Sequential(nn.Linear(48,64),nn.SiLU(),nn.Linear(64,32),nn.SiLU(),nn.Linear(32,1))
opt=torch.optim.AdamW(model.parameters(),lr=.004)
best=1000
for epoch in range(25):
    for ix in torch.randperm(len(x)).split(256):
        loss=nn.functional.cross_entropy(model(x[ix]).squeeze(2),y[ix])
        opt.zero_grad();loss.backward();opt.step()
    with torch.no_grad():
        s=model(d).squeeze(2)
        valid=v.sum(1)>0
        loss=nn.functional.cross_entropy(s[valid],v[valid].argmax(1)).item()
        hit=v[torch.arange(len(v)),s.argmax(1)].sum().item()
        print(epoch,round(loss,4),hit)
        if loss<best:
            best=loss
            with open('calibration.bin','wb') as out:
                for a in [mu,scale,*model.parameters()]: a.detach().numpy().astype('>f4').tofile(out)
