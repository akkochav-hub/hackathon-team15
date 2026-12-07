importScripts('ort.js')
ort.env.wasm.numThreads=1
ort.env.wasm.wasmPaths=new URL('.',location.href).href
let session
onmessage=async({data:d})=>{try{
if(!session)session=await ort.InferenceSession.create('ade.bin',{executionProviders:['wasm']})
if(!d.p){postMessage({ready:true});return}
let n=d.size,N=n*n,x=new Float32Array(N*3)
for(let i=0;i<N;i++){x[i]=(d.p[i*4]/255-.485)/.229;x[N+i]=(d.p[i*4+1]/255-.456)/.224;x[N*2+i]=(d.p[i*4+2]/255-.406)/.225}
let r=await session.run({[session.inputNames[0]]:new ort.Tensor('float32',x,[1,3,n,n])}),o=r[session.outputNames[0]],h=o.dims[2],w=o.dims[3],count=w*h,boxes={}
for(let i=0;i<count;i++){
let k=0,b=-Infinity
for(let j=0;j<150;j++){let z=o.data[j*count+i];if(z>b){b=z;k=j}}
if(k===59)k=53
if(![0,11,14,53,96,121,80,83,20,102,136].includes(k))continue
let X=i%w/w,Y=(d.crop||0)+(1-(d.crop||0))*Math.floor(i/w)/h,q=boxes[k]||(boxes[k]={k,left:1,right:0,top:1,bottom:0,area:0,mid:0})
q.area+=1/count;if(X>.32&&X<.68&&Y>.4)q.mid+=1/count
q.left=Math.min(q.left,X);q.right=Math.max(q.right,X);q.top=Math.min(q.top,Y);q.bottom=Math.max(q.bottom,Y)
}
postMessage({seq:d.seq,boxes:Object.values(boxes).filter(q=>q.area>(q.k===121?.004:q.k===53?.006:.014))})
}catch(e){postMessage({error:String(e).slice(0,240)})}}
