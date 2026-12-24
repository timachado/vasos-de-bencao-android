package br.com.timachado.vasos

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import java.io.InputStream
import java.io.IOException

internal fun hymnDocumentIdentity(uri:Uri):String=runCatching{
 val id=DocumentsContract.getDocumentId(uri)
 "document:"+uri.authority.orEmpty()+":"+id
}.getOrElse{uri.normalizeScheme().toString()}
internal data class OfflineHymn(val uri:Uri,val title:String,val path:String,val format:String)
private data class OfflineScan(val docs:List<OfflineHymn>,val labels:Map<String,String>,val inaccessible:Int,val limited:Boolean)

internal class OfflineHymnLibrary(private val context:Context){
 private val resolver=context.contentResolver
 private val prefs=context.getSharedPreferences("offline_hymn_sources",Context.MODE_PRIVATE)
 private var roots by mutableStateOf(prefs.getStringSet("trees",emptySet()).orEmpty().toSet())
 private var files by mutableStateOf(prefs.getStringSet("files",emptySet()).orEmpty().toSet())
 private val temporary=mutableSetOf<String>()
 private var hidden by mutableStateOf(prefs.getStringSet("hidden",emptySet()).orEmpty().toSet())
 val hiddenCount get()=hidden.size
 private val cache=object:android.util.LruCache<String,String>(6*1024*1024){
  override fun sizeOf(key:String,value:String)=value.length*2+key.length*2
 }
 var revision by mutableIntStateOf(0);private set
 var scannedRevision by mutableIntStateOf(-1);private set
 var docs by mutableStateOf(emptyList<OfflineHymn>());private set
 fun saveOrder(items:List<OfflineHymn>){writeHymnOrder(prefs,"hymn_order",items.map{hymnDocumentIdentity(it.uri)});docs=items}
 fun resetOrder(items:List<OfflineHymn>)=items.sortedWith(compareBy<OfflineHymn>{foldSearch(it.title)}.thenBy{it.path})
 var labels by mutableStateOf(emptyMap<String,String>());private set
 var message by mutableStateOf("");private set
 var scanning by mutableStateOf(false);private set
 var pendingOpen by mutableStateOf<Uri?>(null)
 var query by mutableStateOf("")
 var inLyrics by mutableStateOf(false)
 val sourceCount get()=roots.size+files.size+temporary.size
 val treeCount get()=roots.size
 fun addTree(uri:Uri){
  try{resolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION)}
  catch(e:Exception){message="Não foi possível manter a permissão da pasta. Escolha uma pasta da memória interna novamente.";return}
  roots=roots+uri.toString();prefs.edit().putStringSet("trees",roots).apply();query="";pendingOpen=null;refresh()
 }
 fun addFiles(uris:List<Uri>,persist:Boolean){
  for(uri in uris.filter{it.scheme=="content"}){
   val s=uri.toString()
   hidden=hidden-hymnDocumentIdentity(uri)
   val saved=if(persist)runCatching{resolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION)}.isSuccess else false
   if(saved){files=files+s;temporary.remove(s)}else if(s !in files)temporary.add(s)
  }
  prefs.edit().putStringSet("files",files).putStringSet("hidden",hidden).apply();query="";pendingOpen=uris.singleOrNull();refresh()
 }
 fun refresh(){cache.evictAll();revision++}
 fun hide(doc:OfflineHymn){val id=hymnDocumentIdentity(doc.uri);hidden=hidden+id;docs=docs.filterNot{hymnDocumentIdentity(it.uri)==id};prefs.edit().putStringSet("hidden",hidden).apply();refresh()}
 fun restoreHidden(){hidden=emptySet();prefs.edit().remove("hidden").apply();refresh()}
 fun removeTree(id:String){
  roots=roots-id;prefs.edit().putStringSet("trees",roots).apply()
  runCatching{resolver.releasePersistableUriPermission(Uri.parse(id),Intent.FLAG_GRANT_READ_URI_PERMISSION)}
  refresh()
 }
 private fun displayName(uri:Uri):String?=resolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use{if(it.moveToFirst())it.getString(0) else null}
 suspend fun scan(){
  val target=revision
  if(scannedRevision==target)return
  val trees=roots.toList();val singles=(files+temporary).toList();val hiddenIds=hidden.toSet()
  scanning=true;message=""
  try{
   val found=withContext(Dispatchers.IO){
    val out=linkedMapOf<String,OfflineHymn>();val names=linkedMapOf<String,String>();var inaccessible=0;var limited=false;var visitedCount=0
    fun add(uri:Uri,name:String,path:String,mime:String?){
     val kind=offlineHymnFormat(name,mime)?:return
     val identity=hymnDocumentIdentity(uri)
     if(identity in hiddenIds||identity in out)return
     if(out.size>=5000){limited=true;return}
     val title=name.substringBeforeLast('.').ifBlank{name}
     out[identity]=OfflineHymn(uri,title,path,kind)
    }
    for(treeText in trees){
     ensureActive()
     try{
      val tree=Uri.parse(treeText);val id=DocumentsContract.getTreeDocumentId(tree)
      val root=DocumentsContract.buildDocumentUriUsingTree(tree,id)
      val name=displayName(root)?.takeIf{it.isNotBlank()}?:id.substringAfterLast('/').substringAfterLast(':').ifBlank{"Pasta de hinos"}
      names[treeText]=name
      val queue=java.util.ArrayDeque<Pair<String,String>>();queue.add(id to name);val visited=mutableSetOf<String>()
      while(queue.isNotEmpty()){
       ensureActive()
       if(visitedCount>=500||out.size>=5000){limited=true;break}
       val (node,path)=queue.removeFirst();if(!visited.add(node))continue
       visitedCount++
       try{
        val children=DocumentsContract.buildChildDocumentsUriUsingTree(tree,node)
        resolver.query(children,arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID,DocumentsContract.Document.COLUMN_DISPLAY_NAME,DocumentsContract.Document.COLUMN_MIME_TYPE),null,null,null)?.use{cursor->
         while(cursor.moveToNext()){
          ensureActive()
          if(out.size>=5000||queue.size>=10000){limited=true;break}
          val child=cursor.getString(0);val filename=cursor.getString(1).orEmpty();val mime=cursor.getString(2)
          if(mime==DocumentsContract.Document.MIME_TYPE_DIR){if(child !in visited)queue.add(child to (path+"/"+filename))}
          else add(DocumentsContract.buildDocumentUriUsingTree(tree,child),filename,path,mime)
         }
        }?:throw IOException()
       }catch(e:CancellationException){throw e}catch(e:Exception){inaccessible++}
      }
     }catch(e:CancellationException){throw e}catch(e:Exception){names[treeText]="Pasta indisponível";inaccessible++}
    }
    for(id in singles){
     ensureActive()
     try{val uri=Uri.parse(id);val name=displayName(uri)?:throw IOException();add(uri,name,"Arquivos selecionados",resolver.getType(uri))}
     catch(e:CancellationException){throw e}catch(e:Exception){inaccessible++}
    }
    OfflineScan(out.values.sortedWith(compareBy<OfflineHymn>{foldSearch(it.title)}.thenBy{it.path}),names,inaccessible,limited)
   }
   docs=applyHymnOrder(found.docs,readHymnOrder(prefs,"hymn_order")){hymnDocumentIdentity(it.uri)};labels=found.labels;scannedRevision=target
   message=listOfNotNull(if(found.inaccessible>0)"${found.inaccessible} locais ou arquivos indisponíveis. Verifique a permissão." else null,if(found.limited)"Limite de 5.000 hinos ou 500 pastas. Escolha pastas menores." else null).joinToString("\n")
  }finally{scanning=false}
 }
 suspend fun read(item:OfflineHymn):String=withContext(Dispatchers.IO){
  cache.get(item.uri.toString())?.let{return@withContext it}
  val bytes=resolver.openInputStream(item.uri)?.use{readLimited(it,10*1024*1024)}?:throw IOException("Arquivo indisponível")
  val text=when(item.format){
   "PDF"->{com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(context);com.tom_roush.pdfbox.pdmodel.PDDocument.load(bytes).use{doc->
    require(doc.numberOfPages in 1..100){"PDF com mais de 100 páginas. Abra o arquivo original."}
    com.tom_roush.pdfbox.text.PDFTextStripper().apply{sortByPosition=true}.getText(doc)
   }}
   "DOCX"->readDocx(bytes)
   else->decodeLyricFile(bytes)
  }.trim()
  require(text.isNotBlank()){"Arquivo sem texto selecionável. Abra o original para visualizar."}
  require(text.length<=262144){"Letra muito longa. Abra o arquivo original."}
  cache.put(item.uri.toString(),text);text
 }
 private fun readLimited(input:InputStream,max:Int):ByteArray{
  val out=java.io.ByteArrayOutputStream();val buffer=ByteArray(8192)
  while(true){val n=input.read(buffer);if(n<0)break;require(out.size()+n<=max){"Arquivo muito grande. Abra o arquivo original."};out.write(buffer,0,n)}
  return out.toByteArray()
 }
 private fun readDocx(bytes:ByteArray):String{
  val temp=java.io.File.createTempFile("hymn-", ".docx", context.cacheDir)
  try{
   temp.writeBytes(bytes)
   java.util.zip.ZipFile(temp).use{zip->
    val entry=zip.getEntry("word/document.xml")?:throw IOException("Documento Word inválido")
    val xml=zip.getInputStream(entry).use{readLimited(it,2*1024*1024)}
    val parser=android.util.Xml.newPullParser()
    parser.setFeature(org.xmlpull.v1.XmlPullParser.FEATURE_PROCESS_NAMESPACES,true)
    parser.setFeature(org.xmlpull.v1.XmlPullParser.FEATURE_PROCESS_DOCDECL,false)
    parser.setInput(xml.inputStream(),null)
    val body=StringBuilder()
    val ns="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
    while(parser.eventType!=org.xmlpull.v1.XmlPullParser.END_DOCUMENT){
     if(parser.namespace==ns){
      if(parser.eventType==org.xmlpull.v1.XmlPullParser.START_TAG){when(parser.name){"t"->body.append(parser.nextText());"br","cr"->body.append('\n');"tab"->body.append('\t')}}
      else if(parser.eventType==org.xmlpull.v1.XmlPullParser.END_TAG&&parser.name=="p")body.append('\n')
     }
     require(body.length<=262144){"Documento muito longo"}
     parser.next()
    }
    return body.toString()
   }
  }finally{temp.delete()}
 }
}

