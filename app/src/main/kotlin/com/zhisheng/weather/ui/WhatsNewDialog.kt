package com.zhisheng.weather.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import com.zhisheng.weather.i18n.LocalAppLanguage
import com.zhisheng.weather.i18n.uiText
import com.zhisheng.weather.R
import com.zhisheng.weather.ui.components.PhosphorIcon
import com.zhisheng.weather.ui.theme.LocalZhishengPalette
import com.zhisheng.weather.ui.theme.isPhosphorVista

internal const val WhatsNewVersion = "0.1.7"
internal const val WhatsNewVersionRange = "0.1.6 → 0.1.7"
internal const val WhatsNewEdition = "0.1.7-formal-3"
internal const val WhatsNewPreferenceFile = "zhisheng_whats_new"
internal const val WhatsNewSeenKey = "last_seen_version"

internal fun releaseNotesPending(lastSeenEdition: String?): Boolean = lastSeenEdition != WhatsNewEdition

@Composable
fun WhatsNewDialog(onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        HighRefreshDialogContent()
        WhatsNewDialogContent(onClose)
    }
}

@Composable
internal fun WhatsNewDialogContent(
    onClose: () -> Unit,
    initialHighlight: ReleaseHighlight = ReleaseHighlight.GLOW,
    initiallyExpanded: Boolean = false,
    animate: Boolean = true,
) {
    val p = LocalZhishengPalette.current
    val shape = RoundedCornerShape(if (isPhosphorVista) 26.dp else 12.dp)
    val scroll = rememberScrollState()
    var expanded by rememberSaveable { mutableStateOf(initiallyExpanded) }
    var highlight by rememberSaveable { mutableStateOf(initialHighlight) }
    val scope = rememberCoroutineScope()
    val closeLabel = uiText("关闭更新说明", LocalAppLanguage.current)
    fun select(item: ReleaseHighlight) {
        if (item == highlight) return
        highlight = item
        expanded = false
        scope.launch { scroll.scrollTo(0) }
    }
    Box(Modifier.fillMaxSize()) {
        // A sibling behind the sheet only receives taps outside its bounds.
        Spacer(Modifier.matchParentSize().pointerInput(onClose) { detectTapGestures { onClose() } })
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 14.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center) {
            val short = maxHeight < 420.dp
            val wide = short && maxWidth >= 440.dp && LocalDensity.current.fontScale <= 1.5f
            val gutter = if (short) 16.dp else 20.dp
            Column(Modifier.widthIn(max = 520.dp).fillMaxWidth().heightIn(max = maxHeight)
                .clip(shape).background(p.surface).border(1.dp, p.cardBorder, shape)
                .pointerInput(Unit) { detectTapGestures { } }) {
                Column(Modifier.weight(1f, fill = false).verticalScroll(scroll)) {
                    Row(Modifier.fillMaxWidth().padding(start = gutter, end = 8.dp, top = if (short) 4.dp else 10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        if (wide) Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) { GuideHeading(); VersionRange() }
                        else Column(Modifier.weight(1f).padding(vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)) { VersionRange(); GuideHeading() }
                        Box(Modifier.size(48.dp).clip(RoundedCornerShape(24.dp)).clickable(role = Role.Button, onClick = onClose),
                            contentAlignment = Alignment.Center) {
                            PhosphorIcon(R.drawable.ph_x, closeLabel, Modifier.size(20.dp), p.textSecondary)
                        }
                    }
                    ReleaseNotesShowcase(animate = animate, highlight = highlight, onHighlightChange = ::select, wideLayout = wide)
                    HorizontalDivider(Modifier.padding(horizontal = gutter), color = p.cardBorder)
                    Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { expanded = !expanded }
                        .heightIn(min = 50.dp).padding(horizontal = gutter, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(if (expanded) "收起完整说明" else "查看完整更新", Modifier.weight(1f),
                            color = p.textSecondary, fontSize = 14.sp, lineHeight = 21.sp)
                        PhosphorIcon(R.drawable.ph_arrow_right, null,
                            Modifier.size(16.dp).rotate(if (expanded) -90f else 90f), p.textSecondary)
                    }
                    if (expanded) Column(Modifier.padding(start = gutter, end = gutter, bottom = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp)) {
                        WhatsNewSections.forEach { section ->
                            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                Text(section.title, color = p.text, fontSize = 18.sp, lineHeight = 26.sp,
                                    fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
                                section.notes.forEach { note ->
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(note.title, color = p.text, fontSize = 14.sp, lineHeight = 21.sp,
                                            fontWeight = FontWeight.Medium)
                                        Text(note.detail, color = p.textSecondary, fontSize = 14.sp, lineHeight = 22.sp)
                                    }
                                }
                            }
                        }
                    }
                }
                HorizontalDivider(color = p.cardBorder)
                val next = ReleaseHighlight.entries.getOrNull(highlight.ordinal + 1)
                Button(onClick = { if (next == null) onClose() else select(next) }, modifier = Modifier.fillMaxWidth()
                    .padding(horizontal = gutter, vertical = if (short) 6.dp else 12.dp).heightIn(min = 48.dp),
                    shape = RoundedCornerShape(if (isPhosphorVista) 15.dp else 6.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = p.text, contentColor = p.surface)) {
                    Text(if (next == null) "知道了" else "下一个", color = p.surface, fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
private fun GuideHeading() {
    Text("更新说明", color = LocalZhishengPalette.current.text, fontSize = 26.sp, lineHeight = 36.sp,
        fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
}

@Composable
private fun VersionRange() {
    Text(WhatsNewVersionRange, color = LocalZhishengPalette.current.textSecondary, fontFamily = FontFamily.Monospace,
        fontSize = 12.sp, lineHeight = 17.sp)
}
