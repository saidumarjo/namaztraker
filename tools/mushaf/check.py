import json,re,unicodedata
P=json.load(open('all_old.json'));T=json.load(open('/home/claude/kh/quran/text.json'))
QA=None
# ayahs from the pages
ay=[];cur='';pos=[];start=None;pagefirst=[];snames=[]
for p,L in enumerate(P):
    first=None
    for li,l in enumerate(L):
        t=l['text']
        if l['t']==1: snames.append((p+1,t));continue
        if l['t']==2 and '\u06dd' not in t: continue
        parts=re.split(r'(\u06dd[\u0660-\u0669]+)',t)
        for x in parts:
            if re.match(r'\u06dd',x):
                ay.append((cur.strip(),int(''.join(str(ord(c)&15) for c in x[1:]))));cur=''
            else:
                if x.strip() and first is None: first=(len(ay),cur.strip()=='')
                cur+=' '+x
    pagefirst.append(first)
print('ayahs',len(ay),'left',repr(cur.strip()),'suras',len(snames))
LET={'ٱ':'ا','أ':'ا','إ':'ا','آ':'ا','ؤ':'و','ئ':'ى','ی':'ى','ي':'ى','ى':'ى'}
def norm(s,full):
    s=s.replace('\u034f','').replace('\u06de','').replace('\u06e9','').replace('\u200a','').replace('\u2060','').replace('\u0640','')
    s=s.replace('أ','ا\u0654').replace('إ','ا\u0655').replace('ؤ','و\u0654').replace('ئ','ى\u0654').replace('آ','ا\u0653')
    s=s.replace('ی','ى').replace('ي','ى').replace('\u06e1','\u0652').replace('\u06e4','\u0653').replace('\u06ea','\u065c')
    if not full: s=re.sub(r'[^\u0621-\u063a\u0641-\u064a\u0671 ]','',s)
    else: # order of marks does not matter
        s=re.sub(r'([\u064b-\u065f\u0670\u06d6-\u06ed\u0610-\u061a\u08d3-\u08ff]+)',lambda m:''.join(sorted(m.group(1))),s)
    return re.sub(' +',' ',s).strip()
a=b=0;df=[];from collections import Counter;c=Counter()
for i,(t,n) in enumerate(ay):
    if norm(t,0)!=norm(T[i],0): a+=1; df.append((i,norm(t,0),norm(T[i],0)))
    x,y=norm(t,1),norm(T[i],1)
    if x!=y:
        b+=1
        import difflib
        for op,i1,i2,j1,j2 in difflib.SequenceMatcher(None,x,y,autojunk=False).get_opcodes():
            if op!='equal': c[(' '.join(hex(ord(k))[2:] for k in x[i1:i2]),' '.join(hex(ord(k))[2:] for k in y[j1:j2]))]+=1
print('letters differ in',a,df[:6]);print('marks differ in',b);print(c.most_common(40))
# ayah numbers and page starts
s=open('/home/claude/kh/index.html',encoding='utf8').read();QP=json.loads(re.search(r'const QP=(\[[\d,]+\])',s).group(1))
d=[(p+1,f[0],f[1],QP[p]) for p,f in enumerate(pagefirst) if f[0]!=QP[p] or not f[1]]
print('page starts differ',len(d),d[:20])
json.dump([x for x in df],open('df.json','w'),ensure_ascii=False)
sq=[(p+1,i+1,round(l['w']),l['r'],round(l['xs'],3)) for p,L in enumerate(P) for i,l in enumerate(L) if l['t']==0 and l['xs']<.88]
print('squeezed',len(sq),sq[:60])
