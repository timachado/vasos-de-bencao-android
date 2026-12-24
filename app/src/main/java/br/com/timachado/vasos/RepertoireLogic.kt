package br.com.timachado.vasos

import java.text.Collator
import java.text.Normalizer
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

internal val categories = listOf("Adoração", "Celebração", "Harpa Cristã", "Santa Ceia", "Consagração", "Evangelismo", "Ocasiões Especiais")
private val brazil = Locale.forLanguageTag("pt-BR")
private val tones = listOf("C","C#","D","D#","E","F","F#","G","G#","A","A#","B")
private val enharmonic = mapOf("Db" to "C#", "Eb" to "D#", "Gb" to "F#", "Ab" to "G#", "Bb" to "A#", "Cb" to "B", "Fb" to "E", "E#" to "F", "B#" to "C")
private val chordRoot = Regex("^([A-G][#b]?)(.*)$")
private val chordMarker = Regex("\\[([^]\\n]+)\\]")
private val chordSuffix = Regex("^(?:maj|min|dim|aug|sus|add|m|M|Δ|°|º|ø|[0-9+#b/(),-])*$")

internal fun normalizeSearch(value: String): String =
    Normalizer.normalize(value, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase(brazil).trim()

private fun rootIndex(root: String): Int = tones.indexOf(enharmonic[root] ?: root)
private fun splitChord(token: String): Pair<String,String?> {
    val slash=token.lastIndexOf('/')
    val bass=if(slash>=0)token.substring(slash+1) else ""
    return if(slash>=0&&Regex("^[A-G][#b]?$").matches(bass)) token.substring(0,slash) to bass else token to null
}
internal fun isChord(token: String): Boolean {
    val (main,bass)=splitChord(normalizeChordToken(token))
    val match=chordRoot.matchEntire(main)?:return false
    return rootIndex(match.groupValues[1])>=0&&chordSuffix.matches(match.groupValues[2])&&(bass==null||rootIndex(bass)>=0)
}
internal fun transposeNote(note: String, shift: Int): String {
    if (Math.floorMod(shift, 12) == 0 || !isChord(note)) return note
    val (main,bass)=splitChord(normalizeChordToken(note))
    return listOfNotNull(main,bass).joinToString("/") { part ->
        val match = chordRoot.matchEntire(part)!!
        tones[Math.floorMod(rootIndex(match.groupValues[1]) + shift, 12)] + match.groupValues[2]
    }
}
private fun normalizeChordToken(value:String)=value.trim().replace('♯','#').replace('♭','b').replace('−','-')
private val chordLineToken=Regex("[^\\s|:]+")
private val chordDividers=setOf("-","–","—","%","/","||")
internal data class ChordMark(val column:Int,val token:String)
internal data class HymnLine(val text:String,val marks:List<ChordMark>)
internal data class HymnDisplayLine(val text:String,val harmony:Boolean=false)

private fun normalizedLine(value:String)=value.replace("\t","    ").replace('\u00a0',' ').replace('\u202f',' ')

private fun markerChords(value:String):List<String>? {
 val tokens=value.trim().split(Regex("\\s+")).filter{it.isNotBlank()}
 return tokens.takeIf{it.isNotEmpty()&&it.all(::isChord)}
}

// Accept conventional chord-only rows, but keep standalone Portuguese words A and E.
private fun standaloneMarks(line:String):List<ChordMark>?{
 val matches=chordLineToken.findAll(line).toList()
 if(matches.isEmpty()||matches.any{!isChord(it.value)&&it.value !in chordDividers})return null
 val result=matches.filter{isChord(it.value)}.map{ChordMark(it.range.first,it.value)}
 if(result.isEmpty())return null
 if(result.size==1&&line.trim() in listOf("A","E")&&line.firstOrNull()?.isWhitespace()!=true)return null
 return result
}

internal fun parseHymnLine(source:String):HymnLine {
 val line=normalizedLine(source)
 val words=StringBuilder();val marks=mutableListOf<ChordMark>();var start=0
 for(m in chordMarker.findAll(line)){
  val tokens=markerChords(m.groupValues[1])?:continue
  words.append(line.substring(start,m.range.first))
  tokens.forEach{marks.add(ChordMark(words.length,it))}
  start=m.range.last+1
 }
 if(marks.isNotEmpty()){words.append(line.substring(start));return HymnLine(words.toString(),marks)}
 val separate=standaloneMarks(line)
 return if(separate!=null)HymnLine("",separate) else HymnLine(line,emptyList())
}

internal fun transposeLyrics(lyrics:String,shift:Int):String {
 if(Math.floorMod(shift,12)==0)return lyrics
 return lyrics.split('\n').joinToString("\n"){source->
  val line=normalizedLine(source)
  if(standaloneMarks(line)!=null)chordLineToken.replace(line){m->if(isChord(m.value))transposeNote(m.value,shift)else m.value}
  else chordMarker.replace(source){m->val tokens=markerChords(m.groupValues[1]);if(tokens==null)m.value else "["+tokens.joinToString(" "){transposeNote(it,shift)}+"]"}
 }
}

internal fun lyricsWithoutChords(lyrics:String):String=lyrics.split('\n').mapNotNull { source->
 val line=parseHymnLine(source)
 if(line.marks.isNotEmpty()&&line.text.isBlank())null else if(line.marks.isNotEmpty())line.text else source
}.joinToString("\n")

private fun alignHymnLine(text:String,marks:List<ChordMark>,shift:Int):Pair<String,String>{
 val words=StringBuilder(text);val harmony=StringBuilder();var offset=0
 for(mark in marks){
  var column=mark.column+offset
  if(column<harmony.length){
   val delta=harmony.length-column
   val position=column.coerceIn(0,words.length)
   words.insert(position," ".repeat(delta));offset+=delta;column+=delta
  }
  while(harmony.length<column)harmony.append(' ')
  harmony.append(transposeNote(mark.token,shift)).append(' ')
 }
 return words.toString() to harmony.toString().trimEnd()
}

internal fun hymnDisplayLines(lyrics:String,shift:Int,showChords:Boolean,width:Int):List<HymnDisplayLine>{
 val parsed=lyrics.replace("\r\n","\n").replace('\r','\n').split('\n').map(::parseHymnLine)
 val rows=mutableListOf<HymnDisplayLine>();var i=0
 while(i<parsed.size){
  val line=parsed[i++]
  if(line.marks.isEmpty()){rows.add(HymnDisplayLine(line.text));continue}
  if(!showChords){if(line.text.isNotBlank())rows.add(HymnDisplayLine(line.text));continue}
  var text=line.text
  // Classical chord rows are aligned against the next lyric line, without swallowing section headings.
  if(text.isBlank()&&i<parsed.size){
   val next=parsed[i]
   if(next.marks.isEmpty()&&next.text.isNotBlank()&&!next.text.trim().matches(Regex("^\\[[^]]+\\]$"))){
    text=next.text;i++
   }
  }
  val (words,harmony)=alignHymnLine(text,line.marks,shift)
  pairedRows(words,harmony,width).forEach { row->
   if(row.first.isNotBlank())rows.add(HymnDisplayLine(row.first,true))
   if(row.second.isNotBlank())rows.add(HymnDisplayLine(row.second))
  }
 }
 return rows
}

internal fun shiftBetween(from: String, to: String): Int {
    val a = chordRoot.matchEntire(from)
    val b = chordRoot.matchEntire(to)
    if (a == null || b == null) return 0
    val x = rootIndex(a.groupValues[1]); val y = rootIndex(b.groupValues[1])
    return if (x >= 0 && y >= 0) Math.floorMod(y-x, 12) else 0
}
internal fun formatDate(value: String): String =
    runCatching { LocalDate.parse(value).format(DateTimeFormatter.ofPattern("dd/MM/yyyy", brazil)) }.getOrDefault(value)

internal fun sortedSongs(songs: List<Song>): List<Song> {
    val collator = Collator.getInstance(brazil).apply { strength = Collator.PRIMARY }
    return songs.sortedWith { a, b -> collator.compare(a.title, b.title) }
}

internal fun matchesSearch(song: Song, query: String): Boolean {
    val fields = normalizeSearch(listOf(song.title, song.artist, song.category, song.key, lyricsWithoutChords(song.lyrics)).joinToString(" "))
    val exactKey = chordRoot.matchEntire(query.trim().replace('♭','b').replace('♯','#'))
    val songKey = chordRoot.matchEntire(song.key)
    if (exactKey != null && songKey != null && Regex("^[A-G][#b]?m?$").matches(query.trim().replace('♭','b').replace('♯','#'))) {
        return rootIndex(exactKey.groupValues[1]) == rootIndex(songKey.groupValues[1]) &&
            exactKey.groupValues[2] == songKey.groupValues[2]
    }
    return normalizeSearch(query).split(Regex("\\s+")).all { it in fields }
}

internal fun updateSetReferences(sets: List<WorshipSet>, oldTitle: String, replacement: String?): List<WorshipSet> =
    sets.map { set ->
        set.copy(entries = set.entries.mapNotNull { entry ->
            if (entry.first != oldTitle) entry else replacement?.let { it to entry.second }
        })
    }



// Match the exact historical demo records, not real songs with similar names.
internal fun isLegacyDemo(song:Song):Boolean =
 song == Song("Barro em Tuas mãos","Exemplo fictício","G","Adoração","[G] Molda meu coração\n[C] Guia os meus passos\n[D] Em tua luz caminharei") ||
 song == Song("Janelas da manhã","Exemplo fictício","D","Celebração","[D] A manhã chegou\n[G] Renova nossa esperança\n[A] Cantaremos com alegria")


internal fun hasSongContent(lyrics:String,video:String):Boolean = lyrics.isNotBlank() || runCatching {
 val uri=java.net.URI(video.trim())
 uri.scheme=="https" && uri.host in listOf("youtube.com","www.youtube.com","m.youtube.com","youtu.be") &&
  (if(uri.host=="youtu.be") Regex("^/[A-Za-z0-9_-]{11}$").matches(uri.path.orEmpty())
   else ((uri.path=="/watch"&&uri.rawQuery.orEmpty().split("&").any{Regex("^v=[A-Za-z0-9_-]{11}$").matches(it)}) ||
     Regex("^/(live|shorts)/[A-Za-z0-9_-]{11}$").matches(uri.path.orEmpty())))
}.getOrDefault(false)

internal fun removeSavedSong(songs:List<Song>,target:Song):List<Song>{
 val index=songs.indexOf(target)
 return if(index<0)songs else songs.filterIndexed{i,_->i!=index}
}

internal fun removeRepertoireEntry(set:WorshipSet,index:Int):WorshipSet=set.copy(entries=set.entries.filterIndexed{i,_->i!=index})
