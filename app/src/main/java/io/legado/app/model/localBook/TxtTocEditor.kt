package io.legado.app.model.localBook

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookChapter
import java.nio.charset.Charset
import java.security.MessageDigest

/** Read directories saved by earlier releases. */
data class TxtTocEntry(val line: Int, val title: String, val volume: Boolean = false)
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
    fun chapters(book: Book, entries: List<TxtTocEntry>): ArrayList<BookChapter> {
        require(entries.isNotEmpty()) { "目录不能为空" }
        require(entries.map { it.line }.distinct().size == entries.size) { "目录位置重复" }
        val sorted = entries.sortedBy { it.line }
        require(sorted.all { it.line in lines.indices && it.title.isNotBlank() && it.title.length <= 160 }) { "目录条目无效" }
        val result = arrayListOf<BookChapter>()
        val first = lines[sorted.first().line]
        if (text.substring(0, first.start).trim().trim('\uFEFF').isNotBlank()) {
            result += BookChapter(title = "前言", start = 0, end = first.byteStart)
        }
        sorted.forEachIndexed { i, entry ->
            val line = lines[entry.line]
            val end = sorted.getOrNull(i + 1)?.let { lines[it.line].byteStart } ?: bytes.size.toLong()
            result += BookChapter(title = entry.title.trim(), start = line.byteEnd, end = end,
                isVolume = line.byteEnd == end)
        }
        result.forEachIndexed { index, chapter ->
            chapter.index = index
            chapter.bookUrl = book.bookUrl
            chapter.url = "txt-edited:$hash:${chapter.start}"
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
        require(saved.get("hash").asString == doc.hash) { "TXT 内容已变更，请重新选择目录规则或整理目录" }
        return doc.chapters(book, decodeEntries(saved.getAsJsonArray("entries")))
    }

    fun encode(doc: TxtTocDocument, entries: List<TxtTocEntry>): String = PREFIX + JsonObject().apply {
        addProperty("hash", doc.hash)
        add("entries", entryJson(entries))
    }

    private fun entryJson(entries: List<TxtTocEntry>) = JsonArray().apply {
        entries.forEach { entry -> add(JsonObject().apply {
            addProperty("line", entry.line); addProperty("title", entry.title); addProperty("volume", entry.volume)
        }) }
    }

    private fun decodeEntries(array: JsonArray): List<TxtTocEntry> = array.map {
        val item = it.asJsonObject
        TxtTocEntry(item.get("line").asInt, item.get("title").asString, item.get("volume")?.asBoolean == true)
    }

}