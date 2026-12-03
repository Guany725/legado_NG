package io.legado.app.help.config

import android.app.Application
import io.legado.app.data.entities.Book
import io.legado.app.model.localBook.TxtTocDocument
import io.legado.app.model.localBook.TxtTocEditor
import io.legado.app.model.localBook.TxtTocEntry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.charset.Charset

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, manifest = Config.NONE, sdk = [35])
class TxtTocEditorTest {
    @Test fun candidateMatchingPreservesIndentationAndRejectsProseRules() {
        val topLevel = Regex("^\\S.{1,20}$", RegexOption.MULTILINE)
        assertFalse(TxtTocEditor.candidateRuleMatches(topLevel, "　　他点了点头。"))
        assertTrue(TxtTocEditor.isBroadRule(topLevel))
        val quoted = Regex("^[「『].+[」』]$", RegexOption.MULTILINE)
        assertTrue(TxtTocEditor.isBroadRule(quoted))
        val chapter = Regex("第[一二三0-9]+章.*$", RegexOption.MULTILINE)
        assertFalse(TxtTocEditor.isBroadRule(chapter))
        assertTrue(TxtTocEditor.candidateRuleMatches(chapter, "　　第一章 初遇"))
        assertFalse(TxtTocEditor.candidateRuleMatches(chapter, "他说 第一章写得很好"))
        assertFalse(TxtTocEditor.candidateRuleMatches(Regex("^\\s*$", RegexOption.MULTILINE), "普通正文"))
    }

    @Test fun selectionIdsAreValidatedAgainstOnlyTheCurrentBatch() {
        val batch = listOf(TxtTocEntry(122, "第一章"), TxtTocEntry(399, "第二章"))
        fun parse(text: String) = com.google.gson.JsonParser.parseString(text).asJsonObject
        assertEquals(batch, TxtTocEditor.parseSelection(
            parse("""{"keep":[{"id":"L123"},{"id":"L400"},{"id":"L123"}]}"""), batch))
        assertThrows(IllegalStateException::class.java) {
            TxtTocEditor.parseSelection(parse("""{"keep":[{"id":"L122"}]}"""), batch)
        }
        assertThrows(IllegalStateException::class.java) {
            TxtTocEditor.parseSelection(parse("""{"keep":[{"id":"L500"}]}"""), batch)
        }
    }

    @Test fun formattingPreservesSpecialTitlesGapsAndOriginalVolumeNumbering() {
        val originals = listOf("卷一 起始", "第001章 初遇", "第三章：离开", "卷二 归途", "第20章 重逢",
            "序言", "楔子", "番外一 婚后", "尾声", "后记", "附录", "没有编号的标题", "第０２１章：再见")
        val entries = originals.mapIndexed { index, title -> TxtTocEntry(index, title) }
        val expected = listOf("第一卷 起始", "第一章 初遇", "第三章 离开", "第二卷 归途", "第二十章 重逢",
            "序言", "楔子", "番外一 婚后", "尾声", "后记", "附录", "没有编号的标题", "第二十一章 再见")
        val result = TxtTocEditor.normalizeNames(entries)
        assertEquals(expected, result.map { it.title })
        assertEquals(result, TxtTocEditor.normalizeNames(result))
        assertEquals(entries.map { it.line }, result.map { it.line })
    }

    @Test fun chapterOffsetsPreserveContentAcrossEncodingsAndLineEndings() {
        for (encoding in listOf("UTF-8", "GB18030", "UTF-16LE", "UTF-16BE")) {
            val charset = Charset.forName(encoding)
            val bytes = "前言\r\n第一章 初遇\r\n甲乙丙\r\n第2章 归来\r\n丁戊己".toByteArray(charset)
            val doc = TxtTocDocument(bytes, charset)
            val chapters = doc.chapters(Book(bookUrl = "test"), listOf(TxtTocEntry(1, "初遇"), TxtTocEntry(3, "归来")))
            val contents = chapters.map { String(bytes, it.start!!.toInt(), (it.end!! - it.start!!).toInt(), charset) }
            assertEquals(listOf("前言\r\n", "甲乙丙\r\n", "丁戊己"), contents)
            assertEquals(listOf(0, 1, 2), chapters.map { it.index })
        }
    }

    @Test fun targetedSearchReturnsOnlyRealLinesInRequestedRange() {
        val doc = TxtTocDocument("第十二章\n正文\n13 归来\n正文\n第十四章\n13 书末广告".toByteArray(), Charsets.UTF_8)
        assertEquals(listOf(TxtTocEntry(2, "13 归来")), doc.search(1, 3, listOf("十三", "13")))
        assertTrue(doc.search(1, 3, listOf("不存在")).isEmpty())
    }

    @Test fun savedDirectoryCanBeEditedAgainAndRejectsChangedText() {
        val doc = TxtTocDocument("第一章\n内容\n第二章\n结尾".toByteArray(), Charsets.UTF_8)
        val entries = listOf(TxtTocEntry(0, "自定义标题"), TxtTocEntry(2, "第二章"))
        val book = Book(tocUrl = TxtTocEditor.encode(doc, entries))
        assertEquals(entries, TxtTocEditor.storedEntries(book, doc))
        val changed = TxtTocDocument("变了".toByteArray(), Charsets.UTF_8)
        assertThrows(IllegalArgumentException::class.java) { TxtTocEditor.storedEntries(book, changed) }
        assertThrows(IllegalArgumentException::class.java) { doc.chapters(book, listOf(TxtTocEntry(90, "虚构位置"))) }
    }
}
