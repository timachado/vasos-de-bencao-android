package br.com.timachado.vasos

import android.os.Bundle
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

data class Song(val title:String,val artist:String,val key:String,val category:String,val lyrics:String)

class MainActivity: ComponentActivity() {
 override fun onCreate(savedInstanceState:Bundle?) {
  super.onCreate(savedInstanceState)
  val prefs=getSharedPreferences("vasos",MODE_PRIVATE)
  val songs=listOf(
   Song("Barro em Tuas mãos","Exemplo fictício","G","Adoração","[G] Molda meu coração\n[C] Guia os meus passos\n[D] Em tua luz caminharei"),
   Song("Janelas da manhã","Exemplo fictício","D","Celebração","[D] A manhã chegou\n[G] Renova nossa esperança\n[A] Cantaremos com alegria"))
  setContent {
   val systemDark=isSystemInDarkTheme()
   var dark by remember { mutableStateOf(prefs.getBoolean("dark",systemDark)) }
   var category by remember { mutableStateOf("Todas") }
   var tab by remember { mutableStateOf("Início") }
   var search by remember { mutableStateOf("") }
   var selected by remember { mutableStateOf<Song?>(null) }
   var favorites by remember { mutableStateOf(prefs.getStringSet("favorites",emptySet())!!.toSet()) }
   var chords by remember { mutableStateOf(true) }
   var font by remember { mutableStateOf(24) }
   val navy=Color(0xFF14243D)
   val gold=Color(0xFFD9B46A)
   MaterialTheme(colorScheme=if(dark) darkColorScheme(primary=gold,onPrimary=navy,background=Color(0xFF101722),surface=Color(0xFF1C2737),surfaceVariant=Color(0xFF263449),secondaryContainer=Color(0xFF38465B),onSecondaryContainer=gold) else lightColorScheme(primary=navy,secondary=Color(0xFF80601D),background=Color(0xFFF3F5F9),surface=Color.White,surfaceVariant=Color(0xFFE8EDF5),secondaryContainer=Color(0xFFE4EAF4),onSecondaryContainer=navy)) {
    BackHandler(selected!=null){selected=null}
    Scaffold(containerColor=MaterialTheme.colorScheme.background,bottomBar={ if(selected==null) NavigationBar(containerColor=MaterialTheme.colorScheme.surface,tonalElevation=0.dp,modifier=Modifier.padding(horizontal=12.dp,vertical=6.dp).clip(RoundedCornerShape(30.dp))) { listOf("Início","Músicas","Repertórios","Favoritas").forEach { name -> NavigationBarItem(selected=tab==name,onClick={tab=name},icon={Icon(when(name){"Início"->Icons.Default.Home;"Músicas"->Icons.Default.List;"Repertórios"->Icons.Default.DateRange;else->Icons.Default.Favorite},contentDescription=name)},label={Text(name,fontSize=11.sp,fontWeight=if(tab==name) FontWeight.SemiBold else FontWeight.Normal)},colors=NavigationBarItemDefaults.colors(indicatorColor=MaterialTheme.colorScheme.secondaryContainer,selectedIconColor=MaterialTheme.colorScheme.primary,selectedTextColor=MaterialTheme.colorScheme.primary)) } } }) { padding ->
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
       Row(Modifier.fillMaxWidth().padding(top=12.dp),verticalAlignment=Alignment.CenterVertically){
        Column(Modifier.weight(1f).padding(top=32.dp,bottom=22.dp)){Text(if(tab=="Início") "Vasos de Benção" else tab,fontSize=32.sp,lineHeight=38.sp,fontWeight=FontWeight.Medium);Spacer(Modifier.height(5.dp));Text("Pasta de Louvor",color=MaterialTheme.colorScheme.onSurfaceVariant,fontSize=15.sp)}
        FilledTonalIconButton(onClick={dark=!dark;prefs.edit().putBoolean("dark",dark).apply()}){Icon(Icons.Default.Settings,contentDescription="Alternar tema")}
       }
       if(tab=="Início"){
        Card(shape=RoundedCornerShape(28.dp),colors=CardDefaults.cardColors(containerColor=navy,contentColor=Color.White),modifier=Modifier.fillMaxWidth()){
         Column(Modifier.padding(22.dp)){Text("LOUVOR E ADORAÇÃO",color=gold,fontSize=12.sp,fontWeight=FontWeight.Bold);Spacer(Modifier.height(8.dp));Text("Cantemos juntos",fontSize=25.sp,fontWeight=FontWeight.Medium);Text("Seu repertório sempre à mão",color=Color(0xFFD4DEEC))}
        }
        Card(shape=RoundedCornerShape(24.dp),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface),onClick={tab="Repertórios"},modifier=Modifier.fillMaxWidth()){
         Column(Modifier.padding(18.dp)){Text("Próximo culto",fontWeight=FontWeight.SemiBold);Text("Nenhum repertório programado",color=MaterialTheme.colorScheme.onSurfaceVariant)}
        }
       }
       if(tab=="Repertórios"){Card(shape=RoundedCornerShape(28.dp),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface),modifier=Modifier.fillMaxWidth()){Column(Modifier.fillMaxWidth().padding(vertical=44.dp,horizontal=20.dp),horizontalAlignment=Alignment.CenterHorizontally){Icon(Icons.Default.DateRange,contentDescription=null,modifier=Modifier.size(42.dp),tint=MaterialTheme.colorScheme.primary);Spacer(Modifier.height(16.dp));Text("Nenhum repertório",style=MaterialTheme.typography.titleLarge);Text("Os repertórios dos cultos aparecerão aqui.",color=MaterialTheme.colorScheme.onSurfaceVariant)}}}
       else {
        TextField(value=search,onValueChange={search=it},placeholder={Text("Buscar música, cantor ou tom")},leadingIcon={Icon(Icons.Default.Search,contentDescription=null)},singleLine=true,shape=RoundedCornerShape(28.dp),colors=TextFieldDefaults.colors(focusedContainerColor=MaterialTheme.colorScheme.surface,unfocusedContainerColor=MaterialTheme.colorScheme.surface,focusedIndicatorColor=Color.Transparent,unfocusedIndicatorColor=Color.Transparent),modifier=Modifier.fillMaxWidth())
        LazyRow(horizontalArrangement=Arrangement.spacedBy(8.dp)){items(8){i->val c=listOf("Todas","Adoração","Celebração","Harpa Cristã","Santa Ceia","Consagração","Evangelismo","Ocasiões Especiais")[i];FilterChip(selected=category==c,onClick={category=c},label={Text(c)})}}
        Text(if(tab=="Favoritas") "Suas favoritas" else "Músicas",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
        songs.filter{(category=="Todas"||it.category==category)&&(tab!="Favoritas"||it.title in favorites)&&listOf(it.title,it.artist,it.key,it.category,it.lyrics).any{v->v.contains(search,true)}}.sortedBy{it.title}.forEach{item->
         Card(onClick={selected=item},shape=RoundedCornerShape(24.dp),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface),modifier=Modifier.fillMaxWidth()){Row(Modifier.padding(14.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){Surface(shape=RoundedCornerShape(16.dp),color=MaterialTheme.colorScheme.surfaceVariant){Box(Modifier.size(48.dp),contentAlignment=Alignment.Center){Icon(Icons.Default.List,contentDescription=null,tint=MaterialTheme.colorScheme.primary)}};Column(Modifier.weight(1f)){Text(item.title,style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.SemiBold);Text(item.category+" • Tom "+item.key,color=MaterialTheme.colorScheme.onSurfaceVariant,fontSize=13.sp)};IconButton(onClick={favorites=if(item.title in favorites) favorites-item.title else favorites+item.title;prefs.edit().putStringSet("favorites",favorites).apply()}){Icon(if(item.title in favorites) Icons.Default.Favorite else Icons.Default.FavoriteBorder,contentDescription="Favoritar",tint=if(item.title in favorites) Color(0xFFC69A48) else MaterialTheme.colorScheme.onSurfaceVariant)}}}
        }
       }
      }
     }
    }
   }
  }
 }
}
