package br.com.timachado.vasos
import org.json.JSONObject
import org.json.JSONArray
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URL
import javax.net.ssl.HttpsURLConnection

data class CloudSession(val access:String,val refresh:String,val role:String,val expiresAt:Long,val userId:String="",val displayName:String="",val avatarUrl:String="")
class GoogleIdentity internal constructor(internal val payload:JSONObject)
data class CloudCatalog(val revision:Long,val songs:JSONArray,val repertories:JSONArray)
data class GroupMember(val id:String,val login:String,val role:String)
class CatalogConflictException: IllegalStateException("O catálogo foi alterado. Atualize para conferir antes de publicar novamente.")
class AccessRevokedException: IllegalStateException("Acesso ao grupo não liberado ou removido pelo líder.")
object Cloud {
 private const val BASE="https://rjkgjbfssokqvpemqgwi.supabase.co"
 private const val KEY="sb_publishable_Km8XOQ_1ltYgZEtnDiRfEg_cwe6mpWt"
 private suspend fun request(path:String,method:String="GET",token:String?=null,body:JSONObject?=null,prefer:String?=null):String=withContext(Dispatchers.IO){
  val c=URL(BASE+path).openConnection() as HttpsURLConnection
  try{
   c.requestMethod=method;c.connectTimeout=15000;c.readTimeout=15000;c.instanceFollowRedirects=false
   c.setRequestProperty("apikey",KEY);c.setRequestProperty("Accept","application/json")
   if(token!=null)c.setRequestProperty("Authorization","Bearer "+token)
   if(prefer!=null)c.setRequestProperty("Prefer",prefer)
   if(body!=null){c.doOutput=true;c.setRequestProperty("Content-Type","application/json");c.outputStream.use{it.write(body.toString().toByteArray(Charsets.UTF_8))}}
   val status=c.responseCode
   if(status !in 200..299){
    val message=if(path=="/functions/v1/group-enroll")runCatching{c.errorStream?.bufferedReader()?.use{JSONObject(it.readText()).optString("message")}}.getOrNull()?.takeIf{it.isNotBlank()} else null
    throw IllegalStateException(message?:if(path.contains("grant_type=password")&&(status==400||status==401))"Usuário ou senha incorretos" else if(status==401||status==403)"Acesso não autorizado" else "Falha de comunicação (HTTP "+status+")")
   }
   c.inputStream.bufferedReader().use{it.readText()}
  }finally{c.disconnect()}
 }
 suspend fun login(login:String,password:String):CloudSession{
  val email=loginAddress(login)
  val o=JSONObject(request("/auth/v1/token?grant_type=password","POST",body=JSONObject().put("email",email).put("password",password)))
  return sessionFrom(o)
 }
 suspend fun googleIdentity(idToken:String,nonce:String):GoogleIdentity =
  GoogleIdentity(JSONObject(request("/auth/v1/token?grant_type=id_token","POST",body=JSONObject().put("provider","google").put("id_token",idToken).put("nonce",nonce))))
 suspend fun finishGoogleLogin(identity:GoogleIdentity,invite:String?=null):CloudSession{
  val o=identity.payload
  if(!invite.isNullOrBlank()){
   val access=o.getString("access_token")
   val roles=JSONArray(request("/rest/v1/memberships?select=role",token=access))
   if(roles.length()==0&&request("/rest/v1/rpc/redeem_google_invite","POST",access,JSONObject().put("code_text",invite)).trim()!="true")throw IllegalStateException("Convite inválido, expirado ou já utilizado.")
  }
  return sessionFrom(o)
 }
 suspend fun activate(code:String,username:String,password:String){
  val o=JSONObject(request("/functions/v1/group-enroll","POST",body=JSONObject().put("code",code).put("username",username).put("password",password)))
  if(!o.optBoolean("ok"))throw IllegalStateException("Não foi possível confirmar a ativação")
 }
 suspend fun logout(session:CloudSession){
  request("/auth/v1/logout?scope=local","POST",session.access)
 }
 suspend fun refresh(session:CloudSession):CloudSession=sessionFrom(JSONObject(request("/auth/v1/token?grant_type=refresh_token","POST",body=JSONObject().put("refresh_token",session.refresh))))
 private suspend fun sessionFrom(o:JSONObject):CloudSession{
  val access=o.getString("access_token")
  val roles=JSONArray(request("/rest/v1/memberships?select=role",token=access))
  if(roles.length()!=1)throw AccessRevokedException()
  return CloudSession(access,o.getString("refresh_token"),roles.getJSONObject(0).getString("role"),System.currentTimeMillis()+o.optLong("expires_in",3600)*1000,o.getJSONObject("user").getString("id"),o.getJSONObject("user").optJSONObject("user_metadata")?.let{it.optString("full_name").ifBlank{it.optString("name")}}.orEmpty().take(80),o.getJSONObject("user").optJSONObject("user_metadata")?.optString("avatar_url").orEmpty())
 }
 suspend fun favorites(session:CloudSession):Set<String>{
  val result=mutableSetOf<String>()
  var offset=0
  while(true){
   val a=JSONArray(request("/rest/v1/personal_favorites?select=song_title&order=song_title&limit=500&offset="+offset,token=session.access))
   for(i in 0 until a.length())result.add(a.getJSONObject(i).getString("song_title"))
   if(a.length()<500)return result
   offset+=a.length()
  }
 }
 suspend fun favorite(session:CloudSession,title:String,enabled:Boolean){
  if(enabled)request("/rest/v1/personal_favorites","POST",session.access,JSONObject().put("song_title",title),"resolution=ignore-duplicates,return=minimal")
  else request("/rest/v1/personal_favorites?song_title=eq."+android.net.Uri.encode("\""+title.replace("\\","\\\\").replace("\"","\\\"")+"\""),"DELETE",session.access)
 }
 suspend fun catalog(session:CloudSession):CloudCatalog{
  val a=JSONArray(request("/rest/v1/catalog?id=eq.1&select=revision,songs,repertories",token=session.access))
  if(a.length()!=1){
   if(JSONArray(request("/rest/v1/memberships?select=role",token=session.access)).length()!=1)throw AccessRevokedException()
   throw IllegalStateException("Catálogo indisponível")
  }
  val o=a.getJSONObject(0)
  return CloudCatalog(o.getLong("revision"),o.getJSONArray("songs"),o.getJSONArray("repertories"))
 }
 suspend fun publish(session:CloudSession,revision:Long,songs:JSONArray,sets:JSONArray):CloudCatalog{
  require(session.role=="leader")
  val a=JSONArray(request("/rest/v1/catalog?id=eq.1&revision=eq."+revision,"PATCH",session.access,JSONObject().put("revision",revision+1).put("songs",songs).put("repertories",sets),"return=representation"))
  if(a.length()!=1)throw CatalogConflictException()
  val o=a.getJSONObject(0);return CloudCatalog(o.getLong("revision"),o.getJSONArray("songs"),o.getJSONArray("repertories"))
 }
 suspend fun newInvite(session:CloudSession):String{
  require(session.role=="leader")
  return org.json.JSONTokener(request("/rest/v1/rpc/new_group_invite","POST",session.access,JSONObject())).nextValue() as String
 }
 suspend fun members(session:CloudSession):List<GroupMember>{
  require(session.role=="leader")
  val items=JSONArray(request("/rest/v1/rpc/list_group_members","POST",session.access,JSONObject()))
  return (0 until items.length()).map{i->val o=items.getJSONObject(i);GroupMember(o.getString("member_id"),o.getString("login_name"),o.getString("member_role"))}
 }
 suspend fun revokeMember(session:CloudSession,id:String):Boolean{
  require(session.role=="leader")
  return request("/rest/v1/rpc/revoke_group_member","POST",session.access,JSONObject().put("account",id)).trim()=="true"
 }
 suspend fun cancelInvites(session:CloudSession):Int{
  require(session.role=="leader")
  return request("/rest/v1/rpc/cancel_group_invites","POST",session.access,JSONObject()).trim().toInt()
 }
}


