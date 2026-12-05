package com.hippo.ehviewer.ui.main

import android.content.Context
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ehviewer.core.model.GalleryTagGroup
import com.ehviewer.core.model.PowerStatus
import com.ehviewer.core.model.TagNamespace
import com.ehviewer.core.model.VoteStatus
import com.hippo.ehviewer.Settings
import com.hippo.ehviewer.client.EhTagDatabase
import com.hippo.ehviewer.client.MyTagsStore
import com.hippo.ehviewer.client.parser.MyTagsParser
import com.hippo.ehviewer.client.parser.normalizeTagKey
import com.hippo.ehviewer.collectAsState
import com.hippo.ehviewer.ui.tools.includeFontPadding

@Composable
context(_: Context)
fun GalleryTags(
    tagGroups: List<GalleryTagGroup>,
    onTagClick: (String) -> Unit,
    onTagLongClick: (String, String, VoteStatus) -> Unit,
    modifier: Modifier = Modifier,
) {
    val showTagTranslations by Settings.showTagTranslations.collectAsState()
    val canTranslate = showTagTranslations && EhTagDatabase.translatable && EhTagDatabase.initialized
    if (showTagTranslations && EhTagDatabase.translatable && !EhTagDatabase.initialized) {
        LaunchedEffect(showTagTranslations, EhTagDatabase.initialized) {
            EhTagDatabase.ensureInitialized()
        }
    }
    val ehTags = EhTagDatabase.takeIf { canTranslate }
    fun TagNamespace.translate() = ehTags?.getTranslation(tag = value) ?: value
    fun String.translate(ns: TagNamespace) = ehTags?.getTranslation(prefix = ns.prefix, tag = this) ?: this
    val showVote by Settings.showVoteStatus.collectAsState()
    val experimentalNewUi by Settings.experimentalNewUi.collectAsState()
    val myTagRules by MyTagsStore.rulesFlow.collectAsState()
    val myTagsPage by MyTagsStore.pageFlow.collectAsState()
    val defaultTagsetColorHex = myTagsPage?.takeIf { it.tagsetEnabled }?.tagsetColorHex

    fun customHighlightArgb(fullTag: String): Int? {
        val rule = myTagRules[normalizeTagKey(fullTag)] ?: return null
        val hex = rule.colorHex ?: defaultTagsetColorHex.takeIf { rule.watched }
        return MyTagsParser.parseColorArgbOrNull(hex)
    }

    if (experimentalNewUi) {
        // 实验性 UI 下默认展开全部标签分组并移除折叠交互，进详情页一眼看全且更省高度
        Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            tagGroups.forEach { (ns, tags) ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = ns.translate(),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = " (${tags.size})",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        FlowRow(modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp)) {
                            tags.forEach { (text, power, vote) ->
                                val translation = text.translate(ns)
                                val tag = ns.value + ":" + text
                                val hapticFeedback = LocalHapticFeedback.current
                                Box {
                                    BaseRoundText(
                                        text = translation,
                                        weak = power == PowerStatus.Weak,
                                        solid = power == PowerStatus.Solid && showVote,
                                        customBgArgb = customHighlightArgb(tag),
                                        modifier = Modifier.combinedClickable(
                                            onClick = { onTagClick(tag) },
                                            onLongClick = {
                                                hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                                                onTagLongClick(tag, translation, vote)
                                            },
                                        ),
                                    )
                                    if (vote != VoteStatus.None && showVote) {
                                        Text(
                                            text = vote.display,
                                            modifier = Modifier.align(Alignment.TopEnd).padding(horizontal = 2.dp),
                                            color = MaterialTheme.colorScheme.error,
                                            style = MaterialTheme.typography.labelSmallEmphasized.copy(fontSize = 10.sp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    } else {
        Column(modifier) {
            tagGroups.forEach { (ns, tags) ->
                Row {
                    BaseRoundText(
                        text = ns.translate(),
                        isGroup = true,
                    )
                    FlowRow {
                        tags.forEach { (text, power, vote) ->
                            val translation = text.translate(ns)
                            val tag = ns.value + ":" + text
                            val hapticFeedback = LocalHapticFeedback.current
                            Box {
                                BaseRoundText(
                                    text = translation,
                                    weak = power == PowerStatus.Weak,
                                    solid = power == PowerStatus.Solid && showVote,
                                    customBgArgb = customHighlightArgb(tag),
                                    modifier = Modifier.combinedClickable(
                                        onClick = { onTagClick(tag) },
                                        onLongClick = {
                                            hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                                            onTagLongClick(tag, translation, vote)
                                        },
                                    ),
                                )
                                if (vote != VoteStatus.None && showVote) {
                                    Text(
                                        text = vote.display,
                                        modifier = Modifier.align(Alignment.TopEnd).padding(horizontal = 2.dp),
                                        color = MaterialTheme.colorScheme.error,
                                        style = MaterialTheme.typography.labelSmallEmphasized.copy(fontSize = 10.sp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BaseRoundText(
    text: String,
    modifier: Modifier = Modifier,
    weak: Boolean = false,
    solid: Boolean = false,
    isGroup: Boolean = false,
    customBgArgb: Int? = null,
) {
    val bgColor = when {
        customBgArgb != null -> Color(customBgArgb)
        isGroup -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.tertiaryContainer
    }
    val contentColor = customBgArgb?.let { Color(MyTagsParser.contrastTextArgb(it)) } ?: LocalContentColor.current
    Surface(
        modifier = Modifier.padding(4.dp),
        color = bgColor,
        shape = GalleryTagCorner,
    ) {
        Text(
            text = text,
            modifier = modifier.padding(horizontal = 12.dp, vertical = 4.dp).width(IntrinsicSize.Max),
            color = contentColor.let { if (weak) it.copy(0.5F) else it },
            style = MaterialTheme.typography.labelLarge.includeFontPadding,
            textDecoration = if (solid) TextDecoration.Underline else null,
        )
    }
}

private val GalleryTagCorner = RoundedCornerShape(64.dp)
