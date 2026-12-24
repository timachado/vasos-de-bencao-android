package br.com.timachado.vasos

import android.os.Bundle
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.CancellationException
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.gestures.scrollBy
import android.view.WindowManager

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.foundation.lazy.LazyRow

import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class Song(val title:String,val artist:String,val key:String,val category:String,val lyrics:String,val youtube:String="",val notes:String="")
private data class LibraryPositionRequest(val songs:List<Song>,val from:Int,val key:String,val store:android.content.SharedPreferences)

class MainActivity: ComponentActivity() {
 private var incomingFiles by mutableStateOf<List<android.net.Uri>>(emptyList())
 private fun receiveFiles(intent:Intent?){
  if(intent==null)return
  val uris=when(intent.action){
   Intent.ACTION_VIEW->listOfNotNull(intent.data)
   Intent.ACTION_SEND,Intent.ACTION_SEND_MULTIPLE->{
    val clip=intent.clipData
    if(clip!=null)(0 until minOf(clip.itemCount,50)).mapNotNull{clip.getItemAt(it).uri}
    else if(intent.action==Intent.ACTION_SEND)listOfNotNull(intent.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM))
    else intent.getParcelableArrayListExtra<android.net.Uri>(Intent.EXTRA_STREAM).orEmpty().take(50)
   }
   else->emptyList()
  }.filter{it.scheme=="content"}.distinct()
  if(uris.isNotEmpty())incomingFiles=uris
 }
 override fun onNewIntent(intent:Intent){
  super.onNewIntent(intent);setIntent(intent);receiveFiles(intent)
 }
 override fun onCreate(savedInstanceState:Bundle?) {
  super.onCreate(savedInstanceState)
  receiveFiles(intent)
  val vault=SessionVault(this)
  val prefs=getSharedPreferences("vasos",MODE_PRIVATE)
  val defaults=emptyList<Song>()
  setContent {
   var songs by remember { mutableStateOf(loadSongs(prefs,defaults)) }
   var sets by remember { mutableStateOf(loadSets(prefs)) }
   val personalStore=getSharedPreferences("personal_hymns_v1",MODE_PRIVATE)
   var personalSongs by remember{mutableStateOf(loadSongs(personalStore,emptyList()))}
   var personalSets by remember{mutableStateOf(loadSets(personalStore))}
   var personalFavorites by remember{mutableStateOf(personalStore.getStringSet("favorites",emptySet()).orEmpty().toSet())}
   var personal by rememberSaveable{mutableStateOf(prefs.getBoolean("personal_view",songs.isEmpty()&&prefs.getString("favorite_owner","demo")=="demo"))}
   LaunchedEffect(personal){prefs.edit().putBoolean("personal_view",personal).apply()}
   val scope=rememberCoroutineScope()
   var session by remember { mutableStateOf<CloudSession?>(null) }
   var revision by remember { mutableStateOf(-1L) }
   var busy by remember { mutableStateOf(false) }
   var status by remember { mutableStateOf("Modo offline • entre para sincronizar") }
   var loginDialog by remember { mutableStateOf(false) }
   var accessDialog by remember { mutableStateOf(false) }
   var settingsDialog by remember { mutableStateOf(false) }
   var profileDialog by remember { mutableStateOf(false) }
   var profileRevision by remember { mutableStateOf(0) }
   var letrasSearch by rememberSaveable{mutableStateOf(false)}
   var metronomeDialog by remember { mutableStateOf(false) }
   var repertoireFilter by rememberSaveable { mutableStateOf("Programados") }
   var favorites by remember { mutableStateOf(prefs.getStringSet("favorites",emptySet())!!.toSet()) }
   var favoriteOwner by remember { mutableStateOf(prefs.getString("favorite_owner","demo")?:"demo") }
   fun changeFavorites(next:Set<String>){
    val owner=favoriteOwner
    val edit=prefs.edit()
    if(owner!="demo"){
     val pending=prefs.getStringSet("fav_pending_"+owner,emptySet())!!.toMutableSet()
     for(title in (favorites-next)+(next-favorites)){
      pending.remove("+"+title);pending.remove("-"+title)
      pending.add((if(title in next)"+" else "-")+title)
     }
     edit.putStringSet("fav_pending_"+owner,pending)
    }
    favorites=next;edit.putStringSet("favorites",next).apply()
   }
   fun switchFavorites(owner:String){
    if(favoriteOwner==owner)return
    prefs.edit().putStringSet("favorites_owner_"+favoriteOwner,favorites).apply()
    favoriteOwner=owner
    favorites=prefs.getStringSet("favorites_owner_"+owner,emptySet())!!.toSet()
    prefs.edit().putString("favorite_owner",owner).putStringSet("favorites",favorites).apply()
   }
   fun clearGroupAccess(reason:String){
    vault.clear();session=null;revision=-1;accessDialog=false;status=reason
    prefs.edit().remove("songs_v1").remove("sets_v1").apply()
    runCatching{MeetingReminder.reconcile(this@MainActivity,emptyList())}
    songs=defaults;sets=emptyList();switchFavorites("demo");personal=true
   }
   fun signOut(){
    val active=session
    clearGroupAccess("Você saiu do grupo")
    if(active!=null)scope.launch{runCatching{Cloud.logout(active)}}
   }
   var formError by remember { mutableStateOf("") }
   var needsReload by remember { mutableStateOf(false) }
   var draftConflict by remember { mutableStateOf(false) }
   val leader=session?.role=="leader" && revision>=0
   val canEdit=leader && !busy
   val canChange=personal||canEdit
   var backupStatus by remember { mutableStateOf("") }
   val backupContext=LocalContext.current
   var reminderSet by remember { mutableStateOf<WorshipSet?>(null) }
   val reminderPermission=androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()){granted->
    val target=reminderSet;reminderSet=null
    status=if(granted&&target!=null&&session!=null&&sets.any{it.id==target.id&&it.date==target.date}&&runCatching{MeetingReminder.schedule(backupContext,target)}.getOrDefault(false))"Lembrete agendado para aproximadamente 8h." else "Lembrete não agendado."
   }
   var pdfSet by remember { mutableStateOf<WorshipSet?>(null) }
   val pdfPicker=androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/pdf")){uri->
    val draft=pdfSet;pdfSet=null
    if(uri!=null&&draft!=null&&!busy){
     busy=true
     scope.launch{try{
      kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){
       backupContext.contentResolver.openOutputStream(uri,"wt")?.use{writeRepertoirePdf(draft,it)}?:throw java.io.IOException("Arquivo indisponível")
      }
      status="Repertório PDF salvo com sucesso."
     }catch(e:CancellationException){throw e}catch(e:Exception){status="Não foi possível exportar o PDF."}finally{busy=false}}
    }
   }
   val backupPicker=androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")){uri->
    if(uri!=null&&leader&&!busy){
     val payload=org.json.JSONObject().put("format","vasos-catalog").put("version",1).put("revision",revision)
     val a=org.json.JSONArray()
     songs.forEach{a.put(org.json.JSONObject().put("title",it.title).put("artist",it.artist).put("key",it.key).put("category",it.category).put("lyrics",it.lyrics).put("youtube",it.youtube).put("notes",it.notes))}
     val b=org.json.JSONArray()
     sets.forEach{v->val e=org.json.JSONArray();v.entries.forEach{e.put(org.json.JSONArray().put(it.first).put(it.second))};b.put(org.json.JSONObject().put("id",v.id).put("title",v.title).put("date",v.date).put("entries",e))}
     val bytes=payload.put("songs",a).put("repertories",b).toString(2).toByteArray(Charsets.UTF_8)
     busy=true
     scope.launch{try{
      kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){backupContext.contentResolver.openOutputStream(uri,"wt")?.use{it.write(bytes)}?:throw java.io.IOException("Arquivo indisponível")}
      backupStatus="Backup exportado com sucesso."
     }catch(e:CancellationException){throw e}catch(e:Exception){backupStatus="Não foi possível salvar o backup."}finally{busy=false}}
    }
   }

   var setEditor by remember { mutableStateOf(false) }
   var currentSet by remember { mutableStateOf<WorshipSet?>(null) }
   var editing by remember { mutableStateOf<Song?>(null) }
   var editor by remember { mutableStateOf(false) }
   var discovery by remember { mutableStateOf(false) }
   var bulkImport by remember { mutableStateOf(false) }
   var newSongSeed by remember { mutableStateOf<Song?>(null) }
   var deleting by remember { mutableStateOf<Song?>(null) }
   var deletingSet by remember { mutableStateOf<WorshipSet?>(null) }
   var removingEntry by remember{mutableStateOf<Pair<WorshipSet,Int>?>(null)}
   var restoreDraft by remember { mutableStateOf<Pair<List<Song>,List<WorshipSet>>?>(null) }
   var sortingLibrary by remember{mutableStateOf<List<Song>?>(null)}
   var sortingSet by remember{mutableStateOf<WorshipSet?>(null)}
   var editingLibraryPosition by remember{mutableStateOf<LibraryPositionRequest?>(null)}
   var editingSetPosition by remember{mutableStateOf<Pair<WorshipSet,Int>?>(null)}
   val formOpen=editingLibraryPosition!=null||editingSetPosition!=null||sortingLibrary!=null||sortingSet!=null||bulkImport||discovery||letrasSearch||removingEntry!=null||editor||setEditor||deleting!=null||deletingSet!=null||accessDialog||loginDialog||settingsDialog||profileDialog||metronomeDialog||restoreDraft!=null
   fun acceptCatalog(c:CloudCatalog){
    if(!prefs.getBoolean("cloud_cache_initialized",false)){prefs.edit().putString("pre_cloud_songs",prefs.getString("songs_v1",null)).putString("pre_cloud_sets",prefs.getString("sets_v1",null)).putBoolean("cloud_cache_initialized",true).commit()}
    prefs.edit().putString("songs_v1",c.songs.toString()).putString("sets_v1",c.repertories.toString()).apply()
    songs=loadSongs(prefs,defaults);sets=loadSets(prefs);revision=c.revision
    runCatching{MeetingReminder.reconcile(backupContext,sets)}
   }
   suspend fun validSession(active:CloudSession):CloudSession{if(System.currentTimeMillis()<active.expiresAt-60000)return active;val renewed=Cloud.refresh(active);session=renewed;switchFavorites(renewed.userId);runCatching{vault.save(renewed.refresh)};return renewed}
   fun googleLogin(){
    if(busy)return
    busy=true;status="Entrando com Google..."
    scope.launch{
     try{
      val nonceBytes=ByteArray(32).also{java.security.SecureRandom().nextBytes(it)}
      val nonce=android.util.Base64.encodeToString(nonceBytes,android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING)
      val hashed=java.security.MessageDigest.getInstance("SHA-256").digest(nonce.toByteArray(Charsets.UTF_8)).joinToString(""){"%02x".format(it.toInt() and 255)}
      val option=com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption.Builder("170274274770-lvq08et2uddiqvoq0vbhlha5q9bc6qag.apps.googleusercontent.com").setNonce(hashed).build()
      val request=androidx.credentials.GetCredentialRequest.Builder().addCredentialOption(option).build()
      val result=androidx.credentials.CredentialManager.create(this@MainActivity).getCredential(this@MainActivity,request)
      val credential=result.credential
      require(credential is androidx.credentials.CustomCredential && credential.type==com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL)
      val token=com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.createFrom(credential.data).idToken
      val active=Cloud.finishGoogleLogin(Cloud.googleIdentity(token,nonce))
      val c=Cloud.catalog(active)
      switchFavorites(active.userId);acceptCatalog(c);session=active;runCatching{vault.save(active.refresh)}
      status="Catálogo atualizado";loginDialog=false;settingsDialog=false;personal=false
     }catch(e:CancellationException){throw e}catch(e:AccessRevokedException){status="Seu acesso ao grupo não está disponível. Fale com o responsável pelo grupo."}catch(e:androidx.credentials.exceptions.GetCredentialCancellationException){status="A seleção da conta Google não foi concluída. Tente novamente."}catch(e:androidx.credentials.exceptions.NoCredentialException){status="Nenhuma conta Google disponível. Confira sua conta e os serviços Google Play."}catch(e:Exception){status="Não foi possível entrar com Google. Verifique sua conexão e tente novamente."}finally{busy=false}
    }
   }
   fun sync(){val active=session?:return;if(busy)return;busy=true;scope.launch{try{acceptCatalog(Cloud.catalog(validSession(active)));status="Catálogo atualizado"}catch(e:CancellationException){throw e}catch(e:AccessRevokedException){clearGroupAccess(e.message.orEmpty())}catch(e:Exception){status="Sem sincronização • catálogo salvo neste aparelho"}finally{busy=false}}}
   fun publish(newSongs:List<Song>,newSets:List<WorshipSet>,onSuccess:()->Unit){
    val active=session?:return
    if(!canEdit||needsReload||draftConflict)return
    formError="";busy=true
    scope.launch{try{
     val a=org.json.JSONArray();newSongs.forEach{a.put(org.json.JSONObject().put("title",it.title).put("artist",it.artist).put("key",it.key).put("category",it.category).put("lyrics",it.lyrics).put("youtube",it.youtube).put("notes",it.notes))}
     val b=org.json.JSONArray();newSets.forEach{v->val e=org.json.JSONArray();v.entries.forEach{e.put(org.json.JSONArray().put(it.first).put(it.second))};b.put(org.json.JSONObject().put("id",v.id).put("title",v.title).put("date",v.date).put("entries",e))}
     acceptCatalog(Cloud.publish(validSession(active),revision,a,b));status="Alterações publicadas";onSuccess()
    }catch(e:CancellationException){throw e}catch(e:AccessRevokedException){clearGroupAccess(e.message.orEmpty());editor=false;setEditor=false;bulkImport=false;deleting=null;deletingSet=null;removingEntry=null}catch(e:CatalogConflictException){needsReload=true;formError=e.message.orEmpty();status="Catálogo alterado em outro aparelho"}catch(e:Exception){formError=e.message?:"Falha ao publicar. Tente novamente.";status="Alterações ainda não publicadas"}finally{busy=false}}
   }
   fun saveView(newSongs:List<Song>,newSets:List<WorshipSet>,onSuccess:()->Unit){
    if(personal){
     storeSongs(personalStore,newSongs);storeSets(personalStore,newSets)
     personalSongs=newSongs;personalSets=newSets;onSuccess()
    }else publish(newSongs,newSets,onSuccess)
   }
   fun resetForm(){formError="";needsReload=false;draftConflict=false}
   val restorePicker=androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()){uri->
    if(uri!=null&&canEdit){
     busy=true;backupStatus=""
     scope.launch{try{
      restoreDraft=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){
       val raw=backupContext.contentResolver.openInputStream(uri)?.use{input->
        val out=java.io.ByteArrayOutputStream();val buf=ByteArray(8192)
        while(true){val n=input.read(buf);if(n<0)break;require(out.size()+n<=4*1024*1024);out.write(buf,0,n)}
        out.toString("UTF-8")
       }?:throw java.io.IOException()
       val root=org.json.JSONObject(raw)
       require(root.getString("format")=="vasos-catalog"&&root.getInt("version")==1)
       val a=root.getJSONArray("songs");val b=root.getJSONArray("repertories")
       require(a.length()<=5000&&b.length()<=5000)
       val keyPattern=Regex("^[A-G][#b]?m?$")
       val restoredSongs=(0 until a.length()).map{i->
        val o=a.getJSONObject(i)
        val item=Song(o.getString("title").trim(),o.getString("artist"),o.getString("key"),o.getString("category"),o.getString("lyrics"),o.optString("youtube"),o.optString("notes"))
        require(item.title.isNotBlank()&&hasSongContent(item.lyrics,item.youtube)&&keyPattern.matches(item.key)&&item.category in categories)
        require(item.youtube.isBlank()||android.net.Uri.parse(item.youtube).let{it.scheme=="https"&&it.host in listOf("youtube.com","www.youtube.com","youtu.be","m.youtube.com")})
        item
       }
       require(restoredSongs.map{it.title.lowercase(java.util.Locale.ROOT)}.distinct().size==restoredSongs.size)
       val titles=restoredSongs.map{it.title}.toSet()
       val restoredSets=(0 until b.length()).map{i->
        val o=b.getJSONObject(i);val e=o.getJSONArray("entries")
        val entries=(0 until e.length()).map{j->val x=e.getJSONArray(j);val title=x.getString(0);val key=x.getString(1);require(title in titles&&keyPattern.matches(key));title to key}
        val item=WorshipSet(o.getString("id"),o.getString("title"),o.getString("date"),entries)
        require(item.id.isNotBlank()&&item.title.isNotBlank());java.time.LocalDate.parse(item.date);item
       }
       require(restoredSets.map{it.id}.distinct().size==restoredSets.size)
       val removed=restoredSongs.filter(::isLegacyDemo).map{it.title}.toSet()
       restoredSongs.filterNot(::isLegacyDemo) to restoredSets.map{set->set.copy(entries=set.entries.filterNot{it.first in removed})}
      }
     }catch(e:CancellationException){throw e}catch(e:Exception){backupStatus="Backup inválido, incompatível ou maior que 4 MB."}finally{busy=false}}
    }
   }

   fun reloadDraft(){
    val active=session?:return
    if(busy)return
    busy=true
    scope.launch{
     try{
      acceptCatalog(Cloud.catalog(validSession(active)))
      val originalSong=editing.takeIf{editor}?:deleting
      val originalSet=currentSet.takeIf{setEditor}?:deletingSet
      draftConflict=(originalSong!=null&&songs.find{it.title==originalSong.title}!=originalSong)||
        (originalSet!=null&&sets.find{it.id==originalSet.id}!=originalSet)
      needsReload=false
      formError=if(draftConflict)"Este item também mudou em outro aparelho. Copie as alterações deste formulário e reabra o item atualizado." else "Catálogo atualizado. Confira e salve novamente."
      status="Catálogo atualizado"
     }catch(e:CancellationException){throw e}catch(e:AccessRevokedException){clearGroupAccess(e.message.orEmpty());editor=false;setEditor=false;deleting=null;deletingSet=null}catch(e:Exception){formError="Não foi possível atualizar. Verifique a internet e tente novamente."}finally{busy=false}
    }
   }
   LaunchedEffect(Unit){
    val token=vault.load()
    if(token!=null){busy=true;try{
     val active=Cloud.refresh(CloudSession("",token,"",0L));runCatching{vault.save(active.refresh)};session=active;switchFavorites(active.userId);acceptCatalog(Cloud.catalog(active));status="Catálogo atualizado"
    }catch(e:AccessRevokedException){clearGroupAccess(e.message.orEmpty())}catch(e:Exception){status="Modo offline • entre novamente se necessário"}finally{busy=false}}
   }
   LaunchedEffect(session?.userId){
    while(session!=null){
     val active=session?:break
     val owner=active.userId
     val key="fav_pending_"+owner
     try{
      if(favoriteOwner==owner&&!busy){
       if(!prefs.getBoolean("fav_migrated_"+owner,false)){
        val pending=prefs.getStringSet(key,emptySet())!!.toMutableSet()
        favorites.forEach{if("-"+it !in pending)pending.add("+"+it)}
        prefs.edit().putStringSet(key,pending).putBoolean("fav_migrated_"+owner,true).apply()
       }
       val pending=prefs.getStringSet(key,emptySet())!!.toSet()
       for(op in pending){
        if(session?.userId!=owner)break
        Cloud.favorite(active,op.drop(1),op.startsWith("+"))
        val current=prefs.getStringSet(key,emptySet())!!.toMutableSet()
        current.remove(op);prefs.edit().putStringSet(key,current).apply()
       }
       val remote=Cloud.favorites(active)
       if(session?.userId==owner&&favoriteOwner==owner){
        val remaining=prefs.getStringSet(key,emptySet())!!.toSet()
        favorites=(remote+remaining.filter{it.startsWith("+")}.map{it.drop(1)})-remaining.filter{it.startsWith("-")}.map{it.drop(1)}.toSet()
        prefs.edit().putStringSet("favorites",favorites).apply()
       }
      }
     }catch(e:CancellationException){throw e}catch(e:Exception){}
     delay(15000)
    }
   }
   val systemDark=isSystemInDarkTheme()
   var dark by remember { mutableStateOf(prefs.getBoolean("dark",systemDark)) }
   var category by rememberSaveable { mutableStateOf("Todas") }
   var tab by rememberSaveable { mutableStateOf("Início") }
   var folderFilter by remember(favoriteOwner,personal){mutableStateOf<String?>(null)}
   var foldersRevision by remember{mutableStateOf(0)}
   var foldersOpen by remember{mutableStateOf(false)}
   var folderEditName by remember(favoriteOwner,personal){mutableStateOf<String?>(null)}
   val folderStore=remember(favoriteOwner,personal){getSharedPreferences("song_folders_"+(if(personal)"demo" else favoriteOwner),MODE_PRIVATE)}
   val folders=remember(folderStore,foldersRevision){folderStore.all.keys.sorted()}
   fun associateFolder(titles:List<String>,destination:String?=folderFilter){destination?.trim()?.takeIf{it.isNotEmpty()}?.let{n->folderStore.edit().putStringSet(n,folderStore.getStringSet(n,emptySet()).orEmpty()+titles).apply();foldersRevision++}}
   fun replaceFolderTitle(old:String,new:String?){val edit=folderStore.edit();folderStore.all.keys.forEach{n->val members=folderStore.getStringSet(n,emptySet()).orEmpty();if(old in members)edit.putStringSet(n,(members-old)+listOfNotNull(new))};edit.apply();foldersRevision++}
   val viewSongs=if(personal)personalSongs else songs
   val viewSets=if(personal)personalSets else sets
   val viewFavorites=if(personal)personalFavorites else favorites
   fun changeViewFavorites(next:Set<String>){if(personal){personalFavorites=next;personalStore.edit().putStringSet("favorites",next).apply()}else changeFavorites(next)}
   val catalogTitles=remember(viewSongs){viewSongs.map{it.title}}
   val folderMembership=remember(folderStore,foldersRevision,catalogTitles){folders.associateWith{resolveFolderTitles(folderStore.getStringSet(it,emptySet()).orEmpty(),catalogTitles)}}
   val folderSongs=folderFilter?.let{folderMembership[it].orEmpty()}
   val orderStore=remember(favoriteOwner,personal){getSharedPreferences("hymn_order_v1_"+(if(personal)"personal" else favoriteOwner),MODE_PRIVATE)}
   var orderRevision by remember{mutableIntStateOf(0)}
   val orderScope=when{tab=="Favoritas"->"favorites";tab=="Músicas"&&folderFilter!=null->"folder:"+folderFilter;else->"all"}
   val scopedSongs=remember(viewSongs,tab,folderSongs,viewFavorites){sortedSongs(viewSongs.filter{(tab!="Músicas"||folderSongs==null||it.title in folderSongs)&&(tab!="Favoritas"||it.title in viewFavorites)})}
   val orderedScope=remember(scopedSongs,orderStore,orderScope,orderRevision){applyHymnOrder(scopedSongs,readHymnOrder(orderStore,orderScope),::songOrderIdentity)}
   val allOrdered=remember(viewSongs,orderStore,orderRevision){applyHymnOrder(sortedSongs(viewSongs),readHymnOrder(orderStore,"all"),::songOrderIdentity)}
   var search by rememberSaveable { mutableStateOf("") }
   var selected by remember { mutableStateOf<Song?>(null) }
   var offlineMode by rememberSaveable{mutableStateOf(false)}
   val offlineLibrary=remember{OfflineHymnLibrary(applicationContext)}
   var chords by rememberSaveable { mutableStateOf(prefs.getBoolean("show_chords",true)) }
   var font by rememberSaveable { mutableStateOf(prefs.getInt("font_size",24).coerceIn(16,42)) }
   var shift by rememberSaveable { mutableStateOf(0) }
   var stage by remember { mutableStateOf(false) }
   var auto by remember { mutableStateOf(false) }
   var countdown by remember { mutableStateOf(0) }
   fun toggleScroll(){if(auto||countdown>0){auto=false;countdown=0}else countdown=3}
   LaunchedEffect(countdown){if(countdown>0){delay(1000);if(countdown==1){countdown=0;auto=true}else countdown--}}
   var speed by remember { mutableStateOf(prefs.getFloat("stage_speed",36f).coerceIn(12f,96f)) }
   val pauseRefresh by rememberUpdatedState(formOpen||stage)
   LaunchedEffect(session!=null){
    while(session!=null){delay(60000);if(!busy&&session!=null&&!pauseRefresh)sync()}
   }
   LaunchedEffect(viewSongs,stage,formOpen){
    if(!offlineMode&&!stage&&!formOpen)selected?.let{old->
     val newest=viewSongs.find{it.title==old.title}
     if(newest!=old)selected=newest
    }
   }
   var openedSet by remember { mutableStateOf<WorshipSet?>(null) }
   var entryIndex by remember { mutableStateOf(-1) }
   fun openSong(item:Song){offlineMode=false;openedSet=null;entryIndex=-1;shift=0;selected=item;auto=false;stage=false}
   fun openEntry(set:WorshipSet,index:Int){
    val entry=set.entries.getOrNull(index)?:return
    val item=viewSongs.find{it.title==entry.first}?:return
    offlineMode=false;openedSet=set;entryIndex=index;shift=if(item.key.isBlank()||entry.second.isBlank())0 else shiftBetween(item.key,entry.second);selected=item;auto=false
   }
   fun stepEntry(direction:Int){
    val set=openedSet?:return
    val range=if(direction>0) (entryIndex+1)..set.entries.lastIndex else (entryIndex-1) downTo 0
    range.firstOrNull{index->viewSongs.any{it.title==set.entries[index].first}}?.let{openEntry(set,it)}
   }
   val prevEntry=openedSet?.entries?.take(entryIndex.coerceAtLeast(0))?.any{e->viewSongs.any{it.title==e.first}}==true
   val nextEntry=openedSet?.entries?.drop(entryIndex+1)?.any{e->viewSongs.any{it.title==e.first}}==true
   val homeScroll=rememberScrollState()
   val musicScroll=rememberScrollState()
   val setsScroll=rememberScrollState()
   val favoritesScroll=rememberScrollState()
   val listScroll=when(tab){"Músicas"->musicScroll;"Repertórios"->setsScroll;"Favoritas"->favoritesScroll;else->homeScroll}
   val scroll=rememberScrollState()
   fun openFolder(name:String?){offlineMode=false;folderFilter=name;category="Todas";search="";tab="Músicas";selected=null;scope.launch{musicScroll.scrollTo(0)}}
   fun startSong(seed:Song?=null){if(!personal&&!canEdit)personal=true;resetForm();editing=null;newSongSeed=seed;editor=true;offlineMode=false}
   fun switchCatalog(local:Boolean){if(personal!=local){personal=local;selected=null;openedSet=null;entryIndex=-1;folderFilter=null;category="Todas";search="";resetForm()}}
   fun openOfflineLibrary(){stage=false;offlineMode=true;tab="Músicas";selected=null;openedSet=null;entryIndex=-1;auto=false;countdown=0}
   fun openOfflineHymn(item:Song){offlineMode=true;openedSet=null;entryIndex=-1;shift=0;selected=item;auto=false;countdown=0;stage=false;scope.launch{scroll.scrollTo(0)}}
   val pixelsPerSecond=with(LocalDensity.current){speed.dp.toPx()}
   LaunchedEffect(auto,stage,speed,selected,entryIndex,formOpen){
    if(auto&&selected!=null&&!formOpen){
     var last=withFrameNanos{it}
     while(auto&&selected!=null){
      val frame=withFrameNanos{it}
      if(scroll.maxValue!=Int.MAX_VALUE&&scroll.value>=scroll.maxValue){auto=false;break}
      val seconds=((frame-last)/1_000_000_000.0).coerceIn(0.0,0.1)
      scroll.scrollBy((seconds*pixelsPerSecond).toFloat());last=frame
     }
    }
   }
   LaunchedEffect(chords,font,speed){prefs.edit().putBoolean("show_chords",chords).putInt("font_size",font).putFloat("stage_speed",speed).apply()}
   DisposableEffect(stage,selected!=null){
    val controller=androidx.core.view.WindowCompat.getInsetsController(window,window.decorView)
    if(stage){window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);controller.systemBarsBehavior=androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE;controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())}
    else {if(selected!=null)window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);controller.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())}
    onDispose{window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);controller.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())}
   }
   LaunchedEffect(selected?.title,stage,entryIndex){auto=false;countdown=0;scroll.scrollTo(0)}
   LaunchedEffect(formOpen){if(formOpen){auto=false;countdown=0}}

   var opening by remember { mutableStateOf(true) }
   LaunchedEffect(Unit){delay(1400);opening=false}
   val navy=Color(0xFF14243D)
   val gold=Color(0xFFD9B46A)
   MaterialTheme(colorScheme=if(stage) darkColorScheme(primary=gold,background=Color.Black,surface=Color.Black,onBackground=Color.White,onSurface=Color.White) else if(dark) darkColorScheme(primary=gold,onPrimary=navy,background=Color(0xFF101722),surface=Color(0xFF1C2737),surfaceVariant=Color(0xFF263449),secondaryContainer=Color(0xFF38465B),onSecondaryContainer=gold) else lightColorScheme(primary=navy,secondary=Color(0xFF80601D),background=Color(0xFFF3F5F9),surface=Color.White,surfaceVariant=Color(0xFFE8EDF5),secondaryContainer=Color(0xFFE4EAF4),onSecondaryContainer=navy)) {
    if(opening){
     val reveal = remember { Animatable(0f) }
     LaunchedEffect(Unit) { reveal.animateTo(1f, tween(520)) }
     Box(Modifier.fillMaxSize().background(Color.Black),contentAlignment=Alignment.Center){
      Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(16.dp)){
       BrandLogo(true,Modifier.fillMaxWidth(.82f).aspectRatio(1f).alpha(reveal.value))
       Text("Desenvolvido por T.I. Machado",color=Color(0xFFD9B46A),fontSize=13.sp)
      }
     }
    }else{
    if(loginDialog) CloudLogin(busy,onDismiss={if(!busy)loginDialog=false},onLogin={login,password,code->
     busy=true;status=if(code==null)"Entrando..." else "Ativando convite..."
     scope.launch{
      var activated=false
      try{
       if(code!=null){Cloud.activate(code,login,password);activated=true}
       val active=Cloud.login(login,password);val c=Cloud.catalog(active)
       switchFavorites(active.userId);acceptCatalog(c);session=active;runCatching{vault.save(active.refresh)}
       status="Catálogo atualizado";loginDialog=false;personal=false
      }catch(e:CancellationException){throw e}catch(e:Exception){
       status=if(activated)"Conta criada. Escolha Entrar e use seu nome de usuário e senha." else e.message?:"Falha no acesso"
      }finally{busy=false}
     }
    },status=status)
    restoreDraft?.let{draft->AlertDialog(onDismissRequest={if(!busy)restoreDraft=null},title={Text("Restaurar catálogo compartilhado?")},text={Column{Text("O backup contém ${draft.first.size} músicas e ${draft.second.size} repertórios. Esta operação substituirá o catálogo de todo o grupo. Exporte uma cópia atual antes de continuar.");if(formError.isNotBlank())Text(formError,color=MaterialTheme.colorScheme.error)}},confirmButton={TextButton(enabled=canEdit&&!needsReload&&!draftConflict,onClick={publish(draft.first,draft.second){restoreDraft=null;backupStatus="Backup restaurado com sucesso."}}){Text(if(busy)"Restaurando..." else "Restaurar")}},dismissButton={TextButton(enabled=!busy,onClick={restoreDraft=null;resetForm()}){Text("Cancelar")}})}
    if(metronomeDialog) MetronomeDialog{metronomeDialog=false}
    if(profileDialog) LocalProfileDialog(session?.userId?:"personal_device",session?.displayName.orEmpty(),session?.avatarUrl.orEmpty()){profileDialog=false;profileRevision++}
    if(settingsDialog) AlertDialog(onDismissRequest={settingsDialog=false},title={Text("Perfil e configurações")},text={Column(Modifier.heightIn(max=480.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)){
     Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
      ProfileAvatar(session?.userId?:"personal_device",session?.displayName.orEmpty(),session?.avatarUrl.orEmpty(),profileRevision,onClick={settingsDialog=false;profileDialog=true},size=64.dp)
      Column(Modifier.weight(1f)){
       Text(getSharedPreferences("profiles",MODE_PRIVATE).getString("name_"+(session?.userId?:"personal_device"),null).orEmpty().ifBlank{session?.displayName.orEmpty().ifBlank{"Meu perfil"}} ,style=MaterialTheme.typography.titleLarge)
       TextButton(onClick={settingsDialog=false;profileDialog=true}){Text("Editar foto e nome")}
      }
     }
     Text(if(session==null)"Uso pessoal • sem login" else if(session?.role=="leader")"Perfil: líder" else "Perfil: integrante")
     Text(status,style=MaterialTheme.typography.bodySmall)
     Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){Text("Tema escuro");Switch(checked=dark,onCheckedChange={dark=it;prefs.edit().putBoolean("dark",it).apply()})}
     Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){Text("Mostrar cifras");Switch(checked=chords,onCheckedChange={chords=it})}
     Text("Tamanho da letra: $font")
     Slider(value=font.toFloat(),onValueChange={font=it.toInt()},valueRange=16f..42f,steps=25)
     Text("Velocidade do modo palco")
     Slider(value=speed,onValueChange={speed=it},valueRange=12f..96f)
     OutlinedButton(onClick={settingsDialog=false;metronomeDialog=true}){Text("Metrônomo de ensaio")}
     if(session==null) Column{Button(enabled=!busy,onClick={settingsDialog=false;googleLogin()},modifier=Modifier.fillMaxWidth()){Text("Continuar com Google")};TextButton(enabled=!busy,onClick={settingsDialog=false;loginDialog=true}){Text("Acessar conta antiga")}}
     else Column{
       OutlinedButton(enabled=!busy,onClick={sync()}){Text("Atualizar catálogo do grupo")}
       if(leader)OutlinedButton(enabled=!busy,onClick={settingsDialog=false;accessDialog=true}){Text("Acessos do grupo")}
       TextButton(enabled=!busy,onClick={settingsDialog=false;signOut()}){Text("Sair da conta")}
      }
     if(leader){OutlinedButton(enabled=!busy,onClick={backupPicker.launch("Vasos-backup-"+java.time.LocalDate.now()+".json")}){Text("Exportar backup do catálogo")};OutlinedButton(enabled=canEdit,onClick={resetForm();restorePicker.launch(arrayOf("application/json","text/plain","application/octet-stream"))}){Text("Restaurar backup")};if(backupStatus.isNotBlank())Text(backupStatus,style=MaterialTheme.typography.bodySmall)}
     UpdateCheckButton()
     Text("Desenvolvido por T.I. Machado",style=MaterialTheme.typography.bodySmall)
    }},confirmButton={TextButton(onClick={settingsDialog=false}){Text("Concluir")}})
    if(accessDialog&&leader) GroupAccessDialog(
     sessionProvider={val active=session?:throw AccessRevokedException();validSession(active)},
     onDismiss={accessDialog=false}
    )
    editingLibraryPosition?.let{request->
      val current=if(request.key=="all")allOrdered else orderedScope
      val unchanged=orderStore===request.store&&current==request.songs&&(request.key=="all"||request.key==orderScope)
      HymnPositionDialog(request.songs[request.from].title,request.from+1,request.songs.size,onDismiss={editingLibraryPosition=null},canSave=unchanged,error=if(!unchanged)"A lista mudou. Feche e abra novamente." else "",onSave={to->
       if(unchanged){
        writeHymnOrder(request.store,request.key,moveHymn(request.songs,request.from,to).map(::songOrderIdentity))
        orderRevision++;editingLibraryPosition=null
        if(search.trim().removePrefix("#").toIntOrNull()!=null)search=""
        android.widget.Toast.makeText(backupContext,"Hino na posição "+(to+1),android.widget.Toast.LENGTH_SHORT).show()
       }
      })
     }
     editingSetPosition?.let{(original,from)->
      val unchanged=viewSets.find{it.id==original.id}==original
      HymnPositionDialog(original.entries[from].first,from+1,original.entries.size,busy=!personal&&busy,canSave=canChange&&unchanged&&(personal||(!needsReload&&!draftConflict)),error=if(!unchanged)"O repertório mudou. Feche e abra novamente." else formError,onDismiss={if(personal||!busy){editingSetPosition=null;resetForm()}},onSave={to->
       if(to==from)editingSetPosition=null else {
        val changed=original.copy(entries=moveHymn(original.entries,from,to))
        saveView(viewSongs,viewSets.map{if(it.id==changed.id)changed else it}){editingSetPosition=null;android.widget.Toast.makeText(backupContext,"Hino na posição "+(to+1),android.widget.Toast.LENGTH_SHORT).show()}
       }
      })
     }
     sortingLibrary?.let{original->
      HymnOrderDialog("Organizar hinos",original.mapIndexed{i,s->HymnOrderItem(i,s.title,s.artist)},onDismiss={sortingLibrary=null},onSave={ids->
       writeHymnOrder(orderStore,orderScope,ids.map{songOrderIdentity(original[it])});orderRevision++;sortingLibrary=null;status="Ordem dos hinos salva neste celular."
      },onReset={original.indices.sortedBy{foldSearch(original[it].title)}})
     }
     sortingSet?.let{original->
      val unchanged=viewSets.find{it.id==original.id}==original
      HymnOrderDialog("Organizar repertório",original.entries.mapIndexed{i,e->HymnOrderItem(i,e.first,e.second.takeIf{it.isNotBlank()}?.let{"Tom "+it}.orEmpty())},busy=!personal&&busy,canSave=canChange&&unchanged&&(personal||(!needsReload&&!draftConflict)),error=if(!unchanged)"O repertório mudou. Feche e abra novamente." else formError,onDismiss={if(personal||!busy){sortingSet=null;resetForm()}},onSave={ids->
       val changed=original.copy(entries=ids.map{original.entries[it]})
       saveView(viewSongs,viewSets.map{if(it.id==changed.id)changed else it}){sortingSet=null}
      })
     }
     if(setEditor&&(personal||leader)) SetEditor(currentSet,viewSongs,!personal&&busy,formError,personal||(!needsReload&&!draftConflict),if(!personal&&needsReload){{reloadDraft()}}else null,onDismiss={if(personal||!busy){setEditor=false;formError=""}},onSave={v->saveView(viewSongs,viewSets.filter{it.id!=v.id}+v){if(!personal)runCatching{MeetingReminder.reconcile(backupContext,viewSets.filter{it.id!=v.id}+v)};setEditor=false}},allowUnknownKey=personal)
    if(letrasSearch) LetrasSearchDialog(search,onDismiss={letrasSearch=false},onRegister={title,artist->letrasSearch=false;startSong(Song(title,artist,"","Adoração",""))})
    if(discovery) OnlineMusicDialog(search,true,viewSongs.map{it.title},onDismiss={discovery=false},onAdd={item->
     discovery=false;startSong(Song(item.title,item.artist,"","Adoração",""))
    },onListen={query->
     val uri=android.net.Uri.parse("https://www.youtube.com/results?search_query="+android.net.Uri.encode(query))
     runCatching{startActivity(Intent(Intent.ACTION_VIEW,uri))}.onFailure{status="Não foi possível abrir o YouTube."}
    },onManual={discovery=false;startSong()})
    if(incomingFiles.isNotEmpty()&&!bulkImport&&!formOpen&&(!busy||personal)) AlertDialog(
      onDismissRequest={incomingFiles=emptyList()},title={Text("Abrir no Vasos de Bênção")},
      text={Text("Leia os arquivos do celular sem internet ou login."+if(leader)" Se desejar, também pode publicá-los no catálogo do grupo." else "")},
      confirmButton={TextButton(onClick={offlineLibrary.addFiles(incomingFiles,false);incomingFiles=emptyList();openOfflineLibrary()}){Text("Abrir para leitura")}},
      dismissButton={Row{TextButton(onClick={if(!leader)personal=true;resetForm();bulkImport=true}){Text(if(leader&&!personal)"Importar ao grupo" else "Salvar no celular")};TextButton(onClick={incomingFiles=emptyList()}){Text("Cancelar")}}})
    if(bulkImport&&(personal||leader)) BulkImportDialog(viewSongs,!personal&&busy,formError,personal||(!needsReload&&!draftConflict),if(!personal&&needsReload){{reloadDraft()}}else null,
      onDismiss={if(personal||!busy){bulkImport=false;incomingFiles=emptyList()}},
      onSave={items,linked,destination->
       val finish:()->Unit={
        associateFolder(items.map{it.title}+linked,destination)
        bulkImport=false;incomingFiles=emptyList();openFolder(destination)
        status="Importação concluída • ${items.size} novos, ${linked.size} já cadastrados"
       }
       if(items.isEmpty())finish() else saveView(viewSongs+items,viewSets,finish)
      },initialFiles=incomingFiles,initialFolder=folderFilter,allowUnknownKey=personal)
    if(editor&&(personal||leader)) SongEditor(editing,!personal&&busy,formError,personal||(!needsReload&&!draftConflict),if(!personal&&needsReload){{reloadDraft()}}else null,onDismiss={if(personal||!busy){editor=false;newSongSeed=null;formError=""}},onSave={item->
     val old=editing
     val updatedSets=if(old!=null&&old.title!=item.title)updateSetReferences(viewSets,old.title,item.title) else viewSets
     saveView(viewSongs.filter{it.title!=old?.title}+item,updatedSets){
      if(old!=null&&old!=item){replaceHymnOrderIdentity(orderStore,songOrderIdentity(old),songOrderIdentity(item));orderRevision++}
       if(old==null)associateFolder(listOf(item.title)) else if(old.title!=item.title)replaceFolderTitle(old.title,item.title)
      if(old!=null&&old.title in viewFavorites){changeViewFavorites(viewFavorites-old.title+item.title)}
      category="Todas";search="";if(old==null)tab="Músicas"
      openSong(item)

      editor=false;newSongSeed=null
     }
    },existing=viewSongs.map{it.title},seed=newSongSeed,allowUnknownKey=personal)
    deleting?.let{item->
     val remaining=removeSavedSong(viewSongs,item)
      val stillExists=remaining.any{it.title==item.title}
      val occurrences=if(stillExists)0 else viewSets.sumOf{set->set.entries.count{it.first==item.title}}
     AlertDialog(onDismissRequest={if(!busy)deleting=null},title={Text("Excluir letra salva?")},text={Column{Text(item.title);Text(if(personal)"O hino será excluído da sua pasta pessoal. Arquivos originais do celular serão preservados." else "O hino será excluído do catálogo compartilhado do grupo.");if(occurrences>0)Text("Ela também será removida de "+occurrences+" posições nos repertórios.");if(formError.isNotBlank())Text(formError,color=MaterialTheme.colorScheme.error);if(needsReload)TextButton(enabled=!busy,onClick={reloadDraft()}){Text("Atualizar catálogo")}}},confirmButton={TextButton(enabled=canChange&&(personal||(!needsReload&&!draftConflict)),onClick={
      saveView(remaining,if(stillExists)viewSets else updateSetReferences(viewSets,item.title,null)){
       if(item !in remaining){replaceHymnOrderIdentity(orderStore,songOrderIdentity(item),null);orderRevision++}
        if(!stillExists){replaceFolderTitle(item.title,null);changeViewFavorites(viewFavorites-item.title)};selected=null;deleting=null
      }
     }){Text(if(busy)"Excluindo..." else "Excluir")}},dismissButton={TextButton(enabled=!busy,onClick={deleting=null}){Text("Cancelar")}})
    }
    deletingSet?.let{set->AlertDialog(onDismissRequest={if(!busy)deletingSet=null},title={Text("Excluir repertório?")},text={Column{Text(set.title);if(formError.isNotBlank())Text(formError,color=MaterialTheme.colorScheme.error);if(needsReload)TextButton(enabled=!busy,onClick={reloadDraft()}){Text("Atualizar catálogo")}}},confirmButton={TextButton(enabled=canChange&&(personal||(!needsReload&&!draftConflict)),onClick={saveView(viewSongs,viewSets.filter{it.id!=set.id}){runCatching{MeetingReminder.cancel(backupContext,set.id)};deletingSet=null}}){Text(if(busy)"Excluindo..." else "Excluir")}},dismissButton={TextButton(enabled=!busy,onClick={deletingSet=null}){Text("Cancelar")}})}
    removingEntry?.let{(original,index)->
      val current=viewSets.find{it.id==original.id}
      val title=original.entries.getOrNull(index)?.first.orEmpty()
      val unchanged=current==original
      AlertDialog(onDismissRequest={if(personal||!busy)removingEntry=null},title={Text("Remover hino deste repertório?")},text={Column{
       Text(title);Text("Somente a posição ${index+1} será removida de ${original.title}. A letra continuará na biblioteca.")
       if(!unchanged)Text("O repertório mudou. Feche e abra novamente para conferir.")
       if(formError.isNotBlank())Text(formError,color=MaterialTheme.colorScheme.error)
      }},confirmButton={TextButton(enabled=canChange&&unchanged&&(personal||(!needsReload&&!draftConflict)),onClick={
       val changed=removeRepertoireEntry(original,index)
       saveView(viewSongs,viewSets.map{if(it.id==changed.id)changed else it}){removingEntry=null}
      }){Text("Remover")}},dismissButton={TextButton(enabled=personal||!busy,onClick={removingEntry=null;resetForm()}){Text("Cancelar")}})
     }
     var confirmExit by remember { mutableStateOf(false) }
     BackHandler(!formOpen&&!confirmExit){
      when {
       stage -> {stage=false;auto=false}
       selected!=null -> {selected=null;auto=false;countdown=0;openedSet=null;entryIndex=-1}
        offlineMode -> {offlineMode=false}
       tab!="Início" -> {tab="Início";category="Todas";search=""}
       else -> confirmExit=true
      }
     }
     if(confirmExit) AlertDialog(onDismissRequest={confirmExit=false},title={Text("Sair do aplicativo?")},text={Text("Você pode voltar aos seus louvores quando quiser.")},confirmButton={TextButton(onClick={confirmExit=false;finish()}){Text("Sair")}},dismissButton={TextButton(onClick={confirmExit=false}){Text("Continuar")}})
    val stageSong=selected
    if(stage && stageSong!=null){
     Surface(color=Color.Black,contentColor=Color.White){StageReader(stageSong,shift,chords,font.coerceAtLeast(30),auto,speed,scroll,
      position=openedSet?.let{"${entryIndex+1} de ${it.entries.size}"},countdown=countdown,
      onExit={stage=false;auto=false;countdown=0},onAuto={toggleScroll()},onSpeed={speed=it},
      onFont={font=it.coerceIn(30,42)},onChords={chords=!chords},
      onShift={shift=Math.floorMod(shift+it,12)},onRestart={auto=false;countdown=0;scope.launch{scroll.scrollTo(0)}},
      onPrev=if(prevEntry){{stepEntry(-1)}}else null,onNext=if(nextEntry){{stepEntry(1)}}else null)}
    }else Scaffold(containerColor=MaterialTheme.colorScheme.background,topBar={if(selected==null&&!offlineMode)SimpleBrandHeader(dark,navy,gold,session,profileRevision,onTheme={dark=!dark;prefs.edit().putBoolean("dark",dark).apply()},onSettings={settingsDialog=true})},bottomBar={ if(selected==null) NavigationBar(containerColor=navy,contentColor=Color.White,tonalElevation=0.dp) { listOf("Início","Músicas","Repertórios","Favoritas").forEach { name -> NavigationBarItem(selected=tab==name,onClick={offlineMode=false;tab=name;category="Todas";search="";if(name=="Músicas"){folderFilter=null;scope.launch{musicScroll.scrollTo(0)}}},icon={Icon(when(name){"Início"->Icons.Default.Home;"Músicas"->Icons.Default.List;"Repertórios"->Icons.Default.DateRange;else->Icons.Default.Favorite},contentDescription=name)},label={Text(name,fontSize=11.sp,fontWeight=if(tab==name) FontWeight.SemiBold else FontWeight.Normal)},colors=NavigationBarItemDefaults.colors(indicatorColor=Color(0xFF3C4655),selectedIconColor=gold,selectedTextColor=gold,unselectedIconColor=Color.White,unselectedTextColor=Color.White)) } } else Surface(tonalElevation=3.dp){Column(Modifier.navigationBarsPadding().padding(horizontal=16.dp,vertical=4.dp)){Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){Button(onClick={toggleScroll()},modifier=Modifier.weight(1f)){Text(if(countdown>0)"Iniciando em $countdown • Cancelar" else if(auto)"Pausar rolagem" else "Iniciar rolagem")};OutlinedButton(onClick={auto=false;countdown=0;scope.launch{scroll.scrollTo(0)}}){Text("Reiniciar")}};Row(verticalAlignment=Alignment.CenterVertically){Text("Velocidade");Slider(value=speed,onValueChange={speed=it},valueRange=12f..96f,modifier=Modifier.weight(1f))}}} }) { padding ->
     if(offlineMode&&selected==null) OfflineHymnsScreen(offlineLibrary,Modifier.fillMaxSize().padding(padding).padding(horizontal=16.dp),onBack={offlineMode=false},onOpen={openOfflineHymn(it)})
      else Column(Modifier.fillMaxSize().padding(padding).padding(16.dp).verticalScroll(if(selected==null)listScroll else scroll),verticalArrangement=Arrangement.spacedBy(12.dp)) {
      val song=selected
      if(song!=null){
       TextButton(onClick={if(stage){stage=false;auto=false}else selected=null}){Text(if(stage)"Sair do palco" else "Voltar")}
       Text(song.title,style=MaterialTheme.typography.headlineMedium)
       Text(if(offlineMode)"Arquivo do celular • leitura offline" else listOf(song.artist,song.key.takeIf{it.isNotBlank()}?.let{"Tom "+transposeNote(it,shift)}.orEmpty()).filter{it.isNotBlank()}.joinToString(" • ").ifBlank{"Tom não informado"})
       openedSet?.let{Text(it.title+" • "+(entryIndex+1)+"/"+it.entries.size,color=MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
         TextButton(enabled=prevEntry,onClick={stepEntry(-1)}){Text("Anterior")}
         TextButton(enabled=nextEntry,onClick={stepEntry(1)}){Text("Próxima")}
        }
       }
       if(!stage){if(!offlineMode&&canChange&&viewSongs.any{it.title==song.title}) Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){TextButton(onClick={resetForm();editing=viewSongs.find{it.title==song.title}?:song;editor=true}){Text("Editar")};TextButton(onClick={resetForm();deleting=viewSongs.find{it.title==song.title}?:song}){Text("Excluir")}};if(song.notes.isNotBlank())Text("Ensaio: "+song.notes);if(song.youtube.isNotBlank())YouTubeLesson(song.youtube)}
       Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
        OutlinedButton(onClick={shift=(shift+11)%12}){Text("Tom −")}
        Text(if(song.key.isBlank())"—" else transposeNote(song.key,shift),fontWeight=FontWeight.Bold)
        OutlinedButton(onClick={shift=(shift+1)%12}){Text("Tom +")}
       }
       Button(onClick={stage=!stage;auto=false}){Text(if(stage)"Modo leitura" else "Modo palco")}


       Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
        Button(onClick={chords=!chords}){Text(if(chords)"Ocultar cifras" else "Mostrar cifras")}
        OutlinedButton(onClick={font=(font+2).coerceAtMost(42)}){Text("A+")}
        OutlinedButton(onClick={font=(font-2).coerceAtLeast(16)}){Text("A-")}
       }
       SongText(song,shift,chords,font)
       if(!stage&&!offlineMode) Button(onClick={changeViewFavorites(if(song.title in viewFavorites) viewFavorites-song.title else viewFavorites+song.title)}){Text(if(song.title in viewFavorites)"Remover favorito" else "Favoritar")}
        if(offlineMode)Button(onClick={personal=true;selected=null;tab="Músicas";startSong(song)},modifier=Modifier.fillMaxWidth()){Text("Salvar na minha pasta")}
       if(!stage) OutlinedButton(onClick={startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply{type="text/plain";putExtra(Intent.EXTRA_TEXT,listOf(song.title+(if(song.key.isBlank())"" else " — Tom "+transposeNote(song.key,shift)),transposeLyrics(song.lyrics,shift),song.youtube).filter{it.isNotBlank()}.joinToString("\n"))},"Compartilhar"))}){Text("Compartilhar")}
      } else {
       if(tab!="Início")Text(tab,style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.SemiBold)
        if(session!=null||songs.isNotEmpty()){
         Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
          FilterChip(selected=personal,onClick={switchCatalog(true)},label={Text("Meu celular")})
          FilterChip(selected=!personal,onClick={switchCatalog(false)},label={Text("Grupo")})
         }
        }
        if(tab=="Início"||tab=="Músicas"||tab=="Favoritas")SearchBar(search,{search=it})
        if(tab=="Início"&&search.isBlank()){
         val nextSet=viewSets.filter{it.date>=java.time.LocalDate.now().toString()}.minByOrNull{it.date}
         Button(onClick={tab="Repertórios";repertoireFilter="Programados";scope.launch{setsScroll.scrollTo(0)}},modifier=Modifier.fillMaxWidth().heightIn(min=54.dp),shape=RoundedCornerShape(12.dp),colors=ButtonDefaults.buttonColors(containerColor=gold,contentColor=navy)){
          Column(Modifier.weight(1f)){Text("Próximo culto",fontWeight=FontWeight.Bold);nextSet?.let{Text(it.title+" • "+formatDate(it.date),style=MaterialTheme.typography.bodySmall)}}
          Icon(Icons.Default.KeyboardArrowRight,contentDescription=null)
         }
         Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
          OutlinedButton(onClick={openFolder(null)},modifier=Modifier.weight(1f).heightIn(min=52.dp),shape=RoundedCornerShape(12.dp)){Text("Todas as músicas")}
          OutlinedButton(onClick={tab="Favoritas";category="Todas";search=""},modifier=Modifier.weight(1f).heightIn(min=52.dp),shape=RoundedCornerShape(12.dp)){Text("Favoritas")}
         }
         OutlinedButton(onClick={openOfflineLibrary()},modifier=Modifier.fillMaxWidth().heightIn(min=52.dp),shape=RoundedCornerShape(12.dp)){Icon(Icons.Default.Search,contentDescription=null);Text("  Hinos no celular (offline)")}
         OutlinedButton(onClick={letrasSearch=true},modifier=Modifier.fillMaxWidth().heightIn(min=48.dp),shape=RoundedCornerShape(12.dp)){Text("Buscar letras no Letras.mus.br")}
        }
        if(tab=="Início"&&search.isNotBlank())OutlinedButton(onClick={letrasSearch=true},modifier=Modifier.fillMaxWidth()){Text("Buscar letra no Letras.mus.br")}
        if(tab=="Músicas"||tab=="Favoritas") SimpleCategoryPicker(category,{category=it})
        if(tab=="Músicas"){
         Button(onClick={startSong(search.trim().takeIf{it.isNotBlank()}?.let{Song(it,"","","Adoração","")})},modifier=Modifier.fillMaxWidth().heightIn(min=52.dp),shape=RoundedCornerShape(12.dp),colors=ButtonDefaults.buttonColors(containerColor=gold,contentColor=navy)){Icon(Icons.Default.Add,contentDescription=null);Text("  Cadastrar música",fontWeight=FontWeight.Bold)}
         Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
          OutlinedButton(onClick={openOfflineLibrary()},modifier=Modifier.weight(1f).heightIn(min=48.dp),shape=RoundedCornerShape(12.dp)){Text("Buscar no celular")}
          OutlinedButton(onClick={folderEditName=folderFilter;foldersOpen=true},modifier=Modifier.weight(1f).heightIn(min=48.dp),shape=RoundedCornerShape(12.dp)){Text("Minhas pastas")}
         }
         Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
          TextButton(onClick={if(!personal&&!canEdit)personal=true;resetForm();bulkImport=true},modifier=Modifier.weight(1f)){Text("Importar arquivo / pasta")}
          TextButton(onClick={discovery=true},modifier=Modifier.weight(1f)){Text("Buscar músicas online")}
         }
          OutlinedButton(onClick={letrasSearch=true},modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(12.dp)){Text("Buscar letras no Letras.mus.br")}
        }
        if(tab=="Repertórios"){
        Button(onClick={if(!personal&&!canEdit)personal=true;resetForm();currentSet=null;setEditor=true},modifier=Modifier.fillMaxWidth()){Icon(Icons.Default.Add,contentDescription=null);Text("  Novo culto ou ensaio")}
        val today=java.time.LocalDate.now().toString()
        val upcoming=viewSets.filter{it.date>=today}.sortedBy{it.date}
        val previous=viewSets.filter{it.date<today}.sortedByDescending{it.date}
        LazyRow(horizontalArrangement=Arrangement.spacedBy(8.dp)){
         items(3){i->val option=listOf("Programados","Histórico","Todos")[i];FilterChip(selected=repertoireFilter==option,onClick={repertoireFilter=option},label={Text(option)})}
        }
        val visibleSets=when(repertoireFilter){"Histórico"->previous;"Todos"->upcoming+previous;else->upcoming}
        Text("${visibleSets.size} repertório(s)",style=MaterialTheme.typography.bodySmall)
        if(visibleSets.isEmpty())Text(if(repertoireFilter=="Histórico")"Nenhum repertório anterior." else "Nenhum repertório encontrado.",color=MaterialTheme.colorScheme.onSurfaceVariant)
        visibleSets.forEach{set->
         Card(shape=RoundedCornerShape(24.dp),modifier=Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface)){
          Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
           Text(set.title,style=MaterialTheme.typography.titleLarge);Text(formatDate(set.date));if(set.date<today)Text("Data anterior",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
           if(canChange&&set.entries.size>1)Text("Toque no número para mudar a posição.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
           set.entries.forEachIndexed{i,e->
             val item=viewSongs.find{it.title==e.first}
             Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
              HymnNumber(i+1,onEdit=if(canChange&&!busy&&set.entries.size>1){{resetForm();editingSetPosition=set to i}}else null)
              TextButton(enabled=item!=null,onClick={openEntry(set,i)},modifier=Modifier.weight(1f)){Text(e.first+(if(e.second.isBlank())"" else " • Tom ${e.second}")+(if(item==null)" (indisponível)" else ""))}
              if(canChange)IconButton(onClick={resetForm();removingEntry=set to i}){Icon(Icons.Default.Delete,contentDescription="Remover posição ${i+1} do repertório",tint=MaterialTheme.colorScheme.onSurfaceVariant)}
             }
            }
           if(set.entries.isEmpty())Text("Louvores ainda não definidos",color=MaterialTheme.colorScheme.onSurfaceVariant)
           val firstAvailable=set.entries.indexOfFirst{e->viewSongs.any{it.title==e.first}}
           if(firstAvailable>=0) Button(onClick={openEntry(set,firstAvailable);stage=true},modifier=Modifier.fillMaxWidth()){Text("Iniciar culto • modo palco")}
           if(canChange&&set.entries.size>1) OutlinedButton(enabled=!busy,onClick={resetForm();sortingSet=set},modifier=Modifier.fillMaxWidth()){Icon(Icons.Default.Menu,contentDescription=null);Text("  Organizar hinos")}
            Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
             if(canChange) TextButton(onClick={resetForm();currentSet=set;setEditor=true}){Text("Editar")}
            if(canChange) TextButton(onClick={resetForm();deletingSet=set}){Text("Excluir")}
           }
           Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
            TextButton(onClick={startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply{type="text/plain";putExtra(Intent.EXTRA_TEXT,set.title+" — "+formatDate(set.date)+"\n"+set.entries.mapIndexed{i,e->"${i+1}. ${e.first} — ${e.second}"}.joinToString("\n"))},"Compartilhar repertório"))}){Text("Compartilhar")}
            TextButton(enabled=!busy,onClick={pdfSet=set;pdfPicker.launch("Vasos-repertorio-"+set.date+".pdf")}){Text("PDF")}
            TextButton(onClick={
             try{
              val date=java.time.LocalDate.parse(set.date)
              val start=date.atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
              val end=date.plusDays(1).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
              val event=Intent(Intent.ACTION_INSERT,android.provider.CalendarContract.Events.CONTENT_URI).apply{
               putExtra(android.provider.CalendarContract.Events.TITLE,set.title)
               putExtra(android.provider.CalendarContract.EXTRA_EVENT_ALL_DAY,true)
               putExtra(android.provider.CalendarContract.EXTRA_EVENT_BEGIN_TIME,start)
               putExtra(android.provider.CalendarContract.EXTRA_EVENT_END_TIME,end)
               putExtra(android.provider.CalendarContract.Events.DESCRIPTION,"Vasos de Bênção\n"+set.entries.mapIndexed{i,e->"${i+1}. ${e.first} — ${e.second}"}.joinToString("\n"))
              }
              startActivity(event)
             }catch(e:Exception){status="Não foi possível abrir o calendário do celular."}
            }){Text("Agenda")}
           }
           Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
            if(!personal)TextButton(onClick={
              if(android.os.Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED){
              reminderSet=set;reminderPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
             }else status=if(runCatching{MeetingReminder.schedule(backupContext,set)}.getOrDefault(false))"Lembrete agendado para aproximadamente 8h." else "Escolha um encontro futuro."
            }){Text("Lembrete")}
           }
          }
         }
        }
       }
       else if(tab!="Início"||search.isNotBlank()) {
         if(tab=="Músicas"){
          if(folderFilter!=null)Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){TextButton(onClick={openFolder(null)}){Text("‹ Todas as pastas")};Text(folderFilter.orEmpty(),fontWeight=FontWeight.SemiBold,modifier=Modifier.weight(1f))}
          if(foldersOpen) SongFoldersDialog(folderStore,viewSongs,onChanged={foldersRevision++;openFolder(it)},onDismiss={foldersOpen=false},initialFolder=folderEditName,onOpen={foldersOpen=false;openFolder(it)})
         }
         if((tab=="Músicas"||tab=="Favoritas")&&orderedScope.size>1) OutlinedButton(onClick={sortingLibrary=orderedScope},modifier=Modifier.fillMaxWidth()){Icon(Icons.Default.Menu,contentDescription=null);Text("  Organizar hinos")}
          val globalSearch=search.isNotBlank()&&search.trim().removePrefix("#").toIntOrNull()==null&&tab=="Músicas"&&folderSongs!=null
          val orderingBase=if(globalSearch)allOrdered else orderedScope
          val resultOrderKey=if(globalSearch)"all" else orderScope
          val results=remember(orderingBase,category,tab,viewFavorites,search,folderSongs,folderMembership){
         val term=foldSearch(search)
         val inNamedFolders=if(term.isEmpty())emptySet<String>() else folderMembership.filterKeys{foldSearch(it).contains(term)}.values.flatten().toSet()
         val requestedNumber=search.trim().removePrefix("#").toIntOrNull()
          orderingBase.mapIndexedNotNull{i,item->if((category=="Todas"||item.category==category)&&(requestedNumber==i+1||matchesSearch(item,search)||item.title in inNamedFolders||(term.isNotEmpty()&&foldSearch(lyricsWithoutChords(item.lyrics)).contains(term))))(i+1) to item else null}
        }
        if(search.isNotBlank())Text("Busca por título e letra",style=MaterialTheme.typography.bodySmall)
        else if(tab=="Músicas"&&folderFilter!=null&&category!="Todas")TextButton(onClick={category="Todas"}){Text("Limpar filtro de categoria")}
        var visibleCount by remember(category,tab,search,folderFilter){mutableStateOf(60)}
        if(results.isEmpty())Text(when{tab=="Favoritas"&&search.isBlank()&&category=="Todas"->"Toque no coração de uma música para adicioná-la aqui.";tab=="Músicas"&&folderFilter!=null&&search.isBlank()&&folderSongs.isNullOrEmpty()->"Esta pasta ainda não tem louvores disponíveis. Toque em Editar para incluir hinos já cadastrados ou importe os arquivos da pasta.";else->"Nenhuma música encontrada."},color=MaterialTheme.colorScheme.onSurfaceVariant)
        else Text("${results.size} "+if(results.size==1)"música" else "músicas",color=MaterialTheme.colorScheme.onSurfaceVariant,style=MaterialTheme.typography.bodySmall)
        if(results.isNotEmpty()&&orderingBase.size>1)Text(if(globalSearch)"Toque no número para mudar a posição em Todas as músicas." else "Toque no número para mudar a posição.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
         results.take(visibleCount).forEach{(number,item)->
          SimpleSongRow(item,item.title in viewFavorites,number=number,onEditNumber=if(orderingBase.size>1){{editingLibraryPosition=LibraryPositionRequest(orderingBase,number-1,resultOrderKey,orderStore)}}else null,onOpen={openSong(item)},onFavorite={changeViewFavorites(if(item.title in viewFavorites)viewFavorites-item.title else viewFavorites+item.title)},onDelete=if(canChange){{resetForm();deleting=item}}else null)
        }
        if(results.size>visibleCount) OutlinedButton(onClick={visibleCount+=60},modifier=Modifier.fillMaxWidth()){Text("Mostrar mais músicas")}
       }
      }
     }
    }
   }
    }
  }
 }
}



