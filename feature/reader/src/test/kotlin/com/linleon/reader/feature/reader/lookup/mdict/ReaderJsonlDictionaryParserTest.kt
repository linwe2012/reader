package com.linleon.reader.feature.reader.lookup.mdict

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ReaderJsonlDictionaryParserTest {
    @Test
    fun parsesReaderJsonlGzWithAliasesAndDeduplicatesCaseInsensitively() {
        val sample =
            listOf(
                """{"word":"Atorvastatin","pos":"Rx · HMG-CoA Reductase Inhibitor","reading":"Brands: Lipitor · Route: Oral","definition":"Indications: Reduces risk of myocardial infarction.","aliases":["Lipitor","atorvastatin","Atorvastatin Calcium","lipitor"]}""",
                """{"word":"Myocardial Infarction","pos":"Disease","reading":"MeSH · Disease","definition":"Necrosis of the myocardium.","aliases":["Heart Attack"]}""",
                """not-valid-json""",
                """{"word":"MissingDef","definition":""}""",
            ).joinToString("\n")

        val gzBytes =
            ByteArrayOutputStream().use { raw ->
                GZIPOutputStream(raw).use { gz -> gz.write(sample.toByteArray(Charsets.UTF_8)) }
                raw.toByteArray()
            }

        val emitted = mutableListOf<CatalogImportEntry>()
        FreeDictionaryCatalog.parseReaderJsonlGz(ByteArrayInputStream(gzBytes)) {
            emitted.add(it)
        }

        // Atorvastatin + Lipitor + Atorvastatin Calcium (3) + Myocardial Infarction + Heart Attack (2) = 5
        assertEquals(5, emitted.size)

        val byKey = emitted.associateBy { it.lookupKey }
        val lipitor = byKey["Lipitor"]
        assertEquals("Atorvastatin", lipitor?.headword)
        assertEquals("Rx · HMG-CoA Reductase Inhibitor", lipitor?.partOfSpeech)
        assertEquals("Brands: Lipitor · Route: Oral", lipitor?.reading)
        assertTrue(lipitor?.definition?.contains("myocardial infarction") == true)

        val heartAttack = byKey["Heart Attack"]
        assertEquals("Myocardial Infarction", heartAttack?.headword)
        assertEquals("Disease", heartAttack?.partOfSpeech)
    }
}