@Composable
internal fun OfflineHymnsScreen(library:OfflineHymnLibrary,modifier:Modifier,onBack:()->Unit,onOpen:(Song)->Unit){
 val context=LocalContext.current
 val scope=rememberCoroutineScope()
 var loading by remember{mutableStateOf<Uri?>(null)}
 var error by remember{mutableStateOf("")}
 var failed by remember{mutableStateOf<OfflineHymn?>(null)}
 var hiding by remember{mutableStateOf<OfflineHymn?>(null)}
 var textMatches by remember{mutableStateOf(emptySet<String>())}
 var checked by remember{mutableIntStateOf(0)}
 var total by remember{mutableIntStateOf(0)}
 var failedSearch by remember{mutableIntStateOf(0)}
 var searching by remember{mutableStateOf(false)}
 var manage by rememberSaveable{mutableStateOf(false)}
 var arranging by remember{mutableStateOf<List<OfflineHymn>?>(null)}
 var editingPosition by remember{mutableStateOf<Pair<List<OfflineHymn>,Int>?>(null)}
 editingPosition?.let{(original,from)->
  val unchanged=library.docs==original&&!library.scanning
  HymnPositionDialog(original[from].title,from+1,original.size,onDismiss={editingPosition=null},canSave=unchanged,error=if(!unchanged)"Os arquivos mudaram. Feche e abra novamente." else "",onSave={to->
   if(unchanged){library.saveOrder(moveHymn(original,from,to));editingPosition=null;if(library.query.trim().removePrefix("#").toIntOrNull()!=null)library.query="";android.widget.Toast.makeText(context,"Hino na posição "+(to+1),android.widget.Toast.LENGTH_SHORT).show()}
  })
 }
 arranging?.let{original->HymnOrderDialog("Organizar hinos do celular",original.mapIndexed{i,d->HymnOrderItem(i,d.title,d.path)},onDismiss={arranging=null},onSave={ids->library.saveOrder(ids.map{original[it]});arranging=null},onReset={library.resetOrder(original).map{original.indexOf(it)}})}
 val folderPicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()){uri->uri?.let{library.addTree(it)}}
 val filePicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()){uris->if(uris.isNotEmpty())library.addFiles(uris,true)}
 LaunchedEffect(library.revision){library.scan()}
 val q=library.query
 val documents=library.docs
 val titleMatches=remember(documents,q){val number=q.trim().removePrefix("#").toIntOrNull();documents.filterIndexed{i,d->number==i+1||offlineHymnMatches(d.title,d.path,"",q)}}
 LaunchedEffect(documents,q,library.inLyrics,library.scanning){
  textMatches=emptySet();checked=0;total=0;failedSearch=0;searching=false
  if(q.isBlank()||!library.inLyrics||library.scanning)return@LaunchedEffect
  delay(300)
  val candidates=documents.filterNot{offlineHymnMatches(it.title,it.path,"",q)}
  total=candidates.size;searching=true
  try{
   for(doc in candidates){
    ensureActive()
    try{val body=library.read(doc);if(offlineHymnMatches(doc.title,doc.path,body,q))textMatches=textMatches+doc.uri.toString()}
    catch(e:CancellationException){throw e}catch(e:Exception){failedSearch++}
    checked++
   }
  }finally{searching=false}
 }
 val results=remember(documents,titleMatches,textMatches){val direct=titleMatches.map{it.uri}.toHashSet();documents.filter{it.uri in direct||it.uri.toString() in textMatches}}
 fun read(doc:OfflineHymn){
  if(loading!=null)return
  loading=doc.uri;error="";failed=null
  scope.launch{
   try{val text=library.read(doc);onOpen(Song(doc.title,"","","Adoração",text))}
   catch(e:CancellationException){throw e}catch(e:Exception){failed=doc;error=e.message?.take(200)?:"Não foi possível abrir o hino. Confira a permissão da pasta."}
   finally{loading=null}
  }
 }
 fun original(doc:OfflineHymn){
  try{
   val mime=when(doc.format){"PDF"->"application/pdf";"DOCX"->"application/vnd.openxmlformats-officedocument.wordprocessingml.document";else->"text/plain"}
   val target=Intent(Intent.ACTION_VIEW).setDataAndType(doc.uri,mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
   context.startActivity(Intent.createChooser(target,"Abrir arquivo original").putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS,arrayOf(android.content.ComponentName(context,MainActivity::class.java))))
  }catch(e:Exception){error="Nenhum leitor compatível disponível para abrir este arquivo."}
 }
 LaunchedEffect(library.scannedRevision,library.pendingOpen,library.scanning){
  val pending=library.pendingOpen
  if(pending!=null&&!library.scanning&&library.scannedRevision==library.revision){
   library.pendingOpen=null
   val doc=library.docs.find{hymnDocumentIdentity(it.uri)==hymnDocumentIdentity(pending)}
   if(doc!=null)read(doc) else error="Arquivo não reconhecido ou indisponível. Selecione TXT, PDF ou DOCX."
  }
 }
 hiding?.let{doc->AlertDialog(onDismissRequest={hiding=null},title={Text("Remover da lista?")},text={Text(doc.title+" ficará oculto no aplicativo. O arquivo original continuará no celular.")},confirmButton={TextButton(onClick={library.hide(doc);hiding=null}){Text("Remover")}},dismissButton={TextButton(onClick={hiding=null}){Text("Cancelar")}})}
 Column(modifier,verticalArrangement=Arrangement.spacedBy(10.dp)){
  Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
   IconButton(onClick=onBack){Icon(Icons.Default.ArrowBack,contentDescription="Voltar")}
   Column(Modifier.weight(1f)){Text("Hinos no celular",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.SemiBold);Text("Busca offline • sem login",color=MaterialTheme.colorScheme.primary,style=MaterialTheme.typography.bodySmall)}
  }
  OutlinedTextField(value=q,onValueChange={library.query=it},modifier=Modifier.fillMaxWidth(),singleLine=true,label={Text("Buscar hino, número ou pasta")})
  Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
   Text("Buscar também nas letras",modifier=Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
   Switch(checked=library.inLyrics,onCheckedChange={library.inLyrics=it})
  }
  Button(onClick={folderPicker.launch(null)},enabled=loading==null,modifier=Modifier.fillMaxWidth()){Text("Escolher pasta de hinos do celular")}
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
   OutlinedButton(onClick={filePicker.launch(arrayOf("text/plain","application/pdf","application/vnd.openxmlformats-officedocument.wordprocessingml.document"))},enabled=loading==null,modifier=Modifier.weight(1f)){Text("Abrir arquivos")}
   OutlinedButton(onClick={library.refresh()},enabled=!library.scanning&&loading==null,modifier=Modifier.weight(1f)){Text("Atualizar")}
  }
  if(library.treeCount>0)TextButton(onClick={manage=!manage},modifier=Modifier.fillMaxWidth()){Text(if(manage)"Ocultar pastas vinculadas" else "Pastas vinculadas (${library.treeCount})")}
  if(library.hiddenCount>0)TextButton(onClick={library.restoreHidden()}){Text("Restaurar ${library.hiddenCount} hinos ocultos")}
  if(library.scanning||loading!=null||searching)LinearProgressIndicator(Modifier.fillMaxWidth())
  if(library.message.isNotBlank())Text(library.message,style=MaterialTheme.typography.bodySmall)
  if(searching)Text("Buscando nas letras: $checked de $total",style=MaterialTheme.typography.bodySmall)
  else if(failedSearch>0)Text("$failedSearch arquivos não puderam ser pesquisados pelo texto.",style=MaterialTheme.typography.bodySmall)
  if(error.isNotBlank())Text(error,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
  failed?.let{doc->TextButton(onClick={original(doc)}){Text("Abrir arquivo original")}}
  if(documents.size>1)OutlinedButton(enabled=!library.scanning&&loading==null,onClick={arranging=documents},modifier=Modifier.fillMaxWidth()){Text("Organizar hinos")}
  Text("${results.size} hinos encontrados",style=MaterialTheme.typography.titleSmall)
  if(documents.size>1&&results.isNotEmpty())Text("Toque no número para mudar a posição.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
  LazyColumn(Modifier.weight(1f).fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp),contentPadding=PaddingValues(bottom=16.dp)){
   if(manage)items(library.labels.toList(),key={"source:"+it.first}){(id,name)->Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Text(name,Modifier.weight(1f));TextButton(onClick={library.removeTree(id)}){Text("Desvincular")}}}
   if(library.sourceCount==0&&!library.scanning)item{Text("Selecione a pasta onde guardou as letras. O aplicativo lembrará da pasta autorizada. Formatos: TXT, PDF e DOCX.")}
   else if(results.isEmpty()&&!library.scanning&&!searching)item{Text(if(q.isBlank())"Nenhum hino legível encontrado nesta seleção. Escolha outra pasta ou arquivo." else "Nenhum hino com essa busca.")}
   items(results,key={it.uri.toString()}){doc->
    Card(onClick={read(doc)},enabled=loading==null,shape=RoundedCornerShape(20.dp),modifier=Modifier.fillMaxWidth()){
     Row(Modifier.padding(14.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
      val index=documents.indexOf(doc)
      HymnNumber(index+1,onEdit=if(documents.size>1&&!library.scanning&&loading==null){{editingPosition=documents to index}}else null)
      Column(Modifier.weight(1f)){Text(doc.title,fontWeight=FontWeight.SemiBold);Text(doc.format+" • "+doc.path,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)}
      IconButton(enabled=loading==null,onClick={hiding=doc}){Icon(Icons.Default.Delete,contentDescription="Remover "+doc.title+" da lista",tint=MaterialTheme.colorScheme.onSurfaceVariant)}
     }
    }
   }
  }
 }
}
