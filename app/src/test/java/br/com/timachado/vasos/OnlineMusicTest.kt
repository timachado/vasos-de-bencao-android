package br.com.timachado.vasos
import org.junit.Test
import org.junit.Assert.*

class OnlineMusicTest {
 @Test fun queryUsesLiteralTerms(){
  assertEquals("recording:\"Louvor\" AND artist:\"Cantor\"",musicSearchQuery("Louvor","Cantor"))
  assertEquals("artist:\"Cantor\"",musicSearchQuery("","Cantor"))
  assertEquals("recording:\"a\\\"b\"",musicSearchQuery("a\"b",""))
 }
 @Test fun parseDeduplicatesAndPreservesCredit(){
  val result=parseMusicResults("""{"recordings":[{"id":"x","title":"Louvor","artist-credit":[{"name":"Grupo A","joinphrase":" e "},{"artist":{"name":"Grupo B"}}]},{"id":"y","title":"Louvor","artist-credit":[{"name":"Grupo A e Grupo B"}]},{"id":"z","title":"Sem cantor"}]}""")
  assertEquals(listOf(MusicDiscoveryResult("x","Louvor","Grupo A e Grupo B")),result)
 }
 @Test fun emptyCatalogAndLinkOnly(){
  val example=Song("Barro em Tuas mãos","Exemplo fictício","G","Adoração","[G] Molda meu coração\n[C] Guia os meus passos\n[D] Em tua luz caminharei")
  assertTrue(isLegacyDemo(example))
  assertFalse(isLegacyDemo(example.copy(artist="Grupo real")))
  assertFalse(hasSongContent("",""))
  assertFalse(hasSongContent("","https://www.youtube.com/results?search_query=teste"))
  assertTrue(hasSongContent("","https://youtu.be/abcdefghijk"))
  assertTrue(hasSongContent("","https://www.youtube.com/watch?v=abcdefghijk"))
  assertTrue(hasSongContent("Letra autorizada",""))
 }
}
