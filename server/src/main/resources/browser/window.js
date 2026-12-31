(function(){
var box=document.getElementById('bw-box'),c=document.getElementById('bw'),x=c.getContext('2d'),T='',keys=document.getElementById('bw-keys'),
text=document.getElementById('bw-text'),note=document.getElementById('bw-note'),warn=document.getElementById('bw-warn'),v=0,q=[],busy=false,over=false,typed='';
function H(){return{'X-Trackhop-Window':T}}
function end(s){over=true;if(s===403){note.textContent=note.dataset.taken;c.style.opacity=.4}else location.replace('./')}
function next(){if(over)return;
fetch('browser/next?v='+v,{headers:H(),cache:'no-store',credentials:'same-origin'}).then(function(r){
if(r.status===403||r.status===410)return end(r.status);
if(r.status===204){note.textContent='';return next()}
if(r.status===409)return setTimeout(next,250);
if(!r.ok)throw 0;
return r.arrayBuffer().then(function(b){var u=new Uint8Array(b),n=u.indexOf(10),h=JSON.parse(new TextDecoder().decode(u.subarray(0,n)));
return createImageBitmap(new Blob([u.subarray(n+1)],{type:'image/jpeg'})).then(function(i){
if(c.width!==h.W||c.height!==h.H){c.width=h.W;c.height=h.H}
x.drawImage(i,h.x,h.y);v=h.v;note.textContent='';next()})})
}).catch(function(){if(over)return;note.textContent=note.dataset.lost;setTimeout(next,1500)})}
function flush(){if(busy||over||!q.length)return;busy=true;var some=q.splice(0,300),f=new URLSearchParams();f.set('events',JSON.stringify(some));
fetch('browser/input',{method:'POST',headers:H(),body:f,credentials:'same-origin'}).then(function(r){busy=false;if(r.status===403||r.status===410)end(r.status);else flush()},function(){busy=false;q=some.concat(q);setTimeout(flush,1000)})}
var last=null;
function add(e){q.push(e);flush()}
// A move takes the place of the move before it while that one still waits: never of a press or a release.
function move(e){if(last&&q[q.length-1]===last&&last.m[2]===e.m[2])q[q.length-1]=e;else q.push(e);last=e;flush()}
function at(e){var r=c.getBoundingClientRect();return[Math.round((e.clientX-r.left)*c.width/r.width),Math.round((e.clientY-r.top)*c.height/r.height)]}
var finger=null,moved=0;
c.addEventListener('pointerdown',function(e){e.preventDefault();typed='';text.value='';
if(e.pointerType==='touch'){finger={x:e.clientX,y:e.clientY,l:e.clientY,s:false,p:at(e)};return}
if(e.button!==0)return;try{c.setPointerCapture(e.pointerId)}catch(z){}keys.focus({preventScroll:true});add({m:at(e).concat(1)})});
c.addEventListener('pointermove',function(e){
if(e.pointerType==='touch'){if(!finger)return;if(!finger.s&&Math.abs(e.clientY-finger.y)+Math.abs(e.clientX-finger.x)>10)finger.s=true;
if(finger.s){var n=Math.trunc((finger.l-e.clientY)/28);if(n){finger.l-=n*28;add({w:finger.p.concat(n)})}}return}
var now=Date.now();if(!(e.buttons&1)&&now-moved<70)return;moved=now;move({m:at(e).concat(e.buttons&1)})});
c.addEventListener('pointerup',function(e){
if(e.pointerType==='touch'){if(finger&&!finger.s){add({m:finger.p.concat(0)});q.push({m:finger.p.concat(1)});q.push({m:finger.p.concat(0)});flush()}finger=null;return}
if(e.button===0)add({m:at(e).concat(0)})});
c.addEventListener('pointercancel',function(){finger=null});
c.addEventListener('contextmenu',function(e){e.preventDefault()});
c.addEventListener('wheel',function(e){e.preventDefault();var d=e.deltaMode===1?e.deltaY*30:e.deltaY,n=Math.max(-10,Math.min(10,Math.round(d/60)||(d>0?1:d<0?-1:0)));if(n)add({w:at(e).concat(n)})},{passive:false});
var named=/^(Enter|Tab|Backspace|Escape|Delete|Arrow(Left|Right|Up|Down)|Home|End|PageUp|PageDown)$/;
keys.addEventListener('keydown',function(e){if(e.isComposing)return;
if((e.ctrlKey||e.metaKey)&&e.key.toLowerCase()==='a'){e.preventDefault();return add({k:'SelectAll'})}
if(named.test(e.key)){e.preventDefault();add({k:(e.shiftKey?'Shift+':'')+e.key})}});
function send(){if(keys.value){add({t:keys.value});keys.value=''}}
keys.addEventListener('input',function(e){if(!e.isComposing)send()});
keys.addEventListener('compositionend',send);
text.addEventListener('input',function(){var a=Array.from(typed),b=Array.from(text.value),i=0;while(i<a.length&&i<b.length&&a[i]===b[i])i++;
for(var n=a.length;n>i;n--)add({k:'Backspace'});if(b.length>i)add({t:b.slice(i).join('')});typed=text.value});
text.addEventListener('keydown',function(e){if(e.key==='Enter'){e.preventDefault();enter()}});
function enter(){add({k:'Enter'});typed='';text.value=''}
document.getElementById('bw-enter').onclick=enter;
document.getElementById('bw-tab').onclick=function(){add({k:'Tab'});typed='';text.value='';text.focus()};
document.getElementById('bw-back').onclick=function(){if(text.value){text.value=Array.from(text.value).slice(0,-1).join('');typed=text.value}add({k:'Backspace'})};
document.getElementById('bw-show').onchange=function(e){text.type=e.target.checked?'text':'password'};
function take(){fetch('browser/take',{method:'POST',headers:{'Content-Type':'application/x-www-form-urlencoded'},credentials:'same-origin'}).then(function(r){if(r.status===410)return end(410);if(!r.ok)throw 0;return r.text().then(function(t){T=t;next()})}).catch(function(){note.textContent=note.dataset.lost;setTimeout(take,1500)})}
// Nothing of it is left for this page's own browser to offer to keep.
window.addEventListener('pagehide',function(){text.value='';keys.value='';typed=''});
function go(){warn.hidden=true;box.hidden=false;take()}
if(window.isSecureContext)go();else{box.hidden=true;warn.hidden=false;document.getElementById('bw-go').onclick=go}
})()
