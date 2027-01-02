package com.linleon.reader.feature.reader.lookup.mdict

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class FreeDictionaryParsersTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun catalogItemsUseVerifiedHttpsUrlsAndUniqueIds() {
        val items = FreeDictionaryCatalog.items
        assertTrue(items.size >= 20)
        assertEquals(items.size, items.map { it.id }.toSet().size)
        items.forEach { item ->
            assertTrue("Catalog URL must be HTTPS: ${item.downloadUrl}", item.downloadUrl.startsWith("https://"))
            assertTrue(item.title.isNotBlank())
            assertTrue(item.license.isNotBlank())
            assertTrue(item.sourceLanguageCode.isNotBlank())
        }
        val langs = FreeDictionaryCatalog.availableLanguages
        assertTrue(langs.containsAll(listOf("en", "zh", "ja", "ko", "es", "fr", "de")))
        assertEquals(items.size, FreeDictionaryCatalog.filterByLanguage(null).size)
        val enItems = FreeDictionaryCatalog.filterByLanguage("en")
        assertTrue(enItems.any { it.id == "catalog_medical_prescriptions" })
        val zhItems = FreeDictionaryCatalog.filterByLanguage("zh")
        assertTrue(zhItems.any { it.id == "catalog_cc_cedict" })
        assertTrue(zhItems.any { it.id == "catalog_cc_canto" })
        assertTrue(FreeDictionaryCatalog.filterByLanguage("ja").size >= 10)
    }

    @Test
    fun parsesCcCantoZipWithJyutpingAndPinyin() {
        val sample =
            """
            # CC-Canto sample
            一不小心 一不小心 [yi1 bu5 xiao3 xin1] {jat1 bat1 siu2 sam1} /Accidentally/
            """.trimIndent()
        val zipFile = tempFolder.newFile("cccanto_sample.zip")
        ZipOutputStream(zipFile.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("cccanto-webdist.txt"))
            zip.write(sample.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }

        val emitted = mutableListOf<CatalogImportEntry>()
        FreeDictionaryCatalog.parseCedictZip(zipFile) { emitted.add(it) }

        assertEquals(1, emitted.size)
        assertEquals("一不小心", emitted[0].lookupKey)
        assertEquals("jat1 bat1 siu2 sam1 · yi1 bu5 xiao3 xin1", emitted[0].reading)
        assertEquals("Accidentally", emitted[0].definition)
    }

    @Test
    fun parsesGzippedCedictWithBothSimplifiedAndTraditionalKeys() {
        val sample =
            """
            # CC-CEDICT comment line
            圍棋 围棋 [wei2 qi2] /the game of Go/
            読書 读书 [du2 shu1] /to read a book/to study/
            你好 你好 [ni3 hao3] /hello/hi/
            """.trimIndent()
        val gzBytes =
            ByteArrayOutputStream().use { raw ->
                GZIPOutputStream(raw).use { gz -> gz.write(sample.toByteArray(Charsets.UTF_8)) }
                raw.toByteArray()
            }

        val emitted = mutableListOf<CatalogImportEntry>()
        FreeDictionaryCatalog.parseCedictStream(ByteArrayInputStream(gzBytes), isGzipped = true) {
            emitted.add(it)
        }

        // 围棋 + 圍棋, 读书 + 読書, 你好 (same simp/trad -> 1 entry) = 5 indexed rows
        assertEquals(5, emitted.size)
        val goSimp = emitted.first { it.lookupKey == "围棋" }
        assertEquals("wei2 qi2", goSimp.reading)
        assertEquals("the game of Go", goSimp.definition)
        assertTrue(emitted.any { it.lookupKey == "圍棋" && it.definition == "the game of Go" })
    }

    @Test
    fun parsesWordNetWndbZipAcrossPartsOfSpeech() {
        val zipFile = tempFolder.newFile("oewn_sample.zip")
        ZipOutputStream(zipFile.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("dict/data.noun"))
            zip.write(
                (
                    "  1 This software and database is being provided...\n" +
                        "00001740 03 n 02 book 0 volume 0 000 @ 00001740 n 0000 | a written work or composition\n"
                ).toByteArray(Charsets.UTF_8),
            )
            zip.closeEntry()

            zip.putNextEntry(ZipEntry("dict/data.verb"))
            zip.write(
                "00002000 04 v 01 read(a) 0 000 | interpret something that is written or printed\n"
                    .toByteArray(Charsets.UTF_8),
            )
            zip.closeEntry()
        }

        val emitted = mutableListOf<CatalogImportEntry>()
        FreeDictionaryCatalog.parseWordNetZip(zipFile) { emitted.add(it) }

        assertEquals(3, emitted.size)
        val book = emitted.first { it.lookupKey == "book" }
        assertEquals("n.", book.partOfSpeech)
        assertEquals("a written work or composition", book.definition)

        val read = emitted.first { it.lookupKey == "read" }
        assertEquals("v.", read.partOfSpeech)
        assertTrue(read.definition.contains("interpret"))
    }

    @Test
    fun formatsMdictHtmlStrippingScriptsAndExtractingMddImagesAndEntryLinks() {
        val html =
            """
            <style>.x { color: red; }</style>
            <script>alert('xss')</script>
            <div><b>serendipity</b><br/>The occurrence of events by chance &amp; good fortune.</div>
            <img src="images/luck.png" />
            <p>See <a href="entry://fortune">fortune</a> and <a href="entry://chance#top">chance</a>.</p>
            """.trimIndent()

        val formatted = MdictArticleFormatter.format(html)
        assertFalse(formatted.plainText.contains("alert"))
        assertFalse(formatted.plainText.contains("color: red"))
        assertTrue(formatted.plainText.contains("serendipity"))
        assertTrue(formatted.plainText.contains("chance & good fortune."))
        assertEquals(listOf("images/luck.png"), formatted.imagePaths)
        assertEquals(listOf("fortune", "chance"), formatted.crossReferences)
    }

    @Test
    fun buildsEnglishInflectionStemCandidates() {
        assertTrue(DictionaryIndexDb.buildCandidateKeys("running").contains("run"))
        assertTrue(DictionaryIndexDb.buildCandidateKeys("studied").contains("study"))
        assertTrue(DictionaryIndexDb.buildCandidateKeys("stories").contains("story"))
        assertTrue(DictionaryIndexDb.buildCandidateKeys("books").contains("book"))
        assertEquals(listOf("围棋"), DictionaryIndexDb.buildCandidateKeys("围棋"))
    }

    @Test
    fun parsesEcdictCsvWithQuotedFieldsPhoneticsTagsAndInflections() {
        val sample =
            """
            word,phonetic,definition,translation,pos,collins,oxford,tag,bnc,frq,exchange,detail,audio
            serendipity,"serən'dipəti","n. good luck in making unexpected and fortunate discoveries","n. 机缘凑巧\n意外发现珍奇事物的本领",n:100,1,1,gre toefl,12000,15000,s:serendipities,,
            run,rʌn,"v. move fast by using one's feet","v. 跑, 奔跑\nn. 跑步",v:80/n:20,5,1,zk gk cet4,300,250,p:ran/d:run/i:running/3:runs,,
            """.trimIndent()

        val emitted = mutableListOf<CatalogImportEntry>()
        FreeDictionaryCatalog.parseEcdictCsvStream(ByteArrayInputStream(sample.toByteArray(Charsets.UTF_8))) {
            emitted.add(it)
        }

        assertEquals(2, emitted.size)
        val serendipity = emitted[0]
        assertEquals("serendipity", serendipity.lookupKey)
        assertEquals("serendipity", serendipity.headword)
        assertEquals("/serən'dipəti/", serendipity.reading)
        assertTrue(serendipity.partOfSpeech.contains("Oxford 3000"))
        assertTrue(serendipity.partOfSpeech.contains("GRE"))
        assertTrue(serendipity.partOfSpeech.contains("TOEFL"))
        assertTrue(serendipity.definition.contains("n. 机缘凑巧\n意外发现珍奇事物的本领"))
        assertTrue(serendipity.definition.contains("good luck in making unexpected and fortunate discoveries"))
        assertTrue(serendipity.definition.contains("pl. serendipities"))

        val run = emitted[1]
        assertEquals("run", run.lookupKey)
        assertEquals("/rʌn/", run.reading)
        assertTrue(run.definition.contains("v. 跑, 奔跑\nn. 跑步"))
        assertTrue(run.definition.contains("past ran"))
        assertTrue(run.definition.contains("-ing running"))
    }
}
