# Nature sounds made from noise and small tones; every loop closes on itself without a seam.
import numpy as np,sys,wave
from scipy.signal import butter,sosfilt
fs=44100;hop=1024;fr=4096;NF=2064;N=hop*NF;T=N/fs
f=np.fft.rfftfreq(fr,1/fs);tt=np.arange(NF)*hop/fs
def per(rng,fmax,a=1.0,n=NF,lo=0.,hi=1.):
    "smooth random curve that repeats with the loop"
    K=max(2,int(fmax*T));t=np.arange(n)/n;x=np.zeros(n)
    for k in range(1,K+1):x+=rng.normal()*k**-a*np.cos(2*np.pi*(k*t+rng.random()))
    p,q=np.percentile(x,[2,98]);return lo+(hi-lo)*np.clip((x-p)/(q-p),0,1)
def noise(rng,E):
    "white noise given a spectrum that changes in time: E[frame, frequency]"
    x=rng.normal(size=N);w=np.hanning(fr+1)[:-1];o=np.zeros(N)
    for i in range(NF):
        ix=(np.arange(fr)+i*hop)%N;o[ix]+=np.fft.irfft(np.fft.rfft(x[ix]*w)*(E[i] if E.ndim==2 else E))*w
    return o/1.5
def st(rng,E,c=.25):
    m=noise(rng,E);return np.stack([(1-c)*noise(rng,E)+c*m for _ in range(2)])
hp=lambda c,n=2:1/np.sqrt(1+(c/np.maximum(f,1))**(2*n));lp=lambda c,n=2:1/np.sqrt(1+(f/c)**(2*n))
bump=lambda c,q:np.exp(-.5*(np.log2(np.maximum(f,1)/c)/q)**2)
def put(o,w,at,pan,g):
    ix=(int(at)+np.arange(len(w)))%N;l=np.cos((pan+1)*np.pi/4);r=np.sin((pan+1)*np.pi/4);o[0,ix]+=w*g*l;o[1,ix]+=w*g*r
def bubble(rng,f0,d,rise):
    n=int(fs*d*5);t=np.arange(n)/fs;s=np.sin(2*np.pi*(f0*t+.5*f0*rise*t*t)+rng.random()*6.28)*np.exp(-t/d);a=min(n,int(fs*.0012));s[:a]*=np.linspace(0,1,a);return s
nrm=lambda o:o/np.sqrt((o**2).mean())
def drops(rng,rate,f1,f2,d1,d2,rise,p=2.2):
    o=np.zeros((2,N))
    for at in rng.random(int(rate*T))*N:
        c=np.exp(rng.uniform(np.log(f1),np.log(f2)));g=min(8,rng.pareto(p)+.25);put(o,bubble(rng,c,rng.uniform(d1,d2)*(f1/c)**.3,rng.uniform(0,rise)),at,rng.uniform(-.95,.95),g)
    return o
def rain(rng,lvl=1.):
    m=per(rng,.25,.6,lo=.82,hi=1.12);b=per(rng,.15,.6,lo=0,hi=1)
    E=(hp(240,1)*lp(6500,1)*(np.maximum(f,60)/1000)**-.5)[None]*m[:,None]*(1+.35*b[:,None]*bump(4500,1.1)[None])
    return .72*nrm(st(rng,E))+.50*nrm(drops(rng,260,1500,6200,.0018,.007,6,2.4))+.34*nrm(drops(rng,22,480,1600,.007,.018,9,2.8))
def wind(rng):
    g=per(rng,.22,.7,lo=.12,hi=1)**1.5;E=np.zeros((NF,len(f)))
    for c,q,a in((260,.42,1.),(480,.33,.75),(820,.28,.42),(1500,.5,.12)):
        cc=c*2**per(rng,.3,.8,lo=-.35,hi=.45)*(1+.35*g);A=a*(.25+per(rng,.5,.7))*(.15+g)
        E+=A[:,None]*np.exp(-.5*(np.log2(np.maximum(f,1)[None]/cc[:,None])/q)**2)
    E+=(.55*(.3+g))[:,None]*(lp(120,2)*hp(35,2))[None];E+=(.02*g**2)[:,None]*(bump(4000,1.))[None];return nrm(st(rng,E,.45))
def sea(rng):
    E=np.zeros((2,NF,len(f)));E+=(.10*hp(60,1)*lp(500,1))[None,None]
    at=np.cumsum(np.r_[0,rng.uniform(.8,1.2,5)]);at=at/at[-1]*T;at=at[:-1]
    for k,a in enumerate(at):
        s=rng.uniform(.75,1.1);pan=rng.uniform(-.5,.5);d=((tt-a+T*.5)%T)-T*.5
        up=np.where(d<0,np.exp(d/2.1),np.exp(-d/2.6));wash=np.where(d>0,(1-np.exp(-d/.5))*np.exp(-d/3.6),0);cr=np.where(d<0,np.exp(d/.55),np.exp(-d/1.1))
        e=s*(.75*up[:,None]*(hp(70,1)*lp(650,1))[None]+.80*cr[:,None]*(hp(150,1)*lp(2100,1))[None]+.42*wash[:,None]*(hp(700,1)*lp(5200,1)*(np.maximum(f,100)/2000)**-.45)[None])
        E[0]+=e*np.cos((pan+1)*np.pi/4)*1.41;E[1]+=e*np.sin((pan+1)*np.pi/4)*1.41
    m=noise(rng,E.mean(0));o=np.stack([.75*noise(rng,E[i])+.35*m for i in(0,1)]);return nrm(o)
