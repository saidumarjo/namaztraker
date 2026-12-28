# Word times of Husary's recitation (quran-align, CC BY 4.0) in a small file: for every ayah the starts of its words
# and the end of the last one, each as the difference from the one before, in 1/100 s. "-" = the word was not found
# alone; "/n" = a pause follows, the word itself lasts n.
import json,re,sys
src,text,out,lens=sys.argv[1:5]
T=json.load(open(text));D={(a['surah'],a['ayah']):a['segments'] for a in json.load(open(src))}
def words(x):
    o=[]
    for w in x.split(' '):
        if re.search('[\u0621-\u064a\u0671\u06cc]',w) or not o:o.append(w)
        else:o[-1]+=' '+w
    return o
meta=json.load(open(lens));v=0;R=[];st=dict(words=0,miss=0,over=0,back=0,gap=0)
for s in range(1,115):
    for a in range(1,meta[s-1]+1):
        n=len(words(T[v]));S=[None]*n;Y=[0]*n;E=0;seg=sorted(D.get((s,a),[]),key=lambda x:x[2]);prev=None
        for i,j,x,y in seg:
            if j>n:st['over']+=1;continue
            S[i]=x;Y[j-1]=y;E=max(E,y)
            prev=y
        last=0;o=[]
        for i,x in enumerate(S):
            if x is None or x<last*10:
                o.append('-');st['miss' if x is None else 'back']+=1;continue
            c=round(x/10);nx=next((z for z in S[i+1:] if z is not None),None);cut='';
            if nx is not None and Y[i] and nx-Y[i]>250:cut='/'+str(round((Y[i]-x)/10));st['gap']+=1
            o.append(str(c-last)+cut);last=c
        o.append(str(round(E/10)-last));st['words']+=n;R.append(' '.join(o));v+=1
json.dump({'src':'quran-align, CC BY 4.0','r':'Husary_64kbps','t':R},open(out,'w'),separators=(',',':'))
print(st,v)
