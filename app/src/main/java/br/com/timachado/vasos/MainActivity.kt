package br.com.timachado.vasos

import android.os.Bundle
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.painterResource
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class Song(val title:String,val artist:String,val key:String,val category:String,val lyrics:String,val youtube:String="",val notes:String="")

class MainActivity: ComponentActivity() {
 override fun onCreate(savedInstanceState:Bundle?) {
  super.onCreate(savedInstanceState)
  val vault=SessionVault(this)
  val prefs=getSharedPreferences("vasos",MODE_PRIVATE)
  val defaults=listOf(
   Song("Barro em Tuas mãos","Exemplo fictício","G","Adoração","[G] Molda meu coração\n[C] Guia os meus passos\n[D] Em tua luz caminharei"),
   Song("Janelas da manhã","Exemplo fictício","D","Celebração","[D] A manhã chegou\n[G] Renova nossa esperança\n[A] Cantaremos com alegria"))
  setContent {
   var songs by remember { mutableStateOf(loadSongs(prefs,defaults)) }
   var sets by remember { mutableStateOf(loadSets(prefs)) }
   val scope=rememberCoroutineScope()
   var session by remember { mutableStateOf<CloudSession?>(null) }
   var revision by remember { mutableStateOf(-1L) }
   var busy by remember { mutableStateOf(false) }
   var status by remember { mutableStateOf("Modo offline • entre para sincronizar") }
   var loginDialog by remember { mutableStateOf(false) }
   val canEdit=session?.role=="leader" && revision>=0 && !busy
   fun acceptCatalog(c:CloudCatalog){
    if(!prefs.getBoolean("cloud_cache_initialized",false)){prefs.edit().putString("pre_cloud_songs",prefs.getString("songs_v1",null)).putString("pre_cloud_sets",prefs.getString("sets_v1",null)).putBoolean("cloud_cache_initialized",true).commit()}
    prefs.edit().putString("songs_v1",c.songs.toString()).putString("sets_v1",c.repertories.toString()).apply()
    songs=loadSongs(prefs,defaults);sets=loadSets(prefs);revision=c.revision
   }
   suspend fun validSession(active:CloudSession):CloudSession{if(System.currentTimeMillis()<active.expiresAt-60000)return active;val renewed=Cloud.refresh(active);session=renewed;runCatching{vault.save(renewed.refresh)};return renewed}
   fun sync(){val active=session?:return;busy=true;scope.launch{try{acceptCatalog(Cloud.catalog(validSession(active)));status="Catálogo atualizado"}catch(e:Exception){status=e.message?:"Falha de sincronização"}finally{busy=false}}}
   fun publish(newSongs:List<Song>,newSets:List<WorshipSet>){
    val active=session?:return
    if(!canEdit)return
    busy=true
    scope.launch{try{
     val a=org.json.JSONArray();newSongs.forEach{a.put(org.json.JSONObject().put("title",it.title).put("artist",it.artist).put("key",it.key).put("category",it.category).put("lyrics",it.lyrics).put("youtube",it.youtube).put("notes",it.notes))}
     val b=org.json.JSONArray();newSets.forEach{v->val e=org.json.JSONArray();v.entries.forEach{e.put(org.json.JSONArray().put(it.first).put(it.second))};b.put(org.json.JSONObject().put("id",v.id).put("title",v.title).put("date",v.date).put("entries",e))}
     acceptCatalog(Cloud.publish(validSession(active),revision,a,b));status="Alterações publicadas"
    }catch(e:Exception){status=e.message?:"Falha ao publicar"}finally{busy=false}}
   }
   LaunchedEffect(Unit){
    val token=vault.load()
    if(token!=null){busy=true;try{
     val active=Cloud.refresh(CloudSession("",token,"",0L));runCatching{vault.save(active.refresh)};session=active;acceptCatalog(Cloud.catalog(active));status="Catálogo atualizado"
    }catch(e:Exception){status="Modo offline • entre novamente se necessário"}finally{busy=false}}
   }
   LaunchedEffect(session!=null){
    while(session!=null){delay(60000);if(!busy&&session!=null)sync()}
   }
   var setEditor by remember { mutableStateOf(false) }
   var currentSet by remember { mutableStateOf<WorshipSet?>(null) }
   fun saveSets(v:List<WorshipSet>){publish(songs,v)}
   var editing by remember { mutableStateOf<Song?>(null) }
   var editor by remember { mutableStateOf(false) }
   var deleting by remember { mutableStateOf<Song?>(null) }
   fun saveSongs(value:List<Song>){publish(value,sets)}
   val systemDark=isSystemInDarkTheme()
   var dark by remember { mutableStateOf(prefs.getBoolean("dark",systemDark)) }
   var category by remember { mutableStateOf("Todas") }
   var tab by remember { mutableStateOf("Início") }
   var search by remember { mutableStateOf("") }
   var selected by remember { mutableStateOf<Song?>(null) }
   var favorites by remember { mutableStateOf(prefs.getStringSet("favorites",emptySet())!!.toSet()) }
   var chords by remember { mutableStateOf(true) }
   var font by remember { mutableStateOf(24) }
   var initialShift by remember { mutableStateOf(0) }
   var shift by remember(selected) { mutableStateOf(initialShift) }
   var stage by remember(selected) { mutableStateOf(false) }
   var auto by remember(selected) { mutableStateOf(false) }
   var speed by remember { mutableStateOf(2f) }
   val scroll=rememberScrollState()
   LaunchedEffect(auto,stage,speed){while(auto&&stage){delay(40);if(scroll.value>=scroll.maxValue){auto=false;break};scroll.scrollBy(speed)}}
   DisposableEffect(stage){
    val controller=androidx.core.view.WindowCompat.getInsetsController(window,window.decorView)
    if(stage){window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);controller.systemBarsBehavior=androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE;controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())}
    else {window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);controller.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())}
    onDispose{window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);controller.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())}
   }
   LaunchedEffect(selected,tab){scroll.scrollTo(0)}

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
    if(loginDialog) CloudLogin(busy,onDismiss={if(!busy)loginDialog=false},onLogin={email,password->busy=true;scope.launch{try{val active=Cloud.login(email,password);val c=Cloud.catalog(active);acceptCatalog(c);session=active;runCatching{vault.save(active.refresh)};status="Catálogo atualizado";loginDialog=false}catch(e:Exception){status=e.message?:"Falha no acesso"}finally{busy=false}}},status=status)
    if(setEditor&&canEdit) SetEditor(currentSet,songs,onDismiss={setEditor=false},onSave={v->saveSets(sets.filter{it.id!=v.id}+v);setEditor=false})
    if(editor&&canEdit) SongEditor(editing,onDismiss={editor=false},onSave={item->val old=editing;saveSongs(songs.filter{it.title!=old?.title}+item);if(old!=null&&old.title in favorites){favorites=favorites-old.title+item.title;prefs.edit().putStringSet("favorites",favorites).apply()};selected=if(old!=null)item else null;editor=false},existing=songs.map{it.title})
    deleting?.let{item->AlertDialog(onDismissRequest={deleting=null},title={Text("Excluir música?")},text={Text(item.title)},confirmButton={TextButton(onClick={saveSongs(songs.filter{it.title!=item.title});favorites=favorites-item.title;prefs.edit().putStringSet("favorites",favorites).apply();selected=null;deleting=null}){Text("Excluir")}},dismissButton={TextButton(onClick={deleting=null}){Text("Cancelar")}})}
    BackHandler(selected!=null){if(stage){stage=false;auto=false}else selected=null}
    Scaffold(containerColor=MaterialTheme.colorScheme.background,bottomBar={ if(selected==null) NavigationBar(containerColor=MaterialTheme.colorScheme.surface,tonalElevation=0.dp,modifier=Modifier.padding(horizontal=12.dp,vertical=6.dp).clip(RoundedCornerShape(30.dp))) { listOf("Início","Músicas","Repertórios","Favoritas").forEach { name -> NavigationBarItem(selected=tab==name,onClick={tab=name},icon={Icon(when(name){"Início"->Icons.Default.Home;"Músicas"->Icons.Default.List;"Repertórios"->Icons.Default.DateRange;else->Icons.Default.Favorite},contentDescription=name)},label={Text(name,fontSize=11.sp,fontWeight=if(tab==name) FontWeight.SemiBold else FontWeight.Normal)},colors=NavigationBarItemDefaults.colors(indicatorColor=MaterialTheme.colorScheme.secondaryContainer,selectedIconColor=MaterialTheme.colorScheme.primary,selectedTextColor=MaterialTheme.colorScheme.primary)) } } }) { padding ->
     Column(Modifier.fillMaxSize().padding(padding).padding(16.dp).verticalScroll(scroll),verticalArrangement=Arrangement.spacedBy(12.dp)) {
      val song=selected
      if(song!=null){
       TextButton(onClick={if(stage){stage=false;auto=false}else selected=null}){Text(if(stage)"Sair do palco" else "Voltar")}
       Text(song.title,style=MaterialTheme.typography.headlineMedium)
       Text(song.artist+" • Tom "+transposeNote(song.key,shift))
       if(!stage){if(canEdit) Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){TextButton(onClick={editing=song;editor=true}){Text("Editar")};TextButton(onClick={deleting=song}){Text("Excluir")}};if(song.notes.isNotBlank())Text("Ensaio: "+song.notes);if(song.youtube.isNotBlank())TextButton(onClick={runCatching{startActivity(Intent(Intent.ACTION_VIEW,android.net.Uri.parse(song.youtube)))}}){Text("Abrir YouTube")}}
       Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
        OutlinedButton(onClick={shift=(shift+11)%12}){Text("Tom −")}
        Text(transposeNote(song.key,shift),fontWeight=FontWeight.Bold)
        OutlinedButton(onClick={shift=(shift+1)%12}){Text("Tom +")}
       }
       Button(onClick={stage=!stage;auto=false}){Text(if(stage)"Modo leitura" else "Modo palco")}
       if(stage){Row(verticalAlignment=Alignment.CenterVertically){TextButton(onClick={auto=!auto}){Text(if(auto)"Pausar" else "Rolar automaticamente")};Slider(value=speed,onValueChange={speed=it},valueRange=1f..8f,modifier=Modifier.weight(1f))}}

       Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
        Button(onClick={chords=!chords}){Text(if(chords)"Ocultar cifras" else "Mostrar cifras")}
        OutlinedButton(onClick={font=(font+2).coerceAtMost(42)}){Text("A+")}
        OutlinedButton(onClick={font=(font-2).coerceAtLeast(16)}){Text("A-")}
       }
       Text(if(chords)transposeLyrics(song.lyrics,shift) else song.lyrics.replace(Regex("\\[[^]]+\\]"),""),fontSize=(if(stage)font.coerceAtLeast(30) else font).sp,lineHeight=((if(stage)font.coerceAtLeast(30) else font)+10).sp)
       if(!stage) Button(onClick={favorites=if(song.title in favorites) favorites-song.title else favorites+song.title;prefs.edit().putStringSet("favorites",favorites).apply()}){Text(if(song.title in favorites)"Remover favorito" else "Favoritar")}
       if(!stage) OutlinedButton(onClick={startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply{type="text/plain";putExtra(Intent.EXTRA_TEXT,song.title+" — Tom "+transposeNote(song.key,shift)+"\n"+transposeLyrics(song.lyrics,shift))},"Compartilhar"))}){Text("Compartilhar")}
      } else {
       Row(Modifier.fillMaxWidth().padding(top=12.dp),verticalAlignment=Alignment.CenterVertically){
        Column(Modifier.weight(1f).padding(top=32.dp,bottom=22.dp)){Text(if(tab=="Início") "Vasos de Bênção" else tab,fontSize=32.sp,lineHeight=38.sp,fontWeight=FontWeight.Medium);Spacer(Modifier.height(5.dp));Text("Pasta de Louvor",color=MaterialTheme.colorScheme.onSurfaceVariant,fontSize=15.sp)}
        FilledTonalIconButton(onClick={dark=!dark;prefs.edit().putBoolean("dark",dark).apply()}){ThemeGlyph(dark,MaterialTheme.colorScheme.primary)}
       }
       if(tab=="Início"){
        Text(status,style=MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
         if(session==null) Button(enabled=!busy,onClick={loginDialog=true}){Text("Entrar")}
         else {TextButton(enabled=!busy,onClick={sync()}){Text("Atualizar")};TextButton(enabled=!busy,onClick={vault.clear();session=null;revision=-1;status="Modo offline"}){Text("Sair")};Text(if(session?.role=="leader")"Líder" else "Integrante")}
        }
       }
       if(tab=="Músicas"&&canEdit){Button(onClick={editing=null;editor=true},modifier=Modifier.fillMaxWidth()){Icon(Icons.Default.Add,contentDescription=null);Text("  Cadastrar música")}}
       if(tab=="Início"){
        BrandLogo(dark,Modifier.fillMaxWidth().height(180.dp))
        Card(shape=RoundedCornerShape(28.dp),colors=CardDefaults.cardColors(containerColor=navy,contentColor=Color.White),modifier=Modifier.fillMaxWidth()){
         Column(Modifier.padding(22.dp)){Text("LOUVOR E ADORAÇÃO",color=gold,fontSize=12.sp,fontWeight=FontWeight.Bold);Spacer(Modifier.height(8.dp));Text("Cantemos juntos",fontSize=25.sp,fontWeight=FontWeight.Medium);Text("Seu repertório sempre à mão",color=Color(0xFFD4DEEC))}
        }
        Card(shape=RoundedCornerShape(24.dp),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface),onClick={tab="Repertórios"},modifier=Modifier.fillMaxWidth()){
         Column(Modifier.padding(18.dp)){Text("Próximo culto",fontWeight=FontWeight.SemiBold);Text(sets.filter{it.date>=java.time.LocalDate.now().toString()}.minByOrNull{it.date}?.let{it.date+" • "+it.title} ?: "Nenhum repertório programado",color=MaterialTheme.colorScheme.onSurfaceVariant)}
        }
       }
       if(tab=="Repertórios"){
        if(canEdit) Button(onClick={currentSet=null;setEditor=true},modifier=Modifier.fillMaxWidth()){Icon(Icons.Default.Add,contentDescription=null);Text("  Novo repertório")}
        if(sets.isEmpty())Text("Nenhum repertório programado",color=MaterialTheme.colorScheme.onSurfaceVariant)
        sets.sortedBy{it.date}.forEach{set->
         var confirm by remember(set.id){mutableStateOf(false)}
         Card(shape=RoundedCornerShape(24.dp),modifier=Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface)){
          Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
           Text(set.title,style=MaterialTheme.typography.titleLarge);Text(set.date)
           set.entries.forEachIndexed{i,e->val item=songs.find{it.title==e.first};TextButton(enabled=item!=null,onClick={if(item!=null){initialShift=(0..11).firstOrNull{transposeNote(item.key,it)==e.second}?:0;selected=item}}){Text("${i+1}. ${e.first} • Tom ${e.second}")}}
           Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
            if(canEdit) TextButton(onClick={currentSet=set;setEditor=true}){Text("Editar")}
            if(canEdit) TextButton(onClick={confirm=true}){Text("Excluir")}
            TextButton(onClick={startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply{type="text/plain";putExtra(Intent.EXTRA_TEXT,set.title+" — "+set.date+"\n"+set.entries.mapIndexed{i,e->"${i+1}. ${e.first} — ${e.second}"}.joinToString("\n"))},"Compartilhar repertório"))}){Text("Compartilhar")}
           }
          }
         }
         if(confirm)AlertDialog(onDismissRequest={confirm=false},title={Text("Excluir repertório?")},confirmButton={TextButton(onClick={saveSets(sets.filter{it.id!=set.id});confirm=false}){Text("Excluir")}},dismissButton={TextButton(onClick={confirm=false}){Text("Cancelar")}})
        }
       }
       else {
        TextField(value=search,onValueChange={search=it},placeholder={Text("Buscar música, cantor ou tom")},leadingIcon={Icon(Icons.Default.Search,contentDescription=null)},singleLine=true,shape=RoundedCornerShape(28.dp),colors=TextFieldDefaults.colors(focusedContainerColor=MaterialTheme.colorScheme.surface,unfocusedContainerColor=MaterialTheme.colorScheme.surface,focusedIndicatorColor=Color.Transparent,unfocusedIndicatorColor=Color.Transparent),modifier=Modifier.fillMaxWidth())
        LazyRow(horizontalArrangement=Arrangement.spacedBy(8.dp)){items(8){i->val c=listOf("Todas","Adoração","Celebração","Harpa Cristã","Santa Ceia","Consagração","Evangelismo","Ocasiões Especiais")[i];FilterChip(selected=category==c,onClick={category=c},label={Text(c)})}}
        Text(if(tab=="Favoritas") "Suas favoritas" else "Músicas",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
        songs.filter{(category=="Todas"||it.category==category)&&(tab!="Favoritas"||it.title in favorites)&&listOf(it.title,it.artist,it.key,it.category,it.lyrics).any{v->v.contains(search,true)}}.sortedBy{it.title}.forEach{item->
         Card(onClick={initialShift=0;selected=item},shape=RoundedCornerShape(24.dp),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface),modifier=Modifier.fillMaxWidth()){Row(Modifier.padding(14.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){Surface(shape=RoundedCornerShape(16.dp),color=MaterialTheme.colorScheme.surfaceVariant){Box(Modifier.size(48.dp),contentAlignment=Alignment.Center){Icon(Icons.Default.List,contentDescription=null,tint=MaterialTheme.colorScheme.primary)}};Column(Modifier.weight(1f)){Text(item.title,style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.SemiBold);Text(item.category+" • Tom "+item.key,color=MaterialTheme.colorScheme.onSurfaceVariant,fontSize=13.sp)};IconButton(onClick={favorites=if(item.title in favorites) favorites-item.title else favorites+item.title;prefs.edit().putStringSet("favorites",favorites).apply()}){Icon(if(item.title in favorites) Icons.Default.Favorite else Icons.Default.FavoriteBorder,contentDescription="Favoritar",tint=if(item.title in favorites) Color(0xFFC69A48) else MaterialTheme.colorScheme.onSurfaceVariant)}}}
        }
       }
      }
     }
    }
   }
    }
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
fun transposeNote(note:String,shift:Int):String{
 if(shift%12==0)return note
 val names=listOf("C","C#","D","D#","E","F","F#","G","G#","A","A#","B")
 val flats=mapOf("Db" to "C#","Eb" to "D#","Gb" to "F#","Ab" to "G#","Bb" to "A#","Cb" to "B","Fb" to "E","E#" to "F","B#" to "C")
 return note.split("/").joinToString("/"){part->val m=Regex("^([A-G][#b]?)(.*)$").matchEntire(part);if(m==null)part else {val root=m.groupValues[1];val idx=names.indexOf(flats[root]?:root);if(idx<0)part else names[(idx+shift+12)%12]+m.groupValues[2]}}
}
fun transposeLyrics(lyrics:String,shift:Int)=Regex("\\[([^]]+)\\]").replace(lyrics){ "["+transposeNote(it.groupValues[1],shift)+"]" }

