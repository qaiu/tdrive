// Only opaque, one-use client ciphertext is accepted. Never log request data.
const reply = (status, data = null) => new Response(data, { status, headers: {
  "Cache-Control":"no-store","Content-Type":"application/octet-stream","X-Content-Type-Options":"nosniff"
}})
export default {
 async fetch(req, env) {
  if(req.method!=="POST" || !/^\/(start|send|take|cancel)$/.test(new URL(req.url).pathname))return reply(404)
  const id=req.headers.get("X-Session")
  if(!/^[a-f0-9]{64}$/.test(id||""))return reply(400)
  const len=Number(req.headers.get("Content-Length")||-1)
  if(len<0||len>8400)return reply(413)
  return env.MAIL.get(env.MAIL.idFromName(id)).fetch(req)
 }
}
export class Mailbox {
 constructor(ctx){this.ctx=ctx}
 async fetch(req) {
  const action=new URL(req.url).pathname.slice(1)
  const key=req.headers.get('X-Receiver')
  if(action!=="send"){
   if(!/^[a-f0-9]{64}$/.test(key||""))return reply(403)
   const digest=await crypto.subtle.digest('SHA-256',new TextEncoder().encode(key))
   if(Array.from(new Uint8Array(digest),x=>x.toString(16).padStart(2,'0')).join('')!==req.headers.get('X-Session'))return reply(403)
  }
  const body=action==="send"?await req.arrayBuffer():null
  if(body&&(body.byteLength<30||body.byteLength>8400))return reply(400)
  const db=this.ctx.storage
  return this.ctx.blockConcurrencyWhile(async()=>{
   const box=await db.get('box')
   if(action==='start'){
    if(box)return reply(409)
    const until=Date.now()+120000
    await db.setAlarm(until+1000)
    await db.put('box',{until})
    return reply(201)
   }
   if(!box||Date.now()>=box.until||box.spent)return reply(410)
   if(action==='send'){
    if(box.data)return reply(409)
    await db.put('box',{until:box.until,data:body})
    return reply(201)
   }
   if(action==='take'&&!box.data)return reply(204)
   await db.put('box',{spent:true,until:box.until})
   return action==='take'?reply(200,box.data):reply(204)
  })
 }
 async alarm(){await this.ctx.storage.deleteAll()}
}
