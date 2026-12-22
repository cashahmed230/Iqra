import json,re
def parse(raw):
    segs=[]; stack=[]; buf=''
    def flush():
        nonlocal buf
        if buf: segs.append((buf, stack[-1] if stack else None)); buf=''
    i=0
    while i<len(raw):
        if raw[i]=='[' and i+2<len(raw) and raw[i+1].islower() and raw[i+2]=='[':
            flush(); stack.append(raw[i+1]); i+=3; continue
        if raw[i]==']':
            flush();
            if stack: stack.pop()
            i+=1; continue
        if raw[i] not in '[]': buf+=raw[i]
        i+=1
    flush()
    words=[]; cur=[]
    for text,code in segs:
        for part in re.split(r'(\s+)',text):
            if not part: continue
            if part.isspace():
                if cur: words.append(cur); cur=[]
            else: cur.append((part,code))
    if cur: words.append(cur)
    # merge mark-only tokens into previous
    merged=[]
    for w in words:
        plain=''.join(x[0] for x in w)
        if merged and not re.search(r'[\u0621-\u064A\u0671]',plain):
            merged[-1].extend(w)
        else: merged.append(w)
    return merged

t=json.load(open('/home/hatch/workspace/iqra/android/app/src/main/assets/tajweed.json'))
q=json.load(open('/home/hatch/workspace/iqra/android/app/src/main/assets/quran.json'))
total=0; leaks=0; mismatch=[]
for si,s in enumerate(t):
 for ai,raw in enumerate(s):
  total+=1
  words=parse(raw)
  plain=' '.join(''.join(x[0] for x in w) for w in words)
  if re.search(r'[\[\]a-zA-Z]',plain): leaks+=1; print('LEAK',si+1,ai+1,plain[:100])
  off=4 if ai==0 and si+1 not in (1,9) else 0
  exp=len(q[si]['ayahs'][ai].split())-off
  # quran.json may include sajda mark token; count words with letters
  exp2=len([w for w in q[si]['ayahs'][ai].split() if re.search(r'[\u0621-\u064A\u0671]',w)])-off
  if len(words)!=exp2: mismatch.append((si+1,ai+1,len(words),exp2,plain[:80]))
print('ayahs',total,'leaks',leaks,'mismatches',len(mismatch))
print(mismatch[:15])
print('2:4', ' '.join(''.join(x[0] for x in w) for w in parse(t[1][3])))
print('2:5', ' '.join(''.join(x[0] for x in w) for w in parse(t[1][4])))
