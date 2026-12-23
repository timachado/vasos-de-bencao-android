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
private val chordSuffix = Regex("^(?:maj|min|dim|aug|sus|add|m|M|°|º|ø|[0-9+#b/(),-])*$")

internal fun normalizeSearch(value: String): String =
    Normalizer.normalize(value, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase(brazil).trim()

private fun rootIndex(root: String): Int = tones.indexOf(enharmonic[root] ?: root)
private fun splitChord(token: String): Pair<String,String?> {
    val slash=token.lastIndexOf('/')
    val bass=if(slash>=0)token.substring(slash+1) else ""
    return if(slash>=0&&Regex("^[A-G][#b]?$").matches(bass)) token.substring(0,slash) to bass else token to null
}
internal fun isChord(token: String): Boolean {
    val (main,bass)=splitChord(token)
    val match=chordRoot.matchEntire(main)?:return false
    return rootIndex(match.groupValues[1])>=0&&chordSuffix.matches(match.groupValues[2])&&(bass==null||rootIndex(bass)>=0)
}
internal fun transposeNote(note: String, shift: Int): String {
    if (Math.floorMod(shift, 12) == 0 || !isChord(note)) return note
    val (main,bass)=splitChord(note)
    return listOfNotNull(main,bass).joinToString("/") { part ->
        val match = chordRoot.matchEntire(part)!!
        tones[Math.floorMod(rootIndex(match.groupValues[1]) + shift, 12)] + match.groupValues[2]
    }
}
internal fun transposeLyrics(lyrics: String, shift: Int): String =
    chordMarker.replace(lyrics) { match ->
        val token = match.groupValues[1]
        if (isChord(token)) "[${transposeNote(token,shift)}]" else match.value
    }
internal fun lyricsWithoutChords(lyrics: String): String =
    chordMarker.replace(lyrics) { if (isChord(it.groupValues[1])) "" else it.value }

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
