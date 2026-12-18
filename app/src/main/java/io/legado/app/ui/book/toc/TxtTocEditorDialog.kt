package io.legado.app.ui.book.toc

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.legado.app.ui.design.components.compose.NgEditorGlass
import io.legado.app.ui.design.components.compose.NgEditorAlert
import io.legado.app.R
import io.legado.app.data.appDb
import kotlinx.coroutines.ensureActive
import io.legado.app.data.entities.Book
import io.legado.app.model.localBook.TxtTocDocument
import io.legado.app.model.localBook.TxtTocEditor
import io.legado.app.model.localBook.TxtTocEntry
import io.legado.app.model.localBook.saveEditedTxtToc
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun TxtTocEditorDialog(book: Book, onDismiss: () -> Unit, onSaved: (Book) -> Unit) {
    var document by remember { mutableStateOf<TxtTocDocument?>(null) }
    var entries by remember { mutableStateOf<List<TxtTocEntry>>(emptyList()) }
    var busy by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var matches by remember { mutableStateOf<List<TxtTocEntry>?>(null) }
    var adding by remember { mutableStateOf(false) }
    var keepLine by remember { mutableStateOf(false) }
    val indexed = remember(entries, document) { entries.associateBy { document!!.offset(it) } }
    var editing by remember { mutableStateOf<TxtTocEntry?>(null) }
    var editTitle by remember { mutableStateOf("") }
    var askDiscard by remember { mutableStateOf(false) }
    var dirty by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(book.bookUrl) {
        try {
            val loaded = withContext(IO) {
                val doc = TxtTocEditor.read(book)
                doc to (TxtTocEditor.storedEntries(book, doc)?.also { doc.chapters(book, it) }
                    ?: doc.current(appDb.bookChapterDao.getChapterList(book.bookUrl)))
            }
            document = loaded.first
            entries = loaded.second
        } catch (cancel: CancellationException) { throw cancel
        } catch (error: Exception) { message = error.localizedMessage.orEmpty()
        } finally { busy = false }
    }
    fun close() {
        if (saving) return
        if (dirty || busy) askDiscard = true else onDismiss()
    }
    Dialog(onDismissRequest = { close() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        NgEditorGlass(Modifier.fillMaxSize(), radius = 0.dp) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(enabled = !saving, onClick = { close() }) { Text(stringResource(R.string.cancel)) }
                    Text(stringResource(R.string.txt_toc_editor), style = MaterialTheme.typography.titleLarge)
                    TextButton(enabled = !busy && dirty && !adding && entries.isNotEmpty(), onClick = {
                        busy = true
                        saving = true
                        job = scope.launch {
                            try { onSaved(saveEditedTxtToc(book, document!!, entries))
                            } catch (cancel: CancellationException) { throw cancel
                            } catch (error: Exception) { message = error.localizedMessage.orEmpty()
                            } finally { busy = false; saving = false }
                        }
                    }) { Text(stringResource(R.string.save)) }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.error)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(R.string.txt_toc_entry_count, entries.size), modifier = Modifier.padding(12.dp))
                    TextButton(enabled = !busy && document != null, onClick = {
                        adding = !adding
                        matches = null
                        query = ""
                    }) { Text(if (adding) "返回目录" else "＋ 新增条目") }
                }
                OutlinedTextField(value = query, onValueChange = { matches = null; query = it.take(160) }, singleLine = true,
                    label = { Text(if (adding) "搜索正文，选择章节起始行" else "筛选目录") }, modifier = Modifier.fillMaxWidth())
                LaunchedEffect(adding, query, document) {
                    matches = null
                    val doc = document ?: return@LaunchedEffect
                    val term = query.trim()
                    if (!adding || term.isEmpty()) return@LaunchedEffect
                    kotlinx.coroutines.delay(250)
                    matches = withContext(kotlinx.coroutines.Dispatchers.Default) {
                        buildList<TxtTocEntry> {
                            for (line in doc.lines) {
                                if (line.id % 256 == 0) ensureActive()
                                val raw = doc.title(line.id)
                                if (raw.contains(term, ignoreCase = true)) {
                                    add(TxtTocEntry(line.id, raw.take(160)))
                                    if (size == 500) break
                                }
                            }
                        }
                    }
                }
                val visible = remember(adding, matches, entries, query) {
                    if (adding) matches.orEmpty() else entries.filter { it.title.contains(query.trim(), true) }
                }
                if (adding && query.isNotBlank()) Text(when (matches?.size) {
                    null -> "正在查找…"
                    0 -> "未找到匹配的正文"
                    500 -> "显示前 500 条，请输入更完整的文字缩小范围"
                    else -> "点击结果预览并添加，可连续添加多条"
                }, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 8.dp))
                key(adding, query) {
                    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
                        items(visible) { entry ->
                            val existing = indexed[document!!.offset(entry)]
                            ListItem(colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                                headlineContent = { Text(existing?.title ?: entry.title, maxLines = 3) },
                                supportingContent = { Text(stringResource(R.string.txt_toc_line_number, entry.line + 1)) },
                                trailingContent = { Text(if (!adding) "编辑" else if (existing == null) "添加" else "已添加",
                                    color = MaterialTheme.colorScheme.primary) },
                                modifier = Modifier.clickable(enabled = !busy) {
                                    editing = existing ?: entry
                                    editTitle = existing?.title ?: entry.title
                                    keepLine = document!!.title(entry.line).length > 160
                                })
                        }
                    }
                }
            }
        }
    }
    editing?.let { entry ->
        val isNew = indexed[document!!.offset(entry)] == null
        NgEditorAlert(onDismissRequest = { editing = null }, title = { Text(if (isNew) "新增目录条目" else "编辑目录条目") },
            text = {
                Column {
                    OutlinedTextField(value = editTitle, onValueChange = { editTitle = it.take(160) }, singleLine = true,
                        label = { Text(stringResource(R.string.txt_toc_title)) })
                    if (isNew) Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Checkbox(checked = keepLine, onCheckedChange = { keepLine = it })
                        Text("在正文中保留该行")
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(document?.preview(entry.line).orEmpty(), maxLines = 12, style = MaterialTheme.typography.bodySmall)
                }
            }, confirmButton = {
                TextButton(enabled = editTitle.isNotBlank(), onClick = {
                    val doc = document!!
                    val changed = entry.copy(title = editTitle.trim(),
                        body = if (isNew && keepLine) doc.offset(entry) else entry.body)
                    entries = (entries - entry + changed).sortedBy(doc::offset)
                    message = ""
                    dirty = true; editing = null
                }) { Text(stringResource(R.string.save)) }
            }, dismissButton = {
                if (isNew) TextButton(onClick = { editing = null }) { Text("取消") }
                else TextButton(enabled = entries.size > 1, onClick = { entries = entries - entry; dirty = true; editing = null }) {
                    Text(stringResource(R.string.delete))
                }
            })
    }
    if (askDiscard) NgEditorAlert(onDismissRequest = { askDiscard = false },
        text = { Text(stringResource(R.string.txt_toc_discard)) },
        confirmButton = { TextButton(onClick = { job?.cancel(); onDismiss() }) { Text(stringResource(R.string.txt_toc_exit)) } },
        dismissButton = { TextButton(onClick = { askDiscard = false }) { Text(stringResource(R.string.cancel)) } })
}
