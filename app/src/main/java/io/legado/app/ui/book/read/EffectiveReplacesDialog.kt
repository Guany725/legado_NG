package io.legado.app.ui.book.read

import android.content.DialogInterface
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.rememberCoroutineScope
import io.legado.app.ui.design.components.compose.NgFloatingTabBar
import io.legado.app.ui.design.components.compose.NgFloatingTabSpec
import androidx.lifecycle.lifecycleScope
import io.legado.app.help.book.ContentProcessor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.activityViewModels
import io.legado.app.R
import io.legado.app.constant.AppLog
import io.legado.app.data.appDb
import io.legado.app.data.entities.ReplaceRule
import io.legado.app.help.config.AppConfig
import io.legado.app.model.ReadBook
import io.legado.app.ui.book.read.config.ReadConfigDialogSurface
import io.legado.app.ui.book.read.config.ReadConfigDialogTitle
import io.legado.app.ui.design.theme.NgAppTheme
import io.legado.app.ui.design.theme.NgTheme
import io.legado.app.ui.replace.edit.ReplaceRuleEditDialog
import io.legado.app.ui.widget.dialog.applyNgDialogWindow
import io.legado.app.utils.setLayout
import io.legado.app.utils.showDialogFragment

/**
 * 起效的替换规则
 */
class EffectiveReplacesDialog : DialogFragment(), ReplaceRuleEditDialog.Callback {

