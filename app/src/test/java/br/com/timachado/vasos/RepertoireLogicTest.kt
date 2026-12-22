package br.com.timachado.vasos

import org.junit.Assert.*
import org.junit.Test

class RepertoireLogicTest {
    private val song = Song("Bênção de luz", "João", "Bb", "Adoração", "[Intro] [Bb] Esperança e união\n[F/A] Caminho em paz")
    private val first = WorshipSet("1", "Culto", "2026-12-24", listOf("Bênção de luz" to "Db", "Outra" to "G", "Bênção de luz" to "C"))
    private val second = WorshipSet("2", "Ensaio", "2026-12-25", listOf("Outra" to "D"))
    @Test fun searchIgnoresPortugueseAccentsAndMatchesLyrics() {
        assertTrue(matchesSearch(song, "bencao joao"))
        assertTrue(matchesSearch(song, "ESPERANCA uniao"))
        assertTrue(matchesSearch(song, "adoracao"))
        assertFalse(matchesSearch(song, "não existe"))
    }
    @Test fun keysMatchEnharmonicsAndKeepMajorMinorDistinct() {
        assertTrue(matchesSearch(song, "A#"))
        assertTrue(matchesSearch(song, "B♭"))
        assertFalse(matchesSearch(song, "Bbm"))
        assertFalse(matchesSearch(song, "A"))
        assertEquals(3, shiftBetween("Bb", "Db"))
        assertEquals(0, shiftBetween("C#", "Db"))
        assertEquals(11, shiftBetween("C", "B"))
    }
    @Test fun transpositionPreservesChordQualityBassAndSectionMarkers() {
        assertEquals("D/F#", transposeNote("C/E",2))
        assertEquals("D6/9", transposeNote("C6/9",2))
        assertEquals("D6/9/F#", transposeNote("C6/9/E",2))
        assertEquals("A#m7", transposeNote("Am7",1))
        assertEquals("A", transposeNote("C",-3))
        assertEquals("Bb", transposeNote("Bb",12))
        assertEquals("[Intro] [C] Esperança e união\n[G/B] Caminho em paz",transposeLyrics(song.lyrics,2))
        assertEquals("[Intro]  Esperança e união\n Caminho em paz",lyricsWithoutChords(song.lyrics))
        assertEquals("[Entrada] [Solo] [Refrão]",transposeLyrics("[Entrada] [Solo] [Refrão]",2))
    }
    @Test fun renameUpdatesEveryOccurrenceAndKeepsOrderAndKey() {
        val changed = updateSetReferences(listOf(first,second),song.title,"Nova")
        assertEquals(listOf("Nova" to "Db","Outra" to "G","Nova" to "C"),changed[0].entries)
        assertEquals(second, changed[1])
        assertEquals(song.title,first.entries[0].first)
    }
    @Test fun deletionRemovesOnlyReferencesToDeletedSong() {
        val changed=updateSetReferences(listOf(first,second),song.title,null)
        assertEquals(listOf("Outra" to "G"),changed[0].entries)
        assertEquals(second,changed[1])
    }
    @Test fun brazilianDateAndAlphabeticalOrder() {
        assertEquals("24/12/2026",formatDate("2026-12-24"))
        assertEquals(listOf("Água","Bênção de luz","Zelo"),sortedSongs(listOf(song.copy(title="Zelo"),song,song.copy(title="Água"))).map{it.title})
    }
}

