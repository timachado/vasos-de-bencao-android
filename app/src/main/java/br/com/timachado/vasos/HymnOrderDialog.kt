package br.com.timachado.vasos

import android.content.SharedPreferences
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import org.json.JSONArray

internal fun readHymnOrder(prefs:SharedPreferences,key:String):List<String> = runCatching{
 val array=JSONArray(prefs.getString(key,"[]"))
 (0 until array.length()).map{array.getString(it)}
}.getOrDefault(emptyList())
internal fun writeHymnOrder(prefs:SharedPreferences,key:String,values:List<String>){
 prefs.edit().putString(key,JSONArray(values).toString()).apply()
}
internal fun replaceHymnOrderIdentity(prefs:SharedPreferences,old:String,replacement:String?){
 val edit=prefs.edit()
 for(key in prefs.all.keys){
  val existing=readHymnOrder(prefs,key)
  if(old in existing)edit.putString(key,JSONArray(existing.mapNotNull{if(it==old)replacement else it}).toString())
 }
 edit.apply()
}
internal data class HymnOrderItem(val id:Int,val title:String,val detail:String="")
@Composable
internal fun HymnNumber(number:Int){
 Surface(shape=RoundedCornerShape(10.dp),color=MaterialTheme.colorScheme.secondaryContainer){
  Box(Modifier.widthIn(min=36.dp).heightIn(min=34.dp).padding(horizontal=7.dp),contentAlignment=Alignment.Center){
   Text(number.toString(),color=MaterialTheme.colorScheme.onSecondaryContainer,fontWeight=FontWeight.SemiBold)
  }
 }
}

@Composable
internal fun HymnOrderDialog(title:String,initial:List<HymnOrderItem>,onDismiss:()->Unit,onSave:(List<Int>)->Unit,busy:Boolean=false,canSave:Boolean=true,error:String="",onReset:(()->List<Int>)?=null){
 var rows by remember(initial){mutableStateOf(initial)}
 var active by remember{mutableStateOf<Int?>(null)}
 var dragCenter by remember{mutableFloatStateOf(0f)}
 val listState=rememberLazyListState()
 val edge=with(LocalDensity.current){64.dp.toPx()}
 val maxStep=with(LocalDensity.current){16.dp.toPx()}
 fun moveAtCenter(){
  val id=active?:return
  val current=rows.indexOfFirst{it.id==id}
  if(current<0)return
  val candidates=listState.layoutInfo.visibleItemsInfo
  val indices=rows.mapIndexed{i,r->r.id to i}.toMap()
  val down=candidates.mapNotNull{info->val i=indices[info.key as? Int ?: return@mapNotNull null]?:return@mapNotNull null;i.takeIf{it>current&&dragCenter>=info.offset+info.size/2f}}.maxOrNull()
  val up=candidates.mapNotNull{info->val i=indices[info.key as? Int ?: return@mapNotNull null]?:return@mapNotNull null;i.takeIf{it<current&&dragCenter<=info.offset+info.size/2f}}.minOrNull()
  val target=down?:up?:return
  rows=moveHymn(rows,current,target)
 }
 LaunchedEffect(active){
  while(active!=null){
   val info=listState.layoutInfo
   val lower=info.viewportEndOffset-edge
   val upper=info.viewportStartOffset+edge
   val delta=when{
    dragCenter>lower->((dragCenter-lower)/edge).coerceIn(0f,1f)*maxStep
    dragCenter<upper->-((upper-dragCenter)/edge).coerceIn(0f,1f)*maxStep
    else->0f
   }
   if(delta!=0f){listState.scrollBy(delta);moveAtCenter()}
   delay(16)
  }
 }
 Dialog(onDismissRequest={if(!busy)onDismiss()},properties=DialogProperties(usePlatformDefaultWidth=false)){
  Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background){
   Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
    Text(title,style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.SemiBold)
    Text("Segure a alça e arraste até a posição desejada. Os números são atualizados automaticamente.",style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
    if(error.isNotBlank())Text(error,color=MaterialTheme.colorScheme.error)
    if(onReset!=null)TextButton(enabled=!busy&&active==null,onClick={
     val ids=onReset();val byId=initial.associateBy{it.id}
     if(ids.size==initial.size&&ids.toSet()==byId.keys)rows=ids.map{byId.getValue(it)}
    }){Text("Ordem alfabética")}
    LazyColumn(Modifier.weight(1f).fillMaxWidth(),state=listState,userScrollEnabled=active==null,verticalArrangement=Arrangement.spacedBy(8.dp)){
     itemsIndexed(rows,key={_,item->item.id}){index,item->
      val dragging=active==item.id
      Card(shape=RoundedCornerShape(16.dp),modifier=Modifier.fillMaxWidth().zIndex(if(dragging)1f else 0f).graphicsLayer{
       val itemInfo=listState.layoutInfo.visibleItemsInfo.find{it.key==item.id}
       translationY=if(dragging&&itemInfo!=null)dragCenter-(itemInfo.offset+itemInfo.size/2f) else 0f
      },colors=CardDefaults.cardColors(containerColor=if(dragging)MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)){
       Row(Modifier.fillMaxWidth().padding(horizontal=8.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically){
        HymnNumber(index+1)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)){Text(item.title,fontWeight=FontWeight.SemiBold);if(item.detail.isNotBlank())Text(item.detail,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)}
        Column{
         IconButton(enabled=!busy&&active==null&&index>0,onClick={rows=moveHymn(rows,index,index-1)},modifier=Modifier.size(40.dp)){Icon(Icons.Default.KeyboardArrowUp,contentDescription="Subir "+item.title)}
         IconButton(enabled=!busy&&active==null&&index<rows.lastIndex,onClick={rows=moveHymn(rows,index,index+1)},modifier=Modifier.size(40.dp)){Icon(Icons.Default.KeyboardArrowDown,contentDescription="Descer "+item.title)}
        }
        Box(Modifier.size(48.dp).pointerInput(item.id,busy){
         if(!busy)detectDragGestures(onDragStart={
          val info=listState.layoutInfo.visibleItemsInfo.find{it.key==item.id}
          if(info!=null){active=item.id;dragCenter=info.offset+info.size/2f}
         },onDragEnd={active=null},onDragCancel={active=null},onDrag={change,amount->
          if(active==item.id){change.consume();dragCenter+=amount.y;moveAtCenter()}
         })
        },contentAlignment=Alignment.Center){Icon(Icons.Default.Menu,contentDescription="Arrastar "+item.title,tint=MaterialTheme.colorScheme.primary)}
       }
      }
     }
    }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)){
     OutlinedButton(enabled=!busy&&active==null,onClick=onDismiss,modifier=Modifier.weight(1f)){Text("Cancelar")}
     Button(enabled=!busy&&canSave&&active==null,onClick={onSave(rows.map{it.id})},modifier=Modifier.weight(1f)){Text(if(busy)"Salvando..." else "Salvar ordem")}
    }
   }
  }
 }
}
