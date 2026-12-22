// One-time enrollment. The invitation itself authorizes this endpoint.
// The service credential stays in the Edge Function runtime.
const base = Deno.env.get("SUPABASE_URL");
const service = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");
const headers = {"Content-Type":"application/json","Cache-Control":"no-store"};
const respond = (data: unknown, status = 200) => new Response(JSON.stringify(data), {status, headers});
const fail = (message: string, status: number) => respond({message},status);

async function serviceCall(path:string, data:unknown, method="POST") {
  if(!base || !service) throw new Error("configuration");
  const response = await fetch(base+path, {
    method,
    headers: {"apikey":service, "Authorization":"Bearer "+service, "Content-Type":"application/json"},
    body:method==="DELETE"?undefined:JSON.stringify(data),
    redirect:"error",
    signal:AbortSignal.timeout(12000),
  });
  const value=await response.json().catch(()=>null);
  return {status:response.status,ok:response.ok,value};
}
const rpc=(name:string,data:unknown)=>serviceCall("/rest/v1/rpc/"+name,data);

Deno.serve(async (request:Request) => {
  if(request.method!=="POST")return fail("Método não permitido.",405);
  const length=Number(request.headers.get("Content-Length")||0);
  if(length>4096)return fail("Dados inválidos.",400);
  let body: Record<string,unknown>;
  try {
    const raw=await request.text();
    if(raw.length>4096)return fail("Dados inválidos.",400);
    body=JSON.parse(raw);
    if(!body || typeof body!=="object" || Array.isArray(body))return fail("Dados inválidos.",400);
  } catch {return fail("Dados inválidos.",400);}
  const code=typeof body.code==="string"?body.code.trim().toLowerCase().replace(/[-\s]/g,""):"";
  const username=typeof body.username==="string"?body.username.trim().toLowerCase():"";
  const password=typeof body.password==="string"?body.password:"";
  if(!/^[a-f0-9]{32}$/.test(code))return fail("Convite inválido ou vencido.",400);
  if(!/^[a-z0-9][a-z0-9._-]{2,23}$/.test(username) || !/[a-z0-9]$/.test(username))return fail("Escolha um usuário de 3 a 24 caracteres, sem espaços ou acentos.",400);
  if(password.length<8 || new TextEncoder().encode(password).length>72)return fail("Escolha uma senha de 8 a 72 bytes.",400);
  let reservation:{invite_id:string;ticket:string;member_role:string}|undefined;
  try {
    const claim=await rpc("claim_group_invite",{code_text:code});
    if(!claim.ok)return fail("Não foi possível conferir o convite. Tente novamente.",503);
    reservation=Array.isArray(claim.value)?claim.value[0]:undefined;
    if(!reservation)return fail("Convite inválido, usado ou vencido.",400);
  }catch{return fail("Não foi possível conferir o convite. Tente novamente.",503);}
  const release=()=>rpc("release_group_invite",{invitation:reservation!.invite_id,reservation:reservation!.ticket});
  let account:string|undefined;
  try{
    // .invalid is reserved; this address is an internal login identifier, not a real mailbox.
    const result=await serviceCall("/auth/v1/admin/users",{
      email:username+"@vasos.invalid",password,email_confirm:true
    });
    if(!result.ok || typeof result.value?.id!=="string"){
      await release().catch(()=>{});
      return fail(result.status===422||result.status===400?"Usuário indisponível ou senha inválida. Escolha outro usuário ou senha.":"Não foi possível criar a conta. Tente novamente.",result.status===422||result.status===400?409:503);
    }
    account=result.value.id;
  }catch{
    // The outcome may be uncertain. Let the reservation expire before another attempt.
    return fail("Não foi possível confirmar a criação. Aguarde cinco minutos e tente entrar.",503);
  }
  const params={invitation:reservation.invite_id,reservation:reservation.ticket,account};
  try {
    let finish=await rpc("finish_group_invite",params);
    if(!finish.ok)finish=await rpc("finish_group_invite",params);
    if(finish.ok&&finish.value===true)return respond({ok:true});
    if(finish.ok&&finish.value===false){
      // The database explicitly rejected finalization. Remove only the newly created account.
      await serviceCall("/auth/v1/admin/users/"+account,undefined,"DELETE").catch(()=>{});
      await release().catch(()=>{});
      return fail("Convite inválido ou vencido. Solicite outro ao líder.",400);
    }
  }catch{
    // Do not delete an account if the final transaction may have committed.
    try{const finish=await rpc("finish_group_invite",params);if(finish.ok&&finish.value===true)return respond({ok:true});}catch{}
  }
  return fail("Não foi possível confirmar a ativação. Tente entrar; se necessário, fale com o líder.",503);
});