    private val viewModel by activityViewModels<ReadBookViewModel>()
    private var effectiveItems by mutableStateOf(emptyList<EffectiveReplaceItem>(), androidx.compose.runtime.neverEqualPolicy())
    private var loadJob: kotlinx.coroutines.Job? = null
    private var targetUrl: String? = null
    private var loading by mutableStateOf(true)
    private var enabledForBook by mutableStateOf(true)
    private var pendingOrder = false
    private var showChineseConverterSelector by mutableStateOf(false)
    private var isEdit = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            setStyle(STYLE_NO_TITLE, 0)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = ComposeView(requireContext()).apply {
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        targetUrl = ReadBook.book?.bookUrl
        refreshItems()
        val snapshot = ReadDrawerStyle.themeSnapshot(requireContext())
        val chineseModes = resources.getStringArray(R.array.chinese_mode).toList()
        (view as ComposeView).setContent {
            NgAppTheme(snapshot = snapshot, updateSystemBars = false) {
                EffectiveReplacesPanel(
                    title = getString(R.string.effective_replaces),
                    emptyLabel = if (loading) "正在读取规则…" else getString(R.string.no_effective_replace_rules),
                    enabledForBook = enabledForBook,
                    onMove = ::moveRule,
                    onDrop = ::saveOrder,
                    disableLabel = getString(R.string.replace_rule_disable),
                    items = effectiveItems,
                    onItemClick = ::onItemClick,
                    onRemove = ::removeItem,
                )
                if (showChineseConverterSelector) {
                    ChineseConverterSelector(
                        title = getString(R.string.chinese_converter),
                        options = chineseModes,
                        selectedIndex = AppConfig.chineseConverterType,
                        onDismiss = { showChineseConverterSelector = false },
                        onSelected = ::selectChineseConverter,
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        applyNgDialogWindow()
        setLayout(0.9f, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    override fun onDismiss(dialog: DialogInterface) {
        saveOrder()
        super.onDismiss(dialog)
        if (isEdit) {
            viewModel.replaceRuleChanged(targetUrl)
        }
    }

    override fun show(manager: FragmentManager, tag: String?) {
        kotlin.runCatching {
            manager.beginTransaction().remove(this).commit()
            super.show(manager, tag)
        }.onFailure {
            AppLog.put("显示对话框失败 tag:$tag", it)
        }
    }

    private fun refreshItems() {
        val book = ReadBook.book?.takeIf { it.bookUrl == targetUrl } ?: run {
            loading = false
            return
        }
        enabledForBook = book.getUseReplaceRule()
        loadJob?.cancel()
        loadJob = viewLifecycleOwner.lifecycleScope.launch {
            val rules = withContext(Dispatchers.IO) {
                ContentProcessor.get(book).apply { upReplaceRules() }.applicableRules()
            }
            effectiveItems = buildList {
                if (AppConfig.chineseConverterType > 0) {
                    add(EffectiveReplaceItem(CHINESE_CONVERTER_KEY, ReplaceRule(0, "繁简转换"), true))
                }
                rules.forEach { add(EffectiveReplaceItem("rule:${it.id}", it)) }
            }
            loading = false
        }
    }

    private fun moveRule(from: Any, to: Any) {
        val start = effectiveItems.indexOfFirst { it.key == from && !it.isChineseConverter }
        val end = effectiveItems.indexOfFirst { it.key == to && !it.isChineseConverter }
        if (start < 0 || end < 0 || start == end) return
        // Reorder only this tab's slots, preserving the other tab's execution positions.
        val dedicated = effectiveItems[start].dedicated
        val slots = effectiveItems.indices.filter {
            !effectiveItems[it].isChineseConverter && effectiveItems[it].dedicated == dedicated
        }
        if (end !in slots) return
        val group = slots.map { effectiveItems[it] }.toMutableList()
        group.add(slots.indexOf(end), group.removeAt(slots.indexOf(start)))
        effectiveItems = effectiveItems.toMutableList().apply {
            slots.forEachIndexed { index, slot -> this[slot] = group[index] }
        }
        pendingOrder = true
    }

    private fun saveOrder() {
        val url = targetUrl ?: return
        if (!pendingOrder) return
        ContentProcessor.saveOrder(url, effectiveItems.filterNot { it.isChineseConverter }.map { it.rule.id })
        pendingOrder = false
        isEdit = true
    }

    private fun onItemClick(item: EffectiveReplaceItem) {
        if (item.isChineseConverter) {
            showChineseConverterSelector = true
        } else {
            showDialogFragment(ReplaceRuleEditDialog(item.rule.id))
        }
    }

    override fun onReplaceRuleSaved() {
        isEdit = true
        refreshItems()
    }

    private fun removeItem(item: EffectiveReplaceItem) {
        isEdit = true
        effectiveItems = effectiveItems.filterNot { it.key == item.key }
        if (item.isChineseConverter) {
            AppConfig.chineseConverterType = 0
        } else {
            appDb.replaceRuleDao.update(item.rule.copy(isEnabled = false))
        }
    }

    private fun selectChineseConverter(index: Int) {
        if (AppConfig.chineseConverterType != index) {
            AppConfig.chineseConverterType = index
            refreshItems()
            isEdit = true
        }
        showChineseConverterSelector = false
    }

    private companion object {
        const val CHINESE_CONVERTER_KEY = "chinese_converter"
    }
}

private data class EffectiveReplaceItem(
    val key: String,
    val rule: ReplaceRule,
    val isChineseConverter: Boolean = false,
) {
    val dedicated: Boolean get() = !isChineseConverter && !rule.scope.isNullOrBlank()
}

@Composable
private fun EffectiveReplacesPanel(
    title: String,
    emptyLabel: String,
    disableLabel: String,
    items: List<EffectiveReplaceItem>,
    enabledForBook: Boolean,
    onMove: (Any, Any) -> Unit,
    onDrop: () -> Unit,
    onItemClick: (EffectiveReplaceItem) -> Unit,
    onRemove: (EffectiveReplaceItem) -> Unit,
) {
    val pager = rememberPagerState(initialPage = 0, pageCount = { 2 })
    val scope = rememberCoroutineScope()
    val dedicated = items.filter { it.dedicated }
    val global = items.filterNot { it.dedicated }
    val maxListHeight = (LocalConfiguration.current.screenHeightDp * 0.56f).dp
    val listHeight = (maxOf(dedicated.size, global.size).coerceIn(3, 12) * 64).dp.coerceAtMost(maxListHeight)
    ReadConfigDialogSurface(
        contentPadding = PaddingValues(
            start = 14.dp,
            top = 18.dp,
            end = 14.dp,
            bottom = 12.dp,
        ),
    ) {
        ReadConfigDialogTitle(title)
        NgFloatingTabBar(
            items = listOf(
                NgFloatingTabSpec(text = "专有 · ${dedicated.size}"),
                NgFloatingTabSpec(text = "全局 · ${global.size}"),
            ),
            selectedIndex = pager.currentPage,
            onTabSelected = { index -> scope.launch { pager.animateScrollToPage(index) } },
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        )
        Text(
            text = if (enabledForBook) "长按左侧拖动，顺序仅对本书生效"
                else "本书已关闭替换，以下规则将在开启后生效",
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            color = Color(NgTheme.colors.onSurfaceVariant), fontSize = 12.sp,
        )
        HorizontalPager(state = pager, modifier = Modifier.fillMaxWidth().height(listHeight)) { page ->
            val visible = if (page == 0) dedicated else global
            if (visible.isEmpty()) {
                Box(Modifier.fillMaxWidth().fillMaxHeight(), contentAlignment = Alignment.Center) {
                    Text(
                        text = when {
                            items.isEmpty() -> emptyLabel
                            page == 0 -> "本书暂无专有规则"
                            else -> "暂无适用于本书的全局规则"
                        },
                        color = Color(NgTheme.colors.onSurfaceVariant),
                        fontSize = 14.sp, textAlign = TextAlign.Center,
                    )
                }
                return@HorizontalPager
            }
            val listState = rememberLazyListState()
            val reorder = rememberReorderableLazyListState(listState) { from, to ->
                onMove(from.key, to.key)
            }
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp)
                    .fillMaxHeight(),
            ) {
                itemsIndexed(
                    items = visible,
                    key = { _, item -> item.key },
                ) { index, item ->
                    ReorderableItem(state = reorder, key = item.key, enabled = !item.isChineseConverter) { _ ->
                        EffectiveReplaceRow(
                            item = item,
                            handle = if (item.isChineseConverter) null else Modifier.longPressDraggableHandle(
                                onDragStopped = { onDrop() },
                            ),
                            disableLabel = disableLabel,
                            onClick = { onItemClick(item) },
                            onRemove = { onRemove(item) },
                        )
                    }
                    if (index < visible.lastIndex) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp)
                                .height(0.8.dp)
                                .background(
                                    Color(NgTheme.colors.onSurface).copy(alpha = 0.12f)
                                ),
                        )
                    }
                }
            }
        }
    }
}

private fun String.rulePreview(): String {
    val preview = take(160).replace("\r\n", "↵").replace('\n', '↵').replace('\r', '↵')
        .replace('\t', '⇥').replace('　', '□')
    val visible = if (preview.isBlank() || preview.startsWith(' ') || preview.endsWith(' '))
        preview.replace(' ', '␣') else preview
    return if (length > 160) "$visible…" else visible
}

@Composable
private fun EffectiveReplaceRow(
    item: EffectiveReplaceItem,
    handle: Modifier?,
    disableLabel: String,
    onClick: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
            if (handle != null) Icon(
                painter = painterResource(R.drawable.ic_drag_handle),
                contentDescription = "长按拖动调整顺序",
                modifier = handle.size(44.dp).padding(10.dp),
                tint = Color(NgTheme.colors.onSurfaceVariant),
            )
        }
        Column(Modifier.weight(1f)) {
            val rule = item.rule
            if (item.isChineseConverter) {
                Text(rule.name, color = Color(NgTheme.colors.onSurface), fontSize = 15.sp)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(rule.pattern.rulePreview(), modifier = Modifier.weight(1f, fill = false),
                        color = Color(NgTheme.colors.onSurface), fontSize = 15.sp,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("→", modifier = Modifier.padding(horizontal = 6.dp),
                        color = Color(NgTheme.colors.onSurfaceVariant), fontSize = 15.sp)
                    Text(if (rule.replacement.isEmpty()) "〔删除〕" else rule.replacement.rulePreview(),
                        modifier = Modifier.weight(1f, fill = false), color = Color(NgTheme.colors.primary),
                        fontSize = 15.sp, fontWeight = FontWeight.Medium,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            val label = when {
                item.isChineseConverter -> "固定在替换前执行"
                item.rule.scopeTitle && item.rule.scopeContent -> "标题和正文"
                item.rule.scopeTitle -> "标题"
                else -> "正文"
            }
            val name = rule.name.takeIf { !item.isChineseConverter && it.isNotBlank() && it != rule.pattern }
            Text(if (name == null) label else "$label · $name",
                color = Color(NgTheme.colors.onSurfaceVariant), fontSize = 12.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(
                    role = Role.Button,
                    onClickLabel = disableLabel,
                    onClick = onRemove,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_block_outline),
                contentDescription = disableLabel,
                modifier = Modifier.size(24.dp),
                tint = Color(NgTheme.colors.onSurfaceVariant),
            )
        }
    }
}

@Composable
private fun ChineseConverterSelector(
    title: String,
    options: List<String>,
    selectedIndex: Int,
    onDismiss: () -> Unit,
    onSelected: (Int) -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        ReadConfigDialogSurface(
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 16.dp),
        ) {
            Text(
                text = title,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                color = Color(NgTheme.colors.onSurface),
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
            ) {
                options.forEachIndexed { index, option ->
                    val selected = index == selectedIndex
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (selected) {
                                    Color(NgTheme.colors.primary).copy(alpha = 0.14f)
                                } else {
                                    Color.Transparent
                                }
                            )
                            .clickable(
                                role = Role.RadioButton,
                                onClick = { onSelected(index) },
                            )
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = option,
                            modifier = Modifier.weight(1f),
                            color = Color(
                                if (selected) {
                                    NgTheme.colors.secondary
                                } else {
                                    NgTheme.colors.onSurface
                                }
                            ),
                            fontSize = 15.sp,
                        )
                        if (selected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                                tint = Color(NgTheme.colors.primary),
                            )
                        }
                    }
                }
            }
        }
    }
}
