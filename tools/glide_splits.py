"""Prepare ranker fitting data and a separate audit split. Run in the data directory."""
import orjson,re,random
random.seed(44)
def data(path):
    for line in open(path,'rb'):
        if line.endswith(b'\n'): yield orjson.loads(line)

def text(r):
    return r['word'].lower()+' '+' '.join(f"{p['x']*10:.5f} {p['y']*3:.5f}" for p in r['data'])

exclude={r['session'] for f in ['reev-dev.jsonl','reev-test.jsonl'] for r in data(f)}
rows=[]
for r in data('full-dev.jsonl'):
    if r['session'] in exclude: continue
    if re.fullmatch('[a-z]{2,}',r['word'].lower()) and len(r['data'])>=5: rows.append(text(r))
random.shuffle(rows)
print('fit',len(rows));open('ranktrain.txt','w').write('\n'.join(rows))
prev=None
sessions=set()
with open('audit.txt','w') as out,open('audit.flags','w') as flags:
    for r in data('full-test.jsonl'):
        if r['session'] in exclude or not re.fullmatch('[a-z]{2,}',r['word'].lower()) or len(r['data'])<2:
            prev=None
            continue
        sessions.add(r['session'])
        same=prev and prev['session']==r['session'] and prev['word_idx']+1==r['word_idx'] and 0<r['timestamp']-prev['timestamp']<30000
        flags.write('1' if same else '0')
        print(text(r),file=out)
        prev=r
print('audit sessions',len(sessions))