private fun openLetrasSearch(context:android.content.Context,title:String,artist:String):Boolean{
 val query=listOf("site:letras.mus.br",title.trim(),artist.trim()).filter{it.isNotBlank()}.joinToString(" ")
 val uri=android.net.Uri.Builder().scheme("https").authority("www.google.com").path("search").appendQueryParameter("q",query).build()
 return runCatching{context.startActivity(Intent(Intent.ACTION_VIEW,uri));true}.getOrDefault(false)
}

@Composable
private fun LetrasSearchDialog(initial:String,onDismiss:()->Unit,onRegister:(String,String)->Unit){
 val context=LocalContext.current
 var title by rememberSaveable{mutableStateOf(initial.take(150))}
 var artist by rememberSaveable{mutableStateOf("")}
 var error by remember{mutableStateOf("")}
 fun search(register:Boolean){
  if(openLetrasSearch(context,title,artist)){error="";if(register)onRegister(title.trim(),artist.trim())}
  else error="Não foi possível abrir o navegador."
 }
 AlertDialog(onDismissRequest=onDismiss,title={Text("Buscar no Letras.mus.br")},text={
  Column(verticalArrangement=Arrangement.spacedBy(10.dp)){
   OutlinedTextField(title,{title=it.take(150)},label={Text("Nome do hino")},singleLine=true,modifier=Modifier.fillMaxWidth())
   OutlinedTextField(artist,{artist=it.take(150)},label={Text("Cantor ou grupo (opcional)")},singleLine=true,modifier=Modifier.fillMaxWidth())
   Text("Abra a busca no navegador. Depois, você pode colar a letra autorizada no cadastro.",style=MaterialTheme.typography.bodySmall)
   OutlinedButton(enabled=title.isNotBlank(),onClick={search(true)},modifier=Modifier.fillMaxWidth()){Text("Buscar e cadastrar")}
   if(error.isNotBlank())Text(error,color=MaterialTheme.colorScheme.error)
  }
 },confirmButton={TextButton(enabled=title.isNotBlank(),onClick={search(false)}){Text("Buscar letra")}},dismissButton={TextButton(onClick=onDismiss){Text("Fechar")}})
}

