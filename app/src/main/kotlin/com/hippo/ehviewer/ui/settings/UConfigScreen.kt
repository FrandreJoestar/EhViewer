package com.hippo.ehviewer.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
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
import com.ehviewer.core.network.EhCookieStore
import com.ehviewer.core.util.launch
import com.ehviewer.core.util.launchIO
import com.ehviewer.core.util.withIOContext
import com.google.accompanist.web.WebView
import com.google.accompanist.web.rememberWebViewNavigator
import com.google.accompanist.web.rememberWebViewState
import com.hippo.ehviewer.client.EhEngine
import com.hippo.ehviewer.client.EhUrl
import com.hippo.ehviewer.client.parser.UConfigFormParser
import com.hippo.ehviewer.client.parser.UConfigOverrides
import com.hippo.ehviewer.client.parser.UConfigRadioOption
import com.hippo.ehviewer.client.parser.UConfigSelectOption
import com.hippo.ehviewer.client.parser.UConfigSnapshot
import com.hippo.ehviewer.client.parser.clearConfirmedOverrides
import com.hippo.ehviewer.ui.Screen
import com.hippo.ehviewer.ui.main.NavigationIcon
import com.hippo.ehviewer.util.displayString
import com.hippo.ehviewer.util.setDefaultSettings
import com.ramcosta.composedestinations.annotation.Destination
import com.ramcosta.composedestinations.annotation.RootGraph
import com.ramcosta.composedestinations.navigation.DestinationsNavigator
import moe.tarsin.coroutines.runSuspendCatching
import moe.tarsin.snackbar

private const val APPLY_JS = "javascript:(function(){var apply = document.getElementById(\"apply\").children[0];apply.click();})();"

/**
 * 原生网站设置（`uconfig.php`）：提供画质、H@H 图床节点、443 端口、云端屏蔽与排序的原生配置，
 * 提交时完整保留未展示字段防止服务端重置，并随时支持切换原网页版兜底。
 */
