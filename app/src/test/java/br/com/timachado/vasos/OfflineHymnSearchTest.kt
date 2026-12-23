package br.com.timachado.vasos

import org.junit.Assert.*
import org.junit.Test

class OfflineHymnSearchTest {
 @Test fun searchesTitleFolderAndText(){
  assertTrue(offlineHymnMatches("Hino 23","Harpa Cristã/Ensaio","", "harpa 23"))
  assertTrue(offlineHymnMatches("Hino","Louvores","A bênção e a oração","bencao oracao"))
  assertFalse(offlineHymnMatches("Hino","Louvores","","oração"))
  assertTrue(offlineHymnMatches("Hino","",""," "))
 }
 @Test fun recognizesLocalFormats(){
  assertEquals("TXT",offlineHymnFormat("HINO.TXT",null))
  assertEquals("PDF",offlineHymnFormat("01", "application/pdf"))
  assertEquals("DOCX",offlineHymnFormat("Coral.docx","application/octet-stream"))
  assertNull(offlineHymnFormat("voz.mp3","audio/mpeg"))
 }
}
