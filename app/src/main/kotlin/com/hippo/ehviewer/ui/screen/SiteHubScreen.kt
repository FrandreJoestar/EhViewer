package com.hippo.ehviewer.ui.screen

import androidx.compose.animation.AnimatedVisibilityScope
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ehviewer.core.i18n.R
import com.ehviewer.core.util.withIOContext
import com.google.accompanist.web.WebView
import com.google.accompanist.web.rememberWebViewState
import com.hippo.ehviewer.Settings
import com.hippo.ehviewer.client.EhEngine
import com.hippo.ehviewer.client.EhUrl
import com.hippo.ehviewer.client.parser.ExchangeOrderRow
import com.hippo.ehviewer.client.parser.GpExchangeResult
import com.hippo.ehviewer.client.parser.HathPerksResult
import com.hippo.ehviewer.client.parser.SiteNewsItem
import com.hippo.ehviewer.collectAsState
import com.hippo.ehviewer.ui.Screen
import com.hippo.ehviewer.ui.main.FundsItem
import com.hippo.ehviewer.ui.main.NavigationIcon
import com.hippo.ehviewer.util.displayString
import com.hippo.ehviewer.util.setDefaultSettings
import com.ramcosta.composedestinations.annotation.Destination
import com.ramcosta.composedestinations.annotation.RootGraph
import com.ramcosta.composedestinations.navigation.DestinationsNavigator
import moe.tarsin.coroutines.runSuspendCatching

/**
 * 原站资讯与特权中心：整合官方公告（`news.php`）、Hath Perks 特权状态（`hathperks.php`）
 * 与 GP 汇率行情（`exchange.php?t=gp`），并保留一键切换网页版执行购买/挂单的安全兜底。
 */
