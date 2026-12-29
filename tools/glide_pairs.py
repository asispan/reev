"""Count consecutive observed training words only. Never read prompted sentence text."""
import collections, re, sys, json

pairs = collections.Counter()
last = {}
with open(sys.argv[1], 'rb') as source:
    for line in source:
        r = json.loads(line)
        session = r['session']
        i = r['word_idx']
        word = r['word'].lower()
        previous = last.get(session)
        if previous and previous[0]+1 == i and 0 < r['timestamp']-previous[1] < 30000:
            if re.fullmatch('[a-z]{2,20}',word) and re.fullmatch('[a-z]{2,20}',previous[2]):
                pairs[previous[2],word] += 1
        last[session] = (i,r['timestamp'],word)
with open(sys.argv[2], 'w') as dest:
    for (prev,w),n in pairs.most_common():
        if n >= 2: print(prev,w,n,file=dest)
