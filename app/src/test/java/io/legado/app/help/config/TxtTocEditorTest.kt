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

    @Test fun savedDirectoryCanBeEditedAgainAndRejectsChangedText() {
        val doc = TxtTocDocument("第一章\n内容\n第二章\n结尾".toByteArray(), Charsets.UTF_8)
        val entries = listOf(TxtTocEntry(0, "自定义标题"), TxtTocEntry(2, "第二章"))
        val book = Book(tocUrl = TxtTocEditor.encode(doc, entries))
        assertEquals(entries, TxtTocEditor.storedEntries(book, doc))
        val changed = TxtTocDocument("变了".toByteArray(), Charsets.UTF_8)
        assertThrows(IllegalArgumentException::class.java) { TxtTocEditor.storedEntries(book, changed) }
        assertThrows(IllegalArgumentException::class.java) { doc.chapters(book, listOf(TxtTocEntry(90, "虚构位置"))) }
    }

    @Test fun manualSplitRenameDeleteAndRestorePreserveBody() {
        val doc = TxtTocDocument("第一章\n甲\n第二章\n乙\n尾声\n丙".toByteArray(), Charsets.UTF_8)
        val book = Book(bookUrl = "manual")
        val original = doc.chapters(book, listOf(TxtTocEntry(0, "第一章"), TxtTocEntry(4, "尾声")))
        val existing = doc.current(original)
        val added = listOf(existing.first().copy(title = "开篇"), TxtTocEntry(2, "第二章"), existing.last())
        book.tocUrl = TxtTocEditor.encode(doc, added)
        val restored = requireNotNull(TxtTocEditor.storedEntries(book, doc))
        assertEquals(added, restored)
        val chapters = doc.chapters(book, restored)
        assertEquals(listOf("开篇", "第二章", "尾声"), chapters.map { it.title })
        assertEquals(original.last().start, chapters.last().start)
        val merged = doc.chapters(book, restored.dropLast(1))
        assertEquals(doc.bytes.size.toLong(), merged.last().end)
        val keep = TxtTocEntry(3, "继续", body = doc.lines[3].byteStart)
        assertEquals(doc.lines[3].byteStart, doc.chapters(book, existing + keep)[1].start)
    }
}
