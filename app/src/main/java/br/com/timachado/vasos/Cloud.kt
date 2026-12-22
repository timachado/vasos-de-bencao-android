package br.com.timachado.vasos
import org.json.JSONObject
import org.json.JSONArray
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URL
import javax.net.ssl.HttpsURLConnection

data class CloudSession(val access:String,val refresh:String,val role:String,val expiresAt:Long)
data class CloudCatalog(val revision:Long,val songs:JSONArray,val repertories:JSONArray)
class CatalogConflictException: IllegalStateException("O catálogo foi alterado. Atualize para conferir antes de publicar novamente.")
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
   if(status !in 200..299)throw IllegalStateException(if(status==401||status==403)"Acesso não autorizado" else "Falha de comunicação (HTTP "+status+")")
   c.inputStream.bufferedReader().use{it.readText()}
  }finally{c.disconnect()}
 }
 suspend fun login(email:String,password:String):CloudSession{
  val o=JSONObject(request("/auth/v1/token?grant_type=password","POST",body=JSONObject().put("email",email.trim()).put("password",password)))
  return sessionFrom(o)
 }
 suspend fun refresh(session:CloudSession):CloudSession=sessionFrom(JSONObject(request("/auth/v1/token?grant_type=refresh_token","POST",body=JSONObject().put("refresh_token",session.refresh))))
 private suspend fun sessionFrom(o:JSONObject):CloudSession{
  val access=o.getString("access_token")
  val roles=JSONArray(request("/rest/v1/memberships?select=role",token=access))
  if(roles.length()!=1)throw IllegalStateException("Acesso ainda não liberado pelo administrador")
  return CloudSession(access,o.getString("refresh_token"),roles.getJSONObject(0).getString("role"),System.currentTimeMillis()+o.optLong("expires_in",3600)*1000)
 }
 suspend fun catalog(session:CloudSession):CloudCatalog{
  val a=JSONArray(request("/rest/v1/catalog?id=eq.1&select=revision,songs,repertories",token=session.access))
  if(a.length()!=1)throw IllegalStateException("Catálogo indisponível")
  val o=a.getJSONObject(0)
  return CloudCatalog(o.getLong("revision"),o.getJSONArray("songs"),o.getJSONArray("repertories"))
 }
 suspend fun publish(session:CloudSession,revision:Long,songs:JSONArray,sets:JSONArray):CloudCatalog{
  require(session.role=="leader")
  val a=JSONArray(request("/rest/v1/catalog?id=eq.1&revision=eq."+revision,"PATCH",session.access,JSONObject().put("revision",revision+1).put("songs",songs).put("repertories",sets),"return=representation"))
  if(a.length()!=1)throw CatalogConflictException()
  val o=a.getJSONObject(0);return CloudCatalog(o.getLong("revision"),o.getJSONArray("songs"),o.getJSONArray("repertories"))
 }
}

