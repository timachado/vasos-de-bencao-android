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

internal fun titleIdentity(value:String):String=java.text.Normalizer.normalize(value.trim(),java.text.Normalizer.Form.NFC).lowercase(java.util.Locale.ROOT)

internal fun findCatalogTitle(title:String,titles:List<String>):String? {
 if(title in titles)return title
 val identity=titleIdentity(title)
 return titles.filter{titleIdentity(it)==identity}.singleOrNull()
}

internal fun resolveFolderTitles(members:Set<String>,titles:List<String>):Set<String>{
 val exact=titles.toHashSet()
 val byIdentity=titles.groupBy(::titleIdentity)
 return members.mapNotNull{if(it in exact)it else byIdentity[titleIdentity(it)]?.singleOrNull()}.toSet()
}

internal fun decodeLyricFile(raw:ByteArray):String {
 fun byte(i:Int)=raw.getOrNull(i)?.toInt()?.and(255)
 val decoded=when{
  byte(0)==0xff&&byte(1)==0xfe -> raw.copyOfRange(2,raw.size).toString(Charsets.UTF_16LE)
  byte(0)==0xfe&&byte(1)==0xff -> raw.copyOfRange(2,raw.size).toString(Charsets.UTF_16BE)
  else->try{Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(raw)).toString()}catch(e:java.nio.charset.CharacterCodingException){raw.toString(java.nio.charset.Charset.forName("windows-1252"))}
 }
 return decoded.removePrefix("\uFEFF").replace("\r\n","\n").replace('\r','\n').also{require(it.none{c->c=='\u0000'||(c.isISOControl()&&c!='\n'&&c!='\t')})}
}

internal fun offlineHymnMatches(title:String,path:String,lyrics:String,query:String):Boolean {
 val haystack=foldSearch(title+" "+path+" "+lyrics)
 return foldSearch(query).split(' ').filter{it.isNotBlank()}.all{it in haystack}
}

internal fun offlineHymnFormat(name:String,mime:String?):String? {
 val extension=name.substringAfterLast('.', "").lowercase(java.util.Locale.ROOT)
 return when{
  extension=="pdf"||mime=="application/pdf"->"PDF"
  extension=="txt"||mime=="text/plain"->"TXT"
  extension=="docx"||mime=="application/vnd.openxmlformats-officedocument.wordprocessingml.document"->"DOCX"
  else->null
 }
}

internal fun validHymnKey(value:String,allowUnknown:Boolean):Boolean=(allowUnknown&&value.isBlank())||Regex("^[A-G][#b]?m?$").matches(value.trim())
