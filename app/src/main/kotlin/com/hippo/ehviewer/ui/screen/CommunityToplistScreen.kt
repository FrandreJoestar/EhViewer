package com.hippo.ehviewer.ui.screen

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ehviewer.core.i18n.R
import com.ehviewer.core.util.withIOContext
import com.google.accompanist.web.WebView
import com.google.accompanist.web.rememberWebViewState
import com.hippo.ehviewer.client.EhEngine
import com.hippo.ehviewer.client.data.ListUrlBuilder
import com.hippo.ehviewer.client.parser.CommunityToplistCategory
import com.hippo.ehviewer.client.parser.CommunityToplistResult
import com.hippo.ehviewer.client.parser.ToplistPeriod
import com.hippo.ehviewer.client.parser.buildCommunityToplistCode
import com.hippo.ehviewer.ui.Screen
import com.hippo.ehviewer.ui.main.NavigationIcon
import com.hippo.ehviewer.util.displayString
import com.hippo.ehviewer.util.setDefaultSettings
import com.ramcosta.composedestinations.annotation.Destination
import com.ramcosta.composedestinations.annotation.RootGraph
import com.ramcosta.composedestinations.navigation.DestinationsNavigator
import moe.tarsin.coroutines.runSuspendCatching
import moe.tarsin.navigate

/**
 * 原站社区排行榜页：补全画廊榜之外的「上传者榜 / 标签贡献榜 / H@H 榜」，
 * 支持 4 档时间范围切换，点击上传者榜条目可直接浏览该上传者的全部画廊。
 */
