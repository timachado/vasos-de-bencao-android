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
 @Test fun directPositionAcceptsOnlyValidOneBasedNumbers(){
  assertEquals(0,hymnPositionIndex("1",5))
  assertEquals(4,hymnPositionIndex("5",5))
  assertNull(hymnPositionIndex("0",5))
  assertNull(hymnPositionIndex("6",5))
  assertNull(hymnPositionIndex("",5))
  assertNull(hymnPositionIndex("99999999999",5))
 }
 @Test fun directPositionShiftsAllOtherEntriesAndKeepsTheTone(){
  val items=listOf("Alpha" to "C","Beta" to "G","Gamma" to "D","Delta" to "A")
  assertEquals(listOf(items[2],items[0],items[1],items[3]),moveHymn(items,2,hymnPositionIndex("1",items.size)!!))
  assertEquals(listOf(items[0],items[2],items[3],items[1]),moveHymn(items,1,hymnPositionIndex("4",items.size)!!))
 }
 @Test fun defaultOrderStaysIntact(){
  assertEquals(listOf("A","B"),applyHymnOrder(listOf("A","B"),emptyList()){it})
 }
}
