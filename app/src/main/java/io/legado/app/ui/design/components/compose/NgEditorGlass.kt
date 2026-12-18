package io.legado.app.ui.design.components.compose

import android.os.Build
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import io.legado.app.R
import io.legado.app.help.config.NgVisualSystem
import io.legado.app.ui.design.components.view.NgViewLiquidGlassBackdropView
import io.legado.app.ui.design.theme.NgTheme
import io.legado.app.ui.design.theme.findActivity

/** Sample a sibling backdrop in settings, or the underlying activity in a separate window. */
@Composable
internal fun NgEditorGlass(
    modifier: Modifier = Modifier,
    radius: Dp = NgTheme.shapes.dialogDp.dp,
    content: @Composable () -> Unit,
) {
    val root = LocalView.current.rootView
    val activityRoot = LocalContext.current.findActivity()?.window?.decorView
    val source = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || NgTheme.snapshot.isEInk) null
        else if (activityRoot != null && activityRoot !== root)
            activityRoot.findViewById<View>(R.id.read_view) ?: activityRoot.findViewById<View>(android.R.id.content)
        else root.findViewById<View>(R.id.ng_liquid_glass_backdrop_source)
    val colors = MaterialTheme.colorScheme
    Box(modifier.clip(RoundedCornerShape(radius))) {
        if (source != null) {
            AndroidView(
                factory = { NgViewLiquidGlassBackdropView(it) },
                modifier = Modifier.matchParentSize(),
                update = { view ->
                    with(view.renderer) {
                        sourceView = source
                        role = NgMaterialRole.OVERLAY
                        visualSystemOverride = NgVisualSystem.LIQUID_GLASS
                        specOverride = NgLiquidGlassDefaults.spec(role).copy(blurRadius = 16.dp)
                        cornerRadiusPx = radius.value * view.resources.displayMetrics.density
                    }
                },
            )
        }
        val alpha = when {
            NgTheme.snapshot.isEInk -> 1f
            source == null -> 0.78f
            else -> 0.24f
        }
        Box(Modifier.matchParentSize().background(colors.surface.copy(alpha = alpha)))
        CompositionLocalProvider(LocalContentColor provides colors.onSurface) { content() }
    }
}

@Composable
internal fun NgEditorAlert(
    onDismissRequest: () -> Unit,
    title: (@Composable () -> Unit)? = null,
    text: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
) {
    Dialog(onDismissRequest = onDismissRequest) {
        NgEditorGlass(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (title != null) ProvideTextStyle(MaterialTheme.typography.titleLarge) { title() }
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) { text() }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    dismissButton?.invoke()
                    confirmButton()
                }
            }
        }
    }
}
