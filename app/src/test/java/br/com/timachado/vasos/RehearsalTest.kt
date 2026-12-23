package br.com.timachado.vasos
import org.junit.Test
import org.junit.Assert.assertEquals

class RehearsalTest {
 @Test fun folders(){assertEquals("santa ceia",foldSearch(" SÁNTA   Ceia "))}
 @Test fun narrow(){
  assertEquals(listOf("G" to "Minha","D/F#" to "vida"),pairedRows("Minha vida","G     D/F#",7))
  assertEquals(listOf("C" to "amor","" to "oso"),pairedRows("amoroso","C",4))
 }
}
