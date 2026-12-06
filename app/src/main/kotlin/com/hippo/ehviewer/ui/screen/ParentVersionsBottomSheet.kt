package com.hippo.ehviewer.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.ehviewer.core.i18n.R
import com.ehviewer.core.model.GalleryDetail
import com.ehviewer.core.ui.component.CrystalCard
import com.ehviewer.core.util.withIOContext
import com.hippo.ehviewer.client.EhEngine
import com.hippo.ehviewer.client.EhUrl
import com.hippo.ehviewer.client.EhUtils
import com.hippo.ehviewer.client.parser.GalleryDetailUrlParser
import com.hippo.ehviewer.download.DownloadManager
import com.hippo.ehviewer.ui.main.requestOf
import com.hippo.ehviewer.util.displayString
import moe.tarsin.coroutines.runSuspendCatching

internal const val MAX_PARENT_CHAIN_DEPTH = 12

/**
 * 历史旧版本画廊链中的单代节点。
 */
internal data class ParentVersionEntry(
    val generation: Int,
    val detail: GalleryDetail,
)

/**
 * 历史旧版本链拉取结果：即使中途失败，也保留已成功解析出的前序版本。
 */
internal data class ParentChainFetchOutcome(
    val completedCount: Int,
    val error: Throwable? = null,
)

/**
 * 沿 [initialParentUrl] 逐代回溯所有旧版本画廊，带防环与深度上限保护，
 * 每拉取到一代即通过 [onEntry] 流式回调以尽快呈现缩略图与标题。
 */
internal suspend fun collectParentGalleryChain(
    rootGid: Long,
    initialParentUrl: String?,
    maxDepth: Int = MAX_PARENT_CHAIN_DEPTH,
    parseParent: (String?) -> GalleryDetailUrlParser.Result? = {
        GalleryDetailUrlParser.parse(it, strict = false)
    },
    fetchDetail: suspend (gid: Long, token: String) -> GalleryDetail,
    onEntry: (ParentVersionEntry) -> Unit,
): ParentChainFetchOutcome {
    val visited = hashSetOf(rootGid)
    var nextTarget = parseParent(initialParentUrl)
    var count = 0
    while (nextTarget != null && count < maxDepth) {
        val (gid, token) = nextTarget
        if (!visited.add(gid)) break
        val result = runSuspendCatching { fetchDetail(gid, token) }
        val detail = result.getOrElse { throwable ->
            return ParentChainFetchOutcome(completedCount = count, error = throwable)
        }
        count++
        onEntry(ParentVersionEntry(generation = count, detail = detail))
        nextTarget = parseParent(detail.parent)
    }
    return ParentChainFetchOutcome(completedCount = count, error = null)
}

/**
 * 详情页「旧版本」居中悬浮小长方形浮层：
 * 以紧凑圆角卡片叠在当前详情页中央（约占屏高 45%，四周留白不完全遮蔽当前页），
 * 纵向紧凑展示整条父画廊版本链与缩略图，点空白处或关闭按钮即退回。
 */
@Composable
internal fun ParentVersionsFloatingCard(
    rootGid: Long,
    initialParentUrl: String?,
    directParent: GalleryDetailUrlParser.Result,
    onDismiss: () -> Unit,
    onSelectGallery: (gid: Long, token: String) -> Unit,
) {
    val entries = remember(rootGid, initialParentUrl) { mutableStateListOf<ParentVersionEntry>() }
    var loading by remember(rootGid, initialParentUrl) { mutableStateOf(true) }
    var errorMessage by remember(rootGid, initialParentUrl) { mutableStateOf<String?>(null) }
    var retrySignal by remember(rootGid, initialParentUrl) { mutableIntStateOf(0) }

    LaunchedEffect(rootGid, initialParentUrl, retrySignal) {
        entries.clear()
        loading = true
        errorMessage = null
        val outcome = collectParentGalleryChain(
            rootGid = rootGid,
            initialParentUrl = initialParentUrl,
            fetchDetail = { gid, token ->
                detailCache[gid] ?: withIOContext {
                    EhEngine.getGalleryDetail(EhUrl.getGalleryDetailUrl(gid, token))
                }.also { detailCache[it.gid] = it }
            },
            onEntry = { entry ->
                entries.add(entry)
            },
        )
        loading = false
        errorMessage = outcome.error?.displayString()
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 6.dp,
        shadowElevation = 8.dp,
        modifier = Modifier
            .fillMaxWidth(0.88f)
            .widthIn(max = 420.dp)
            .heightIn(min = 160.dp, max = 380.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, top = 8.dp, end = 6.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(id = R.string.parent_versions_sheet_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                if (entries.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            text = "${entries.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(id = android.R.string.cancel),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                contentPadding = PaddingValues(start = 12.dp, top = 4.dp, end = 12.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(entries, key = { it.detail.gid }) { entry ->
                    ParentVersionCard(
                        entry = entry,
                        onClick = { onSelectGallery(entry.detail.gid, entry.detail.token) },
                    )
                }
                if (loading) {
                    item(key = "loading-more") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 10.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(id = R.string.parent_versions_loading_more),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                if (errorMessage != null) {
                    item(key = "load-error") {
                        CrystalCard(
                            onClick = {
                                if (entries.isEmpty()) {
                                    onSelectGallery(directParent.gid, directParent.token)
                                } else {
                                    retrySignal++
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(id = R.string.parent_versions_load_failed),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                    Text(
                                        text = errorMessage.orEmpty(),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                TextButton(onClick = { retrySignal++ }) {
                                    Text(text = stringResource(id = R.string.search_rec_retry))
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
private fun ParentVersionCard(
    entry: ParentVersionEntry,
    onClick: () -> Unit,
) {
    val detail = entry.detail
    val isDownloaded = remember(detail.gid) { DownloadManager.containDownloadInfo(detail.gid) }
    val generationLabel = if (entry.generation == 1) {
        stringResource(id = R.string.parent_versions_generation_direct)
    } else {
        stringResource(id = R.string.parent_versions_generation_older, entry.generation)
    }
    CrystalCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(54.dp)
                    .height(78.dp)
                    .clip(RoundedCornerShape(8.dp)),
            ) {
                AsyncImage(
                    model = requestOf(detail),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            text = generationLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                        )
                    }
                    if (detail.pages > 0) {
                        Text(
                            text = "${detail.pages}P",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (isDownloaded) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                        ) {
                            Text(
                                text = stringResource(id = R.string.download_state_downloaded),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                            )
                        }
                    }
                }
                Text(
                    text = remember(detail) { EhUtils.getSuitableTitle(detail) },
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val metaText = remember(detail.posted, detail.uploader) {
                    listOfNotNull(
                        detail.posted?.takeIf { it.isNotBlank() },
                        detail.uploader?.takeIf { it.isNotBlank() },
                    ).joinToString(" · ")
                }
                if (metaText.isNotEmpty()) {
                    Text(
                        text = metaText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
