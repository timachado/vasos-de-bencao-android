package br.com.timachado.vasos
import org.junit.Test
import org.junit.Assert.*

class ChordDisplayAndRemovalTest {
 @Test fun standaloneChordRowsSupportTranspositionAndHide(){
  val input="C     G/B\npalavra texto\n[Refrão]\nA\nE"
  assertEquals("D     A/C#\npalavra texto\n[Refrão]\nA\nE",transposeLyrics(input,2))
  assertEquals("palavra texto\n[Refrão]\nA\nE",lyricsWithoutChords(input))
  val rows=hymnDisplayLines(input,2,true,40)
  assertEquals(HymnDisplayLine("D     A/C#",true),rows.first())
  assertEquals(HymnDisplayLine("palavra texto"),rows[1])
  assertTrue(rows.any{it.text=="[Refrão]"&&!it.harmony})
 }

 @Test fun bracketGroupsUnicodeAndNarrowScreen(){
  assertTrue(isChord("B♭m7"))
  assertEquals("Cm7",transposeNote("B♭m7",2))
  val input="[ C ]palavra [F♯/A♯]texto"
  val rows=hymnDisplayLines(input,2,true,10)
  assertTrue(rows.filter{it.harmony}.any{it.text.contains("D")})
  assertTrue(rows.filter{it.harmony}.any{it.text.contains("G#/C")})
  assertEquals("palavra texto",lyricsWithoutChords(input))
  assertEquals("[Intro] [Refrão]",transposeLyrics("[Intro] [Refrão]",1))
  assertEquals("C G",parseHymnLine("[C G]").marks.joinToString(" "){it.token})
 }
 @Test fun deletionKeepsOtherDuplicateAndRepertoireOccurrences(){
  val a=Song("Título","","","Adoração","Texto A")
  val b=a.copy(lyrics="Texto B")
  assertEquals(listOf(b),removeSavedSong(listOf(a,b),a))
  assertEquals(listOf(a),removeSavedSong(listOf(a,a),a))
  val set=WorshipSet("id","Culto","2026-12-24",listOf("Título" to "C","Título" to "G","Outro" to ""))
  assertEquals(listOf("Título" to "C","Outro" to ""),removeRepertoireEntry(set,1).entries)
 }
}
