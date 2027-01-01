#version 300 es
precision highp float;
out vec4 O;uniform vec2 R,T;uniform int M;uniform vec4 CAM;/* x pitch, y yaw, z zoom, w roll */uniform vec2 CEN;
#define PI 3.14159265
float smin(float a,float b,float k){float h=max(k-abs(a-b),0.)/k;return min(a,b)-h*h*h*k/6.;}
float smax(float a,float b,float k){return -smin(-a,-b,k);}
mat2 rot(float a){float c=cos(a),s=sin(a);return mat2(c,-s,s,c);}
float cap(vec3 p,vec3 a,vec3 b,float r){vec3 q=p-a,d=b-a;float h=clamp(dot(q,d)/dot(d,d),0.,1.);return length(q-d*h)-r;}
float rc(vec3 p,vec3 a,vec3 b,float r1,float r2){vec3 ba=b-a;float l2=dot(ba,ba),rr=r1-r2,a2=l2-rr*rr,il2=1./l2;vec3 pa=p-a;float y=dot(pa,ba),z=y-l2;vec3 xv=pa*l2-ba*y;float x2=dot(xv,xv),y2=y*y*l2,z2=z*z*l2,k=sign(rr)*rr*rr*x2;
 if(sign(z)*a2*z2>k)return sqrt(x2+z2)*il2-r2;if(sign(y)*a2*y2<k)return sqrt(x2+y2)*il2-r1;return(sqrt(x2*a2*il2)+y*rr)*il2-r1;}
float ell(vec3 p,vec3 r){float k0=length(p/r),k1=length(p/(r*r));return k0*(k0-1.)/k1;}
/* tube along a quadratic curve; returns distance to the axis and the parameter */
vec2 bez(vec3 p,vec3 A,vec3 B,vec3 C){vec3 a=B-A,b=A-2.*B+C,c=a*2.,d=A-p;float kk=1./max(dot(b,b),1e-5),kx=kk*dot(a,b),ky=kk*(2.*dot(a,a)+dot(d,b))/3.,kz=kk*dot(d,a);float pp=ky-kx*kx,p3=pp*pp*pp,q=kx*(2.*kx*kx-3.*ky)+kz,h=q*q+4.*p3;
 if(h>=0.){h=sqrt(h);vec2 x=(vec2(h,-h)-q)/2.,uv=sign(x)*pow(abs(x),vec2(1./3.));float t=clamp(uv.x+uv.y-kx,0.,1.);return vec2(length(d+(c+b*t)*t),t);}
 float z=sqrt(-pp),v=acos(q/(pp*z*2.))/3.,m=cos(v),n=sin(v)*1.732050808;vec2 t=clamp(vec2(m+m,-n-m)*z-kx,0.,1.);vec3 q1=d+(c+b*t.x)*t.x,q2=d+(c+b*t.y)*t.y;float d1=dot(q1,q1),d2=dot(q2,q2);return d1<d2?vec2(sqrt(d1),t.x):vec2(sqrt(d2),t.y);}
float h31(vec3 p){p=fract(p*.1031);p+=dot(p,p.zyx+31.32);return fract((p.x+p.y)*p.z);}
float ns(vec3 p){vec3 i=floor(p),f=fract(p);f=f*f*(3.-2.*f);return mix(mix(mix(h31(i),h31(i+vec3(1,0,0)),f.x),mix(h31(i+vec3(0,1,0)),h31(i+vec3(1,1,0)),f.x),f.y),mix(mix(h31(i+vec3(0,0,1)),h31(i+vec3(1,0,1)),f.x),mix(h31(i+vec3(0,1,1)),h31(i+vec3(1,1,1)),f.x),f.y),f.z);}
float fb(vec3 p){return ns(p)*.5+ns(p*2.1+3.)*.27+ns(p*4.3+7.)*.14;}
float sg(vec2 p,vec2 a,vec2 b){vec2 q=p-a,d=b-a;return length(q-d*clamp(dot(q,d)/dot(d,d),0.,1.));}
float q2(vec2 p,vec2 a,vec2 b,vec2 c){return bez(vec3(p,0),vec3(a,0),vec3(b,0),vec3(c,0)).x;}