@Destination<RootGraph>
@Composable
fun AnimatedVisibilityScope.SiteHubScreen(
    navigator: DestinationsNavigator,
    initialTab: Int = 0,
) = Screen(navigator) {
    val hasSignedIn by Settings.hasSignedIn.collectAsState()
    var activeTab by rememberSaveable { mutableIntStateOf(initialTab.coerceIn(0, 2)) }
    var useWebView by rememberSaveable { mutableStateOf(false) }
    var reloadTick by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    var newsItems by remember { mutableStateOf<List<SiteNewsItem>>(emptyList()) }
    var perksResult by remember { mutableStateOf<HathPerksResult?>(null) }
    var exchangeResult by remember { mutableStateOf<GpExchangeResult?>(null) }

    val webUrl = when (activeTab) {
        0 -> EhUrl.URL_NEWS
        1 -> EhUrl.URL_HATH_PERKS
        else -> EhUrl.URL_FUNDS
    }
    val switchWebTip = stringResource(R.string.uconfig_switch_web)
    val switchNativeTip = stringResource(R.string.uconfig_switch_native)

    LaunchedEffect(activeTab, useWebView, reloadTick, hasSignedIn) {
        if (useWebView) return@LaunchedEffect
        if (activeTab != 0 && !hasSignedIn) {
            loading = false
            errorMessage = null
            return@LaunchedEffect
        }
        loading = true
        errorMessage = null
        runSuspendCatching {
            withIOContext {
                when (activeTab) {
                    0 -> newsItems = EhEngine.getSiteNews()
                    1 -> perksResult = EhEngine.getHathPerks()
                    else -> exchangeResult = EhEngine.getGpExchange()
                }
            }
        }.onSuccess {
            loading = false
        }.onFailure { err ->
            errorMessage = err.displayString()
            loading = false
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(text = stringResource(R.string.site_hub_title)) },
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
        Column(
            modifier = Modifier
                .padding(paddingValues)
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val tabLabels = listOf(
                stringResource(R.string.site_hub_tab_news),
                stringResource(R.string.site_hub_tab_perks),
                stringResource(R.string.site_hub_tab_exchange),
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                tabLabels.forEachIndexed { idx, label ->
                    SegmentedButton(
                        selected = activeTab == idx,
                        onClick = { activeTab = idx },
                        shape = SegmentedButtonDefaults.itemShape(idx, tabLabels.size),
                        modifier = Modifier.weight(1f),
                        icon = {},
                        label = { Text(text = label, maxLines = 1, softWrap = false) },
                    )
                }
            }

            if (useWebView) {
                val state = rememberWebViewState(url = webUrl)
                WebView(
                    state = state,
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    onCreated = { it.setDefaultSettings() },
                )
            } else if (activeTab != 0 && !hasSignedIn) {
                Box(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.sign_in_first),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else if (loading) {
                Box(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            } else if (errorMessage != null) {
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
            } else {
                when (activeTab) {
                    0 -> NewsTabContent(
                        items = newsItems,
                        onOpenWeb = { useWebView = true },
                        modifier = Modifier.fillMaxWidth().weight(1f),
                    )
                    1 -> PerksTabContent(
                        result = perksResult,
                        onOpenWeb = { useWebView = true },
                        modifier = Modifier.fillMaxWidth().weight(1f),
                    )
                    else -> ExchangeTabContent(
                        result = exchangeResult,
                        onOpenWeb = { useWebView = true },
                        modifier = Modifier.fillMaxWidth().weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun NewsTabContent(
    items: List<SiteNewsItem>,
    onOpenWeb: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) {
        Column(
            modifier = modifier,
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = stringResource(R.string.site_hub_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedButton(onClick = onOpenWeb) {
                Text(text = stringResource(R.string.uconfig_switch_web))
            }
        }
        return
    }
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(items) { item ->
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    if (item.date.isNotBlank()) {
                        Text(
                            text = item.date,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Text(
                        text = item.body,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun PerksTabContent(
    result: HathPerksResult?,
    onOpenWeb: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (result == null || result.perks.isEmpty()) {
        Column(
            modifier = modifier,
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = stringResource(R.string.site_hub_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedButton(onClick = onOpenWeb) {
                Text(text = stringResource(R.string.uconfig_switch_web))
            }
        }
        return
    }
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "perks_header") {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = result.hathBalance ?: stringResource(R.string.site_hub_tab_perks),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        Text(
                            text = stringResource(R.string.site_hub_perks_web_tip),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    OutlinedButton(onClick = onOpenWeb) {
                        Text(text = stringResource(R.string.site_hub_open_web_action))
                    }
                }
            }
        }
        items(result.perks, key = { it.name }) { perk ->
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = if (perk.unlocked) Icons.Default.CheckCircle else Icons.Default.Lock,
                        contentDescription = null,
                        tint = if (perk.unlocked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = perk.name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = perk.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (perk.unlocked) stringResource(R.string.site_hub_perk_unlocked) else perk.costText,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (perk.unlocked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun ExchangeTabContent(
    result: GpExchangeResult?,
    onOpenWeb: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (result == null) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            OutlinedButton(onClick = onOpenWeb) {
                Text(text = stringResource(R.string.uconfig_switch_web))
            }
        }
        return
    }
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "balance") {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceAround,
                    ) {
                        result.availableKgp?.let { FundsItem(type = "GP", amount = it) }
                        result.availableCredits?.let { FundsItem(type = "C", amount = it) }
                    }
                    result.avgPriceText?.let { avg ->
                        HorizontalDivider()
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.site_hub_exchange_ref_price),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = avg,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = onOpenWeb,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(text = stringResource(R.string.site_hub_exchange_web_trade))
                    }
                }
            }
        }
        if (result.asks.isNotEmpty()) {
            item(key = "asks") {
                OrderBookCard(
                    title = stringResource(R.string.site_hub_exchange_asks),
                    rows = result.asks,
                )
            }
        }
        if (result.bids.isNotEmpty()) {
            item(key = "bids") {
                OrderBookCard(
                    title = stringResource(R.string.site_hub_exchange_bids),
                    rows = result.bids,
                )
            }
        }
    }
}

@Composable
private fun OrderBookCard(
    title: String,
    rows: List<ExchangeOrderRow>,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            rows.forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(text = row.volume, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        text = row.unitPrice,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
    }
}