@Destination<RootGraph>
@Composable
fun AnimatedVisibilityScope.CommunityToplistScreen(
    navigator: DestinationsNavigator,
) = Screen(navigator) {
    var categoryIndex by rememberSaveable { mutableIntStateOf(0) }
    var periodIndex by rememberSaveable { mutableIntStateOf(0) }
    var page by rememberSaveable { mutableIntStateOf(0) }
    var useWebView by rememberSaveable { mutableStateOf(false) }
    var reloadTick by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<CommunityToplistResult?>(null) }

    val categories = CommunityToplistCategory.entries
    val periods = ToplistPeriod.entries
    val activeCategory = categories[categoryIndex.coerceIn(0, categories.lastIndex)]
    val activePeriod = periods[periodIndex.coerceIn(0, periods.lastIndex)]
    val tlCode = buildCommunityToplistCode(activeCategory, activePeriod)
    val webUrl = "https://e-hentai.org/toplist.php?tl=$tlCode" + if (page > 0) "&p=$page" else ""

    val switchWebTip = stringResource(R.string.uconfig_switch_web)
    val switchNativeTip = stringResource(R.string.uconfig_switch_native)

    LaunchedEffect(tlCode, page, useWebView, reloadTick) {
        if (useWebView) return@LaunchedEffect
        loading = true
        errorMessage = null
        runSuspendCatching {
            withIOContext { EhEngine.getCommunityToplist(tl = tlCode, page = page) }
        }.onSuccess { loaded ->
            result = loaded
            loading = false
        }.onFailure { err ->
            errorMessage = err.displayString()
            loading = false
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(text = stringResource(R.string.community_toplist_title)) },
                navigationIcon = { NavigationIcon() },
                actions = {
                    if (!useWebView) {
                        IconButton(
                            onClick = { reloadTick++ },
                            enabled = !loading,
                            shapes = IconButtonDefaults.shapes(),
                        ) {
                            Icon(imageVector = Icons.Default.Refresh, contentDescription = stringResource(R.string.refresh))
                        }
                    }
                    IconButton(
                        onClick = { useWebView = !useWebView },
                        shapes = IconButtonDefaults.shapes(),
                    ) {
                        Icon(
                            imageVector = if (useWebView) Icons.Default.Tune else Icons.Default.Language,
                            contentDescription = if (useWebView) switchNativeTip else switchWebTip,
                        )
                    }
                },
            )
        },
    ) { paddingValues ->
        if (useWebView) {
            val state = rememberWebViewState(url = webUrl)
            WebView(
                state = state,
                modifier = Modifier.padding(paddingValues).fillMaxSize(),
                onCreated = { it.setDefaultSettings() },
            )
        } else {
            Column(
                modifier = Modifier
                    .padding(paddingValues)
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val categoryLabels = listOf(
                    stringResource(R.string.community_toplist_uploader),
                    stringResource(R.string.community_toplist_tagging),
                    stringResource(R.string.community_toplist_hath),
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    categoryLabels.forEachIndexed { idx, label ->
                        SegmentedButton(
                            selected = categoryIndex == idx,
                            onClick = {
                                if (categoryIndex != idx) {
                                    categoryIndex = idx
                                    page = 0
                                }
                            },
                            shape = SegmentedButtonDefaults.itemShape(idx, categoryLabels.size),
                            modifier = Modifier.weight(1f),
                            icon = {},
                            label = { Text(text = label, maxLines = 1, softWrap = false) },
                        )
                    }
                }

                val periodLabels = listOf(
                    stringResource(R.string.toplist_yesterday),
                    stringResource(R.string.toplist_pastmonth),
                    stringResource(R.string.toplist_pastyear),
                    stringResource(R.string.toplist_alltime),
                )
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    periodLabels.forEachIndexed { idx, label ->
                        FilterChip(
                            selected = periodIndex == idx,
                            onClick = {
                                if (periodIndex != idx) {
                                    periodIndex = idx
                                    page = 0
                                }
                            },
                            label = { Text(text = label) },
                        )
                    }
                }

                when {
                    loading -> {
                        Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                    errorMessage != null -> {
                        Column(
                            modifier = Modifier.fillMaxWidth().weight(1f).padding(24.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = errorMessage!!,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Button(onClick = { reloadTick++ }) {
                                    Text(text = stringResource(R.string.search_rec_retry))
                                }
                                OutlinedButton(onClick = { useWebView = true }) {
                                    Text(text = switchWebTip)
                                }
                            }
                        }
                    }
                    else -> {
                        val current = result
                        if (current == null || current.entries.isEmpty()) {
                            Column(
                                modifier = Modifier.fillMaxWidth().weight(1f),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(
                                    text = stringResource(R.string.community_toplist_empty),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                OutlinedButton(onClick = { useWebView = true }) {
                                    Text(text = switchWebTip)
                                }
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxWidth().weight(1f),
                                contentPadding = PaddingValues(bottom = 24.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                items(current.entries, key = { "${it.rank}_${it.name}" }) { entry ->
                                    val badgeColor = when (entry.rank) {
                                        1 -> Color(0xFFFFB300)
                                        2 -> Color(0xFF90A4AE)
                                        3 -> Color(0xFFBF6E3C)
                                        else -> MaterialTheme.colorScheme.surfaceVariant
                                    }
                                    val badgeTextColor = if (entry.rank in 1..3) {
                                        Color.White
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(14.dp))
                                            .clickable(enabled = activeCategory.supportsUploaderNavigation) {
                                                val uploader = entry.uploaderQuery ?: entry.name
                                                navigate(
                                                    ListUrlBuilder(
                                                        mode = ListUrlBuilder.MODE_UPLOADER,
                                                        keyword = uploader,
                                                    ).asDst(),
                                                )
                                            },
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(32.dp)
                                                    .clip(CircleShape)
                                                    .background(badgeColor),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Text(
                                                    text = entry.rank.toString(),
                                                    style = MaterialTheme.typography.labelLarge,
                                                    fontWeight = FontWeight.Bold,
                                                    color = badgeTextColor,
                                                )
                                            }
                                            Spacer(modifier = Modifier.width(12.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = entry.name,
                                                    style = MaterialTheme.typography.bodyLarge,
                                                    fontWeight = FontWeight.Medium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                if (activeCategory.supportsUploaderNavigation) {
                                                    Text(
                                                        text = stringResource(R.string.community_toplist_tap_uploader_hint),
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                }
                                            }
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = entry.score,
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                            if (activeCategory.supportsUploaderNavigation) {
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Default.KeyboardArrowRight,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                    }
                                }
                                if (page > 0 || current.hasNextPage) {
                                    item(key = "pagination") {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                                            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                                        ) {
                                            OutlinedButton(
                                                onClick = { if (page > 0) page-- },
                                                enabled = page > 0,
                                            ) {
                                                Text(text = stringResource(R.string.community_toplist_prev_page))
                                            }
                                            OutlinedButton(
                                                onClick = { if (current.hasNextPage) page++ },
                                                enabled = current.hasNextPage,
                                            ) {
                                                Text(text = stringResource(R.string.community_toplist_next_page))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
