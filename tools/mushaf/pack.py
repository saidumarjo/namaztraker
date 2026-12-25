import json,re,base64,struct,zlib,sys
P=json.load(open('all_old.json'));G=json.load(open('paths_old.json'))
used={};order=[]
def idx(g):
    if g not in used: used[g]=len(order);order.append(g)
    return used[g]
aya=set();pages=[];v=0;su=0;raw=b''
for L in P:
    lines=[];buf=bytearray()
    for l in L:
        px=0;n=0;segs=[];cur=None;t=l['t'];text=l['text']
        for g in l['g']:
            gid,x,y,c,cl,x0,x1=g
            if gid<0: # a space, kept as colour 15 so that words can be moved to new lines: its right edge and width
                if t==0: r=round(x0);buf+=struct.pack('<Hhh',15<<12,r-px,round(x0-x1));px=r;n+=1
                continue
            if t==0 or t==2 and '\u06dd' in text: # the basmala of al-Fatiha is an ayah too
                if cur is None: cur=[v,x0,x1]
                cur[2]=x1
                if text[cl]=='\u06dd': aya.add(gid);c=9;segs.append(cur);cur=None;v+=1
            x=round(x);d=x-px;px=x
            assert -32768<=d<=32767
            if G[gid].replace('M0 0Z','').strip()=='' : # nothing to draw
                px-=d;continue
            buf+=struct.pack('<Hhh',idx(gid)|c<<12,d,round(y));n+=1
        if cur: segs.append(cur)
        sj=0
        if l['sj'] and l['sj'][1] is not None:
            xs=[(g[5],g[6]) for g in l['g'] if l['sj'][0]<=g[4]<=l['sj'][1] and g[0]>=0];sj=[round(max(a for a,b in xs)),round(min(b for a,b in xs))]
        e=[t,n,round(l['xs']*1000),round(l['w']),round(l['r']*1000)]
        if t==1: e.append(su);su+=1
        elif t==0: e.append([[a,round(b),round(c)] for a,b,c in segs])
        else: e.append([[a,round(b),round(c)] for a,b,c in segs] if segs else 0)
        if sj: e.append(sj)
        lines.append(e)
    raw+=bytes(buf);pages.append([lines,base64.b64encode(bytes(buf)).decode()])
assert v==6236 and su==114 and len(order)<4096,(v,su,len(order))
paths=[]
for g in order:
    d=G[g]
    if g in aya: d=''.join(x+'Z' for x in [x for x in d.split('Z') if x][4:])
    paths.append(d.replace('M0 0Z',''))
o={'v':1,'src':'DigitalKhatt Old Madina (OFL 1.1), page text and line rules: DigitalKhatt (MIT)','w':18200,'g':paths,'p':pages}
s=json.dumps(o,separators=(',',':'));open('mushaf.json','w').write(s)
print('used',len(order),'aya',len(aya),'json',len(s),'deflated',len(zlib.compress(s.encode(),9)),'raw',len(raw))
sj=sum(1 for p in pages for l in p[0] if len(l)>6);print('sajda lines',sj)
