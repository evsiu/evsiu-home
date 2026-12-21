// Each tile icon: back = the rear glass pieces, front = the main piece. Drawn in a 1000 x 600 tile, art about 340 high round (500,300).
const {PI,cos,sin}=Math;
const P=(r,a)=>[(500+r*cos(a)).toFixed(1),(300+r*sin(a)).toFixed(1)].join(' ');
function gear(n,ro,ri,hole,tw=.5){let d='';const s=2*PI/n;for(let i=0;i<n;i++){const a=i*s-PI/2;const w=s*tw/2;
 d+=(i?'L':'M')+P(ri,a-w*1.35)+`L${P(ro,a-w*.82)}A${ro} ${ro} 0 0 1 ${P(ro,a+w*.82)}L${P(ri,a+w*1.35)}A${ri} ${ri} 0 0 1 ${P(ri,a+s-w*1.35)}`}
 d+='Z';if(hole)d+=`M${500+hole} 300A${hole} ${hole} 0 1 0 ${500-hole} 300A${hole} ${hole} 0 1 0 ${500+hole} 300Z`;return d}
const path=(d,x='')=>`<path fill-rule="evenodd" stroke-linejoin="round" d="${d}" ${x}/>`;
const rr=(x,y,w,h,r)=>`M${x+r} ${y}h${w-2*r}a${r} ${r} 0 0 1 ${r} ${r}v${h-2*r}a${r} ${r} 0 0 1 ${-r} ${r}h${-(w-2*r)}a${r} ${r} 0 0 1 ${-r} ${-r}v${-(h-2*r)}a${r} ${r} 0 0 1 ${r} ${-r}z`;
const ci=(x,y,r)=>`M${x+r} ${y}a${r} ${r} 0 1 0 ${-2*r} 0a${r} ${r} 0 1 0 ${2*r} 0z`;
const line=(d,w)=>`<path d="${d}" fill="none" stroke="url(#solid)" stroke-width="${w}" stroke-linecap="round" stroke-linejoin="round"/>`;
const gl=(...s)=>`<g class="glass">${s.join('')}</g>`, so=(...s)=>`<g class="solid">${s.join('')}</g>`;
const T=(k,c1,c2,back,front,defs='')=>({k,c1,c2,back,front,defs});
module.exports=[
T('settings','#A9AFBC','#4B505D',gl(path(gear(12,182,150,0,.52))),so(path(gear(8,126,96,44,.5)))),
T('files','#5CC1FF','#0F63D6',gl(path('M322 200a26 26 0 0 1 26-26h92a30 30 0 0 1 22 10l22 24h168a26 26 0 0 1 26 26v170H322z'),path(rr(352,190,296,170,18))),so(path(rr(310,262,380,196,34)))),
T('music','#FF7A9C','#D01F55',gl(path(ci(500,300,176))),so(path('M448 214q0-15 15-19l116-29q19-4 19 15v171a50 42 0 1 1-34-40v-88l-82 21v125a50 42 0 1 1-34-40z'))),
T('video','#A98BFF','#4A22C4',gl(path(rr(328,156,344,62,20),'transform="rotate(-9 334 214)"')),so(path(rr(326,224,348,222,34)+'M465 283v106q0 13 11 7l92-53q10-6 0-13l-92-54q-11-6-11 7z'))),
T('photos','#FFC24D','#EC5A2A',gl(path(rr(356,150,280,220,32),'transform="rotate(9 500 260)"')),so(path(rr(326,208,328,244,36)+ci(410,284,30)+'M362 414l66-72q12-12 24 0l32 34 66-78q12-13 24 0l66 76v24q0 16-16 16z'))),
T('browser','#63DBFF','#1360D8',gl(path(ci(500,300,180))),so(path(ci(500,300,134)+'M560 230q9-4 5 6l-36 86q-3 7-10 10l-80 36q-9 4-5-6l36-86q3-7 10-10z')+'',`<circle cx="500" cy="300" r="15" fill="url(#solid)"/>`)),
T('store','#6BE59A','#0E8547',gl(path('M426 246v-26a74 74 0 0 1 148 0v26h-36v-26a38 38 0 0 0-76 0v26z')),so(path('M366 226h268q22 0 25 22l22 172q4 34-30 34H349q-34 0-30-34l22-172q3-22 25-22zM428 282a18 18 0 0 0-18 18a90 90 0 0 0 180 0a18 18 0 0 0-36 0a54 54 0 0 1-108 0a18 18 0 0 0-18-18z'))),
T('update','#5FE0CB','#0A7A6D',gl(path(ci(500,300,180))),so(path('M480 200q0-20 20-20t20 20v118l34-34q14-13 28 0t0 28l-68 68q-14 14-28 0l-68-68q-14-15 0-28t28 0l34 34z'),`<path d="M392 404q108 52 216 0" fill="none" stroke="url(#solid)" stroke-width="36" stroke-linecap="round"/>`)),
T('home','#8CA6FF','#2B3FC4',gl(path('M476 146q24-20 48 0l170 142q18 16 4 34t-34 4L500 190 336 326q-20 14-34-4t4-34z')),so(path('M500 226l134 111v89q0 28-28 28h-62v-78q0-18-18-18h-52q-18 0-18 18v78h-62q-28 0-28-28v-89z'))),
T('cast','#7DB6FF','#1E4FCB',gl(path(rr(318,158,364,250,38))),so(`<circle cx="372" cy="430" r="30" fill="url(#solid)"/>`,line('M362 330a110 110 0 0 1 110 110',34),line('M362 252a188 188 0 0 1 188 188',34))),
T('remote','#98A1B8','#343B4E',gl(path(rr(384,136,232,328,62))),so(path(rr(428,150,144,300,58)+ci(500,232,46)+rr(464,304,28,28,14)+rr(508,304,28,28,14)+rr(464,350,28,56,14)+rr(508,350,28,56,14)),`<circle cx="500" cy="232" r="22" fill="url(#solid)"/>`)),
T('disc','#7F8CFF','#2A2396',gl(path(ci(500,300,182)+ci(500,300,122))),so(path(ci(500,300,142)+ci(500,300,30)),`<path d="M500 300L600 199A142 142 0 0 1 640 276Z" fill="#7FE9FF" fill-opacity=".55"/><path d="M500 300L400 401A142 142 0 0 1 360 324Z" fill="#FF9BE4" fill-opacity=".55"/><circle cx="500" cy="300" r="46" fill="#4A46C8"/><circle cx="500" cy="300" r="22" fill="#fff"/>`)),
T('network','#5BDDE8','#0B6C7E',gl(path('M308 262a270 270 0 0 1 384 0q14 15 0 30t-30 0a228 228 0 0 0-324 0q-15 14-30 0t0-30z')),so(path('M374 328a178 178 0 0 1 252 0q14 15 0 30t-30 0a136 136 0 0 0-192 0q-15 14-30 0t0-30z'),`<circle cx="500" cy="424" r="36" fill="url(#solid)"/>`)),
T('clock','#8A90A6','#23263A',gl(path(ci(500,300,184))),so(path(ci(500,300,144)+'M486 210q0-14 14-14t14 14v84l58 35q12 8 5 20t-20 5l-64-38q-7-5-7-13z'))),
T('calendar','#FF9C80','#D2342B',gl(path(rr(366,136,268,120,34))),so(path(rr(332,190,336,266,42)+[0,1,2,3].map(i=>rr(372+i*70,282,46,46,14)).join('')+[0,1,2].map(i=>rr(372+i*70,358,46,46,14)).join('')))),
T('calculator','#FFC061','#C4600F',gl(path(rr(400,126,248,316,46),'transform="rotate(8 500 300)"')),so(path(rr(372,142,256,320,46)+rr(406,176,188,66,18)+[0,1,2].map(r=>[0,1,2].map(c=>rr(406+c*69,268+r*56,50,40,14)).join('')).join('')))),
T('download','#66D8F7','#0C6A9C',gl(path('M404 426a84 84 0 0 1-14-166 116 116 0 0 1 222-26 98 98 0 0 1 0 192z')),so(path('M478 262q0-22 22-22t22 22v106l30-30q16-15 31 0t0 31l-67 67q-16 15-32 0l-67-67q-16-16 0-31t31 0l30 30z'))),
T('game','#C48CFF','#5320B4',gl(path('M392 176h216q60 0 78 60l26 100H288l26-100q18-60 78-60z')),so(path('M392 212h216q58 0 74 56l30 112q14 62-36 72-32 6-56-24l-34-44H414l-34 44q-24 30-56 24-50-10-36-72l30-112q16-56 74-56zM394 262v26h-26q-15 0-15 15t15 15h26v26q0 15 15 15t15-15v-26h26q15 0 15-15t-15-15h-26v-26q0-15-15-15t-15 15z'+ci(568,322,19)+ci(614,282,19)))),
T('camera','#A5ACBA','#3A3F4D',gl(path('M418 214l22-46q8-16 26-16h68q18 0 26 16l22 46z')),so(path(rr(312,200,376,250,52)+ci(500,326,86)+ci(628,250,14)),`<circle cx="500" cy="326" r="56" fill="url(#solid)"/><circle cx="482" cy="306" r="15" fill="#8A93A6"/>`)),
T('weather','#74CBFF','#1D63D0',`<g filter="url(#sh)"><circle cx="586" cy="224" r="92" fill="url(#sun)"/></g>`,so(path('M392 444a82 82 0 0 1-12-163 112 112 0 0 1 214-24 94 94 0 0 1 4 187z'))),
T('search','#A9AFBC','#454A58',gl(path(ci(474,274,132))),so(path(ci(474,274,132)+ci(474,274,92)),line('M574 374l72 72',46))),
T('tv','#FF9478','#B81F3E',gl(path(rr(276,150,448,282,62))),so(path(rr(304,176,392,232,40)+rr(330,202,340,180,20)),`<path d="M330 222a20 20 0 0 1 20-20h300a20 20 0 0 1 20 20v140a20 20 0 0 1-20 20H350a20 20 0 0 1-20-20z" fill="#fff" fill-opacity=".28"/>`,path('M470 246v92q0 12 10 6l78-46q9-6 0-12l-78-46q-10-6-10 6z'),path(rr(430,428,140,26,13)))),
];
const wrap=(t,which,W=1000)=>`<svg xmlns="http://www.w3.org/2000/svg" width="${W}" height="${W*.6}" viewBox="0 0 1000 600"><defs>
<linearGradient id="solid" gradientUnits="userSpaceOnUse" x1="0" y1="140" x2="0" y2="460"><stop offset="0" stop-color="#fff"/><stop offset=".45" stop-color="#fff"/><stop offset="1" stop-color="${mix(t.c1,'#ffffff',.72)}"/></linearGradient>
<linearGradient id="gl" gradientUnits="userSpaceOnUse" x1="380" y1="120" x2="560" y2="480"><stop offset="0" stop-color="#fff" stop-opacity=".62"/><stop offset="1" stop-color="#fff" stop-opacity=".2"/></linearGradient>
<linearGradient id="rim" gradientUnits="userSpaceOnUse" x1="380" y1="120" x2="600" y2="480"><stop offset="0" stop-color="#fff" stop-opacity=".95"/><stop offset=".45" stop-color="#fff" stop-opacity=".12"/><stop offset="1" stop-color="#fff" stop-opacity=".55"/></linearGradient>
<linearGradient id="sun" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#FFE98A"/><stop offset="1" stop-color="#FFB01F"/></linearGradient>
<linearGradient id="bg" x1="0" y1="0" x2=".25" y2="1"><stop offset="0" stop-color="${t.c1}"/><stop offset="1" stop-color="${t.c2}"/></linearGradient>
<radialGradient id="lt" gradientUnits="userSpaceOnUse" cx="350" cy="-120" r="850"><stop offset="0" stop-color="#fff" stop-opacity=".34"/><stop offset=".5" stop-color="#fff" stop-opacity=".08"/><stop offset="1" stop-color="#fff" stop-opacity="0"/></radialGradient>
<filter id="sh" x="-20%" y="-20%" width="140%" height="150%"><feDropShadow dx="0" dy="12" stdDeviation="14" flood-color="${mix(t.c2,'#000000',.55)}" flood-opacity=".42"/></filter>
<filter id="sf" x="-20%" y="-20%" width="140%" height="150%"><feGaussianBlur in="SourceAlpha" stdDeviation="2.5" result="b"/><feOffset in="b" dy="4" result="o"/><feComposite in="SourceAlpha" in2="o" operator="out" result="e"/><feFlood flood-color="#fff"/><feComposite in2="e" operator="in" result="hi"/><feOffset in="b" dy="-5" result="o2"/><feComposite in="SourceAlpha" in2="o2" operator="out" result="e2"/><feFlood flood-color="${t.c2}" flood-opacity=".38"/><feComposite in2="e2" operator="in" result="lo"/><feMerge result="m"><feMergeNode in="SourceGraphic"/><feMergeNode in="lo"/><feMergeNode in="hi"/></feMerge><feDropShadow in="m" dx="0" dy="14" stdDeviation="15" flood-color="${mix(t.c2,'#000000',.6)}" flood-opacity=".5"/></filter>
</defs><style>.glass{fill:url(#gl);stroke:url(#rim);stroke-width:4;filter:url(#sh)}.solid{fill:url(#solid);filter:url(#sf)}</style>
${which!='f'?`<rect width="1000" height="600" fill="url(#bg)"/><rect width="1000" height="600" fill="url(#lt)"/>${t.back}`:''}${which!='b'?t.front:''}</svg>`;
function mix(a,b,k){const h=x=>[1,3,5].map(i=>parseInt(x.slice(i,i+2),16));const A=h(a),B=h(b);return '#'+A.map((v,i)=>Math.round(v*(1-k)+B[i]*k).toString(16).padStart(2,'0')).join('')}
module.exports.wrap=wrap;
