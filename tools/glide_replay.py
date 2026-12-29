"""Recreate prefix fixtures; add only a reset/continue bit for sequential replay."""
import json, re, sys

def convert(source):
    previous = None
    for line in source:
        if not line.endswith(b'\n'): break
        row = json.loads(line)
        w = row['word'].lower()
        if not re.fullmatch('[a-z]{2,}', w) or len(row['data']) < 2:
            previous = None
            continue
        same = previous and previous['session'] == row['session'] and previous['word_idx']+1 == row['word_idx'] and 0 < row['timestamp'] - previous['timestamp'] < 30000
        xy = ' '.join(f"{p['x']*10:.5f} {p['y']*3:.5f}" for p in row['data'])
        yield (w+' '+xy, '1' if same else '0')
        previous = row

with open(sys.argv[1],'rb') as source:
    records, flags = zip(*convert(source))
with open(sys.argv[2]) as fixture:
    original = fixture.read().splitlines()
assert len(original)==len(records)
for a,b in zip(original,records):
    assert a.split()[0]==b.split()[0] and len(a.split())==len(b.split())
    assert all(abs(float(i)-float(j))<.00002 for i,j in zip(a.split()[1:],b.split()[1:]))
with open(sys.argv[3],'w') as dest: dest.write(''.join(flags))
print(len(records),sum(map(int,flags)))
