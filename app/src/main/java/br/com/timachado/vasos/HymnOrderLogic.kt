package br.com.timachado.vasos

internal fun <T> moveHymn(items:List<T>,from:Int,to:Int):List<T>{
 if(from !in items.indices||to !in items.indices||from==to)return items
 return items.toMutableList().apply{add(to,removeAt(from))}
}

// Match each saved occurrence independently; append new records in the incoming default order.
internal fun <T> applyHymnOrder(items:List<T>,saved:List<String>,identity:(T)->String):List<T>{
 if(saved.isEmpty())return items
 val slots=mutableMapOf<String,java.util.ArrayDeque<Int>>()
 saved.forEachIndexed{i,key->slots.getOrPut(key){java.util.ArrayDeque()}.addLast(i)}
 return items.mapIndexed{i,item->Triple(slots[identity(item)]?.pollFirst()?:Int.MAX_VALUE,i,item)}
  .sortedWith(compareBy<Triple<Int,Int,T>>{it.first}.thenBy{it.second}).map{it.third}
}
internal fun songOrderIdentity(song:Song):String= song.title+"\u001f"+song.hashCode().toString()

// One-based visible position to zero-based insertion index. Reject invalid destinations.
internal fun hymnPositionIndex(value:String,total:Int):Int?=value.trim().toIntOrNull()?.takeIf{it in 1..total}?.minus(1)
