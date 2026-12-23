package br.com.timachado.vasos

internal fun foldSearch(value:String)=java.text.Normalizer.normalize(value,java.text.Normalizer.Form.NFD)
 .replace(Regex("\\p{M}+"),"").trim().lowercase().replace(Regex("\\s+")," ")

internal fun pairedRows(words:String,chords:String,width:Int):List<Pair<String,String>> {
 val size=maxOf(words.length,chords.length)
 val text=words.padEnd(size)
 val notes=chords.padEnd(size)
 val result=mutableListOf<Pair<String,String>>()
 var at=0
 while(at<size){
  var end=minOf(size,at+width.coerceAtLeast(1))
  if(end<size){
   val safe=(end downTo at+1).filter{notes[it]==' '||notes[it-1]==' '}
   end=safe.firstOrNull{text[it-1]==' '}?:safe.firstOrNull()?:end
  }
  result.add(notes.substring(at,end).trimEnd() to text.substring(at,end).trimEnd())
  at=end
 }
 return result
}
