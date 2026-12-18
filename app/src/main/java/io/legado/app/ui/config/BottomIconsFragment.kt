package io.legado.app.ui.config

import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.lifecycleScope
import io.legado.app.R
import io.legado.app.base.BaseFragment
import io.legado.app.help.config.AppConfig
import io.legado.app.help.config.BottomIconStore
import io.legado.app.help.config.ReadBottomTool
import io.legado.app.ui.design.components.compose.NgCompactSettingsDivider
import io.legado.app.ui.design.components.compose.NgCompactSettingsGroup
import io.legado.app.ui.design.components.compose.NgCompactSettingsItem
import io.legado.app.ui.design.components.compose.NgEditorAlert
import io.legado.app.ui.design.components.compose.NgFloatingTabBar
import io.legado.app.ui.design.components.compose.NgFloatingTabSpec
import io.legado.app.ui.design.components.compose.NgSettingsSectionLabel
import io.legado.app.ui.design.theme.NgAppTheme
import kotlinx.coroutines.*

class BottomIconsFragment : BaseFragment(R.layout.fragment_cover_config) {
    private val store = BottomIconStore
    private var slot by mutableStateOf("")
    private var night by mutableStateOf(AppConfig.isNightTheme)
    private var revision by mutableIntStateOf(0)
    private var busy by mutableStateOf(false)
    private val pick = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val target = slot
        if (uri != null && target.isNotEmpty()) runEdit { store.replace(it, target, uri); "图标已更新" }
    }
    private val importPack = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runEdit { "已导入 ${store.create(it, "", uri, night)} 个图标" }
    }
    private val exportPack = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) runEdit { store.export(it, uri); "已导出图标包" }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        slot = savedInstanceState?.getString("slot").orEmpty()
        night = savedInstanceState?.getBoolean("night") ?: night
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("slot", slot)
        outState.putBoolean("night", night)
        super.onSaveInstanceState(outState)
    }

    private fun runEdit(block: (android.content.Context) -> String) {
        if (busy) return
        val app = requireContext().applicationContext
        busy = true
        lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) { block(app) }
                revision++
                Toast.makeText(app, result, Toast.LENGTH_SHORT).show()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(app, e.localizedMessage ?: "操作失败", Toast.LENGTH_LONG).show()
            } finally { busy = false }
        }
    }

    override fun onFragmentCreated(view: View, savedInstanceState: Bundle?) {
        val initial = requireActivity().intent.getIntExtra("iconPage", 0).coerceIn(0, 2)
        (view as ComposeView).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent { NgAppTheme { IconSettings(initial) } }
        }
    }

    override fun onResume() {
        super.onResume()
        (activity as? ConfigActivity)?.setTitle("底栏图标")
    }

    @Composable
    private fun IconSettings(initial: Int) {
        val ctx = requireContext()
        var page by rememberSaveable { mutableIntStateOf(initial) }
        var name by rememberSaveable { mutableStateOf<String?>(null) }
        var deleting by remember { mutableStateOf<String?>(null) }
        val packs = remember(revision) { store.packs(ctx) }
        val active = remember(revision) { store.active(ctx) }
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            NgFloatingTabBar(
                items = listOf("首页", "阅读页", "图标包").map { NgFloatingTabSpec(text = it) },
                selectedIndex = page, onTabSelected = { page = it },
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp), enabled = !busy
            )
            key(page) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 24.dp)) {
                    NgFloatingTabBar(
                        items = listOf("日间", "夜间").map { NgFloatingTabSpec(text = it) },
                        selectedIndex = if (night) 1 else 0, onTabSelected = { night = it == 1 },
                        modifier = Modifier.fillMaxWidth(), enabled = !busy
                    )
                    Spacer(Modifier.height(16.dp))
                    NgSettingsSectionLabel("当前图标包 · " + packs[active].orEmpty())
                    if (page == 2) {
                        NgCompactSettingsGroup {
                            packs.entries.forEachIndexed { i, (id, title) ->
                                if (i > 0) NgCompactSettingsDivider()
                                Row(Modifier.fillMaxWidth().clickable(enabled = !busy) {
                                    store.select(ctx, id)
                                    revision++
                                }.padding(horizontal = 16.dp).heightIn(min = 56.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Text(title, Modifier.weight(1f))
                                    if (active == id) Text("使用中", color = MaterialTheme.colorScheme.primary)
                                    if (id != "default") TextButton(enabled = !busy, onClick = { deleting = id }) { Text("删除") }
                                }
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        NgCompactSettingsGroup {
                            NgCompactSettingsItem(title = "新建图标包", summary = "从当前主题的默认图标开始", onClick = { if (!busy) name = "" })
                            NgCompactSettingsDivider()
                            NgCompactSettingsItem(title = "导入图标包", summary = "NG ZIP 保留日夜两套。Archive / RED 导入到所选时段", onClick = {
                                if (!busy) importPack.launch(arrayOf("*/*"))
                            })
                            NgCompactSettingsDivider()
                            NgCompactSettingsItem(title = "导出当前图标包", summary = "包含首页与阅读页的自定义图标", onClick = {
                                if (!busy) exportPack.launch("NG-icons.zip")
                            })
                        }
                    } else {
                        Text(if (page == 0) "点图标替换。未单独设置选中图标时沿用普通图标。" else "点图标替换。按键顺序和显示状态保持不变。",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                        NgCompactSettingsGroup {
                            if (page == 0) {
                                val labels = listOf(R.string.home_title, R.string.bookshelf, R.string.discovery, R.string.rss, R.string.my)
                                val normal = listOf(R.drawable.ic_bottom_home_e, R.drawable.ic_bottom_books_e, R.drawable.ic_bottom_explore_e, R.drawable.ic_bottom_rss_feed_e, R.drawable.ic_bottom_person_e)
                                val selected = listOf(R.drawable.ic_bottom_home_s, R.drawable.ic_bottom_books_s, R.drawable.ic_bottom_explore_s, R.drawable.ic_bottom_rss_feed_s, R.drawable.ic_bottom_person_s)
                                store.home.forEachIndexed { i, key ->
                                    if (i > 0) NgCompactSettingsDivider()
                                    IconRow(stringResource(labels[i]), listOf(key + "_normal" to normal[i], key + "_selected" to selected[i]))
                                }
                            } else {
                                ReadBottomTool.entries.forEachIndexed { i, tool ->
                                    if (i > 0) NgCompactSettingsDivider()
                                    IconRow(stringResource(tool.titleRes), listOf("read_" + tool.key to (if (tool == ReadBottomTool.CHARACTERS) R.drawable.ic_read_menu_characters else tool.iconRes)))
                                }
                            }
                        }
                    }
                }
            }
        }
        name?.let { value ->
            NgEditorAlert(onDismissRequest = { name = null }, title = { Text("新建图标包") },
                text = { OutlinedTextField(value, { name = it.take(48) }, singleLine = true, label = { Text("名称") }) },
                confirmButton = { TextButton(enabled = value.isNotBlank() && value.trim() !in packs.values, onClick = {
                    name = null
                    runEdit { store.create(it, value, null, night); "已切换图标包" }
                }) { Text("创建") } },
                dismissButton = { TextButton(onClick = { name = null }) { Text("取消") } })
        }
        deleting?.let { id ->
            NgEditorAlert(onDismissRequest = { deleting = null }, text = { Text("删除「${packs[id]}」及其中的日夜图标？") },
                confirmButton = { TextButton(onClick = {
                    deleting = null
                    runEdit { store.delete(it, id); "已删除" }
                }) { Text("删除") } },
                dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } })
        }
    }

    @Composable
    private fun IconRow(title: String, options: List<Pair<String, Int>>) {
        val ctx = requireContext()
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f))
            options.forEachIndexed { index, (key, fallback) ->
                val target = store.slot(night, key)
                val custom = remember(target, revision) { store.bitmap(ctx, target) }
                val preview = custom ?: if (index == 1) store.bitmap(ctx, store.slot(night, options.first().first)) else null
                val label = if (options.size == 1) "替换" else if (index == 0) "普通" else "选中"
                Column(Modifier.width(74.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Column(Modifier.fillMaxWidth().clickable(enabled = !busy) {
                        slot = target
                        pick.launch(arrayOf("image/*", "image/svg+xml"))
                    }.padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        if (preview == null) {
                            val tint = MaterialTheme.colorScheme.onSurface.toArgb()
                            AndroidView(factory = { android.widget.ImageView(it) }, modifier = Modifier.size(28.dp),
                                update = {
                                    it.setImageResource(fallback)
                                    it.contentDescription = title + label
                                    it.setColorFilter(tint)
                                })
                        }
                        else Image(preview.asImageBitmap(), title + label, Modifier.size(28.dp))
                        Text(label, style = MaterialTheme.typography.labelSmall)
                    }
                    if (custom != null) TextButton(enabled = !busy, onClick = {
                        runEdit { store.replace(it, target, null); "已恢复" }
                    }) { Text("恢复") }
                }
            }
        }
    }
}
