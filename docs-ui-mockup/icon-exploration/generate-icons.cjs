const fs = require('node:fs');
const path = require('node:path');
const sharp = require('sharp');
const out = __dirname;
const colors = { paper: '#F8F4EB', ink: '#23366D', yellow: '#E5BC68', themePaper: '#E1E6F3', themeInk: '#35467A' };
const point = (cx,cy,r,a) => [cx+r*Math.cos(a*Math.PI/180),cy+r*Math.sin(a*Math.PI/180)];
const format = p => p.map(n=>Number(n.toFixed(3))).join(' ');
const mix = (a,b,t) => a.map((v,i)=>v+(b[i]-v)*t);
function split(c,t) {
  const a=mix(c[0],c[1],t),b=mix(c[1],c[2],t),d=mix(c[2],c[3],t);
  const e=mix(a,b,t),f=mix(b,d,t),g=mix(e,f,t);
  return [[c[0],a,e,g],[g,f,d,c[3]]];
}
const command = c => `C ${format(c[1])} ${format(c[2])} ${format(c[3])}`;
function petals(cx,cy,angles,lengths,widths,inner=11) {
  return angles.map((a,i)=>{
    const prev=i ? angles[i-1] : angles.at(-1)-360;
    const next=i===angles.length-1 ? angles[0]+360 : angles[i+1];
    const start=point(cx,cy,inner,(prev+a)/2),end=point(cx,cy,inner,(a+next)/2);
    const theta=a*Math.PI/180,u=[Math.cos(theta),Math.sin(theta)],v=[-u[1],u[0]];
    const p=(r,w)=>[cx+u[0]*r+v[0]*w,cy+u[1]*r+v[1]*w];
    const r=lengths[i],w=widths[i];
    return [[start,p(r*.72,-w),p(r,-w*.86),p(r,0)],[p(r,0),p(r,w*.86),p(r*.72,w),end]];
  });
}
function outline(lobes,broken=-1) {
  if (broken<0) return `M ${format(lobes[0][0][0])} `+lobes.flat().map(command).join(' ')+' Z';
  const second=split(lobes[broken][1],.36)[1];
  let result=`M ${format(second[0])} ${command(second)} `;
  for(let j=1;j<lobes.length;j++) result+=lobes[(broken+j)%lobes.length].map(command).join(' ')+' ';
  return result+command(split(lobes[broken][0],.64)[0]);
}
const line1=outline(petals(53,53,[-106,-43,19,82,146,204],[33,29,34,27,30,31],[10.3,10.8,11.2,10.2,10.8,11.1]),1);
const line2=`M 31 87 C 43 82 53 70 57 59 C 74 72 88 62 82 51 C 78 43 65 47 59 52 C 78 39 81 23 68 23 C 56 23 54 39 55 47 C 57 29 47 16 37 24 C 27 33 39 45 48 50 C 30 36 17 45 23 57 C 28 67 43 59 49 54 C 34 64 38 80 49 78 C 61 76 61 64 57 59`;
const line3=outline(petals(51,50,[-99,-26,42,117,186],[33,32,29,34,29],[13.8,13.6,13.6,14.2,13.5],12));
const line4=outline(petals(90,78,[-150,-94,-35,26,86,145],[60,61,62,58,61,60],[20,20,20,20,20,20],16));
const designs=[
  {id:'01-monoline',name:'粗单线勾勒',description:'六片花瓣，一处留白。',line:line1,center:[53,53,4.2],width:6.5},
  {id:'02-one-line',name:'一笔画',description:'五瓣与短茎，一线相连。',line:line2,width:6.5},
  {id:'03-offset-print',name:'粗线与错位色块',description:'五瓣轮廓，暖黄偏印。',line:line3,center:[51,50,4],disk:[61,60,20.5],width:6.5},
  {id:'04-close-crop',name:'局部特写',description:'花从一侧伸入，大胆裁切。',line:line4,center:[90,78,5],width:6.8},
];
function svg(d,variant) {
 const bg=variant==='inverse'?colors.ink:variant==='mono'?colors.themePaper:colors.paper;
 const ink=variant==='inverse'?colors.paper:variant==='mono'?colors.themeInk:colors.ink;
 return `<svg xmlns="http://www.w3.org/2000/svg" width="108" height="108" viewBox="0 0 108 108" role="img" aria-label="Aster · ${d.name}">\n<title>Aster · ${d.name}</title>\n<rect width="108" height="108" fill="${bg}"/>\n${d.disk&&variant!=='mono'?`<circle cx="${d.disk[0]}" cy="${d.disk[1]}" r="${d.disk[2]}" fill="${colors.yellow}"/>\n`:''}<path d="${d.line}" fill="none" stroke="${ink}" stroke-width="${d.width}" stroke-linecap="round" stroke-linejoin="round"/>\n${d.center?`<circle cx="${d.center[0]}" cy="${d.center[1]}" r="${d.center[2]}" fill="${ink}"/>\n`:''}</svg>\n`;
}
(async()=>{
 for(const d of designs) {
  for(const variant of ['paper','inverse','mono']) {
   const suffix=variant==='paper'?'':`-${variant}`;
   const source=svg(d,variant);
   fs.writeFileSync(path.join(out,d.id+suffix+'.svg'),source);
   if(variant!=='mono') await sharp(Buffer.from(source)).resize(1024,1024).png().toFile(path.join(out,d.id+suffix+'.png'));
  }
 }
 fs.writeFileSync(path.join(out,'designs.json'),JSON.stringify(designs.map(({id,name,description})=>({id,name,description})),null,2)+'\n');
 console.log('Created four vector directions, inverse colorways, monochrome previews and 1024 px PNGs.');
})().catch(e=>{console.error(e);process.exitCode=1;});