@Destination<RootGraph>
@Composable
fun AnimatedVisibilityScope.UConfigScreen(navigator: DestinationsNavigator) = Screen(navigator) {
    val url = EhUrl.getUConfigUrl()
    val wvNavigator = rememberWebViewNavigator()
    var useWebView by rememberSaveable { mutableStateOf(false) }
    var reloadTick by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var snapshot by remember { mutableStateOf<UConfigSnapshot?>(null) }

    val singleOverrides = remember { mutableStateMapOf<String, String>() }
    val checkboxOverrides = remember { mutableStateMapOf<String, Boolean>() }

    val savedTip = stringResource(R.string.uconfig_saved)
    val saveFailedTip = stringResource(R.string.uconfig_save_failed)
    val profileSwitchedTip = stringResource(R.string.uconfig_profile_switched)
    val switchWebTip = stringResource(R.string.uconfig_switch_web)
    val switchNativeTip = stringResource(R.string.uconfig_switch_native)

    LaunchedEffect(useWebView, reloadTick) {
        if (useWebView) return@LaunchedEffect
        loading = true
        errorMessage = null
        runSuspendCatching {
            withIOContext { EhEngine.getUConfigForm() }
        }.onSuccess { loaded ->
            snapshot = loaded
            singleOverrides.clear()
            checkboxOverrides.clear()
            loading = false
        }.onFailure { err ->
            errorMessage = err.displayString()
            loading = false
        }
    }

    fun applyNativeChanges() {
        val currentSnapshot = snapshot ?: return
        if (saving) return
        val sentSingle = singleOverrides.toMap()
        val sentCheckbox = checkboxOverrides.toMap()
        saving = true
        launchIO {
            val params = UConfigFormParser.buildPostParams(
                snapshot = currentSnapshot,
                overrides = UConfigOverrides(
                    singleValues = sentSingle,
                    checkboxValues = sentCheckbox,
                ),
            )
            runSuspendCatching {
                EhEngine.saveUConfigForm(params)
            }.onSuccess { refreshed ->
                snapshot = refreshed
                // 仅清理本次提交已确认的字段，避免并发期间的新输入被误清空
                clearConfirmedOverrides(singleOverrides, sentSingle)
                clearConfirmedOverrides(checkboxOverrides, sentCheckbox)
                saving = false
                snackbar(savedTip)
            }.onFailure { err ->
                saving = false
                snackbar("$saveFailedTip: ${err.displayString()}")
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(text = stringResource(id = R.string.u_config))
                        snapshot?.profileName?.takeIf { !useWebView && it.isNotBlank() }?.let { profile ->
                            Text(
                                text = profile,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                navigationIcon = { NavigationIcon() },
                actions = {
                    IconButton(
                        onClick = { useWebView = !useWebView },
                        shapes = IconButtonDefaults.shapes(),
                    ) {
                        Icon(
                            imageVector = if (useWebView) Icons.Default.Tune else Icons.Default.Language,
                            contentDescription = if (useWebView) switchNativeTip else switchWebTip,
                        )
                    }
                    IconButton(
                        onClick = {
                            if (useWebView) {
                                wvNavigator.loadUrl(APPLY_JS)
                                navigator.popBackStack()
                            } else {
                                applyNativeChanges()
                            }
                        },
                        enabled = useWebView || (snapshot != null && !saving),
                        shapes = IconButtonDefaults.shapes(),
                    ) {
                        if (saving) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(imageVector = Icons.Default.Check, contentDescription = null)
                        }
                    }
                },
            )
        },
    ) { paddingValues ->
        if (useWebView) {
            val state = rememberWebViewState(url = url)
            WebView(
                state = state,
                modifier = Modifier.padding(paddingValues).fillMaxSize(),
                navigator = wvNavigator,
                onCreated = { it.setDefaultSettings() },
            )
            val applyTip = stringResource(id = R.string.apply_tip)
            DisposableEffect(Unit) {
                launch { snackbar(applyTip) }
                onDispose {
                    EhCookieStore.flush()
                }
            }
        } else {
            when {
                loading -> {
                    Box(
                        modifier = Modifier.padding(paddingValues).fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }
                errorMessage != null || snapshot == null -> {
                    Column(
                        modifier = Modifier
                            .padding(paddingValues)
                            .fillMaxSize()
                            .padding(24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = errorMessage ?: saveFailedTip,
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
                    val data = snapshot!!
                    fun currentSingle(name: String): String = singleOverrides[name] ?: data.currentValue(name)

                    var expandExcludedLangs by rememberSaveable { mutableStateOf(false) }
                    var expandFavNames by rememberSaveable { mutableStateOf(false) }

                    Column(
                        modifier = Modifier
                            .padding(paddingValues)
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                            .navigationBarsPadding(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        // 0. 多配置档（Profile）一键切换
                        if (data.profiles.size > 1) {
                            UConfigSectionCard(title = stringResource(R.string.uconfig_section_profile)) {
                                UConfigSelectChipGroup(
                                    title = stringResource(R.string.uconfig_active_profile),
                                    options = data.profiles,
                                    selectedValue = data.selectedProfileValue.orEmpty(),
                                    enabled = !saving,
                                    onSelect = { profileId ->
                                        if (profileId != data.selectedProfileValue && !saving) {
                                            saving = true
                                            launchIO {
                                                runSuspendCatching {
                                                    EhEngine.switchUConfigProfile(profileId)
                                                }.onSuccess { switched ->
                                                    snapshot = switched
                                                    singleOverrides.clear()
                                                    checkboxOverrides.clear()
                                                    saving = false
                                                    snackbar(profileSwitchedTip)
                                                }.onFailure { err ->
                                                    saving = false
                                                    snackbar("$saveFailedTip: ${err.displayString()}")
                                                }
                                            }
                                        }
                                    },
                                )
                            }
                        }

                        // 1. 图片画质与原图偏好
                        val xrOptions = data.radioGroups["xr"].orEmpty()
                        val oiOptions = data.radioGroups["oi"].orEmpty()
                        if (xrOptions.isNotEmpty() || oiOptions.isNotEmpty()) {
                            UConfigSectionCard(title = stringResource(R.string.uconfig_section_image)) {
                                if (xrOptions.isNotEmpty()) {
                                    UConfigRadioChipGroup(
                                        title = stringResource(R.string.uconfig_image_size),
                                        options = xrOptions,
                                        selectedValue = currentSingle("xr"),
                                        enabled = !saving,
                                        onSelect = { singleOverrides["xr"] = it },
                                    )
                                }
                                if (oiOptions.isNotEmpty()) {
                                    if (xrOptions.isNotEmpty()) HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                                    UConfigRadioChipGroup(
                                        title = stringResource(R.string.uconfig_original_images),
                                        options = oiOptions,
                                        selectedValue = currentSingle("oi"),
                                        enabled = !saving,
                                        onSelect = { singleOverrides["oi"] = it },
                                    )
                                }
                            }
                        }

                        // 2. H@H 图床节点区域 & 443 端口防裂图
                        val coOptions = data.selectFields["co"].orEmpty()
                        val uhOptions = data.radioGroups["uh"].orEmpty()
                        if (coOptions.isNotEmpty() || uhOptions.isNotEmpty()) {
                            UConfigSectionCard(title = stringResource(R.string.uconfig_section_hath)) {
                                if (coOptions.isNotEmpty()) {
                                    UConfigSelectChipGroup(
                                        title = stringResource(R.string.uconfig_hath_region),
                                        options = coOptions,
                                        selectedValue = currentSingle("co"),
                                        enabled = !saving,
                                        onSelect = { singleOverrides["co"] = it },
                                    )
                                }
                                if (uhOptions.isNotEmpty()) {
                                    if (coOptions.isNotEmpty()) HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                                    Text(
                                        text = stringResource(R.string.uconfig_hath_load_mode),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    val selectedUh = currentSingle("uh")
                                    uhOptions.forEach { option ->
                                        val rowEnabled = !option.disabled && !saving
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable(enabled = rowEnabled) {
                                                    singleOverrides["uh"] = option.value
                                                }
                                                .padding(vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            RadioButton(
                                                selected = selectedUh == option.value,
                                                onClick = { singleOverrides["uh"] = option.value },
                                                enabled = rowEnabled,
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = option.label,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = if (!rowEnabled) {
                                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                                } else {
                                                    MaterialTheme.colorScheme.onSurface
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // 3. 云端屏蔽过滤（排除上传者 + 排除语言）
                        val excludedLanguages = data.excludedLanguageCheckboxes
                        UConfigSectionCard(title = stringResource(R.string.uconfig_section_filters)) {
                            Text(
                                text = stringResource(R.string.uconfig_excluded_uploaders),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            OutlinedTextField(
                                value = currentSingle("xu"),
                                onValueChange = { singleOverrides["xu"] = it },
                                enabled = !saving,
                                placeholder = { Text(text = stringResource(R.string.uconfig_excluded_uploaders_hint)) },
                                minLines = 3,
                                maxLines = 6,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            if (excludedLanguages.isNotEmpty()) {
                                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                                val excludedCount = excludedLanguages.count { cb ->
                                    checkboxOverrides[cb.name] ?: cb.checked
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { expandExcludedLangs = !expandExcludedLangs }
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = stringResource(R.string.uconfig_excluded_languages, excludedCount),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Icon(
                                        imageVector = if (expandExcludedLangs) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                        contentDescription = null,
                                    )
                                }
                                AnimatedVisibility(visible = expandExcludedLangs) {
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        excludedLanguages.forEach { cb ->
                                            val isChecked = checkboxOverrides[cb.name] ?: cb.checked
                                            FilterChip(
                                                selected = isChecked,
                                                onClick = { checkboxOverrides[cb.name] = !isChecked },
                                                enabled = !cb.disabled && !saving,
                                                label = { Text(text = cb.label) },
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // 4. 排序偏好（评论 / 标签 / 云端收藏）
                        val csOptions = data.radioGroups["cs"].orEmpty()
                        val tbOptions = data.radioGroups["tb"].orEmpty()
                        val fsOptions = data.radioGroups["fs"].orEmpty()
                        if (csOptions.isNotEmpty() || tbOptions.isNotEmpty() || fsOptions.isNotEmpty()) {
                            UConfigSectionCard(title = stringResource(R.string.uconfig_section_sorting)) {
                                if (csOptions.isNotEmpty()) {
                                    UConfigRadioChipGroup(
                                        title = stringResource(R.string.uconfig_comment_sort),
                                        options = csOptions,
                                        selectedValue = currentSingle("cs"),
                                        enabled = !saving,
                                        onSelect = { singleOverrides["cs"] = it },
                                    )
                                }
                                if (tbOptions.isNotEmpty()) {
                                    if (csOptions.isNotEmpty()) HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                                    UConfigRadioChipGroup(
                                        title = stringResource(R.string.uconfig_tag_sort),
                                        options = tbOptions,
                                        selectedValue = currentSingle("tb"),
                                        enabled = !saving,
                                        onSelect = { singleOverrides["tb"] = it },
                                    )
                                }
                                if (fsOptions.isNotEmpty()) {
                                    if (csOptions.isNotEmpty() || tbOptions.isNotEmpty()) HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                                    UConfigRadioChipGroup(
                                        title = stringResource(R.string.uconfig_favorites_sort),
                                        options = fsOptions,
                                        selectedValue = currentSingle("fs"),
                                        enabled = !saving,
                                        onSelect = { singleOverrides["fs"] = it },
                                    )
                                }
                            }
                        }

                        // 5. 云端 10 个收藏夹改名（favorite_0..9）
                        UConfigSectionCard(title = stringResource(R.string.uconfig_section_fav_names)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { expandFavNames = !expandFavNames }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = stringResource(R.string.uconfig_fav_names_summary),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.weight(1f),
                                )
                                Icon(
                                    imageVector = if (expandFavNames) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                    contentDescription = null,
                                )
                            }
                            AnimatedVisibility(visible = expandFavNames) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    (0..9).forEach { idx ->
                                        val key = "favorite_$idx"
                                        OutlinedTextField(
                                            value = currentSingle(key),
                                            onValueChange = { singleOverrides[key] = it },
                                            enabled = !saving,
                                            singleLine = true,
                                            label = { Text(text = stringResource(R.string.uconfig_fav_slot_label, idx)) },
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                }
                            }
                        }

                        Text(
                            text = stringResource(R.string.uconfig_web_fallback_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun UConfigSectionCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                content()
            }
        }
    }
}

@Composable
private fun UConfigRadioChipGroup(
    title: String,
    options: List<UConfigRadioOption>,
    selectedValue: String,
    enabled: Boolean = true,
    onSelect: (String) -> Unit,
) {
    Text(
        text = title,
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.Medium,
    )
    Spacer(modifier = Modifier.height(6.dp))
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEach { option ->
            FilterChip(
                selected = selectedValue == option.value,
                onClick = { onSelect(option.value) },
                enabled = enabled && !option.disabled,
                label = { Text(text = option.label) },
            )
        }
    }
}

@Composable
private fun UConfigSelectChipGroup(
    title: String,
    options: List<UConfigSelectOption>,
    selectedValue: String,
    enabled: Boolean = true,
    onSelect: (String) -> Unit,
) {
    Text(
        text = title,
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.Medium,
    )
    Spacer(modifier = Modifier.height(6.dp))
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEach { option ->
            FilterChip(
                selected = selectedValue == option.value,
                onClick = { onSelect(option.value) },
                enabled = enabled && !option.disabled,
                label = { Text(text = option.label) },
            )
        }
    }
}
