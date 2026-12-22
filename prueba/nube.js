// Firebase de mentira: GET, SSE y PUT /ctl para cambiar datos desde la prueba
const http=require('http');let D={},C=new Set();
const ev=(r,e,d)=>r.write(`event: ${e}\ndata: ${JSON.stringify(d)}\n\n`);
http.createServer((q,r)=>{let b='';q.on('data',x=>b+=x).on('end',()=>{
  console.log(new Date().toISOString(),q.method,q.url,q.headers.accept||'');
  if(q.method==='PUT'){const v=JSON.parse(b),ks=q.url.split('/').filter(Boolean).slice(1);let o=D;
    if(!ks.length)D=v||{};else{ks.slice(0,-1).forEach(k=>o=o[k]=o[k]||{});if(v===null)delete o[ks.at(-1)];else o[ks.at(-1)]=v}
    C.forEach(c=>ev(c,'put',{path:'/'+ks.join('/'),data:v}));return r.end('ok '+C.size+'\n')}
  if((q.headers.accept||'').includes('event-stream')){r.writeHead(200,{'Content-Type':'text/event-stream'});C.add(r);ev(r,'put',{path:'/',data:D});const t=setInterval(()=>ev(r,'keep-alive',null),30000);q.socket.on('close',()=>{C.delete(r);clearInterval(t)});return}
  if(q.url==='/clientes')return r.end(''+C.size);
  r.writeHead(200,{'Content-Type':'application/json'});r.end(JSON.stringify(Object.keys(D).length?D:null))})}).listen(9000);