/* ---- the heart ---- */
float br(vec2 p,vec2 a,vec2 b,vec2 c,float w){vec2 q=bez(vec3(p,0),vec3(a,0),vec3(b,0),vec3(c,0));return q.x-w*mix(1.,.25,q.y);}
float vess(vec2 p){/* branches of the vessels on the front */
 float d=br(p,vec2(.11,.50),vec2(.17,.02),vec2(.36,-.80),.026);
 d=smin(d,br(p,vec2(.145,.20),vec2(.36,.14),vec2(.54,-.16),.018),.02);d=min(d,br(p,vec2(.36,.08),vec2(.48,.12),vec2(.60,.08),.010));
 d=smin(d,br(p,vec2(.18,-.10),vec2(.37,-.16),vec2(.48,-.44),.016),.02);d=smin(d,br(p,vec2(.16,.04),vec2(.03,-.08),vec2(-.05,-.36),.015),.02);
 d=smin(d,br(p,vec2(.245,-.34),vec2(.13,-.44),vec2(.10,-.64),.012),.02);
 d=min(d,br(p,vec2(-.10,.47),vec2(-.52,.30),vec2(-.47,-.16),.024));d=smin(d,br(p,vec2(-.40,.20),vec2(-.22,.04),vec2(-.16,-.30),.015),.02);d=smin(d,br(p,vec2(-.465,-.0),vec2(-.33,-.2),vec2(-.14,-.52),.014),.02);d=min(d,br(p,vec2(-.28,.08),vec2(-.33,-.08),vec2(-.28,-.22),.009));
 return d;}
float heart(vec3 p){
 vec3 q=p;q.z*=1.14;
 float b=rc(q,vec3(-.02,.1,0),vec3(.235,-.63,.04),.58,.25);
 b=smin(b,ell(p-vec3(-.22,-.02,.12),vec3(.45,.56,.43)),.3);
 b=smin(b,ell(p-vec3(.25,.02,.02),vec3(.40,.5,.42)),.2);
 float gr=q2(p.xy,vec2(.08,.5),vec2(.12,.02),vec2(.34,-.8));b+=.03*exp(-gr*gr*190.)*smoothstep(-.1,.2,p.z);
 float av=p.y-.33-.16*p.x*p.x-.1*p.x;b+=.045*exp(-av*av*160.)*smoothstep(-.05,.25,p.z);
 b-=.013*(fb(p*5.)-.45);
 float v=vess(p.xy);if(p.z>0.)b-=.034*smoothstep(.030,-.016,v);
 /* the two upper chambers */
 float a=ell(p-vec3(-.47,.45,.06),vec3(.27,.25,.27));a=smin(a,ell(p-vec3(-.28,.46,.26),vec3(.2,.13,.15)),.12);a-=.012*sin(p.x*26.+p.y*18.)*smoothstep(.15,.3,p.z);
 a=min(a,ell(p-vec3(.47,.46,.06),vec3(.2,.17,.24)));float d=smin(b,a,.07);
 /* the great vessels */
 vec2 t1=bez(p,vec3(-.1,.34,.08),vec3(-.2,1.34,.02),vec3(.22,1.12,-.06)),t2=bez(p,vec3(.22,1.12,-.06),vec3(.52,.98,-.14),vec3(.46,.48,-.2));
 float ao=min(t1.x-mix(.19,.165,t1.y),t2.x-mix(.165,.15,t2.y));
 ao=smin(ao,cap(p,vec3(-.02,1.1,0),vec3(-.06,1.42,-.01),.062),.06);ao=smin(ao,cap(p,vec3(.13,1.12,-.03),vec3(.13,1.45,-.04),.052),.06);ao=smin(ao,cap(p,vec3(.28,1.06,-.06),vec3(.34,1.38,-.08),.056),.06);
 ao=max(ao,-cap(p,vec3(-.055,1.38,-.01),vec3(-.07,1.6,-.01),.042));ao=max(ao,-cap(p,vec3(.13,1.41,-.04),vec3(.13,1.6,-.04),.034));ao=max(ao,-cap(p,vec3(.333,1.345,-.08),vec3(.37,1.55,-.09),.037));
 ao=max(ao,p.y-1.415+.1*abs(p.x-.13));d=smin(d,ao,.05);
 vec2 pt=bez(p,vec3(.06,.36,.34),vec3(.06,.86,.36),vec3(.44,.84,.06));float pu=pt.x-mix(.175,.13,pt.y);
 pu=smin(pu,cap(p,vec3(.4,.84,.08),vec3(.84,.93,-.02),.088),.07);pu=smin(pu,cap(p,vec3(.42,.72,.02),vec3(.82,.68,-.04),.075),.06);
 pu=max(pu,-cap(p,vec3(.79,.92,-.01),vec3(1.1,.98,-.06),.062));pu=max(pu,-cap(p,vec3(.77,.685,-.035),vec3(1.1,.65,-.08),.05));pu=max(pu,dot(p-vec3(.83,.9,0),normalize(vec3(1.,.1,-.1))));d=smin(d,pu,.035);
 float sv=cap(p,vec3(-.47,.5,.0),vec3(-.5,1.3,-.03),.135);sv=max(sv,p.y-1.2+.1*p.x);sv=max(sv,-cap(p,vec3(-.495,1.13,-.03),vec3(-.51,1.5,-.03),.1));d=smin(d,sv,.06);
 d=smin(d,max(cap(p,vec3(-.5,.3,-.12),vec3(-.62,-.24,-.16),.1),-.22-p.y),.05);
 return d;}

