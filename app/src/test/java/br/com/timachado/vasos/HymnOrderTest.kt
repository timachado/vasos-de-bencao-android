package br.com.timachado.vasos
import org.junit.Assert.*
import org.junit.Test

class HymnOrderTest{
 @Test fun movingPreservesEntriesAndUsesDestination(){
  assertEquals(listOf("B","C","A"),moveHymn(listOf("A","B","C"),0,2))
  assertEquals(listOf("C","A","B"),moveHymn(listOf("A","B","C"),2,0))
  assertEquals(listOf("A","B","C"),moveHymn(listOf("A","B","C"),0,9))
 }
 @Test fun savedOrderAppendsNewEntriesAndIgnoresRemoved(){
  assertEquals(listOf("C","A","B","D"),applyHymnOrder(listOf("A","B","C","D"),listOf("C","missing","A")){it})
 }
 @Test fun duplicateOccurrencesRemainDistinctAndKeepTheirTones(){
  val entries=listOf("Hino" to "G","Hino" to "D","Outro" to "A")
  assertEquals(listOf(entries[1],entries[2],entries[0]),moveHymn(entries,0,2))
  assertEquals(listOf(entries[0],entries[2],entries[1]),applyHymnOrder(entries,listOf("Hino","Outro","Hino")){it.first})
 }
 @Test fun defaultOrderStaysIntact(){
  assertEquals(listOf("A","B"),applyHymnOrder(listOf("A","B"),emptyList()){it})
 }
}