@Composable
private fun SimpleBrandHeader(dark:Boolean,navy:Color,gold:Color,active:CloudSession?,profileRevision:Int,onTheme:()->Unit,onSettings:()->Unit){
 Surface(color=navy,contentColor=Color.White){
  Column(Modifier.fillMaxWidth().statusBarsPadding()){
   Row(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
    BrandLogo(true,Modifier.size(48.dp))
    Column(Modifier.weight(1f)){
     Text("Vasos de Bênção",fontSize=20.sp,fontWeight=FontWeight.SemiBold,color=Color.White,maxLines=1)
     Text("Pasta de Louvor",fontSize=13.sp,color=Color(0xFFDCE5F4))
    }
    IconButton(onClick=onTheme,modifier=Modifier.size(44.dp)){ThemeGlyph(dark,gold)}
    ProfileAvatar(active?.userId?:"personal_device",active?.displayName.orEmpty(),active?.avatarUrl.orEmpty(),profileRevision,onClick=onSettings,size=44.dp)
   }
   HorizontalDivider(color=gold,thickness=2.dp)
  }
 }
}

@Composable
private fun SimpleCategoryPicker(value:String,onChange:(String)->Unit,includeAll:Boolean=true,enabled:Boolean=true){
 var expanded by remember{mutableStateOf(false)}
 Box(Modifier.fillMaxWidth()){
  OutlinedButton(onClick={expanded=true},enabled=enabled,shape=RoundedCornerShape(10.dp),modifier=Modifier.fillMaxWidth().heightIn(min=50.dp)){
   Text(if(value=="Todas")"Todas as categorias" else value,modifier=Modifier.weight(1f))
   Icon(Icons.Default.ArrowDropDown,contentDescription="Selecionar categoria")
  }
  DropdownMenu(expanded=expanded,onDismissRequest={expanded=false}){
   (if(includeAll)listOf("Todas")+categories else categories).forEach{c->
    DropdownMenuItem(text={Text(if(c=="Todas")"Todas as categorias" else c)},onClick={onChange(c);expanded=false})
   }
  }
 }
}