/* ---- the ewer ---- */
float ewer(vec3 p){float r=length(p.xz),an=atan(p.z,p.x);
 float b=ell(p-vec3(0,-.18,0),vec3(.56,.5,.56));float fl=abs(sin(an*10.));b-=.02*fl*smoothstep(.42,.1,abs(p.y+.2));
 float nk=rc(p,vec3(0,.2,0),vec3(0,.84,0),.2,.115);b=smin(b,nk,.2);
 b=smin(b,max(length(vec2(r,p.y-1.0))-.2,-(p.y-.86)),.05);/* lid */
 b=min(b,length(vec2(r-.135,p.y-.86))-.036);b=min(b,length(vec2(r-.205,p.y-.3))-.03);b=min(b,length(p-vec3(0,1.25,0))-.055);b=smin(b,cap(p,vec3(0,1.14,0),vec3(0,1.26,0),.022),.03);
 float ft=max(abs(p.y+.72)-.05,r-.31+.25*(p.y+.72));b=smin(b,ft-.01,.07);b=smin(b,cap(p,vec3(0,-.5,0),vec3(0,-.55,0),.2),.06);
 vec2 s1=bez(p,vec3(.4,-.24,0),vec3(.98,-.3,0),vec3(.9,.34,0)),s2=bez(p,vec3(.9,.34,0),vec3(.86,.78,0),vec3(1.16,.9,0));
 float sp=min(s1.x-mix(.15,.075,s1.y),s2.x-mix(.075,.052,s2.y));sp=min(sp,length(p-vec3(.9,.34,0))-.088);sp=max(sp,-cap(p,vec3(1.12,.885,0),vec3(1.4,1.,0),.036));b=smin(b,sp,.05);
 vec2 h1=bez(p,vec3(-.1,.8,0),vec3(-.78,1.02,0),vec3(-.84,.42,0)),h2=bez(p,vec3(-.84,.42,0),vec3(-.88,-.02,0),vec3(-.5,-.12,0));float hd=min(h1.x,h2.x)-.045;hd=min(hd,length(p-vec3(-.79,.66,0))-.07);b=smin(b,hd,.04);
 return b;}
/* ---- the bowl ---- */
float bowl(vec3 p){float r=length(p.xz);vec2 q=vec2(r,p.y);float o=ell(vec3(r,p.y-.1,0),vec3(1.,.5,1.));o=max(o,p.y-.06);float in1=ell(vec3(r,p.y-.13,0),vec3(.955,.46,1.));o=max(o,-in1);o=smin(o,length(vec2(r-.958,p.y-.06))-.02,.01);
 o=smin(o,max(abs(p.y+.4)-.05,abs(r-.36)-.03)-.008,.05);return o;}
