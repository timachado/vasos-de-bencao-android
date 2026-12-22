package br.com.timachado.vasos

import android.os.Bundle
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

data class Song(val title:String,val artist:String,val key:String,val category:String,val lyrics:String)

class MainActivity: ComponentActivity() {
 override fun onCreate(savedInstanceState:Bundle?) {
  super.onCreate(savedInstanceState)
  val prefs=getSharedPreferences("vasos",MODE_PRIVATE)
  val songs=listOf(
   Song("Barro em Tuas mãos","Exemplo fictício","G","Adoração","[G] Molda meu coração\n[C] Guia os meus passos\n[D] Em tua luz caminharei"),
   Song("Janelas da manhã","Exemplo fictício","D","Celebração","[D] A manhã chegou\n[G] Renova nossa esperança\n[A] Cantaremos com alegria"))
  setContent {
   var dark by remember { mutableStateOf(prefs.getBoolean("dark",false)) }
   var tab by remember { mutableStateOf("Início") }
   var search by remember { mutableStateOf("") }
   var selected by remember { mutableStateOf<Song?>(null) }
   var favorites by remember { mutableStateOf(prefs.getStringSet("favorites",emptySet())!!.toSet()) }
   var chords by remember { mutableStateOf(true) }
   var font by remember { mutableStateOf(24) }
   val navy=Color(0xFF14243D)
   val gold=Color(0xFFD9B46A)
   MaterialTheme(colorScheme=if(dark) darkColorScheme(primary=gold) else lightColorScheme(primary=navy,secondary=Color(0xFF80601D))) {
    Scaffold(bottomBar={ if(selected==null) NavigationBar { listOf("Início","Músicas","Repertórios","Favoritas").forEach { name -> NavigationBarItem(selected=tab==name,onClick={tab=name},icon={Text(name.take(1))},label={Text(name,fontSize=10.sp)}) } } }) { padding ->
     Column(Modifier.fillMaxSize().padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
      val song=selected
      if(song!=null){
       TextButton(onClick={selected=null}){Text("Voltar")}
       Text(song.title,style=MaterialTheme.typography.headlineMedium)
       Text(song.artist+" • Tom "+song.key)
       Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
        Button(onClick={chords=!chords}){Text(if(chords)"Ocultar cifras" else "Mostrar cifras")}
        OutlinedButton(onClick={font=(font+2).coerceAtMost(42)}){Text("A+")}
        OutlinedButton(onClick={font=(font-2).coerceAtLeast(16)}){Text("A-")}
       }
       Text(if(chords)song.lyrics else song.lyrics.replace(Regex("\\[[^]]+\\]"),""),fontSize=font.sp,lineHeight=(font+10).sp)
       Button(onClick={favorites=if(song.title in favorites) favorites-song.title else favorites+song.title;prefs.edit().putStringSet("favorites",favorites).apply()}){Text(if(song.title in favorites)"Remover favorito" else "Favoritar")}
       OutlinedButton(onClick={startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply{type="text/plain";putExtra(Intent.EXTRA_TEXT,song.title+" — Tom "+song.key+"\n"+song.lyrics)},"Compartilhar"))}){Text("Compartilhar")}
      } else {
       Text("Vasos de Benção",style=MaterialTheme.typography.headlineMedium)
       Text("Pasta de Louvor")
       TextButton(onClick={dark=!dark;prefs.edit().putBoolean("dark",dark).apply()}){Text(if(dark)"Tema claro" else "Tema escuro")}
       if(tab=="Repertórios"){Text("Nenhum repertório cadastrado.")}
       else {
        OutlinedTextField(value=search,onValueChange={search=it},label={Text("Buscar música")},modifier=Modifier.fillMaxWidth())
        songs.filter{(tab!="Favoritas"||it.title in favorites)&&listOf(it.title,it.artist,it.key,it.category,it.lyrics).any{v->v.contains(search,true)}}.sortedBy{it.title}.forEach{item->
         Card(onClick={selected=item},modifier=Modifier.fillMaxWidth()){Column(Modifier.padding(18.dp)){Text(item.title,style=MaterialTheme.typography.titleLarge);Text(item.category+" • Tom "+item.key)}}
        }
       }
      }
     }
    }
   }
  }
 }
}