@Composable
private fun SimpleSongRow(item:Song,favorite:Boolean,number:Int,onOpen:()->Unit,onFavorite:()->Unit,onDelete:(()->Unit)?=null,onEditNumber:(()->Unit)?=null){
 Card(onClick=onOpen,shape=RoundedCornerShape(10.dp),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface),modifier=Modifier.fillMaxWidth()){
  Row(Modifier.padding(horizontal=14.dp,vertical=8.dp).heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically){
   HymnNumber(number,onEditNumber)
   Spacer(Modifier.width(12.dp))
   Column(Modifier.weight(1f)){
    Text(item.title,style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Medium)
    val info=listOf(item.artist,item.key.takeIf{it.isNotBlank()}?.let{"Tom "+it}.orEmpty(),item.category).filter{it.isNotBlank()}.joinToString(" • ")
    if(info.isNotBlank())Text(info,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
   }
   IconButton(onClick=onFavorite){Icon(if(favorite)Icons.Default.Favorite else Icons.Default.FavoriteBorder,contentDescription=if(favorite)"Remover favorita" else "Favoritar",tint=if(favorite)Color(0xFFC49C42)else MaterialTheme.colorScheme.onSurfaceVariant)}
   onDelete?.let{IconButton(onClick=it){Icon(Icons.Default.Delete,contentDescription="Excluir "+item.title,tint=MaterialTheme.colorScheme.onSurfaceVariant)}}
  }
 }
}