const float WY=-.03;
int mat;
float map(vec3 p){if(M<2)return heart(p);if(M==2)return ewer(p)*.9;return bowl(p);}
vec3 nor(vec3 p){vec2 e=vec2(.0012,-.0012);return normalize(e.xyy*map(p+e.xyy)+e.yyx*map(p+e.yyx)+e.yxy*map(p+e.yxy)+e.xxx*map(p+e.xxx));}
float ao(vec3 p,vec3 n){float s=0.,w=1.;for(int i=1;i<7;i++){float h=.03*float(i)+.008*float(i*i);s+=w*max(0.,h-map(p+n*h));w*=.72;}return clamp(1.-1.5*s,0.,1.);}
float sha(vec3 p,vec3 l){float t=.02,r=1.;for(int i=0;i<40;i++){float h=map(p+l*t);r=min(r,9.*h/t);t+=clamp(h,.015,.12);if(r<.005||t>2.5)break;}return clamp(r,0.,1.);}
/* a bright morning room: a big window on the left, a strip on the right, pale floor */
vec3 env(vec3 d,float rg){float s=mix(.03,.5,rg);vec3 c=mix(vec3(.16,.15,.13),vec3(.62,.66,.66),smoothstep(-.5-s,.7+s,d.y));
 float w=smoothstep(.2-s,.34+s*.4,dot(d,normalize(vec3(-.62,.55,.56)))-.45);w*=1.-.65*smoothstep(.03+s*.4,.0,abs(d.x*.55+d.y*.2+.18))*(1.-rg);c+=vec3(1.5,1.42,1.28)*w;
 c+=vec3(.9,.95,1.)*.9*smoothstep(.1+s*.5,.0,abs(d.x-.86))*smoothstep(-.5,.2,d.y);c+=vec3(.5,.42,.3)*smoothstep(.15+s,-.1,abs(d.y+.72))*.5;c*=mix(1.,.42,smoothstep(.16+s*.5,0.,abs(d.y+.08)));return c;}
