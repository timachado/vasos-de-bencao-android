package br.com.timachado.vasos
import org.junit.Test
import org.junit.Assert.*
class PersonalCatalogTest {
 @Test fun offlineCanSaveWithoutKey(){ assertTrue(validHymnKey("",true));assertTrue(validHymnKey("Am",true));assertFalse(validHymnKey("XYZ",true)) }
 @Test fun sharedCatalogStillRequiresKey(){ assertFalse(validHymnKey("",false));assertTrue(validHymnKey("G#",false)) }
}