@Composable
fun ThemeGlyph(dark:Boolean,color:Color){
 Canvas(Modifier.size(24.dp)){
  val w=size.width;val h=size.height;val t=w*.075f
  if(dark){
   drawCircle(color,w*.22f,style=Stroke(t))
   for(i in 0..7){val a=i*Math.PI/4;val x=kotlin.math.cos(a).toFloat();val y=kotlin.math.sin(a).toFloat();drawLine(color,Offset(w*(.5f+x*.32f),h*(.5f+y*.32f)),Offset(w*(.5f+x*.46f),h*(.5f+y*.46f)),t,cap=androidx.compose.ui.graphics.StrokeCap.Round)}
  }else{
   val p=Path();p.moveTo(w*.59f,h*.09f);p.cubicTo(w*.12f,h*.04f,w*.02f,h*.72f,w*.43f,h*.87f);p.cubicTo(w*.65f,h*.96f,w*.88f,h*.79f,w*.92f,h*.59f);p.cubicTo(w*.53f,h*.73f,w*.32f,h*.34f,w*.59f,h*.09f);p.close();drawPath(p,color)
  }
 }
}
fun loadSongs(prefs:android.content.SharedPreferences,defaults:List<Song>):List<Song> = runCatching {
 val raw=prefs.getString("songs_v1",null)?:return defaults
 val a=org.json.JSONArray(raw)
 (0 until a.length()).map{val o=a.getJSONObject(it);Song(o.getString("title"),o.getString("artist"),o.getString("key"),o.getString("category"),o.getString("lyrics"),o.optString("youtube"),o.optString("notes"))}
}.getOrDefault(defaults).filterNot(::isLegacyDemo)
fun storeSongs(prefs:android.content.SharedPreferences,songs:List<Song>){
 val a=org.json.JSONArray()
 songs.forEach{a.put(org.json.JSONObject().put("title",it.title).put("artist",it.artist).put("key",it.key).put("category",it.category).put("lyrics",it.lyrics).put("youtube",it.youtube).put("notes",it.notes))}
 prefs.edit().putString("songs_v1",a.toString()).apply()
}
@Composable
fun SongEditor(song:Song?,busy:Boolean,error:String,allowSave:Boolean,onReload:(()->Unit)?,onDismiss:()->Unit,onSave:(Song)->Unit,existing:List<String>,seed:Song?=null,allowUnknownKey:Boolean=false){
 val initial=song?:seed
 var title by rememberSaveable { mutableStateOf(initial?.title.orEmpty()) }
 var artist by rememberSaveable { mutableStateOf(initial?.artist.orEmpty()) }
 var key by rememberSaveable { mutableStateOf(initial?.key?:"") }
 var category by rememberSaveable { mutableStateOf(initial?.category?:"Adoração") }
 var lyrics by rememberSaveable { mutableStateOf(initial?.lyrics.orEmpty()) }
 var youtube by rememberSaveable { mutableStateOf(initial?.youtube.orEmpty()) }
 var notes by rememberSaveable { mutableStateOf(initial?.notes.orEmpty()) }
 val importContext=LocalContext.current
 val importScope=rememberCoroutineScope()
 var importing by remember { mutableStateOf(false) }
 var importError by remember { mutableStateOf("") }
 var importedText by rememberSaveable { mutableStateOf<String?>(null) }
 var preview by remember { mutableStateOf(false) }
 if(preview) AlertDialog(onDismissRequest={preview=false},title={Text("Prévia da letra e cifras")},text={Column(Modifier.heightIn(max=460.dp).verticalScroll(rememberScrollState())){Text(title.ifBlank{"Louvor"},style=MaterialTheme.typography.titleLarge);Text("Tom: "+key);SongText(Song(title,artist,key,category,lyrics,youtube,notes),0,true,22)}},confirmButton={TextButton(onClick={preview=false}){Text("Voltar à edição")}})
 val picker=androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()){uri->
  if(uri!=null){
   importing=true;importError=""
   importScope.launch{
    try{
     val value=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){
      val isPdf=importContext.contentResolver.getType(uri)=="application/pdf"
      importContext.contentResolver.openInputStream(uri)?.use{input->
       val output=java.io.ByteArrayOutputStream()
       val buffer=ByteArray(8192)
       while(true){val count=input.read(buffer);if(count<0)break;if(output.size()+count>(if(isPdf) 10485760 else 262144))throw IllegalArgumentException("Arquivo acima do limite.");output.write(buffer,0,count)}
       if(isPdf){
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(importContext.applicationContext)
        com.tom_roush.pdfbox.pdmodel.PDDocument.load(output.toByteArray()).use{doc->
         require(doc.numberOfPages in 1..100){"PDF deve ter até 100 páginas."}
         com.tom_roush.pdfbox.text.PDFTextStripper().apply{sortByPosition=true}.getText(doc).also{require(it.length<=262144){"Texto acima do limite."}}
        }
       }else{
       val decoder=Charsets.UTF_8.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT).onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
       decoder.decode(java.nio.ByteBuffer.wrap(output.toByteArray())).toString().removePrefix("\uFEFF").replace("\r\n","\n").replace("\r","\n")
       }
      }?:throw IllegalArgumentException("Não foi possível abrir o arquivo.")
     }
     if(value.isBlank()||value.contains('\u0000'))throw IllegalArgumentException("O arquivo não contém texto válido.")
     if(lyrics.isBlank())lyrics=value else importedText=value
    }catch(e:CancellationException){throw e}catch(e:Exception){importError="Não foi possível importar. Use TXT UTF-8 até 256 KB ou PDF com texto selecionável até 10 MB e 100 páginas."}finally{importing=false}
   }
  }
 }
 importedText?.let{value->AlertDialog(onDismissRequest={importedText=null},title={Text("Substituir a letra atual?")},text={Text("O texto importado substituirá a letra neste formulário. Nada será publicado até você salvar.")},confirmButton={TextButton(onClick={lyrics=value;importedText=null}){Text("Substituir")}},dismissButton={TextButton(onClick={importedText=null}){Text("Cancelar")}})}

 val valid=!busy&&!importing&&importedText==null&&allowSave&&title.isNotBlank()&&hasSongContent(lyrics,youtube)&&existing.none{titleIdentity(it)==titleIdentity(title)&&it!=song?.title}&&validHymnKey(key,allowUnknownKey)&&(youtube.isBlank()||runCatching{val u=android.net.Uri.parse(youtube);u.scheme=="https"&&u.host in listOf("youtube.com","www.youtube.com","youtu.be","m.youtube.com")}.getOrDefault(false))
 AlertDialog(onDismissRequest=onDismiss,title={Text(if(song==null)"Nova música" else "Editar música")},text={
 Column(Modifier.heightIn(max=460.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
 if(error.isNotBlank())Text(error,color=MaterialTheme.colorScheme.error)
 if(onReload!=null)TextButton(enabled=!busy,onClick=onReload){Text("Atualizar catálogo")}
 OutlinedTextField(title,{title=it},enabled=!busy,modifier=Modifier.fillMaxWidth(),label={Text("Título")})
 OutlinedTextField(artist,{artist=it},enabled=!busy,modifier=Modifier.fillMaxWidth(),label={Text("Autor ou intérprete")})
 OutlinedTextField(key,{key=it},enabled=!busy,modifier=Modifier.fillMaxWidth(),label={Text(if(allowUnknownKey)"Tom (opcional)" else "Tom (ex.: C, Am)")})
 SimpleCategoryPicker(category,{category=it},includeAll=false,enabled=!busy)
 Text("Cifras entre colchetes ou em uma linha acima da letra.",style=MaterialTheme.typography.bodySmall)
 OutlinedTextField(lyrics,{lyrics=it},enabled=!busy&&!importing,modifier=Modifier.fillMaxWidth(),label={Text("Letra e cifras")},minLines=5)
 OutlinedButton(enabled=!busy&&!importing,onClick={picker.launch(arrayOf("text/plain","application/pdf"))},modifier=Modifier.fillMaxWidth()){Text(if(importing)"Importando..." else "Importar letra de TXT ou PDF")}
 if(importError.isNotBlank())Text(importError,color=MaterialTheme.colorScheme.error)
 val letrasContext=LocalContext.current
 OutlinedButton(enabled=!busy&&title.isNotBlank(),onClick={if(!openLetrasSearch(letrasContext,title,artist))importError="Não foi possível abrir a busca."},modifier=Modifier.fillMaxWidth()){Text("Buscar letra no Letras.mus.br")}
 OutlinedButton(enabled=!busy&&!importing,onClick={
  val clipboard=letrasContext.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
  val value=clipboard.primaryClip?.getItemAt(0)?.coerceToText(letrasContext)?.toString().orEmpty()
  if(value.isBlank())importError="Nenhuma letra copiada."
  else if(value.length>262144)importError="Texto acima do limite."
  else if(lyrics.isNotBlank())importedText=value
  else {lyrics=value;importError=""}
 },modifier=Modifier.fillMaxWidth()){Text("Colar letra e cifras")}
 
 OutlinedButton(enabled=!busy&&lyrics.isNotBlank(),onClick={preview=true},modifier=Modifier.fillMaxWidth()){Text("Pré-visualizar letra e cifras")}
 var more by rememberSaveable{mutableStateOf(false)}
 TextButton(onClick={more=!more}){Text(if(more)"Ocultar opções extras" else "Mais opções (link e ensaio)")}
 if(more){

 OutlinedTextField(youtube,{youtube=it},enabled=!busy,modifier=Modifier.fillMaxWidth(),label={Text("Link HTTPS do YouTube")})
 Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
  val context=LocalContext.current
  var youtubeSearch by remember{mutableStateOf(false)}
  TextButton(enabled=!busy&&title.isNotBlank(),onClick={youtubeSearch=true}){Text("Buscar no YouTube")}
  if(youtubeSearch) YouTubeSearchDialog("$title $artist louvor",onDismiss={youtubeSearch=false},onPick={youtube=it;youtubeSearch=false})
  TextButton(enabled=!busy,onClick={
   val clipboard=context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
   val candidate=clipboard.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
   val uri=android.net.Uri.parse(candidate)
   if(uri.scheme=="https"&&uri.host in listOf("youtube.com","www.youtube.com","youtu.be","m.youtube.com"))youtube=candidate
  }){Text("Colar link")}
 }
 OutlinedTextField(notes,{notes=it},enabled=!busy,modifier=Modifier.fillMaxWidth(),label={Text("Anotações de ensaio")})
 }
 }},confirmButton={TextButton(enabled=valid,onClick={onSave(Song(title.trim(),artist.trim(),key.trim(),category,lyrics,youtube.trim(),notes))}){Text(if(busy)"Salvando..." else "Salvar")}},dismissButton={TextButton(enabled=!busy,onClick=onDismiss){Text("Cancelar")}})
}

