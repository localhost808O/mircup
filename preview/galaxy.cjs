const http = require('node:http');
const fs = require('node:fs');
const path = require('node:path');
const previewPort = Number(process.env.MICRUP_GALAXY_PORT || 8183);
const appPort = Number(process.env.MICRUP_APP_PORT || 8181);
http.createServer((request,response)=>{
  const url=request.url;
  if (request.headers.host!==`127.0.0.1:${previewPort}` || !url.startsWith('/') || url==='/sw.js') {
    response.writeHead(404);response.end();return;
  }
  if(url==='/'){
    response.writeHead(200,{'Content-Type':'text/html; charset=utf-8','Cache-Control':'no-store'});
    response.end(fs.readFileSync(path.join(__dirname,'galaxy.html')));
    return;
  }
  const proxy=http.request({
    hostname:'127.0.0.1',port:appPort,path:url==='/app'?'/':url,
    method:request.method,headers:{...request.headers,host:`127.0.0.1:${appPort}`}
  },res=>{response.writeHead(res.statusCode,res.headers);res.pipe(response)});
  proxy.on('error',()=>{response.writeHead(502);response.end('Micrup server is offline')});
  request.pipe(proxy);
}).listen(previewPort,'127.0.0.1');