vec3 envr(vec3 r,vec3 n,float rg){vec3 c=vec3(0);vec3 u=normalize(cross(r,vec3(.3,.9,.2))),v=cross(r,u);for(int i=0;i<8;i++){float a=float(i)*2.4,q=sqrt((float(i)+.5)/8.)*rg*.7;c+=env(normalize(r+u*cos(a)*q+v*sin(a)*q),rg);}return c/8.;}
vec3 shade(vec3 p,vec3 rd){vec3 n=nor(p),L=normalize(vec3(-.55,.75,.62));float A=ao(p,n),S=sha(p+n*.01,L),nl=max(0.,dot(n,L)),fr=pow(1.-max(0.,dot(n,-rd)),5.);vec3 c;
 if(M==0){/* stone */float g=fb(p*9.);n=normalize(n+.10*(vec3(fb(p*13.),fb(p*13.+5.),fb(p*13.+9.))-.45));vec3 r=reflect(rd,n);vec3 b=mix(vec3(.010,.011,.013),vec3(.030,.030,.032),g);float cr=smoothstep(.016,.0,abs(fb(p*3.1+11.)-.46))*smoothstep(.35,.6,ns(p*2.3+4.));b*=1.-.75*cr;
  c=b*(nl*S*2.1+.55*A*(.6+.4*n.y)+.15)+envr(r,n,.38)*(.052+.30*fr)*A*(.5+.5*S);c+=vec3(1.,.96,.9)*pow(max(0.,dot(r,L)),26.)*.32*S;}
 else if(M==1||M==2){float g=fb(p*(M==1?6.:9.));n=normalize(n+(M==1?.055:.03)*(vec3(fb(p*11.),fb(p*11.+5.),fb(p*11.+9.))-.45));vec3 r=reflect(rd,n);
  vec3 F=M==1?vec3(1.,.60,.155):vec3(.95,.60,.27);F=mix(F,vec3(1.,.97,.88),fr*.8);float rg=M==1?.2+.16*g:.24;vec3 e=envr(r,n,rg);
  float cav=mix(.34,1.,A);e=pow(max(e,0.),vec3(1.45))*.92;c=F*e*cav*(.6+.4*S);c+=F*vec3(1.,.9,.7)*nl*S*.22;c+=vec3(1.,.93,.78)*pow(max(0.,dot(r,L)),90.)*1.5*S;c=mix(c*c*vec3(.9,.7,.45)*1.1,c,smoothstep(.0,.55,A));if(M==2)c*=mix(.72,1.,smoothstep(.15,.75,A));}
 else{float r0=length(p.xz),an=atan(p.z,p.x);vec3 b=vec3(.93,.935,.92);bool outs=ell(vec3(r0,p.y-.1,0),vec3(1.,.5,1.))>-.012;
  if(outs){float k=an/(2.*PI)*16.,f=fract(k)-.5;vec2 q=vec2(f*.42,(p.y+.155)*1.02);float pet=1e3;for(int i=0;i<5;i++){float a=-PI*.5+(float(i)-2.)*.55+PI;vec2 z=q-vec2(0,-.055);z=rot(a-PI*.5)*z;z.x-=.055;pet=min(pet,length(z*vec2(.62,1.55))-.026);}
   float m=smoothstep(.006,-.004,pet);m=max(m,smoothstep(.005,-.002,length(q-vec2(0,-.065))-.02));m=max(m,smoothstep(.006,0.,abs(p.y+.035)-.008));m=max(m,smoothstep(.005,0.,abs(p.y+.003)-.003));m=max(m,smoothstep(.006,0.,abs(p.y+.30)-.006));float k2=fract(k+.5)-.5;m=max(m,smoothstep(.006,-.002,length(vec2(k2*.42,(p.y+.11)*1.3))-.017));m*=step(.43,r0)*smoothstep(-.345,-.335,p.y);b=mix(b,vec3(.055,.16,.44),m*.93);}
  vec3 r=reflect(rd,n);c=b*(nl*S*.85+.42*A*(.7+.3*n.y)+.16*A)+envr(r,n,.1)*(.04+.6*fr)*A;}
 return c;}
vec3 aces(vec3 x){return clamp((x*(2.51*x+.03))/(x*(2.43*x+.59)+.14),0.,1.);}
void main(){vec4 acc=vec4(0);for(int k=0;k<9;k++){vec2 o=(vec2(k%3,k/3)+.5)/3.;vec2 u=(gl_FragCoord.xy+T+o-.5*R)/R.y*2./CAM.z+CEN;
  vec3 ro=vec3(u,5.),rd=vec3(0,0,-1);ro.xy*=rot(CAM.w);ro.yz*=rot(CAM.x);rd.yz*=rot(CAM.x);ro.xz*=rot(CAM.y);rd.xz*=rot(CAM.y);
  float t=3.,d;bool hit=false;for(int i=0;i<170;i++){d=map(ro+rd*t);if(d<.0006){hit=true;break;}t+=d*.72;if(t>8.)break;}
  float tw=1e9;if(M==3){tw=(WY-ro.y)/rd.y;vec3 w=ro+rd*tw;if(tw<(hit?t:1e9)&&length(w.xz)<.945){float rr=length(w.xz);vec3 r=reflect(rd,vec3(0,1,0));vec3 dp=mix(vec3(.33,.66,.74),vec3(.62,.83,.86),smoothstep(.25,.95,rr));vec3 c=dp*.86+env(r,.08)*.09;c*=mix(.72,1.,smoothstep(.945,.86,rr))*mix(.9,1.06,smoothstep(.9,-.9,w.z));acc+=vec4(pow(aces(c*1.02),vec3(1./2.2)),1);continue;}}
  if(hit){vec3 c=shade(ro+rd*t,rd);c=pow(aces(c*(M==0?1.5:M==3?1.:1.3)),vec3(1./2.2));acc+=vec4(c,1);}}
 acc/=9.;O=vec4(acc.a>0.?acc.rgb/acc.a:vec3(0),acc.a);}