fun loadSongs(prefs:android.content.SharedPreferences,defaults:List<Song>):List<Song> = runCatching {
 val raw=prefs.getString("songs_v1",null)?:return defaults
 val a=org.json.JSONArray(raw)
 (0 until a.length()).map{val o=a.getJSONObject(it);Song(o.getString("title"),o.getString("artist"),o.getString("key"),o.getString("category"),o.getString("lyrics"),o.optString("youtube"),o.optString("notes"))}
}.getOrDefault(defaults)
fun storeSongs(prefs:android.content.SharedPreferences,songs:List<Song>){
 val a=org.json.JSONArray()
 songs.forEach{a.put(org.json.JSONObject().put("title",it.title).put("artist",it.artist).put("key",it.key).put("category",it.category).put("lyrics",it.lyrics).put("youtube",it.youtube).put("notes",it.notes))}
 prefs.edit().putString("songs_v1",a.toString()).apply()
}
@Composable
fun SongEditor(song:Song?,onDismiss:()->Unit,onSave:(Song)->Unit,existing:List<String>){
 var title by remember { mutableStateOf(song?.title.orEmpty()) }
 var artist by remember { mutableStateOf(song?.artist.orEmpty()) }
 var key by remember { mutableStateOf(song?.key?:"C") }
 var category by remember { mutableStateOf(song?.category?:"Adoração") }
 var lyrics by remember { mutableStateOf(song?.lyrics.orEmpty()) }
 var youtube by remember { mutableStateOf(song?.youtube.orEmpty()) }
 var notes by remember { mutableStateOf(song?.notes.orEmpty()) }
 val valid=title.isNotBlank()&&lyrics.isNotBlank()&&existing.none{it.equals(title.trim(),true)&&it!=song?.title}&&Regex("^[A-G][#b]?m?$").matches(key.trim())&&(youtube.isBlank()||runCatching{val u=android.net.Uri.parse(youtube);u.scheme=="https"&&u.host in listOf("youtube.com","www.youtube.com","youtu.be","m.youtube.com")}.getOrDefault(false))
 AlertDialog(onDismissRequest=onDismiss,title={Text(if(song==null)"Nova música" else "Editar música")},text={
 Column(Modifier.heightIn(max=460.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
 OutlinedTextField(title,{title=it},label={Text("Título")})
 OutlinedTextField(artist,{artist=it},label={Text("Cantor")})
 OutlinedTextField(key,{key=it},label={Text("Tom (ex.: C, Am)")})
 Text("Categoria")
 LazyRow(horizontalArrangement=Arrangement.spacedBy(6.dp)){items(7){i->val c=listOf("Adoração","Celebração","Harpa Cristã","Santa Ceia","Consagração","Evangelismo","Ocasiões Especiais")[i];FilterChip(selected=category==c,onClick={category=c},label={Text(c)})}}
 OutlinedTextField(lyrics,{lyrics=it},label={Text("Letra e cifras [C]")},minLines=4)
 OutlinedTextField(youtube,{youtube=it},label={Text("Link HTTPS do YouTube")})
 OutlinedTextField(notes,{notes=it},label={Text("Anotações de ensaio")})
 }},confirmButton={TextButton(enabled=valid,onClick={onSave(Song(title.trim(),artist.trim(),key.trim(),category,lyrics,youtube.trim(),notes))}){Text("Salvar")}},dismissButton={TextButton(onClick=onDismiss){Text("Cancelar")}})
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
fun SetEditor(initial:WorshipSet?,songs:List<Song>,onDismiss:()->Unit,onSave:(WorshipSet)->Unit){
 var title by remember{mutableStateOf(initial?.title.orEmpty())}
 var date by remember{mutableStateOf(initial?.date?:java.time.LocalDate.now().toString())}
 var entries by remember{mutableStateOf(initial?.entries?:emptyList())}
 AlertDialog(onDismissRequest=onDismiss,title={Text("Repertório do culto")},text={
 Column(Modifier.heightIn(max=460.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
 OutlinedTextField(title,{title=it},label={Text("Nome do culto")})
 OutlinedTextField(date,{date=it},label={Text("Data (AAAA-MM-DD)")})
 entries.forEachIndexed{i,e->
 Text("${i+1}. ${e.first}",fontWeight=FontWeight.Medium)
 OutlinedTextField(e.second,{v->entries=entries.mapIndexed{j,x->if(i==j)x.first to v else x}},label={Text("Tom")})
 Row{TextButton(onClick={if(i>0)entries=entries.toMutableList().apply{add(i-1,removeAt(i))}}){Text("Subir")};TextButton(onClick={if(i<entries.lastIndex)entries=entries.toMutableList().apply{add(i+1,removeAt(i))}}){Text("Descer")};TextButton(onClick={entries=entries.filterIndexed{j,_->i!=j}}){Text("Remover")}}
 }
 Text("Adicionar músicas",fontWeight=FontWeight.Bold)
 songs.sortedBy{it.title}.forEach{song->TextButton(onClick={entries=entries+(song.title to song.key)}){Text("+ "+song.title)}}
 }},confirmButton={TextButton(enabled=title.isNotBlank()&&entries.isNotEmpty()&&entries.all{Regex("^[A-G][#b]?m?$").matches(it.second)}&&runCatching{java.time.LocalDate.parse(date)}.isSuccess,onClick={onSave(WorshipSet(initial?.id?:java.util.UUID.randomUUID().toString(),title.trim(),date,entries))}){Text("Salvar")}},dismissButton={TextButton(onClick=onDismiss){Text("Cancelar")}})
}

@Composable
fun CloudLogin(busy:Boolean,onDismiss:()->Unit,onLogin:(String,String)->Unit,status:String){
 var email by remember{mutableStateOf("")}
 var password by remember{mutableStateOf("")}
 AlertDialog(onDismissRequest=onDismiss,title={Text("Entrar no grupo")},text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
 OutlinedTextField(email,{email=it},label={Text("E-mail")},singleLine=true,enabled=!busy)
 OutlinedTextField(password,{password=it},label={Text("Senha")},singleLine=true,enabled=!busy,visualTransformation=androidx.compose.ui.text.input.PasswordVisualTransformation())
 Text(status)
 }},confirmButton={TextButton(enabled=!busy&&email.contains("@")&&password.isNotBlank(),onClick={onLogin(email,password)}){Text(if(busy)"Entrando..." else "Entrar")}},dismissButton={TextButton(enabled=!busy,onClick=onDismiss){Text("Cancelar")}})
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
