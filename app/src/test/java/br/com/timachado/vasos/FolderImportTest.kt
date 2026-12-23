package br.com.timachado.vasos

import org.junit.Assert.*
import org.junit.Test

class FolderImportTest {
 @Test fun savedFolderUsesActualCatalogTitle(){
  assertEquals(setOf("Deus É Fiel","Hino 2"),resolveFolderTitles(setOf(" deus é fiel ","Hino 2","Removido"),listOf("Deus É Fiel","Hino 2","Outro")))
 }
 @Test fun existingSongIsLinkedWithoutGuessing(){
  assertEquals("Oração",findCatalogTitle("ORAÇÃO ",listOf("Oração")))
  assertNull(findCatalogTitle("Oracao",listOf("Oração")))
  assertNull(findCatalogTitle(" HINO ",listOf("Hino","hino")))
 }
 @Test fun legacyTextAndLineBreaks(){
  val lyric="Bênção\nOração"
  assertEquals(lyric,decodeLyricFile("Bênção\r\nOração".toByteArray(java.nio.charset.Charset.forName("windows-1252"))))
  assertEquals(lyric,decodeLyricFile(lyric.toByteArray(Charsets.UTF_16)))
  assertEquals(lyric,decodeLyricFile(lyric.toByteArray(Charsets.UTF_8)))
 }
}