def fire(rng):
    fl=per(rng,5,.45,lo=.45,hi=1);E=fl[:,None]*(hp(45,2)*lp(260,1))[None]+(.055*per(rng,2,.5,lo=.4,hi=1))[:,None]*(hp(900,1)*lp(6500,1))[None]
    o=nrm(st(rng,E,.6));c=np.zeros((2,N));act=per(rng,.5,.5,lo=.05,hi=1)
    n=0
    while n<int(15*T):
        a=rng.random()
        if rng.random()>act[int(a*NF)]**1.3:continue
        n+=1;pan=rng.normal()*.35
        for j in range(1+rng.geometric(.55)):
            d=rng.uniform(.0006,.0045);L=int(fs*d*7);t=np.arange(L)/fs;fc=np.exp(rng.uniform(np.log(900),np.log(5200)));w=(rng.normal(size=L)*.7+1.3*np.sin(2*np.pi*fc*t))*np.exp(-t/d)
            put(c,w,a*N+j*fs*rng.uniform(.004,.05),np.clip(pan,-.9,.9),min(5.5,rng.pareto(1.9)+.2))
    for a in rng.random(9):# a log settling
        L=int(fs*.09);t=np.arange(L)/fs;put(c,np.sin(2*np.pi*rng.uniform(120,260)*t)*np.exp(-t/.016)+.5*rng.normal(size=L)*np.exp(-t/.006),a*N,rng.uniform(-.4,.4),5)
    s=butter(2,[250,9000],'band',fs=fs,output='sos');c=sosfilt(s,np.concatenate([c,c],1))[:,N:];return .50*o+.62*nrm(c)
def river(rng):
    E=(hp(220,1)*lp(2600,1)*(np.maximum(f,60)/800)**-.25)[None]*per(rng,.8,.5,lo=.8,hi=1.15)[:,None]
    return .62*nrm(st(rng,E))+.62*nrm(drops(rng,230,380,2300,.007,.030,7,2.6))+.20*nrm(drops(rng,26,230,600,.02,.05,5,3))
def thunder(rng,o,at,g):
    n=int(fs*11);t=np.arange(n)/fs;x=rng.normal(size=(2,n));x=.6*x+.55*x.mean(0)
    e=np.zeros(n)
    for k in range(rng.integers(6,10)):
        a=rng.uniform(0,4.8)*(k>0);e+=rng.uniform(.35,1)*(1 if k else 1.)*np.exp(-a/4)*np.where(t>a,(1-np.exp(-(t-a)/.09))*np.exp(-(t-a)/rng.uniform(.5,1.7)),0)
    lo=sosfilt(butter(2,[28,110],'band',fs=fs,output='sos'),x);mi=sosfilt(butter(2,[110,620],'band',fs=fs,output='sos'),x);cr=sosfilt(butter(1,[350,1700],'band',fs=fs,output='sos'),x)
    w=(1.6*lo+2.6*mi*np.exp(-t/3.4)+.55*cr*np.exp(-t/.9))*e*np.minimum(1,(11-t)/3).clip(0)
    ix=(int(at*N)+np.arange(n))%N;o[:,ix]+=w*g
def storm(rng):
    o=np.zeros((2,N));
    for a,g in((.07,1.),(.40,.62),(.70,.85)):thunder(rng,o,a,g)
    return .50*rain(rng)+4.2*o/np.abs(o).max()
def cricket(rng):
    o=np.zeros((2,N));B=.045*nrm(st(rng,(hp(120,1)*lp(700,1)),.3))+.018*nrm(st(rng,bump(5200,.5),.2))
    for i in range(12):
        fc=rng.uniform(3500,4300);cnt=int(round(T/rng.uniform(.55,.95)));per_=N/cnt;pn=int(rng.integers(3,5));gap=rng.uniform(.028,.036);pan=rng.uniform(-.95,.95);g=.6*.86**i;ph=rng.random()*N;on=per(rng,.08,.3,cnt,lo=-.6,hi=1.4).clip(0,1)
        L=int(fs*.021);t=np.arange(L)/fs;env=np.sin(np.pi*np.linspace(0,1,L))**1.6
        for k in range(cnt):
            if on[k]<=0:continue
            for j in range(pn):
                fj=fc*(1+.004*rng.normal());w=(np.sin(2*np.pi*(fj*t-fj*.35*t*t))+.10*np.sin(4*np.pi*fj*t))*env;put(o,w,ph+k*per_+rng.normal()*fs*.006+j*gap*fs,pan,g*on[k]*(.55+.15*j))
    s=butter(1,3000/(1),'high',fs=fs,output='sos');return .20*nrm(o)+B*4.5
S=dict(boron=(rain,1),shamol=(wind,2),mavj=(sea,3),otash=(fire,4),daryo=(river,5),rad=(storm,6),chirchirak=(cricket,7))
for k in(sys.argv[1:] or S):
    fn,sd=S[k];o=fn(np.random.default_rng(sd*101));o=o-o.mean(1,keepdims=True);o=o/np.sqrt((o**2).mean())*.09
    pk=.80;o=np.where(np.abs(o)>.5,np.sign(o)*(.5+(pk-.5)*np.tanh((np.abs(o)-.5)/(pk-.5))),o)
    d=(o.T*32767).astype('<i2');w=wave.open(k+'.wav','wb');w.setnchannels(2);w.setsampwidth(2);w.setframerate(fs);w.writeframes(d.tobytes());w.close()
    j=np.abs(np.diff(np.r_[o[0,-3:],o[0,:3]])).max();print(k,'sec %.1f'%(o.shape[1]/fs),'peak %.2f'%np.abs(o).max(),'crest %.1f'%(np.abs(o).max()/.09),'step at seam %.4f typical %.4f'%(j,np.percentile(np.abs(np.diff(o[0])),99)))
