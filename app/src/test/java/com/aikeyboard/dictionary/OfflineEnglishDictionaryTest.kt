package com.aikeyboard.dictionary
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
class OfflineEnglishDictionaryTest {
 private fun dict()=OfflineEnglishDictionary.load(ByteArrayInputStream(listOf("color","colour","center","centre","organize","organise","school","the","trend","friend","from","form").joinToString("\n").toByteArray(Charsets.UTF_8)))
 @Test fun acceptsUsAndUkSpellings(){ val d=dict(); listOf("color","colour","center","centre","organize","organise").forEach{assertTrue(d.contains(it))} }
 @Test fun defaultsToBoth(){ assertEquals(OfflineEnglishDictionary.Dialect.BOTH,dict().dialect) }
 @Test fun exactWordsRemainUnchanged(){ assertNull(dict().highConfidenceAutoCorrection("color")); assertNull(dict().highConfidenceAutoCorrection("colour")) }
 @Test fun uniqueTypoCanBeCorrected(){ assertEquals("school",dict().highConfidenceAutoCorrection("scholl")) }
 @Test fun conservativeRulesPreserveAmbiguousShortAndMixedCase(){ val d=dict(); assertNull(d.highConfidenceAutoCorrection("the")); assertNull(d.highConfidenceAutoCorrection("frend")); assertNull(d.highConfidenceAutoCorrection("London")) }
 @Test fun suggestionsOrderedByDistance(){ val s=dict().suggest("scholl",2,3); assertTrue(s.isNotEmpty()); assertEquals(1,s.first().distance); assertEquals("school",s.first().word) }
 @Test(expected=IllegalArgumentException::class) fun rejectsEmptyList(){ OfflineEnglishDictionary.load(ByteArrayInputStream(ByteArray(0))) }
}
