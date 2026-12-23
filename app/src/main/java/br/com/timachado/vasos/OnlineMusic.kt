package br.com.timachado.vasos

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URL
import java.net.URLEncoder
import javax.net.ssl.HttpsURLConnection

data class MusicDiscoveryResult(val id:String,val title:String,val artist:String)

internal fun musicSearchQuery(title:String,artist:String):String {
 // Quote literal input; avoid treating user text as Lucene operators.
 fun term(value:String)= "\""+value.trim().replace("\\","\\\\").replace("\"","\\\"")+"\""
 return listOfNotNull(title.trim().takeIf{it.isNotEmpty()}?.let{"recording:"+term(it)},artist.trim().takeIf{it.isNotEmpty()}?.let{"artist:"+term(it)}).joinToString(" AND ")
}
internal fun parseMusicResults(json:String):List<MusicDiscoveryResult>{
 val a=JSONObject(json).optJSONArray("recordings")?:return emptyList()
 val results=buildList {
  for(i in 0 until a.length()){
   val row=a.optJSONObject(i)?:continue
   val id=row.optString("id");val title=row.optString("title").trim()
   val credits=row.optJSONArray("artist-credit")
   val artist=buildString{
    if(credits!=null)for(j in 0 until credits.length()){
     val entry=credits.optJSONObject(j)?:continue
     append(entry.optString("name",entry.optJSONObject("artist")?.optString("name").orEmpty()))
     append(entry.optString("joinphrase"))
    }
   }.trim()
   if(id.isNotBlank()&&title.isNotBlank()&&artist.isNotBlank())add(MusicDiscoveryResult(id,title,artist))
  }
 }
 return results.distinctBy{it.title.lowercase(java.util.Locale.ROOT) to it.artist.lowercase(java.util.Locale.ROOT)}
}
object OnlineMusic {
 private val lock=kotlinx.coroutines.sync.Mutex()
 private var lastRequest=0L
 suspend fun find(title:String,artist:String):List<MusicDiscoveryResult> = withContext(Dispatchers.IO){
  val query=musicSearchQuery(title,artist)
  require(query.isNotEmpty())
  lock.lock()
  try{
   val wait=1100-(android.os.SystemClock.elapsedRealtime()-lastRequest)
   if(wait>0)kotlinx.coroutines.delay(wait)
   lastRequest=android.os.SystemClock.elapsedRealtime()
   val url=URL("https://musicbrainz.org/ws/2/recording/?fmt=json&limit=25&query="+URLEncoder.encode(query,"UTF-8"))
   val connection=url.openConnection() as HttpsURLConnection
   try{
    connection.connectTimeout=12000;connection.readTimeout=12000;connection.instanceFollowRedirects=false
    connection.setRequestProperty("Accept","application/json")
    connection.setRequestProperty("User-Agent","VasosDeBencao/1.4.0 (https://github.com/timachado/vasos-de-bencao-android)")
    if(connection.responseCode!=200)throw java.io.IOException("HTTP "+connection.responseCode)
    val raw=connection.inputStream.bufferedReader().use{reader->
     val out=StringBuilder();val buffer=CharArray(4096)
     while(true){val n=reader.read(buffer);if(n<0)break;require(out.length+n<=2_000_000);out.append(buffer,0,n)}
     out.toString()
    }
    parseMusicResults(raw)
   }finally{connection.disconnect()}
  }finally{lock.unlock()}
 }
}
@Composable
fun OnlineMusicDialog(initialQuery:String,canAdd:Boolean,existing:List<String>,onDismiss:()->Unit,onAdd:(MusicDiscoveryResult)->Unit,onListen:(String)->Unit,onManual:()->Unit){
 var title by rememberSaveable{mutableStateOf(initialQuery)}
 var artist by rememberSaveable{mutableStateOf("")}
 var results by remember{mutableStateOf<List<MusicDiscoveryResult>>(emptyList())}
 var loading by remember{mutableStateOf(false)}
 var searched by remember{mutableStateOf(false)}
 var error by remember{mutableStateOf("")}
 val scope=rememberCoroutineScope()
 fun submit(){
  if(loading||(title.isBlank()&&artist.isBlank()))return
  val t=title;val a=artist
  results=emptyList();loading=true;searched=false;error=""
  scope.launch{
   try{results=OnlineMusic.find(t,a);searched=true}
   catch(e:CancellationException){throw e}
   catch(_:Exception){error="A busca online não respondeu. Confira a conexão ou tente buscar no YouTube."}
   finally{loading=false}
  }
 }
 AlertDialog(onDismissRequest=onDismiss,title={Text("Encontrar louvores")},text={
  Column(verticalArrangement=Arrangement.spacedBy(10.dp)){
   OutlinedTextField(title,{title=it.take(160)},singleLine=true,enabled=!loading,label={Text("Nome do louvor")},modifier=Modifier.fillMaxWidth())
   OutlinedTextField(artist,{artist=it.take(160)},singleLine=true,enabled=!loading,label={Text("Cantor ou grupo (opcional)")},modifier=Modifier.fillMaxWidth())
   Button(onClick={submit()},enabled=!loading&&(title.isNotBlank()||artist.isNotBlank()),modifier=Modifier.fillMaxWidth()){Text(if(loading)"Buscando..." else "Buscar músicas")}
   if(loading)LinearProgressIndicator(modifier=Modifier.fillMaxWidth())
   if(error.isNotBlank())Text(error,color=MaterialTheme.colorScheme.error)
   if(searched&&results.isEmpty())Text("Nenhum resultado. Tente outro título, informe o cantor ou use o YouTube.")
   if(results.isNotEmpty()){
    Text("Resultados da MusicBrainz",style=MaterialTheme.typography.labelMedium)
    LazyColumn(Modifier.heightIn(max=250.dp),verticalArrangement=Arrangement.spacedBy(7.dp)){
     items(results,key={it.id}){item->
      Card(Modifier.fillMaxWidth()){
       Column(Modifier.padding(12.dp)){
        Text(item.title,fontWeight=FontWeight.SemiBold)
        Text(item.artist,style=MaterialTheme.typography.bodySmall)
        TextButton(onClick={onListen(item.title+" "+item.artist)}){Text("Buscar no YouTube")}
        if(canAdd){
         val duplicate=existing.any{it.equals(item.title,true)}
         Button(onClick={onAdd(item)},enabled=!duplicate,modifier=Modifier.fillMaxWidth()){Text(if(duplicate)"Já no catálogo" else "Adicionar ao catálogo")}
        }
       }
      }
     }
    }
   }
   if(!canAdd)Text("Somente o líder pode cadastrar músicas na pasta do grupo.",style=MaterialTheme.typography.bodySmall)
   else Text("Título e cantor vêm da busca. A letra, as cifras e o tom são revisados pelo líder.",style=MaterialTheme.typography.bodySmall)
   OutlinedButton(onClick={onListen(listOf(title,artist).filter{it.isNotBlank()}.joinToString(" ").ifBlank{"louvores evangélicos"})},modifier=Modifier.fillMaxWidth()){Text("Pesquisar no YouTube")}
  }
 },confirmButton={TextButton(onClick=onDismiss){Text("Fechar")}},dismissButton={if(canAdd)TextButton(onClick=onManual){Text("Cadastrar manualmente")}})
}
