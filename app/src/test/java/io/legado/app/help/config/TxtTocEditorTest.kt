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
    @Test fun namesAreNumberedConsistentlyAndRestartInEachVolume() {
        val entries = listOf(TxtTocEntry(0, "初始", true), TxtTocEntry(2, "初遇"), TxtTocEntry(4, "离开"),
            TxtTocEntry(6, "归途", true), TxtTocEntry(8, "重逢"))
        assertEquals(listOf("第一卷 初始", "第一章 初遇", "第二章 离开", "第二卷 归途", "第一章 重逢"),
            TxtTocEditor.normalizeNames(entries).map { it.title })
        assertEquals(listOf("十", "十一", "二十", "一百零一", "一千零一", "一千零一十", "一万", "一万零一"),
            listOf(10, 11, 20, 101, 1001, 1010, 10000, 10001).map(TxtTocEditor::chineseNumber))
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
