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
import io.legado.app.R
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
                    ?: TxtTocEditor.candidates(book, doc))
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
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(enabled = !saving, onClick = { close() }) { Text(stringResource(R.string.cancel)) }
                    Text(stringResource(R.string.txt_toc_editor), style = MaterialTheme.typography.titleLarge)
                    TextButton(enabled = !busy && document != null && entries.isNotEmpty(), onClick = {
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
                Text(stringResource(R.string.txt_toc_ai_hint), style = MaterialTheme.typography.bodySmall)
                Row {
                    TextButton(enabled = !busy && document != null && entries.isNotEmpty(), onClick = {
                        busy = true
                        matches = null
                        job = scope.launch {
                            try {
                                entries = TxtTocEditor.organize(document!!, entries) { message = it }
                                dirty = true
                                message = ""
                            } catch (cancel: CancellationException) { throw cancel
                            } catch (error: Exception) { message = error.localizedMessage.orEmpty()
                            } finally { busy = false }
                        }
                    }) { Text(stringResource(R.string.txt_toc_ai_organize)) }
                    if (busy && !saving && job != null) {
                        TextButton(onClick = { job?.cancel(); message = "" }) { Text(stringResource(R.string.txt_toc_stop)) }
                    }
                    Text(stringResource(R.string.txt_toc_entry_count, entries.size), modifier = Modifier.padding(12.dp))
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (message.isNotBlank()) Text(message, style = MaterialTheme.typography.bodySmall)
                Row {
                    OutlinedTextField(value = query, onValueChange = { query = it.take(80) }, singleLine = true,
                        label = { Text(stringResource(R.string.txt_toc_search_hint)) }, modifier = Modifier.weight(1f))
                    TextButton(enabled = !busy && document != null && query.isNotBlank(), onClick = {
                        matches = document!!.search(0, document!!.lines.lastIndex, listOf(query))
                    }) { Text(stringResource(R.string.search)) }
                }
                if (matches != null) TextButton(onClick = { matches = null }) { Text(stringResource(R.string.txt_toc_back_list)) }
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(matches ?: entries, key = { it.line }) { entry ->
                        ListItem(headlineContent = { Text(entry.title) },
                            supportingContent = { Text(stringResource(R.string.txt_toc_line_number, entry.line + 1)) },
                            trailingContent = {
                                if (matches != null && entries.none { it.line == entry.line }) {
                                    TextButton(enabled = !busy, onClick = {
                                        entries = (entries + entry).sortedBy { it.line }; dirty = true
                                    }) { Text(stringResource(R.string.txt_toc_add)) }
                                }
                            }, modifier = Modifier.clickable(enabled = !busy) { editing = entry; editTitle = entry.title })
                    }
                }
            }
        }
    }
    editing?.let { entry ->
        AlertDialog(onDismissRequest = { editing = null }, title = { Text(stringResource(R.string.txt_toc_edit_entry)) },
            text = {
                Column {
                    OutlinedTextField(value = editTitle, onValueChange = { editTitle = it.take(160) }, singleLine = true,
                        label = { Text(stringResource(R.string.txt_toc_title)) })
                    Spacer(Modifier.height(12.dp))
                    Text(document?.preview(entry.line).orEmpty(), maxLines = 12, style = MaterialTheme.typography.bodySmall)
                }
            }, confirmButton = {
                TextButton(enabled = editTitle.isNotBlank(), onClick = {
                    entries = (entries.filterNot { it.line == entry.line } + entry.copy(title = editTitle.trim())).sortedBy { it.line }
                    dirty = true; editing = null
                }) { Text(stringResource(R.string.save)) }
            }, dismissButton = {
                TextButton(onClick = { entries = entries.filterNot { it.line == entry.line }; dirty = true; editing = null }) {
                    Text(stringResource(R.string.delete))
                }
            })
    }
    if (askDiscard) AlertDialog(onDismissRequest = { askDiscard = false },
        text = { Text(stringResource(R.string.txt_toc_discard)) },
        confirmButton = { TextButton(onClick = { job?.cancel(); onDismiss() }) { Text(stringResource(R.string.txt_toc_exit)) } },
        dismissButton = { TextButton(onClick = { askDiscard = false }) { Text(stringResource(R.string.cancel)) } })
}
