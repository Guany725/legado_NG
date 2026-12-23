package io.legado.app.ui.config

import android.os.Bundle
import androidx.activity.result.PickVisualMediaRequest
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import android.view.View
import android.widget.ImageView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import com.bumptech.glide.Glide
import io.legado.app.ui.design.components.compose.NgEditorGlass
import io.legado.app.ui.design.components.compose.NgEditorAlert
import io.legado.app.R
import io.legado.app.base.BaseFragment
import io.legado.app.constant.EventBus
import io.legado.app.help.config.NgCoverAlbum
import io.legado.app.help.config.NgCoverAlbumArchive
import io.legado.app.help.config.NgCoverAlbumStore
import io.legado.app.help.config.NgThemeLibraryStore
import io.legado.app.model.BookCover
import io.legado.app.ui.design.theme.NgAppTheme
import io.legado.app.utils.postEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class CoverAlbumManagerFragment : BaseFragment(R.layout.fragment_cover_config), ConfigBackHandler {
    private var selectedId by mutableStateOf<String?>(null)
    private var dark by mutableStateOf(false)
    private var optimize by mutableStateOf(true)
    private var busy by mutableStateOf(false)
    private var notice by mutableStateOf<String?>(null)
    private var pendingId: String? = null
    private var pendingDark = false

    private val importPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runOperation {
            val id = NgCoverAlbumArchive.importAlbum(requireContext(), uri)
            withContext(Dispatchers.Main) { selectedId = id }
        }
    }
    private val imagesPicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { addSelection(it) }
    private val photoPicker = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { addSelection(it) }

    private fun addSelection(selection: List<android.net.Uri>) {
        val id = pendingId ?: return
        val night = pendingDark
        val compress = optimize
        val context = requireContext().applicationContext
        val images = selection.distinct()
        if (images.isNotEmpty()) runOperation(success = "已添加 ${images.size} 张图片") {
            NgCoverAlbumArchive.addImages(context, id, night, images, compress)
        }
    }

    private val exportPicker = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val id = pendingId
        if (uri != null && id != null) runOperation { NgCoverAlbumArchive.exportAlbum(requireContext(), id, uri) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        savedInstanceState?.let {
            selectedId = it.getString("album")
            dark = it.getBoolean("dark")
            optimize = it.getBoolean("optimize", true)
            pendingId = it.getString("pendingAlbum")
            pendingDark = it.getBoolean("pendingDark")
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("album", selectedId)
        outState.putBoolean("dark", dark)
        outState.putBoolean("optimize", optimize)
        outState.putString("pendingAlbum", pendingId)
        outState.putBoolean("pendingDark", pendingDark)
    }

    override fun onFragmentCreated(view: View, savedInstanceState: Bundle?) {
        activity?.setTitle(R.string.album_manager_title)
        (view as ComposeView).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent { NgAppTheme { this@CoverAlbumManagerFragment.AlbumManagerContent() } }
        }
    }

    override fun onResume() {
        super.onResume()
        activity?.setTitle(R.string.album_manager_title)
    }

    override fun onConfigBackPressed(): Boolean {
        if (busy) return true
        if (selectedId != null) { selectedId = null; return true }
        return false
    }

    private fun runOperation(success: String? = null, block: suspend () -> Unit) {
        if (busy) return
        busy = true
        // Keep an operation alive when only the Fragment's view is recreated.
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) { block() }
                BookCover.upDefaultCover()
                postEvent(EventBus.BOOKSHELF_REFRESH, "")
                notice = success ?: getString(R.string.album_operation_complete)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                notice = error.localizedMessage ?: error.javaClass.simpleName
            } finally { busy = false }
        }
    }

    @Composable
    private fun AlbumManagerContent() {
        val library by NgCoverAlbumStore.observe(requireContext()).collectAsState()
        val album = library.albums.find { it.id == selectedId }
        var editName by remember { mutableStateOf<String?>(null) }
        var editingId by remember { mutableStateOf<String?>(null) }
        var confirm by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
        var preview by remember { mutableStateOf<String?>(null) }
        val ctx = requireContext().applicationContext
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            val colors = MaterialTheme.colorScheme
            key(album?.id) {
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(vertical = 12.dp)) {
                    if (album == null) {
                        item {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                TextButton(modifier = Modifier.weight(1f), enabled = !busy, onClick = { editingId = null; editName = "" }) { Text(stringResource(R.string.album_create)) }
                                TextButton(modifier = Modifier.weight(1f), enabled = !busy,
                                    onClick = { importPicker.launch(arrayOf("application/zip", "application/octet-stream")) }) { Text(stringResource(R.string.album_import)) }
                            }
                            Text(stringResource(R.string.album_manager_hint), style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant, modifier = Modifier.padding(vertical = 12.dp))
                            if (library.albums.isEmpty()) Text(stringResource(R.string.fork_cover_album_empty), modifier = Modifier.padding(vertical = 24.dp))
                        }
                        items(library.albums, key = { it.id }) { entry ->
                            val active = library.selectedAlbumId == entry.id
                            val cover = entry.lightImages.firstOrNull() ?: entry.darkImages.firstOrNull()
                            NgEditorGlass(modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).clickable(enabled = !busy) { selectedId = entry.id }) {
                                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                    val thumb = Modifier.size(52.dp, 72.dp).clip(MaterialTheme.shapes.small)
                                    if (cover != null) AlbumImage(cover, thumb, true)
                                    else Box(thumb, contentAlignment = Alignment.Center) { Text("＋", color = colors.primary) }
                                    Column(Modifier.weight(1f)) {
                                        Text(entry.name, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                                        Spacer(Modifier.height(4.dp))
                                        Text(stringResource(R.string.ng_cover_album_count, entry.lightImages.size, entry.darkImages.size),
                                            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                    }
                                    if (active) Text(stringResource(R.string.album_in_use), style = MaterialTheme.typography.labelMedium, color = colors.primary)
                                }
                            }
                        }
                    } else {
                        val paths = if (dark) album.darkImages else album.lightImages
                        item {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton(enabled = !busy, onClick = { selectedId = null }) { Text(stringResource(R.string.album_back)) }
                                Text(album.name, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, maxLines = 2)
                            }
                            NgEditorGlass(Modifier.fillMaxWidth()) {
                                Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        TextButton(enabled = !busy, onClick = { runOperation { NgCoverAlbumStore.select(ctx, album.id) } }) { Text(stringResource(R.string.album_use)) }
                                        TextButton(enabled = !busy, onClick = { editingId = album.id; editName = album.name }) { Text(stringResource(R.string.fork_cover_album_rename)) }
                                        TextButton(enabled = !busy, onClick = { pendingId = album.id; exportPicker.launch("cover-album-${System.currentTimeMillis()}.zip") }) { Text(stringResource(R.string.album_export)) }
                                    }
                                    HorizontalDivider()
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        listOf(false, true).forEach { night ->
                                            val count = if (night) album.darkImages.size else album.lightImages.size
                                            FilterChip(selected = dark == night,
                                                colors = FilterChipDefaults.filterChipColors(
                                                    selectedContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                                                    selectedLabelColor = colors.primary),
                                                leadingIcon = if (dark == night) ({ Text("✓") }) else null, enabled = !busy, onClick = { dark = night },
                                                modifier = Modifier.weight(1f), label = { Text(stringResource(if (night) R.string.night else R.string.day) + " · $count") })
                                        }
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(stringResource(R.string.album_optimize), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                        Switch(checked = optimize, enabled = !busy, onCheckedChange = { optimize = it })
                                    }
                                }
                            }
                            TextButton(enabled = !busy && paths.isNotEmpty(), onClick = {
                            val fromDark = dark
                            confirm = getString(R.string.album_copy_confirm) to { runOperation { NgCoverAlbumStore.copyAppearance(ctx, album.id, fromDark) } }
                        }) { Text(stringResource(R.string.album_copy_appearance)) }
                        }
                        val rows = paths.chunked(3)
                        items(rows) { row ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                row.forEach { path ->
                                    AlbumImage(path, Modifier.weight(1f).aspectRatio(0.72f).clip(MaterialTheme.shapes.medium)
                                        .clickable(enabled = !busy) { preview = path }, true)
                                }
                                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    item {
                        if (paths.isEmpty()) Text(stringResource(R.string.album_no_images), modifier = Modifier.padding(vertical = 16.dp))
                        TextButton(colors = ButtonDefaults.textButtonColors(contentColor = colors.error), enabled = !busy, onClick = {
                            confirm = getString(R.string.ng_cover_album_delete_message, album.name) to {
                                runOperation { NgThemeLibraryStore.detachCoverAlbum(ctx, album.id); NgCoverAlbumStore.remove(ctx, album.id) }
                            }
                        }) { Text(stringResource(R.string.album_delete)) }
                    }
                    }
                }
            }
            if (album != null) {
                HorizontalDivider()
                Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextButton(enabled = !busy, onClick = {
                        pendingId = album.id
                        pendingDark = dark
                        imagesPicker.launch(arrayOf("image/*"))
                    }) { Text("从文件添加") }
                    TextButton(enabled = !busy, modifier = Modifier.weight(1f), onClick = {
                        pendingId = album.id
                        pendingDark = dark
                        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }) { Text("＋ 批量添加") }
                }
            }
        }
        editName?.let { value ->
            NgEditorAlert(onDismissRequest = { editName = null },
                title = { Text(stringResource(R.string.album_name)) },
                text = { OutlinedTextField(value = value, onValueChange = { if (it.length <= 120) editName = it }, singleLine = true) },
                confirmButton = { TextButton(enabled = value.isNotBlank(), onClick = {
                    val id = editingId; editName = null
                    runOperation {
                        if (id != null) NgCoverAlbumStore.rename(ctx, id, value)
                        else { val created = NgCoverAlbumStore.create(ctx, value); withContext(Dispatchers.Main) { selectedId = created } }
                    }
                }) { Text(stringResource(R.string.ok)) } },
                dismissButton = { TextButton(onClick = { editName = null }) { Text(stringResource(R.string.cancel)) } },
            )
        }
        confirm?.let { (message, action) ->
            NgEditorAlert(onDismissRequest = { confirm = null }, text = { Text(message) },
                confirmButton = { TextButton(onClick = { confirm = null; action() }) { Text(stringResource(R.string.ok)) } },
                dismissButton = { TextButton(onClick = { confirm = null }) { Text(stringResource(R.string.cancel)) } })
        }
        preview?.let { path ->
            NgEditorAlert(onDismissRequest = { preview = null },
                dismissButton = {
                    if (album != null) TextButton(onClick = {
                        preview = null
                        val fromDark = dark
                        confirm = getString(R.string.album_delete_image_confirm) to {
                            runOperation { NgCoverAlbumStore.removeImage(ctx, album.id, fromDark, path) }
                        }
                    }) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
                }, text = { AlbumImage(path, Modifier.fillMaxWidth().height(420.dp)) },
                confirmButton = { TextButton(onClick = { preview = null }) { Text(stringResource(R.string.ok)) } })
        }
        notice?.let { message ->
            NgEditorAlert(onDismissRequest = { notice = null }, text = { Text(message) },
                confirmButton = { TextButton(onClick = { notice = null }) { Text(stringResource(R.string.ok)) } })
        }
    }
}

@Composable
private fun AlbumImage(path: String, modifier: Modifier, crop: Boolean = false) {
    val description = stringResource(R.string.album_preview)
    AndroidView(
        factory = { context -> ImageView(context).apply { scaleType = if (crop) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_CENTER } },
        modifier = modifier,
        update = { view -> view.contentDescription = description; Glide.with(view).load(File(path)).into(view) },
        onRelease = { view -> Glide.with(view).clear(view) },
    )
}
