package io.legado.app.model.localBook

import io.legado.app.data.appDb
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookChapter
import io.legado.app.help.book.isLocalTxt
import io.legado.app.model.ReadBook
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.Dispatchers.Main
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

internal suspend fun saveEditedTxtToc(book: Book, doc: TxtTocDocument, entries: List<TxtTocEntry>): Book {
    var resume = book
    try {
        withContext(Main) { ReadBook.pauseForTocReorder(book.bookUrl) }
        return withContext(IO) {
            val latest = checkNotNull(appDb.bookDao.getBook(book.bookUrl)) { "书籍已删除" }
            resume = latest
            require(latest.isLocalTxt && latest.tocUrl == book.tocUrl) { "目录已变化，请重新打开整理页面" }
            require(TxtTocEditor.read(latest).hash == doc.hash) { "TXT 文件已变化，请重新打开整理页面" }
            val old = appDb.bookChapterDao.getChapterList(book.bookUrl)
            val chapters = doc.chapters(latest, entries)
            val live = withContext(Main) {
                if (ReadBook.book?.bookUrl == book.bookUrl) ReadBook.durChapterIndex to ReadBook.durChapterPos
                else latest.durChapterIndex to latest.durChapterPos
            }
            fun move(index: Int, position: Int): Pair<Int, Int> {
                val previous = old.firstOrNull { it.index == index } ?: return 0 to 0
                val start = (previous.start ?: 0).toInt().coerceIn(0, doc.bytes.size)
                val end = (previous.end ?: start.toLong()).toInt().coerceIn(start, doc.bytes.size)
                val text = String(doc.bytes, start, end - start, doc.charset)
                val whitespace = Regex("^[\\n\\s]+").find(text)?.value?.length ?: 0
                val rawPos = if (whitespace > 0) (position - 2).coerceAtLeast(0) + whitespace else position
                val offset = start + text.take(rawPos.coerceIn(0, text.length)).toByteArray(doc.charset).size
                val target = chapters.lastOrNull { !it.isVolume && it.start!! <= offset } ?: chapters.first()
                val targetStart = target.start!!.toInt()
                val targetEnd = target.end!!.toInt()
                val raw = String(doc.bytes, targetStart, (offset.coerceIn(targetStart, targetEnd) - targetStart), doc.charset).length
                val head = String(doc.bytes, targetStart, targetEnd - targetStart, doc.charset)
                val pad = Regex("^[\\n\\s]+").find(head)?.value?.length ?: 0
                return target.index to (if (pad > 0) (raw - pad + 2).coerceAtLeast(0) else raw)
            }
            val position = move(live.first, live.second)
            val updated = latest.copy(readConfig = latest.readConfig?.copy()).apply {
                charset = doc.charset.name()
                tocUrl = TxtTocEditor.encode(doc, entries)
                setReverseToc(false)
                totalChapterNum = chapters.size
                durChapterIndex = position.first
                durChapterPos = position.second
                durChapterTitle = chapters[position.first].title
                latestChapterTitle = chapters.last().title
            }
            val bookmarks = appDb.bookmarkDao.getByBook(book.name, book.author).map { original ->
                original.copy().apply {
                    val begin = move(chapterIndex, chapterPos)
                    val finish = if (isTextHighlight) move(endChapterIndex, endChapterPos) else begin
                    chapterIndex = begin.first
                    chapterPos = begin.second
                    chapterName = chapters[begin.first].title
                    endChapterIndex = finish.first
                    endChapterPos = finish.second
                }
            }
            withContext(NonCancellable) {
                appDb.runInTransaction {
                    check(appDb.bookDao.getBook(book.bookUrl)?.tocUrl == latest.tocUrl) { "目录已变化，请重试" }
                    appDb.bookChapterDao.delByBook(book.bookUrl)
                    appDb.bookChapterDao.insert(*chapters.toTypedArray())
                    appDb.bookDao.update(updated)
                    bookmarks.forEach { appDb.bookmarkDao.update(it) }
                }
                resume = updated
                TextFile.clear()
            }
            updated
        }
    } finally {
        withContext(NonCancellable + Main) { ReadBook.resumeAfterTocReorder(resume) }
    }
}
