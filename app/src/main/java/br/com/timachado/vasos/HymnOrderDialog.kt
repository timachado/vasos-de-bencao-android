package br.com.timachado.vasos

import android.content.SharedPreferences
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material.icons.filled.Edit
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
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
internal fun HymnNumber(number:Int,onEdit:(()->Unit)?=null){
 val label=if(onEdit==null)"Posição "+number else "Editar posição "+number
 val interaction=if(onEdit==null)Modifier else Modifier.clickable(role=Role.Button,onClickLabel="Editar posição",onClick=onEdit)
 Surface(shape=RoundedCornerShape(10.dp),color=MaterialTheme.colorScheme.secondaryContainer,modifier=Modifier.semantics{contentDescription=label}.then(interaction)){
  Row(Modifier.widthIn(min=38.dp).heightIn(min=if(onEdit==null)34.dp else 48.dp).padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp,Alignment.CenterHorizontally)){
   Text(number.toString(),color=MaterialTheme.colorScheme.onSecondaryContainer,fontWeight=FontWeight.SemiBold)
   if(onEdit!=null)Icon(Icons.Default.Edit,contentDescription=null,modifier=Modifier.size(14.dp),tint=MaterialTheme.colorScheme.onSecondaryContainer)
  }
 }
}

@Composable
internal fun HymnPositionDialog(title:String,number:Int,total:Int,onDismiss:()->Unit,onSave:(Int)->Unit,busy:Boolean=false,canSave:Boolean=true,error:String=""){
 var value by remember(title,number,total){mutableStateOf("")}
 val position=hymnPositionIndex(value,total)
 val focus=remember{FocusRequester()}
 fun submit(){if(!busy&&canSave&&position!=null)onSave(position)}
 AlertDialog(
  onDismissRequest={if(!busy)onDismiss()},
  title={Text("Alterar posição")},
  text={Column(verticalArrangement=Arrangement.spacedBy(12.dp)){
   Text(title,style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.SemiBold)
   Text("Posição atual: "+number+" de "+total)
   OutlinedTextField(value=value,onValueChange={value=it.filter(Char::isDigit).take(9)},modifier=Modifier.fillMaxWidth().focusRequester(focus),label={Text("Nova posição (1 a "+total+")")},placeholder={Text(number.toString())},singleLine=true,enabled=!busy,isError=value.isNotEmpty()&&position==null,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number,imeAction=ImeAction.Done),keyboardActions=KeyboardActions(onDone={submit()}))
   if(value.isNotEmpty()&&position==null)Text("Digite um número entre 1 e "+total+".",color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
   Text("Os outros hinos serão renumerados automaticamente.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
   if(error.isNotBlank())Text(error,color=MaterialTheme.colorScheme.error)
  }},
  confirmButton={Button(enabled=!busy&&canSave&&position!=null,onClick={submit()}){Text(if(busy)"Salvando..." else "Salvar posição")}},
  dismissButton={TextButton(enabled=!busy,onClick=onDismiss){Text("Cancelar")}}
 )
 LaunchedEffect(Unit){focus.requestFocus()}
}

@Composable
internal fun HymnOrderDialog(title:String,initial:List<HymnOrderItem>,onDismiss:()->Unit,onSave:(List<Int>)->Unit,busy:Boolean=false,canSave:Boolean=true,error:String="",onReset:(()->List<Int>)?=null){
 var rows by remember(initial){mutableStateOf(initial)}
 var active by remember{mutableStateOf<Int?>(null)}
 var editingId by remember{mutableStateOf<Int?>(null)}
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
    Text("Toque no número para digitar a posição ou arraste pela alça.",style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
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
        HymnNumber(index+1,onEdit=if(!busy&&active==null&&rows.size>1){{editingId=item.id}}else null)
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
 editingId?.let{id->
  val index=rows.indexOfFirst{it.id==id}
  if(index>=0)HymnPositionDialog(rows[index].title,index+1,rows.size,onDismiss={editingId=null},onSave={to->rows=moveHymn(rows,index,to);editingId=null})
 }
}
