// Supabase content intake. Requests and approvals never publish catalog entries.
const json = (data,status=200) => new Response(JSON.stringify(data),{status,headers:{"content-type":"application/json","cache-control":"no-store"}});
async function db(env,table,query="",method="GET",body) {
  if (!env.SUPABASE_URL || !env.SUPABASE_SERVICE_ROLE_KEY) throw new Error("supabase_not_configured");
  const r=await fetch(env.SUPABASE_URL.replace(/\/$/,"")+"/rest/v1/"+table+query,{
    method,headers:{apikey:env.SUPABASE_SERVICE_ROLE_KEY,Authorization:"Bearer "+env.SUPABASE_SERVICE_ROLE_KEY,
      "Accept-Profile":"content_workflow","Content-Profile":"content_workflow","Content-Type":"application/json",Prefer:"return=representation"},
    ...(body===undefined?{}:{body:JSON.stringify(body)})
  });
  if(!r.ok) throw new Error("content_store_error");
  return r.status===204?null:await r.json();
}
const eq = v => "eq."+encodeURIComponent(String(v));
export async function createContentRequest(env, input) {
  if (!input || typeof input.catalog_item_id!=="string" || !["episode","chapter","news","video"].includes(input.kind)) throw new Error("invalid_request");
  const id=crypto.randomUUID();
  return (await db(env,"requests","","POST",{id,catalog_item_id:input.catalog_item_id,catalog_entry_id:input.catalog_entry_id||null,kind:input.kind,expected_qualities:Array.isArray(input.expected_qualities)?input.expected_qualities:[]}))[0];
}
export async function bindRequestMessage(env,id,chatId,messageId) {
  return db(env,"requests","?id="+eq(id)+"&status=eq.pending","PATCH",{telegram_chat_id:String(chatId),telegram_request_message_id:messageId,status:"collecting",updated_at:new Date().toISOString()});
}
export async function receiveContent(env,message,quality) {
  const rows=await db(env,"requests","?telegram_chat_id="+eq(message.chat.id)+"&telegram_request_message_id="+eq(message.reply_to_message.message_id)+"&status=eq.collecting&limit=1");
  if(!rows.length) return false;
  const file=message.video||message.document||message.audio||message.photo?.at(-1);
  if(!file && rows[0].kind!=="news") return false;
  const prior=await db(env,"submissions","?telegram_chat_id="+eq(message.chat.id)+"&telegram_message_id="+eq(message.message_id)+"&limit=1");
  if(prior.length) return true;
  await db(env,"submissions","","POST",{id:crypto.randomUUID(),request_id:rows[0].id,telegram_chat_id:String(message.chat.id),telegram_message_id:message.message_id,quality_label:quality||null,file_name:file?.file_name||null,file_size_bytes:file?.file_size??null});
  return true;
}
export async function approveContent(env,id,chatId,messageId) {
  const rows=await db(env,"requests","?id="+eq(id)+"&telegram_chat_id="+eq(chatId)+"&telegram_request_message_id="+eq(messageId)+"&limit=1");
  if(!rows.length) return false;
  const r=rows[0];
  if(r.status==="approved") return true;
  if(r.status!=="collecting") return false;
  const subs=await db(env,"submissions","?request_id="+eq(id)+"&status=eq.pending&limit=1000");
  if(!subs.length || (r.expected_qualities||[]).some(q=>!subs.some(s=>s.quality_label===q))) return false;
  await db(env,"approvals","","POST",{request_id:id,telegram_message_id:messageId});
  await db(env,"submissions","?request_id="+eq(id)+"&status=eq.pending","PATCH",{status:"approved"});
  await db(env,"requests","?id="+eq(id)+"&status=eq.collecting","PATCH",{status:"approved",updated_at:new Date().toISOString()});
  return true;
}