data class WorshipSet(val id:String,val title:String,val date:String,val entries:List<Pair<String,String>>)
fun loadSets(p:android.content.SharedPreferences):List<WorshipSet> = runCatching{
 val a=org.json.JSONArray(p.getString("sets_v1","[]"))
 (0 until a.length()).map{val o=a.getJSONObject(it);val e=o.getJSONArray("entries");WorshipSet(o.getString("id"),o.getString("title"),o.getString("date"),(0 until e.length()).map{val x=e.getJSONArray(it);x.getString(0) to x.getString(1)})}
}.getOrDefault(emptyList())
fun storeSets(p:android.content.SharedPreferences,sets:List<WorshipSet>){
 val a=org.json.JSONArray();sets.forEach{v->val e=org.json.JSONArray();v.entries.forEach{e.put(org.json.JSONArray().put(it.first).put(it.second))};a.put(org.json.JSONObject().put("id",v.id).put("title",v.title).put("date",v.date).put("entries",e))};p.edit().putString("sets_v1",a.toString()).apply()
}
@Composable
fun SetEditor(initial:WorshipSet?,songs:List<Song>,busy:Boolean,error:String,allowSave:Boolean,onReload:(()->Unit)?,onDismiss:()->Unit,onSave:(WorshipSet)->Unit,allowUnknownKey:Boolean=false){
 var title by remember{mutableStateOf(initial?.title.orEmpty())}
 var date by remember{mutableStateOf(initial?.date?:java.time.LocalDate.now().toString())}
 val context=LocalContext.current
 var songQuery by rememberSaveable { mutableStateOf("") }
 var entries by remember{mutableStateOf(initial?.entries?:emptyList())}
 var arranging by remember{mutableStateOf(false)}
 var editingPosition by remember{mutableStateOf<Int?>(null)}
 AlertDialog(onDismissRequest=onDismiss,title={Text("Culto ou ensaio")},text={
 Column(Modifier.heightIn(max=460.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
 if(error.isNotBlank())Text(error,color=MaterialTheme.colorScheme.error)
 if(onReload!=null)TextButton(enabled=!busy,onClick=onReload){Text("Atualizar catálogo")}
 OutlinedTextField(title,{title=it},enabled=!busy,modifier=Modifier.fillMaxWidth(),label={Text("Nome do culto ou ensaio")})
 OutlinedButton(enabled=!busy,onClick={
  val d=runCatching{java.time.LocalDate.parse(date)}.getOrDefault(java.time.LocalDate.now())
  android.app.DatePickerDialog(context,{_,y,m,day->date=java.time.LocalDate.of(y,m+1,day).toString()},d.year,d.monthValue-1,d.dayOfMonth).show()
 },modifier=Modifier.fillMaxWidth()){Text("Data • "+formatDate(date))}
 if(entries.size>1){
  OutlinedButton(enabled=!busy,onClick={arranging=true},modifier=Modifier.fillMaxWidth()){Text("Organizar hinos")}
  Text("Toque no número para mudar a posição.",style=MaterialTheme.typography.bodySmall)
 }
 entries.forEachIndexed{i,e->
 Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
  HymnNumber(i+1,onEdit=if(!busy&&entries.size>1){{editingPosition=i}}else null)
  Text(e.first,fontWeight=FontWeight.Medium,modifier=Modifier.weight(1f))
 }
 OutlinedTextField(e.second,{v->entries=entries.mapIndexed{j,x->if(i==j)x.first to v else x}},enabled=!busy,label={Text("Tom")})
 Row{TextButton(enabled=!busy&&i>0,onClick={if(i>0)entries=entries.toMutableList().apply{add(i-1,removeAt(i))}}){Text("Subir")};TextButton(enabled=!busy&&i<entries.lastIndex,onClick={if(i<entries.lastIndex)entries=entries.toMutableList().apply{add(i+1,removeAt(i))}}){Text("Descer")};TextButton(enabled=!busy,onClick={entries=entries.filterIndexed{j,_->i!=j}}){Text("Remover")}}
 }
 Text("Adicionar músicas (opcional)",fontWeight=FontWeight.Bold)
 Text("Você pode agendar agora e definir os louvores depois.",style=MaterialTheme.typography.bodySmall)
 SearchBar(songQuery,{songQuery=it},enabled=!busy)
 sortedSongs(songs.filter{matchesSearch(it,songQuery)}).forEach{song->TextButton(enabled=!busy,onClick={entries=entries+(song.title to song.key)}){Text("+ "+song.title)}}
 }},confirmButton={TextButton(enabled=!busy&&allowSave&&title.isNotBlank()&&entries.all{entry->songs.any{it.title==entry.first}}&&entries.all{validHymnKey(it.second,allowUnknownKey)}&&runCatching{java.time.LocalDate.parse(date)}.isSuccess,onClick={onSave(WorshipSet(initial?.id?:java.util.UUID.randomUUID().toString(),title.trim(),date,entries))}){Text(if(busy)"Salvando..." else "Salvar")}},dismissButton={TextButton(enabled=!busy,onClick=onDismiss){Text("Cancelar")}})
 if(arranging)HymnOrderDialog("Organizar hinos",entries.mapIndexed{i,e->HymnOrderItem(i,e.first,e.second)},onDismiss={arranging=false},onSave={ids->entries=ids.map{entries[it]};arranging=false})
 editingPosition?.let{from->if(from in entries.indices)HymnPositionDialog(entries[from].first,from+1,entries.size,onDismiss={editingPosition=null},onSave={to->entries=moveHymn(entries,from,to);editingPosition=null})}
}

@Composable
fun CloudLogin(busy:Boolean,onDismiss:()->Unit,onLogin:(String,String,String?)->Unit,status:String){
 var activate by rememberSaveable{mutableStateOf(false)}
 var login by rememberSaveable{mutableStateOf("")}
 var password by remember{mutableStateOf("")}
 var code by remember{mutableStateOf("")}
 var showPassword by remember{mutableStateOf(false)}
 val usernameValid=validUsername(login)
 val codeValid=validInvite(code)
 AlertDialog(onDismissRequest=onDismiss,title={Text(if(activate)"Ativar convite" else "Entrar no grupo")},text={
 Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)){
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
   FilterChip(selected=!activate,enabled=!busy,onClick={activate=false},label={Text("Entrar")})
   FilterChip(selected=activate,enabled=!busy,onClick={activate=true},label={Text("Tenho convite")})
  }
  if(activate){
   Text("Cole o código que recebeu do líder e crie seu usuário e senha.",style=MaterialTheme.typography.bodyMedium)
   OutlinedTextField(code,{code=it},label={Text("Código de convite")},singleLine=true,enabled=!busy,modifier=Modifier.fillMaxWidth())
  }
  OutlinedTextField(login,{login=it},label={Text(if(activate)"Crie seu usuário" else "Usuário ou e-mail")},singleLine=true,enabled=!busy,modifier=Modifier.fillMaxWidth())
  if(activate)Text("De 3 a 24 caracteres, sem espaços ou acentos.",style=MaterialTheme.typography.bodySmall)
  OutlinedTextField(password,{password=it},label={Text("Senha")},singleLine=true,enabled=!busy,modifier=Modifier.fillMaxWidth(),visualTransformation=if(showPassword)androidx.compose.ui.text.input.VisualTransformation.None else androidx.compose.ui.text.input.PasswordVisualTransformation(),
    trailingIcon={TextButton(onClick={showPassword=!showPassword}){Text(if(showPassword)"Ocultar" else "Ver")}})
  if(activate)Text("Use pelo menos 8 caracteres. Guarde seu usuário e senha.",style=MaterialTheme.typography.bodySmall)
  Text(status,style=MaterialTheme.typography.bodyMedium)
 }},confirmButton={TextButton(enabled=!busy&&(if(activate)usernameValid&&codeValid&&validEnrollmentPassword(password) else login.isNotBlank()&&password.isNotBlank()),onClick={onLogin(login.trim(),password,if(activate)code else null)}){Text(if(busy)"Aguarde..." else if(activate)"Ativar" else "Entrar")}},dismissButton={TextButton(enabled=!busy,onClick=onDismiss){Text("Cancelar")}})
}

@Composable
fun BrandLogo(dark:Boolean,modifier:Modifier=Modifier){
 val logo = if (dark) R.drawable.brand_dark else R.drawable.brand_light
 Box(modifier, contentAlignment = Alignment.Center) {
  Image(
   painterResource(logo),
   contentDescription = "Vasos de Bênção",
   modifier = Modifier.aspectRatio(1f).clip(CircleShape),
   contentScale = androidx.compose.ui.layout.ContentScale.Crop
  )
 }
}

@Composable
private fun SearchBar(value:String,onChange:(String)->Unit,enabled:Boolean=true){
 TextField(
  value=value,onValueChange=onChange,enabled=enabled,
  placeholder={Text("Buscar música ou letra")},
  leadingIcon={Icon(Icons.Default.Search,contentDescription=null)},
  trailingIcon=if(value.isNotEmpty()){{IconButton(enabled=enabled,onClick={onChange("")}){Icon(Icons.Default.Close,contentDescription="Limpar busca")}}}else null,
  singleLine=true,shape=RoundedCornerShape(12.dp),
  colors=TextFieldDefaults.colors(focusedContainerColor=MaterialTheme.colorScheme.surface,unfocusedContainerColor=MaterialTheme.colorScheme.surface,focusedIndicatorColor=Color.Transparent,unfocusedIndicatorColor=Color.Transparent),
  modifier=Modifier.fillMaxWidth()
 )
}

@Composable
private fun SongText(song:Song,shift:Int,chords:Boolean,font:Int){
 if(song.lyrics.isBlank()){Text("Letra e cifras ainda não cadastradas.",color=MaterialTheme.colorScheme.onSurfaceVariant);return}
 val tint=MaterialTheme.colorScheme.primary
 if(!chords){
  val text=remember(song.lyrics){lyricsWithoutChords(song.lyrics)}
  Text(text,fontSize=font.sp,lineHeight=(font+10).sp,modifier=Modifier.fillMaxWidth());return
 }
 BoxWithConstraints(Modifier.fillMaxWidth()){
  val measure=androidx.compose.ui.text.rememberTextMeasurer()
  val pixels=with(androidx.compose.ui.platform.LocalDensity.current){maxWidth.toPx()}
  val cell=measure.measure("MMMMMMMMMM",style=androidx.compose.ui.text.TextStyle(fontFamily=androidx.compose.ui.text.font.FontFamily.Monospace,fontSize=font.sp,fontWeight=FontWeight.Bold,letterSpacing=0.sp),softWrap=false).size.width/10f
  val columns=((pixels-2)/cell.coerceAtLeast(1f)).toInt().coerceAtLeast(1)
  val rows=remember(song.lyrics,shift,columns){hymnDisplayLines(song.lyrics,shift,true,columns)}
  val rich=remember(rows,tint){buildAnnotatedString{
   rows.forEachIndexed{index,row->if(index>0)append("\n");if(row.harmony)withStyle(SpanStyle(color=tint,fontWeight=FontWeight.Bold)){append(row.text)}else append(row.text)}
  }}
  Text(rich,letterSpacing=0.sp,fontFamily=androidx.compose.ui.text.font.FontFamily.Monospace,fontSize=font.sp,lineHeight=(font+10).sp,modifier=Modifier.fillMaxWidth())
 }
}

@Composable
private fun StageReader(song:Song,shift:Int,chords:Boolean,font:Int,auto:Boolean,speed:Float,scroll:ScrollState,
 position:String?,countdown:Int,onExit:()->Unit,onAuto:()->Unit,onSpeed:(Float)->Unit,onFont:(Int)->Unit,
 onChords:()->Unit,onShift:(Int)->Unit,onRestart:()->Unit,onPrev:(()->Unit)?,onNext:(()->Unit)?){
 Column(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding().padding(horizontal=18.dp,vertical=8.dp)){
  Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
   IconButton(onClick=onExit){Icon(Icons.Default.Close,contentDescription="Sair do modo palco",tint=Color.White)}
   Column(Modifier.weight(1f)){
    Text(song.title,style=MaterialTheme.typography.titleLarge,maxLines=2)
    Text(listOfNotNull(if(song.key.isBlank())"Tom não informado" else "Tom "+transposeNote(song.key,shift),position).joinToString(" • "),color=MaterialTheme.colorScheme.primary,style=MaterialTheme.typography.bodyMedium)
   }
   TextButton(onClick=onRestart){Text("Reiniciar")}
  }
  HorizontalDivider(color=Color(0xFF303030))
  Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(vertical=16.dp)){
   SongText(song,shift,chords,font)
   Spacer(Modifier.height(40.dp))
  }
  HorizontalDivider(color=Color(0xFF303030))
  Surface(color=Color(0xFF141414),shape=RoundedCornerShape(20.dp),modifier=Modifier.fillMaxWidth().padding(top=8.dp)){
   Column(Modifier.padding(horizontal=10.dp,vertical=6.dp),verticalArrangement=Arrangement.spacedBy(2.dp)){
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
     TextButton(onClick={onShift(-1)}){Text("Tom −")}
     TextButton(onClick={onShift(1)}){Text("Tom +")}
     TextButton(onClick={onFont(font-2)}){Text("A−")}
     TextButton(onClick={onFont(font+2)}){Text("A+")}
    }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
     FilledTonalButton(onClick=onChords,modifier=Modifier.weight(1f)){Text(if(chords)"Ocultar cifras" else "Mostrar cifras")}
     Button(onClick=onAuto,modifier=Modifier.weight(1f)){Text(if(countdown>0)"Cancelar ($countdown)" else if(auto)"Pausar" else "Rolar")}
    }
    Row(verticalAlignment=Alignment.CenterVertically){
     Text("Velocidade",style=MaterialTheme.typography.bodySmall)
     Slider(value=speed,onValueChange=onSpeed,valueRange=12f..96f,modifier=Modifier.weight(1f).padding(horizontal=8.dp))
    }
    if(position!=null)Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
     OutlinedButton(enabled=onPrev!=null,onClick={onPrev?.invoke()},modifier=Modifier.weight(1f)){Text("Anterior")}
     OutlinedButton(enabled=onNext!=null,onClick={onNext?.invoke()},modifier=Modifier.weight(1f)){Text("Próxima")}
    }
   }
  }
 }
}


