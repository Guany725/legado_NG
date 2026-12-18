package io.legado.app.model.localBook

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookChapter
import java.nio.charset.Charset
import java.security.MessageDigest

/** Explicit byte ranges preserve native splits and entries that keep their first line. */
data class TxtTocEntry(val line: Int, val title: String, val volume: Boolean = false, val anchor: Long? = null, val body: Long? = null)
data class TxtTocLine(val id: Int, val start: Int, val end: Int, val byteStart: Long, val byteEnd: Long)

class TxtTocDocument(val bytes: ByteArray, encoding: Charset) {
    val charset: Charset = if (encoding.name() == "UTF-16") {
        if (bytes.size >= 2 && bytes[0] == 0xff.toByte()) Charsets.UTF_16LE else Charsets.UTF_16BE
    } else encoding
    val text = String(bytes, charset)
    val hash: String = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it.toInt() and 255) }
    val lines: List<TxtTocLine>

    init {
        val result = ArrayList<TxtTocLine>()
        var start = 0
        var offset = 0L
        while (start < text.length) {
            val end = text.indexOf('\n', start).let { if (it < 0) text.length else it + 1 }
            val size = text.substring(start, end).toByteArray(charset).size
            result += TxtTocLine(result.size, start, end, offset, offset + size)
            offset += size
            start = end
        }
        require(offset == bytes.size.toLong()) { "文本编码无法精确定位，请先在书籍设置中修正编码" }
        lines = result
    }

    fun rawLine(id: Int): String = lines[id].let { text.substring(it.start, it.end).trimEnd('\r', '\n').trimStart('\uFEFF') }
    fun title(id: Int): String = rawLine(id).trim()
    fun preview(id: Int): String = lines[id].let { text.substring(it.start, minOf(text.length, it.start + 420)) }

    fun offset(entry: TxtTocEntry) = entry.anchor ?: lines[entry.line].byteStart

    fun current(chapters: List<BookChapter>): List<TxtTocEntry> {
        val ordered = chapters.sortedBy { it.start }
        return ordered.mapIndexed { index, chapter ->
            val body = requireNotNull(chapter.start) { "章节缺少原文位置" }
            val previous = ordered.getOrNull(index - 1)?.end ?: 0L
            require(body in 0L..bytes.size.toLong()) { "章节位置超出原文范围" }
            val boundary = previous.coerceIn(0L, body)
            val header = lines.binarySearchBy(body) { it.byteStart }.let { if (it >= 0) it - 1 else -it - 2 }
            val anchor = lines.getOrNull(header)?.takeIf {
                it.byteStart >= boundary && title(it.id) == chapter.title.trim()
            }?.byteStart ?: boundary
            val line = lines.binarySearchBy(anchor) { it.byteStart }.let { if (it < 0) -it - 2 else it }
            TxtTocEntry(line, chapter.title, chapter.isVolume, anchor, body)
        }
    }

    fun chapters(book: Book, entries: List<TxtTocEntry>): ArrayList<BookChapter> {
        require(entries.isNotEmpty()) { "目录不能为空" }
        require(entries.all { it.line in lines.indices && it.title.isNotBlank() }) { "目录条目无效" }
        val sorted = entries.sortedBy(::offset)
        require(sorted.distinctBy(::offset).size == sorted.size) { "目录位置重复" }
        val result = arrayListOf<BookChapter>()
        val first = offset(sorted.first())
        require(first in 0L..bytes.size.toLong())
        if (first > 0 && String(bytes, 0, first.toInt(), charset).trim().trim('\uFEFF').isNotBlank()) {
            result += BookChapter(title = "前言", start = 0, end = first)
        }
        sorted.forEachIndexed { i, entry ->
            val start = entry.body ?: lines[entry.line].byteEnd
            val end = sorted.getOrNull(i + 1)?.let(::offset) ?: bytes.size.toLong()
            require(offset(entry) <= start && start <= end && end <= bytes.size) { "章节位置重叠，请重新选择" }
            result += BookChapter(title = entry.title.trim(), start = start, end = end,
                isVolume = start == end)
        }
        result.forEachIndexed { index, chapter ->
            chapter.index = index
            chapter.bookUrl = book.bookUrl
            chapter.url = "txt-edited:$hash:${chapter.start}:$index"
        }
        return result
    }
}

object TxtTocEditor {
    const val PREFIX = "ng-txt-toc-v1:"
    private const val MAX_BYTES = 32 * 1024 * 1024

    fun read(book: Book): TxtTocDocument {
        val bytes = LocalBook.getBookInputStream(book).use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                require(out.size() + count <= MAX_BYTES) { "暂支持 32 MiB 以内的 TXT" }
                out.write(buffer, 0, count)
            }
            out.toByteArray()
        }
        require(bytes.isNotEmpty()) { "TXT 文件为空" }
        return TxtTocDocument(bytes, book.fileCharset())
    }

    fun storedEntries(book: Book, doc: TxtTocDocument): List<TxtTocEntry>? {
        if (!book.tocUrl.startsWith(PREFIX)) return null
        val saved = JsonParser.parseString(book.tocUrl.removePrefix(PREFIX)).asJsonObject
        require(saved.get("hash").asString == doc.hash) { "TXT 内容已变更，请先重新选择目录规则" }
        return decodeEntries(saved.getAsJsonArray("entries"))
    }

    fun restore(book: Book): ArrayList<BookChapter>? {
        if (!book.tocUrl.startsWith(PREFIX)) return null
        val saved = JsonParser.parseString(book.tocUrl.removePrefix(PREFIX)).asJsonObject
        val doc = read(book)
        require(saved.get("hash").asString == doc.hash) { "TXT 内容已变更，请重新选择目录规则" }
        return doc.chapters(book, decodeEntries(saved.getAsJsonArray("entries")))
    }

    fun encode(doc: TxtTocDocument, entries: List<TxtTocEntry>): String = PREFIX + JsonObject().apply {
        addProperty("hash", doc.hash)
        add("entries", entryJson(entries))
    }

    private fun entryJson(entries: List<TxtTocEntry>) = JsonArray().apply {
        entries.forEach { entry -> add(JsonObject().apply {
            addProperty("line", entry.line); addProperty("title", entry.title); addProperty("volume", entry.volume)
            entry.anchor?.let { addProperty("anchor", it) }
            entry.body?.let { addProperty("body", it) }
        }) }
    }

    private fun decodeEntries(array: JsonArray): List<TxtTocEntry> = array.map {
        val item = it.asJsonObject
        TxtTocEntry(item.get("line").asInt, item.get("title").asString, item.get("volume")?.asBoolean == true,
            item.get("anchor")?.asLong, item.get("body")?.asLong)
    }

}