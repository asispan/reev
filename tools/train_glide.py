"""Train on FUTO swipe-1 train.jsonl only. Supply train.jsonl, dev.txt and output directory."""
import sys, re, os, math, pathlib, itertools
import numpy as np
import orjson
import torch
from torch import nn
from torch.nn import functional as F

T = 48
root = pathlib.Path(sys.argv[3])
rare = os.getenv('RARE') == '1'
temporal = os.getenv('TEMPORAL') == '1'
torch.manual_seed(123 if rare else 73)
torch.set_num_threads(6)

def resample(xy):
    # Blend event index and arc length to keep both dwell and short corners.
    d = np.hypot(*np.diff(xy,axis=0).T).cumsum()
    s = np.r_[0, d + np.arange(1,len(xy)) * (.35 * d[-1] / (len(xy)-1) + 1e-5)]
    if temporal: s = np.arange(len(xy))
    t = np.linspace(0,s[-1],T)
    return np.stack([np.interp(t,s,v) for v in xy.T],axis=1)

def read(path,train):
    with open(path,'rb') as f:
        for line in f:
            if train:
                a = orjson.loads(line)
                w = a['word'].lower()
                if not re.fullmatch('[a-z]{2,20}',w) or len(a['data']) < 2: continue
                xy = np.array([(p['x']*10,p['y']*3) for p in a['data']])
            else:
                w,coord = line.split(b' ',1)
                w = w.decode()
                xy = np.fromstring(coord,sep=' ').reshape(-1,2)
            yield resample(xy),[ord(c)-96 for c in w]

def pack(rows):
    a,b=zip(*rows)
    return torch.tensor(np.array(a),dtype=torch.float32),nn.utils.rnn.pad_sequence([torch.tensor(i) for i in b],batch_first=True)

device='mps' if torch.backends.mps.is_available() else 'cpu'
keys=torch.tensor([(j+offset,i+.5) for i,(offset,n) in enumerate([(.5,10),(1.,9),(2.,7)]) for j in range(n)],device=device)

def features(x):
    radial=torch.exp(-1.6*((x[:,:,None,:]-keys)**2).sum(-1))
    diff=x[:,1:]-x[:,:-1]
    return torch.cat([radial,(x-keys.new_tensor([5.,1.5]))*0.4,F.pad(diff,(0,0,1,0)),F.pad(diff,(0,0,0,1))],-1).transpose(1,2)

class Net(nn.Module):
    def __init__(self):
        super().__init__()
        h = int(os.getenv('WIDTH', '128' if temporal else '96'))
        dilations = [1,1,2,4,1,2,4,1] + ([2,4,1,1] if temporal else [])
        self.blocks=nn.ModuleList([nn.Sequential(nn.Conv1d(c,h,3,dilation=d,padding=d,bias=False),nn.BatchNorm1d(h),nn.SiLU()) for c,d in zip([32]+[h]*(len(dilations)-1),dilations)])
        self.out=nn.Conv1d(h,27,1)
    def forward(self,x):
        x=features(x)
        for i,layer in enumerate(self.blocks):
            y=layer(x)
            x=y if i==0 else x+y
        return self.out(x).permute(2,0,1).cpu().log_softmax(2)

def export(net):
    with open(root/'rank.tmp','wb') as f:
        for block in net.blocks:
            conv=nn.utils.fusion.fuse_conv_bn_eval(block[0],block[1])
            conv.weight.detach().permute(2,1,0).cpu().numpy().astype('>f4').tofile(f)
            conv.bias.detach().cpu().numpy().astype('>f4').tofile(f)
        net.out.weight.detach().permute(2,1,0).cpu().numpy().astype('>f4').tofile(f)
        net.out.bias.detach().cpu().numpy().astype('>f4').tofile(f)
    os.replace(root/'rank.tmp',root/'rank.bin')

if __name__=='__main__':
    dev,labels=pack(read(sys.argv[2],False))
    cache=root/('train-temporal.pt' if temporal else 'train.pt')   # the two modes sample swipes differently
    if not cache.exists():
        stream=read(sys.argv[1],True)
        chunks=[]
        while rows:=list(itertools.islice(stream,25000)):
            x,y=pack(rows);chunks.append((x,F.pad(y,(0,20-y.shape[1]))));print('chunks',len(chunks),flush=True)
        X,Y=[torch.cat(v) for v in zip(*chunks)]
        torch.save((X,Y),cache)
    else: X,Y=torch.load(cache,weights_only=True)
    print(device,X.shape,flush=True)
    from collections import Counter
    counts=Counter(''.join(chr(i+96) for i in row if i) for row in Y.tolist())
    with open(root/'prior.tsv','w') as out:
        for w,n in counts.most_common(): print(w,n,sep='\t',file=out)
    model=Net().to(device)
    opt=torch.optim.AdamW(model.parameters(),lr=.002)
    steps=int(os.getenv('STEPS','16000'))
    B=384
    sched=torch.optim.lr_scheduler.OneCycleLR(opt,.003,steps,pct_start=.08)
    best=0
    if rare:
        freq = torch.tensor([counts[''.join(chr(i+96) for i in row if i)] for row in Y.tolist()])
        samples = torch.multinomial(freq.float().pow(-.23), steps * B, replacement=True).reshape(steps,B)
    for step in range(steps):
        idx=samples[step] if rare else torch.randint(0,len(X),(B,))
        x,y=X[idx].to(device),Y[idx]
        x=x+torch.randn(B,1,2,device=device)*(.07 if rare else .045)+torch.randn_like(x)*.012
        opt.zero_grad(set_to_none=True)
        logits=model(x)
        loss=F.ctc_loss(logits,y,torch.full((B,),T),y.ne(0).sum(1),zero_infinity=True)
        loss.backward();nn.utils.clip_grad_norm_(model.parameters(),3.);opt.step();sched.step()
        if step%500==0 or step==steps-1:
            model.eval()
            with torch.no_grad():
                preds=model(dev.to(device)).argmax(2).T.tolist()
                hits=sum([k for k,g in itertools.groupby(p) if k]==[i for i in l if i] for p,l in zip(preds,labels.tolist()))
                print(step,loss.item(),hits,'/',len(dev),flush=True)
                if hits>best:
                    best=hits;export(model);torch.save(model.state_dict(),root/'model.pt')
            model.train()