fun writeRepertoirePdf(set:WorshipSet,output:java.io.OutputStream){
 val doc=android.graphics.pdf.PdfDocument()
 val paint=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
 val navy=android.graphics.Color.rgb(15,35,60)
 val gold=android.graphics.Color.rgb(171,128,43)
 var pageNo=0
 try{
  val rows=set.entries.mapIndexed{i,e->"${i+1}. ${e.first}  —  Tom ${e.second}"}
  val lines=mutableListOf<String>()
  paint.textSize=14f
  for(row in rows){
   var remaining=row
   while(remaining.isNotEmpty()){
    val count=paint.breakText(remaining,true,495f,null).coerceAtLeast(1)
    lines.add(remaining.take(count));remaining=remaining.drop(count)
   }
  }
  for(chunk in lines.ifEmpty{listOf("Nenhum louvor")}.chunked(28)){
   pageNo++
   val page=doc.startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(595,842,pageNo).create())
   val c=page.canvas
   paint.color=navy;c.drawRect(0f,0f,595f,100f,paint)
   paint.color=gold;paint.textSize=24f;c.drawText("Vasos de Bênção",42f,48f,paint)
   paint.color=android.graphics.Color.WHITE;paint.textSize=14f;c.drawText("Repertório de louvor",42f,75f,paint)
   paint.color=navy;paint.textSize=16f
   val titleCount=paint.breakText(set.title,true,510f,null)
   c.drawText(set.title.take(titleCount),42f,132f,paint)
   paint.textSize=13f;c.drawText(formatDate(set.date),42f,155f,paint)
   paint.color=gold;c.drawRect(42f,170f,553f,172f,paint)
   paint.color=navy;paint.textSize=14f
   chunk.forEachIndexed{i,line->c.drawText(line,42f,198f+i*21f,paint)}
   paint.textSize=10f;c.drawText("T.I. Machado  |  Página $pageNo",42f,810f,paint)
   doc.finishPage(page)
  }
  doc.writeTo(output)
 }finally{doc.close()}
}

@Composable
fun MetronomeDialog(onDismiss:()->Unit){
 var bpm by rememberSaveable{mutableStateOf(96)}
 var running by remember{mutableStateOf(false)}
 var beat by remember{mutableStateOf(0)}
 val tone=remember{runCatching{android.media.ToneGenerator(android.media.AudioManager.STREAM_MUSIC,65)}.getOrNull()}
 val lifecycle=androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
 DisposableEffect(tone,lifecycle){
  val observer=androidx.lifecycle.LifecycleEventObserver{_,event->
   if(event==androidx.lifecycle.Lifecycle.Event.ON_STOP){running=false;tone?.stopTone()}
  }
  lifecycle.addObserver(observer)
  onDispose{lifecycle.removeObserver(observer);tone?.release()}
 }
 LaunchedEffect(running,bpm){
  if(running){
   var index=0
   val interval=60000000000L/bpm
   var next=android.os.SystemClock.elapsedRealtimeNanos()
   while(true){
    beat=index%4+1
    tone?.startTone(if(beat==1)android.media.ToneGenerator.TONE_PROP_ACK else android.media.ToneGenerator.TONE_PROP_BEEP,45)
    index++
    next+=interval
    val remaining=next-android.os.SystemClock.elapsedRealtimeNanos()
    if(remaining<0)next=android.os.SystemClock.elapsedRealtimeNanos()
    delay((remaining/1000000L).coerceAtLeast(1))
   }
  }else{beat=0;tone?.stopTone()}
 }
 AlertDialog(onDismissRequest=onDismiss,title={Text("Metrônomo de ensaio")},text={
  Column(verticalArrangement=Arrangement.spacedBy(12.dp)){
   Text("$bpm BPM • 4/4",style=MaterialTheme.typography.headlineSmall)
   Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){(1..4).forEach{n->Surface(color=if(beat==n)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,shape=androidx.compose.foundation.shape.CircleShape){Text(n.toString(),Modifier.padding(12.dp))}}}
   Slider(value=bpm.toFloat(),onValueChange={bpm=it.toInt()},valueRange=40f..220f,steps=179)
   Row{TextButton(onClick={bpm=(bpm-1).coerceAtLeast(40)}){Text("-1")};TextButton(onClick={bpm=(bpm+1).coerceAtMost(220)}){Text("+1")}}
   if(tone==null)Text("Áudio indisponível; use o indicador visual.")
  }
 },confirmButton={TextButton(onClick={running=!running}){Text(if(running)"Parar" else "Iniciar")}},dismissButton={TextButton(onClick=onDismiss){Text("Fechar")}})
}

private fun downloadGoogleAvatar(url:String):android.graphics.Bitmap {
 return run {
      val uri=java.net.URI(url)
      require(uri.scheme=="https"&&uri.host?.let{it=="googleusercontent.com"||it.endsWith(".googleusercontent.com")}==true&&uri.userInfo==null&&(uri.port==-1||uri.port==443))
      val conn=uri.toURL().openConnection() as javax.net.ssl.HttpsURLConnection
      try{
       conn.instanceFollowRedirects=false;conn.connectTimeout=8000;conn.readTimeout=8000
       check(conn.responseCode==200)
       val bytes=conn.inputStream.use{input->val out=java.io.ByteArrayOutputStream();val buf=ByteArray(8192);while(true){val n=input.read(buf);if(n<0)break;require(out.size()+n<=2097152);out.write(buf,0,n)};out.toByteArray()}
       val bounds=android.graphics.BitmapFactory.Options().apply{inJustDecodeBounds=true}
       android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.size,bounds)
       require(bounds.outWidth>0&&bounds.outHeight>0)
       var sample=1
       while(maxOf(bounds.outWidth,bounds.outHeight)/sample>512)sample*=2
       android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.size,android.graphics.BitmapFactory.Options().apply{inSampleSize=sample})?:error("Foto inválida")
      }finally{conn.disconnect()}
 }
}

@Composable
private fun ProfileAvatar(userId:String,name:String,avatarUrl:String,revision:Int,onClick:()->Unit,size:androidx.compose.ui.unit.Dp=44.dp){
 val context=LocalContext.current
 val prefs=context.getSharedPreferences("profiles",android.content.Context.MODE_PRIVATE)
 val image by produceState<android.graphics.Bitmap?>(null,userId,avatarUrl,revision){
  value=null
  value=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){
   val file=java.io.File(context.filesDir,"profile_"+userId+".jpg")
   val googleCache=java.io.File(context.filesDir,"profile_google_"+userId+".jpg")
   val custom=android.graphics.BitmapFactory.decodeFile(file.absolutePath)
   if(custom!=null)custom else if(prefs.getBoolean("photo_custom_"+userId,false))null else{
    val cached=android.graphics.BitmapFactory.decodeFile(googleCache.absolutePath)
    if(cached!=null)cached else if(avatarUrl.isNotBlank())runCatching{
     val bitmap=downloadGoogleAvatar(avatarUrl)
     runCatching{googleCache.outputStream().use{bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG,85,it)}}
     bitmap
    }.getOrNull() else null
   }
  }
 }
 FilledTonalIconButton(onClick=onClick,modifier=Modifier.size(size)){
  val bitmap=image
  if(bitmap!=null)Image(bitmap.asImageBitmap(),contentDescription="Meu perfil e configurações",modifier=Modifier.fillMaxSize().clip(CircleShape),contentScale=androidx.compose.ui.layout.ContentScale.Crop)
  else if(name.isNotBlank())Text(name.trim().take(1).uppercase(),fontWeight=FontWeight.Bold)
  else Icon(Icons.Default.Person,contentDescription="Meu perfil e configurações")
 }
}

@Composable
fun LocalProfileDialog(userId:String,googleName:String,googleAvatar:String,onDismiss:()->Unit){
 val context=LocalContext.current
 val prefs=context.getSharedPreferences("profiles",android.content.Context.MODE_PRIVATE)
 val key="name_"+userId
 val file=java.io.File(context.filesDir,"profile_"+userId+".jpg")
 var name by rememberSaveable(userId){mutableStateOf(prefs.getString(key,googleName).orEmpty())}
 var image by remember(userId){mutableStateOf(android.graphics.BitmapFactory.decodeFile(file.absolutePath)?:if(!prefs.getBoolean("photo_custom_"+userId,false))android.graphics.BitmapFactory.decodeFile(java.io.File(context.filesDir,"profile_google_"+userId+".jpg").absolutePath) else null)}
 var changed by remember{mutableStateOf(false)}
 var error by remember{mutableStateOf("")}
 var busy by remember{mutableStateOf(false)}
 val scope=rememberCoroutineScope()
 val picker=androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetContent()){uri->
  if(uri!=null){busy=true;scope.launch{try{
   image=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){
    val options=android.graphics.BitmapFactory.Options().apply{inJustDecodeBounds=true}
    context.contentResolver.openInputStream(uri)?.use{android.graphics.BitmapFactory.decodeStream(it,null,options)}
    require(options.outWidth>0&&options.outHeight>0)
    var sample=1
    while(maxOf(options.outWidth,options.outHeight)/sample>512)sample*=2
    context.contentResolver.openInputStream(uri)?.use{android.graphics.BitmapFactory.decodeStream(it,null,android.graphics.BitmapFactory.Options().apply{inSampleSize=sample})}?:error("Imagem inválida")
   };changed=true;error=""
  }catch(e:CancellationException){throw e}catch(e:Exception){error="Não foi possível abrir a foto."}finally{busy=false}}}
 }
   fun importGooglePhoto(){
    busy=true;scope.launch{try{
     image=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){
      downloadGoogleAvatar(googleAvatar)
     };changed=true;error=""
    }catch(e:CancellationException){throw e}catch(e:Exception){error="Não foi possível carregar a foto do Google."}finally{busy=false}}
   }
   LaunchedEffect(userId,googleAvatar){if(googleAvatar.isNotBlank()&&image==null&&!prefs.getBoolean("photo_custom_"+userId,false)&&!busy)importGooglePhoto()}
 AlertDialog(onDismissRequest={if(!busy)onDismiss()},title={Text("Meu perfil")},text={
  Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(10.dp)){
   image?.let{bitmap->Image(bitmap.asImageBitmap(),contentDescription="Foto de perfil",modifier=Modifier.size(96.dp).clip(CircleShape),contentScale=androidx.compose.ui.layout.ContentScale.Crop)}
   if(googleAvatar.isNotBlank()) OutlinedButton(enabled=!busy,onClick={importGooglePhoto()}){Text("Usar foto do Google")}
   OutlinedButton(enabled=!busy,onClick={picker.launch("image/*")}){Text("Escolher foto")}
   if(image!=null)TextButton(enabled=!busy,onClick={image=null;changed=true}){Text("Remover foto")}
   OutlinedTextField(name,{name=it.take(80)},label={Text("Seu nome")},singleLine=true,enabled=!busy)
   Text("Perfil salvo apenas neste celular.",style=MaterialTheme.typography.bodySmall)
   if(error.isNotBlank())Text(error,color=MaterialTheme.colorScheme.error)
  }
 },confirmButton={TextButton(enabled=!busy,onClick={busy=true;scope.launch{try{
  kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){
   if(changed){val bitmap=image;if(bitmap==null)file.delete() else file.outputStream().use{check(bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG,85,it))}}
   check(prefs.edit().putString(key,name.trim()).apply{if(changed)putBoolean("photo_custom_"+userId,true)}.commit())
  };onDismiss()
 }catch(e:CancellationException){throw e}catch(e:Exception){error="Não foi possível salvar o perfil."}finally{busy=false}}}){Text("Salvar")}},dismissButton={TextButton(enabled=!busy,onClick=onDismiss){Text("Cancelar")}})
}

@Composable
fun UpdateCheckButton(){
 val context=LocalContext.current
 val scope=rememberCoroutineScope()
 var checking by remember{mutableStateOf(false)}
 var message by remember{mutableStateOf("")}
 var available by remember{mutableStateOf(false)}
 OutlinedButton(enabled=!checking,onClick={checking=true;available=false;scope.launch{
  try{
   val installed=context.packageManager.getPackageInfo(context.packageName,0).versionName.orEmpty()
   val latest=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){
    val connection=java.net.URL("https://api.github.com/repos/timachado/vasos-de-bencao-android/releases/latest").openConnection() as javax.net.ssl.HttpsURLConnection
    try{
     connection.connectTimeout=10000;connection.readTimeout=10000
     connection.setRequestProperty("Accept","application/vnd.github+json")
     connection.setRequestProperty("User-Agent","Vasos-de-Bencao")
     if(connection.responseCode==404)null else {
      check(connection.responseCode==200)
      org.json.JSONObject(connection.inputStream.bufferedReader().use{it.readText()}).getString("tag_name")
     }
    }finally{connection.disconnect()}
   }
   fun parts(v:String):List<Int>?{
    val clean=v.removePrefix("v")
    if(!Regex("^[0-9]+[.][0-9]+[.][0-9]+$").matches(clean))return null
    return clean.split(".").map{it.toIntOrNull()?:return null}
   }
   val a=parts(installed);val b=latest?.let{parts(it)}
   available=a!=null&&b!=null&&(0..2).firstOrNull{a[it]!=b[it]}?.let{b[it]>a[it]}==true
   message=when{latest==null->"Nenhuma versão pública disponível.";a==null||b==null->"Não foi possível comparar as versões.";available->"Nova versão disponível: "+latest;else->"Você está com a versão atual."}
  }catch(e:CancellationException){throw e}catch(e:Exception){message="Não foi possível verificar atualizações. Tente novamente."}finally{checking=false}
 }}){Text(if(checking)"Verificando..." else "Verificar atualizações")}
 if(message.isNotBlank())Text(message,style=MaterialTheme.typography.bodySmall)
 if(available)TextButton(onClick={try{context.startActivity(Intent(Intent.ACTION_VIEW,android.net.Uri.parse("https://github.com/timachado/vasos-de-bencao-android/releases/latest")))}catch(e:Exception){message="Não foi possível abrir a página de atualização."}}){Text("Abrir versão oficial")}
}


@Composable
private fun YouTubeLesson(link:String){
 val context=LocalContext.current
 val id=remember(link){runCatching{
  val u=android.net.Uri.parse(link)
  if(u.scheme!="https")null else when(u.host){
   "youtu.be"->u.pathSegments.firstOrNull()
   "youtube.com","www.youtube.com","m.youtube.com"->if(u.pathSegments.firstOrNull() in listOf("shorts","embed","live"))u.pathSegments.getOrNull(1) else u.getQueryParameter("v")
   else->null
  }?.takeIf{Regex("^[A-Za-z0-9_-]{11}$").matches(it)}
 }.getOrNull()}
 var playing by remember(link){mutableStateOf(false)}
 if(id!=null){
  OutlinedButton(onClick={playing=!playing}){Text(if(playing)"Fechar vídeo" else "Assistir no aplicativo")}
  if(playing){
   val lifecycle=androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
   val view=remember(id){android.webkit.WebView(context).apply{
    settings.javaScriptEnabled=true
    settings.domStorageEnabled=true
    settings.allowFileAccess=false
    settings.allowContentAccess=false
    settings.mediaPlaybackRequiresUserGesture=true
    webViewClient=object:android.webkit.WebViewClient(){
     override fun shouldOverrideUrlLoading(view:android.webkit.WebView,request:android.webkit.WebResourceRequest):Boolean{
      if(!request.isForMainFrame)return false
      val u=request.url
      return !(u.scheme=="https"&&u.host=="www.youtube.com"&&u.path=="/embed/"+id)
     }
    }
    loadDataWithBaseURL("https://br.com.timachado.vasos/", "<html><head><meta name='viewport' content='width=device-width, initial-scale=1'></head><body style='margin:0;background:black'><iframe width='100%' height='100%' src='https://www.youtube.com/embed/"+id+"?playsinline=1' allow='encrypted-media; fullscreen' referrerpolicy='strict-origin-when-cross-origin' frameborder='0'></iframe></body></html>", "text/html","UTF-8",null)
   }}
   DisposableEffect(view,lifecycle){
    val observer=androidx.lifecycle.LifecycleEventObserver{_,event->if(event==androidx.lifecycle.Lifecycle.Event.ON_STOP)view.onPause() else if(event==androidx.lifecycle.Lifecycle.Event.ON_START)view.onResume()}
    lifecycle.addObserver(observer)
    onDispose{lifecycle.removeObserver(observer);view.stopLoading();view.destroy()}
   }
   androidx.compose.ui.viewinterop.AndroidView(factory={view},modifier=Modifier.fillMaxWidth().aspectRatio(16f/9f))
  }
 }
 TextButton(onClick={runCatching{context.startActivity(Intent(Intent.ACTION_VIEW,android.net.Uri.parse(link)))}}){Text("Abrir no YouTube")}
}

@Composable
private fun YouTubeSearchDialog(query:String,onDismiss:()->Unit,onPick:(String)->Unit){
 val context=LocalContext.current
 var selectedLink by remember{mutableStateOf("")}
 val view=remember(query){android.webkit.WebView(context).apply{
  settings.javaScriptEnabled=true
  settings.domStorageEnabled=true
  settings.allowFileAccess=false
  settings.allowContentAccess=false
  settings.mediaPlaybackRequiresUserGesture=true
  webViewClient=object:android.webkit.WebViewClient(){
   override fun shouldOverrideUrlLoading(view:android.webkit.WebView,request:android.webkit.WebResourceRequest):Boolean{
    if(!request.isForMainFrame)return false
    val u=request.url
    return u.scheme!="https"||u.host !in listOf("www.youtube.com","m.youtube.com","youtube.com")
   }
   override fun onPageFinished(view:android.webkit.WebView,url:String){
    super.onPageFinished(view,url)
    val u=android.net.Uri.parse(url)
    val id=if(u.path=="/watch")u.getQueryParameter("v") else if(u.pathSegments.firstOrNull() in listOf("shorts","live"))u.pathSegments.getOrNull(1) else null
    selectedLink=if(u.scheme=="https"&&u.host in listOf("www.youtube.com","m.youtube.com","youtube.com")&&id!=null&&Regex("^[A-Za-z0-9_-]{11}$").matches(id))"https://www.youtube.com/watch?v="+id else ""
   }
  }
  loadUrl("https://m.youtube.com/results?search_query="+android.net.Uri.encode(query))
 }}
 DisposableEffect(view){onDispose{view.stopLoading();view.destroy()}}
 AlertDialog(onDismissRequest=onDismiss,title={Text("Buscar louvor no YouTube")},text={
  Column{
   Text("Abra o vídeo desejado e toque em Usar vídeo.",style=MaterialTheme.typography.bodySmall)
   androidx.compose.ui.viewinterop.AndroidView(factory={view},modifier=Modifier.fillMaxWidth().height(400.dp))
   TextButton(onClick={if(view.canGoBack())view.goBack()}){Text("Voltar na busca")}
  }
 },confirmButton={TextButton(enabled=selectedLink.isNotBlank(),onClick={onPick(selectedLink)}){Text("Usar vídeo")}},dismissButton={TextButton(onClick=onDismiss){Text("Fechar")}})
}

private data class ImportSelection(val files:List<android.net.Uri>,val folder:String?=null,val limited:Boolean=false)
private data class ImportedLyrics(val songs:List<Song>,val linked:Set<String>,val ignored:Int,val deferred:Int,val folder:String?,val limited:Boolean)

@Composable
fun BulkImportDialog(existing:List<Song>,busy:Boolean,error:String,allowSave:Boolean,onReload:(()->Unit)?,onDismiss:()->Unit,onSave:(List<Song>,Set<String>,String?)->Unit,initialFiles:List<android.net.Uri> = emptyList(),initialFolder:String?=null,allowUnknownKey:Boolean=false){
 val context=LocalContext.current
 val scope=rememberCoroutineScope()
 var loading by remember{mutableStateOf(false)}
 var items by remember{mutableStateOf(emptyList<Song>())}
 var linked by remember{mutableStateOf(emptySet<String>())}
 var report by remember{mutableStateOf("")}
 var destination by remember{mutableStateOf(initialFolder.orEmpty())}
 var key by remember{mutableStateOf("")}
 var category by remember{mutableStateOf("Adoração")}
 fun read(source:suspend ()->ImportSelection){
  loading=true;report="";items=emptyList();linked=emptySet()
  scope.launch{
   try{
    val result=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){
     val selection=source();val output=mutableListOf<Song>();val reused=mutableSetOf<String>();var ignored=0;var deferred=0;var total=0
     val existingTitles=existing.map{it.title}
     val titleKeys=mutableSetOf<String>()
     for(uri in selection.files){
      kotlinx.coroutines.currentCoroutineContext().let{if(!it[kotlinx.coroutines.Job]!!.isActive)throw CancellationException()}
      try{
       val name=context.contentResolver.query(uri,arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),null,null,null)?.use{if(it.moveToFirst())it.getString(0) else null}.orEmpty()
       val title=name.substringBeforeLast('.').trim()
       val mime=context.contentResolver.getType(uri)
       val pdf=name.endsWith(".pdf",true)||mime=="application/pdf"
       require(pdf||name.endsWith(".txt",true)||mime=="text/plain")
       require(title.isNotBlank()&&title.length<=500)
       val match=findCatalogTitle(title,existingTitles)
       if(match!=null){reused.add(match);continue}
       val titleKey=titleIdentity(title)
       if(titleKey in titleKeys){ignored++;continue}
       if(output.size>=50||total>=1000000){deferred++;continue}
       val raw=context.contentResolver.openInputStream(uri)?.use{input->
        val out=java.io.ByteArrayOutputStream();val buf=ByteArray(8192)
        while(true){val n=input.read(buf);if(n<0)break;require(out.size()+n<=if(pdf)10485760 else 262144);out.write(buf,0,n)}
        out.toByteArray()
       }?:throw java.io.IOException()
       val body=if(pdf){
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(context.applicationContext)
        com.tom_roush.pdfbox.pdmodel.PDDocument.load(raw).use{doc->require(doc.numberOfPages in 1..100);com.tom_roush.pdfbox.text.PDFTextStripper().apply{sortByPosition=true}.getText(doc)}
       }else decodeLyricFile(raw)
       require(body.isNotBlank()&&body.length<=262144)
       if(total+body.length>1000000){deferred++;continue}
       total+=body.length;titleKeys.add(titleKey);output.add(Song(title,"","","Adoração",body))
      }catch(e:CancellationException){throw e}catch(e:Exception){ignored++}
     }
     ImportedLyrics(output,reused,ignored,deferred,selection.folder,selection.limited)
    }
    items=result.songs;linked=result.linked
    if(destination.isBlank())result.folder?.let{destination=it.take(80)}
    report="${items.size} novos hinos • ${linked.size} já cadastrados • ${result.ignored} arquivos não lidos"
    if(result.deferred>0)report+="\n${result.deferred} hinos restantes. Importe novamente a mesma pasta depois de salvar este lote."
    if(result.limited)report+="\nA seleção ultrapassou o limite de leitura. Selecione uma subpasta menor para continuar."
    if(items.isEmpty()&&linked.isEmpty())report+="\nNenhuma letra encontrada. Confira se os arquivos são TXT ou PDF com texto selecionável."
   }catch(e:CancellationException){throw e}catch(e:Exception){report="Não foi possível ler a seleção. Selecione uma pasta ou arquivo acessível novamente."}finally{loading=false}
  }
 }
 LaunchedEffect(initialFiles){if(initialFiles.isNotEmpty())read{ImportSelection(initialFiles.take(2000),limited=initialFiles.size>2000)}}
 val files=androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments()){uris->if(uris.isNotEmpty())read{ImportSelection(uris.take(2000),limited=uris.size>2000)}}
 val folder=androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()){tree->if(tree!=null)read{
  val parent=android.provider.DocumentsContract.getTreeDocumentId(tree)
  val root=android.provider.DocumentsContract.buildDocumentUriUsingTree(tree,parent)
  val name=context.contentResolver.query(root,arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),null,null,null)?.use{if(it.moveToFirst())it.getString(0) else null}
     ?:parent.substringAfterLast('/').substringAfterLast(':').ifBlank{"Hinos importados"}
  val pending=java.util.ArrayDeque<String>();pending.add(parent)
  val visited=mutableSetOf<String>();val result=mutableListOf<android.net.Uri>()
  var count=0;var limited=false
  while(pending.isNotEmpty()&&count<2000&&visited.size<200){
   val id=pending.removeFirst();if(!visited.add(id))continue
   val children=android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(tree,id)
   context.contentResolver.query(children,arrayOf(android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID,android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE,android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME),null,null,null)?.use{cursor->
    while(cursor.moveToNext()){
     if(count>=2000){limited=true;break}
     count++
     val doc=cursor.getString(0);val mime=cursor.getString(1);val filename=cursor.getString(2).orEmpty()
     if(mime==android.provider.DocumentsContract.Document.MIME_TYPE_DIR){if(doc !in visited)pending.add(doc)}
     else if(mime=="application/pdf"||mime=="text/plain"||filename.endsWith(".pdf",true)||filename.endsWith(".txt",true))result.add(android.provider.DocumentsContract.buildDocumentUriUsingTree(tree,doc))
    }
   }?:throw java.io.IOException("Pasta indisponível")
  }
  ImportSelection(result,name,limited||pending.isNotEmpty())
 }}
 val valid=(items.isNotEmpty()||linked.isNotEmpty())&&(items.isEmpty()||validHymnKey(key,allowUnknownKey))&&items.none{item->findCatalogTitle(item.title,existing.map{it.title})!=null}&&(items.isNotEmpty()||destination.isNotBlank())
 AlertDialog(onDismissRequest={if(!busy&&!loading)onDismiss()},title={Text("Importar letras dos hinos")},text={
  Column(Modifier.heightIn(max=460.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
   Text("Importe TXT ou PDF com texto, inclusive em subpastas. Até 50 novos hinos por lote. Hinos já cadastrados podem ser incluídos na pasta sem duplicar.")
   OutlinedButton(enabled=!busy&&!loading,onClick={files.launch(arrayOf("text/plain","application/pdf"))},modifier=Modifier.fillMaxWidth()){Text("Selecionar arquivos")}
   OutlinedButton(enabled=!busy&&!loading,onClick={folder.launch(null)},modifier=Modifier.fillMaxWidth()){Text("Selecionar pasta do celular")}
   OutlinedTextField(destination,{destination=it.take(80)},enabled=!busy&&!loading,label={Text("Nome da pasta de destino")},supportingText={Text("Se deixar vazio, os novos hinos ficam em Todas as músicas.")},singleLine=true)
   if(loading)CircularProgressIndicator()
   if(report.isNotBlank())Text(report)
   if(items.isNotEmpty()){
    OutlinedTextField(key,{key=it},enabled=!busy,label={Text(if(allowUnknownKey)"Tom dos novos hinos (opcional)" else "Tom dos novos hinos")},supportingText={Text(if(allowUnknownKey)"Deixe vazio se não souber o tom." else "Informe o tom para publicar. Você pode editar cada hino depois.")})
    LazyRow(horizontalArrangement=Arrangement.spacedBy(6.dp)){items(7){i->val c=listOf("Adoração","Celebração","Harpa Cristã","Santa Ceia","Consagração","Evangelismo","Ocasiões Especiais")[i];FilterChip(selected=category==c,onClick={category=c},label={Text(c)},enabled=!busy)}}
    items.forEach{song->Row(verticalAlignment=Alignment.CenterVertically){Text(song.title,Modifier.weight(1f));TextButton(enabled=!busy,onClick={items=items.filterNot{it==song}}){Text("Remover")}}}
   }
   if(linked.isNotEmpty())Text(if(destination.isBlank())"Informe uma pasta de destino para vincular os ${linked.size} hinos já cadastrados." else "${linked.size} hinos existentes serão vinculados à pasta, sem alterar as letras.")
   if(error.isNotBlank())Text(error,color=MaterialTheme.colorScheme.error)
   if(onReload!=null)TextButton(enabled=!busy,onClick=onReload){Text("Atualizar catálogo")}
  }
 },confirmButton={TextButton(enabled=valid&&!busy&&!loading&&allowSave,onClick={onSave(items.map{it.copy(key=key.trim(),category=category)},linked,destination.trim().takeIf{it.isNotEmpty()})}){Text(if(items.isEmpty())"Vincular hinos" else "Salvar ${items.size} novos hinos")}},dismissButton={TextButton(enabled=!busy&&!loading,onClick=onDismiss){Text("Cancelar")}})
}

@Composable
fun SongFoldersDialog(store:android.content.SharedPreferences,songs:List<Song>,onChanged:(String?)->Unit,onDismiss:()->Unit,initialFolder:String?=null,onOpen:(String)->Unit){
 var names by remember{mutableStateOf(store.all.keys.sorted())}
 var selected by remember{mutableStateOf(initialFolder)}
 var name by remember{mutableStateOf(initialFolder.orEmpty())}
 var search by remember{mutableStateOf("")}
 var chosen by remember{mutableStateOf(initialFolder?.let{store.getStringSet(it,emptySet()).orEmpty().toSet()}.orEmpty())}
 var limit by remember(search,selected){mutableStateOf(100)}
 var remove by remember{mutableStateOf(false)}
 fun refresh(saved:String?=null){names=store.all.keys.sorted();onChanged(saved)}
 AlertDialog(onDismissRequest=onDismiss,title={Text("Minhas pastas")},text={
 Column(Modifier.heightIn(max=460.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
 Text("Abra uma pasta para ler os hinos, ou escolha Editar para organizar as músicas. As pastas são pessoais neste aparelho.")
 names.forEach{n->Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){TextButton(onClick={onOpen(n)},modifier=Modifier.weight(1f)){Text(n+" • "+resolveFolderTitles(store.getStringSet(n,emptySet()).orEmpty(),songs.map{it.title}).size)};TextButton(onClick={selected=n;name=n;chosen=store.getStringSet(n,emptySet()).orEmpty().toSet();search=""}){Text("Editar")}}}
 TextButton(onClick={selected=null;name="";chosen=emptySet();search=""}){Text("Nova pasta")}
 OutlinedTextField(name,{name=it.take(80)},label={Text("Nome da pasta")})
 OutlinedTextField(search,{search=it},label={Text("Buscar músicas para adicionar")})
 Text("${chosen.size} selecionadas")
 val matching=sortedSongs(songs.filter{matchesSearch(it,search)})
 val chosenResolved=resolveFolderTitles(chosen,songs.map{it.title})
 matching.take(limit).forEach{song->Row(verticalAlignment=Alignment.CenterVertically){Checkbox(checked=song.title in chosenResolved,onCheckedChange={checked->chosen=if(checked)chosen+song.title else chosen.filterNot{findCatalogTitle(it,songs.map{v->v.title})==song.title}.toSet()});Text(song.title)}}
 if(matching.size>limit)TextButton(onClick={limit+=100}){Text("Mostrar mais hinos")}
 if(selected!=null)TextButton(onClick={remove=true}){Text("Excluir pasta")}
 }},confirmButton={TextButton(enabled=name.trim().isNotEmpty()&&(name.trim()==selected||name.trim() !in names),onClick={
 val edit=store.edit();selected?.let{if(it!=name.trim())edit.remove(it)};edit.putStringSet(name.trim(),chosen.map{findCatalogTitle(it,songs.map{v->v.title})?:it}.toSet()).apply();refresh(name.trim());onDismiss()
 }){Text("Salvar pasta")}},dismissButton={TextButton(onClick=onDismiss){Text("Fechar")}})
 if(remove)AlertDialog(onDismissRequest={remove=false},title={Text("Excluir pasta?")},text={Text("As músicas continuarão no catálogo.")},confirmButton={TextButton(onClick={selected?.let{store.edit().remove(it).apply()};refresh();remove=false;onDismiss()}){Text("Excluir")}},dismissButton={TextButton(onClick={remove=false}){Text("Cancelar")}})
}
