package com.hippo.ehviewer.ui.settings

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import com.ehviewer.core.model.TagNamespace
import com.ehviewer.core.util.launchIO
import com.google.accompanist.web.WebView
import com.google.accompanist.web.rememberWebViewState
import com.hippo.ehviewer.Settings
import com.hippo.ehviewer.client.EhTagDatabase
import com.hippo.ehviewer.client.EhUrl
import com.hippo.ehviewer.client.MyTagsStore
import com.hippo.ehviewer.client.parser.MyTagRule
import com.hippo.ehviewer.client.parser.MyTagsParser
import com.hippo.ehviewer.collectAsState
import com.hippo.ehviewer.ui.Screen
import com.hippo.ehviewer.ui.main.NavigationIcon
import com.hippo.ehviewer.util.displayString
import com.hippo.ehviewer.util.setDefaultSettings
import com.ramcosta.composedestinations.annotation.Destination
import com.ramcosta.composedestinations.annotation.RootGraph
import com.ramcosta.composedestinations.navigation.DestinationsNavigator
import kotlin.math.roundToInt
import moe.tarsin.coroutines.runSuspendCatching
import moe.tarsin.snackbar

private enum class MyTagsFilterMode { All, Watched, Hidden }

private val PresetTagColors = listOf(
    "#E53935",
    "#EC407A",
    "#FB8C00",
    "#FDD835",
    "#43A047",
    "#00ACC1",
    "#1E88E5",
    "#8E24AA",
)

/**
 * 原生「我的标签（My Tags）」管理页：支持 Tagset 切换、筛选/搜索、新增/编辑/删除标签规则、
 * 权重调节与一键预设高亮色，同时保留右上角一键切换原网页版兜底。
 */
@Destination<RootGraph>
@Composable
fun AnimatedVisibilityScope.MyTagsScreen(navigator: DestinationsNavigator) = Screen(navigator) {
    val url = EhUrl.myTagsUrl
    var useWebView by rememberSaveable { mutableStateOf(false) }
    var selectedTagsetId by rememberSaveable { mutableStateOf<Int?>(null) }
    var reloadTick by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var filterMode by rememberSaveable { mutableStateOf(MyTagsFilterMode.All) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var showAddDialog by remember { mutableStateOf(false) }
    var showTagsetDialog by remember { mutableStateOf(false) }
    var editingRule by remember { mutableStateOf<MyTagRule?>(null) }

    val page by MyTagsStore.pageFlow.collectAsState()
    val showTagTranslations by Settings.showTagTranslations.collectAsState()
    val canTranslate = showTagTranslations && EhTagDatabase.translatable && EhTagDatabase.initialized
    if (showTagTranslations && EhTagDatabase.translatable && !EhTagDatabase.initialized) {
        LaunchedEffect(showTagTranslations) {
            EhTagDatabase.ensureInitialized()
        }
    }

    val updatedTip = stringResource(R.string.mytags_updated)
    val deletedTip = stringResource(R.string.mytags_deleted)
    val failedTip = stringResource(R.string.mytags_action_failed)
    val switchWebTip = stringResource(R.string.uconfig_switch_web)
    val switchNativeTip = stringResource(R.string.uconfig_switch_native)

    LaunchedEffect(useWebView, selectedTagsetId, reloadTick) {
        if (useWebView) return@LaunchedEffect
        loading = true
        errorMessage = null
        runSuspendCatching {
            MyTagsStore.refresh(selectedTagsetId)
        }.onSuccess { loaded ->
            if (selectedTagsetId == null) {
                selectedTagsetId = loaded.tagsetId
            }
            loading = false
        }.onFailure { err ->
            errorMessage = err.displayString()
            loading = false
        }
    }

    fun translateTag(fullTag: String): String? {
        if (!canTranslate) return null
        val colonIdx = fullTag.indexOf(':')
        if (colonIdx <= 0) return null
        val nsText = fullTag.substring(0, colonIdx)
        val tagText = fullTag.substring(colonIdx + 1)
        val ns = TagNamespace.from(nsText)
        val nsTrans = EhTagDatabase.getTranslation(tag = nsText) ?: nsText
        val tagTrans = EhTagDatabase.getTranslation(prefix = ns?.prefix, tag = tagText) ?: tagText
        return if (tagTrans != tagText || nsTrans != nsText) "$nsTrans:$tagTrans" else null
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(text = stringResource(id = R.string.my_tags)) },
                navigationIcon = { NavigationIcon() },
                actions = {
                    if (!useWebView) {
                        IconButton(
                            onClick = { reloadTick++ },
                            enabled = !loading && !busy,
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
        floatingActionButton = {
            if (!useWebView && page != null && !loading) {
                FloatingActionButton(onClick = { showAddDialog = true }) {
                    Icon(imageVector = Icons.Default.Add, contentDescription = stringResource(R.string.mytags_add_tag))
                }
            }
        },
    ) { paddingValues ->
        if (useWebView) {
            val state = rememberWebViewState(url = url)
            WebView(
                state = state,
                modifier = Modifier.padding(paddingValues).fillMaxSize(),
                onCreated = { it.setDefaultSettings() },
            )
        } else {
            when {
                loading && page == null -> {
                    Box(
                        modifier = Modifier.padding(paddingValues).fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }
                errorMessage != null && page == null -> {
                    Column(
                        modifier = Modifier.padding(paddingValues).fillMaxSize().padding(24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = errorMessage ?: failedTip,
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
                    val currentPage = page!!
                    val filteredTags = remember(currentPage.tags, filterMode, searchQuery, canTranslate) {
                        val query = searchQuery.trim().lowercase()
                        currentPage.tags.filter { rule ->
                            val matchesMode = when (filterMode) {
                                MyTagsFilterMode.All -> true
                                MyTagsFilterMode.Watched -> rule.watched
                                MyTagsFilterMode.Hidden -> rule.hidden
                            }
                            if (!matchesMode) return@filter false
                            if (query.isEmpty()) return@filter true
                            rule.name.lowercase().contains(query) ||
                                (translateTag(rule.name)?.lowercase()?.contains(query) == true)
                        }
                    }

                    Column(
                        modifier = Modifier
                            .padding(paddingValues)
                            .fillMaxSize()
                            .padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (currentPage.tagsets.size > 1) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                currentPage.tagsets.forEach { ts ->
                                    FilterChip(
                                        selected = ts.id == currentPage.tagsetId,
                                        onClick = {
                                            if (ts.id != currentPage.tagsetId) {
                                                selectedTagsetId = ts.id
                                            }
                                        },
                                        label = { Text(text = ts.name) },
                                    )
                                }
                            }
                        }

                        // 当前 Tagset 启用开关、默认色与改名设置条
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable(enabled = !busy) { showTagsetDialog = true },
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val tsColorArgb = MyTagsParser.parseColorArgbOrNull(currentPage.tagsetColorHex)
                                Box(
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clip(CircleShape)
                                        .background(tsColorArgb?.let { Color(it) } ?: MaterialTheme.colorScheme.outlineVariant),
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    val tsTitle = currentPage.tagsets.firstOrNull { it.id == currentPage.tagsetId }?.name
                                        ?: "Tagset #${currentPage.tagsetId}"
                                    Text(
                                        text = tsTitle,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = stringResource(
                                            if (currentPage.tagsetEnabled) R.string.mytags_tagset_enabled else R.string.mytags_tagset_disabled,
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Default.Edit,
                                    contentDescription = stringResource(R.string.mytags_tagset_settings),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }

                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            singleLine = true,
                            placeholder = { Text(text = stringResource(R.string.mytags_search_hint)) },
                            trailingIcon = if (searchQuery.isNotEmpty()) {
                                {
                                    IconButton(onClick = { searchQuery = "" }) {
                                        Icon(imageVector = Icons.Default.Close, contentDescription = null)
                                    }
                                }
                            } else {
                                null
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilterChip(
                                selected = filterMode == MyTagsFilterMode.All,
                                onClick = { filterMode = MyTagsFilterMode.All },
                                label = { Text(text = stringResource(R.string.mytags_filter_all, currentPage.tags.size)) },
                            )
                            FilterChip(
                                selected = filterMode == MyTagsFilterMode.Watched,
                                onClick = { filterMode = MyTagsFilterMode.Watched },
                                label = { Text(text = stringResource(R.string.mytags_filter_watched, currentPage.tags.count { it.watched })) },
                            )
                            FilterChip(
                                selected = filterMode == MyTagsFilterMode.Hidden,
                                onClick = { filterMode = MyTagsFilterMode.Hidden },
                                label = { Text(text = stringResource(R.string.mytags_filter_hidden, currentPage.tags.count { it.hidden })) },
                            )
                        }

                        if (filteredTags.isEmpty()) {
                            Box(
                                modifier = Modifier.fillMaxWidth().weight(1f),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = stringResource(R.string.mytags_empty),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxWidth().weight(1f),
                                contentPadding = PaddingValues(bottom = 88.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                items(filteredTags, key = { it.tagId }) { rule ->
                                    val translated = remember(rule.name, canTranslate) { translateTag(rule.name) }
                                    val dotArgb = MyTagsParser.parseColorArgbOrNull(rule.colorHex ?: currentPage.tagsetColorHex)
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(14.dp))
                                            .clickable(enabled = !busy) { editingRule = rule },
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(14.dp)
                                                    .clip(CircleShape)
                                                    .background(
                                                        dotArgb?.let { Color(it) }
                                                            ?: MaterialTheme.colorScheme.outlineVariant,
                                                    ),
                                            )
                                            Spacer(modifier = Modifier.width(12.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = translated ?: rule.name,
                                                    style = MaterialTheme.typography.bodyLarge,
                                                    fontWeight = FontWeight.Medium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                if (translated != null) {
                                                    Text(
                                                        text = rule.name,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                            }
                                            Spacer(modifier = Modifier.width(8.dp))
                                            if (rule.watched) {
                                                Icon(
                                                    imageVector = Icons.Default.Visibility,
                                                    contentDescription = stringResource(R.string.mytags_watched),
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                            }
                                            if (rule.hidden) {
                                                Icon(
                                                    imageVector = Icons.Default.Block,
                                                    contentDescription = stringResource(R.string.mytags_hidden),
                                                    tint = MaterialTheme.colorScheme.error,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                            }
                                            Text(
                                                text = if (rule.weight > 0) "+${rule.weight}" else "${rule.weight}",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
    }

    if (showTagsetDialog && page != null) {
        val currentPage = page!!
        val currentName = currentPage.tagsets.firstOrNull { it.id == currentPage.tagsetId }?.name
            ?.substringBeforeLast(" (")
            ?: "Tagset #${currentPage.tagsetId}"
        MyTagSetSettingsDialog(
            initialName = currentName,
            initialEnabled = currentPage.tagsetEnabled,
            initialColorHex = currentPage.tagsetColorHex,
            onDismiss = { showTagsetDialog = false },
            onConfirm = { enabled, colorHex, newName ->
                showTagsetDialog = false
                busy = true
                launchIO {
                    runSuspendCatching {
                        MyTagsStore.updateTagSetSettings(
                            enabled = enabled,
                            colorHex = colorHex,
                            renameTo = newName.takeIf { it.isNotBlank() && it != currentName },
                        )
                    }.onSuccess {
                        busy = false
                        snackbar(updatedTip)
                    }.onFailure { err ->
                        busy = false
                        snackbar("$failedTip: ${err.displayString()}")
                    }
                }
            },
        )
    }

    if (showAddDialog) {
        MyTagEditorDialog(
            initialTagName = "",
            isNew = true,
            initialWatched = true,
            initialHidden = false,
            initialColorHex = null,
            initialWeight = 10,
            onDismiss = { showAddDialog = false },
            onDelete = null,
            onConfirm = { tagName, watched, hidden, colorHex, weight ->
                showAddDialog = false
                busy = true
                launchIO {
                    runSuspendCatching {
                        MyTagsStore.upsertTag(
                            tagName = tagName,
                            watched = watched,
                            hidden = hidden,
                            colorHex = colorHex,
                            weight = weight,
                        )
                    }.onSuccess {
                        busy = false
                        snackbar(updatedTip)
                    }.onFailure { err ->
                        busy = false
                        snackbar("$failedTip: ${err.displayString()}")
                    }
                }
            },
        )
    }

    editingRule?.let { rule ->
        MyTagEditorDialog(
            initialTagName = rule.name,
            isNew = false,
            initialWatched = rule.watched,
            initialHidden = rule.hidden,
            initialColorHex = rule.colorHex,
            initialWeight = rule.weight,
            onDismiss = { editingRule = null },
            onDelete = {
                editingRule = null
                busy = true
                launchIO {
                    runSuspendCatching {
                        MyTagsStore.deleteTag(rule.tagId)
                    }.onSuccess {
                        busy = false
                        snackbar(deletedTip)
                    }.onFailure { err ->
                        busy = false
                        snackbar("$failedTip: ${err.displayString()}")
                    }
                }
            },
            onConfirm = { _, watched, hidden, colorHex, weight ->
                editingRule = null
                busy = true
                launchIO {
                    runSuspendCatching {
                        MyTagsStore.updateExistingTag(
                            tagId = rule.tagId,
                            watched = watched,
                            hidden = hidden,
                            colorHex = colorHex,
                            weight = weight,
                        )
                    }.onSuccess {
                        busy = false
                        snackbar(updatedTip)
                    }.onFailure { err ->
                        busy = false
                        snackbar("$failedTip: ${err.displayString()}")
                    }
                }
            },
        )
    }
}

@Composable
private fun MyTagSetSettingsDialog(
    initialName: String,
    initialEnabled: Boolean,
    initialColorHex: String?,
    onDismiss: () -> Unit,
    onConfirm: (enabled: Boolean, colorHex: String?, newName: String) -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }
    var enabled by remember { mutableStateOf(initialEnabled) }
    var selectedColor by remember { mutableStateOf(initialColorHex) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.mytags_tagset_settings)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text(text = stringResource(R.string.mytags_tagset_name)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { enabled = !enabled },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(text = stringResource(R.string.mytags_tagset_enable_label), modifier = Modifier.weight(1f))
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.mytags_tagset_default_color),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .border(
                                    width = if (selectedColor == null) 2.5.dp else 1.dp,
                                    color = if (selectedColor == null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                    shape = CircleShape,
                                )
                                .clickable { selectedColor = null },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(imageVector = Icons.Default.Close, contentDescription = null, modifier = Modifier.size(14.dp))
                        }
                        PresetTagColors.forEach { hex ->
                            val argb = MyTagsParser.parseColorArgbOrNull(hex) ?: return@forEach
                            val isSelected = selectedColor.equals(hex, ignoreCase = true)
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(Color(argb))
                                    .border(
                                        width = if (isSelected) 2.5.dp else 1.dp,
                                        color = if (isSelected) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                                        shape = CircleShape,
                                    )
                                    .clickable { selectedColor = hex },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(enabled, selectedColor, name.trim()) }) {
                Text(text = stringResource(android.R.string.ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(android.R.string.cancel))
            }
        },
    )
}

@Composable
private fun MyTagEditorDialog(
    initialTagName: String,
    isNew: Boolean,
    initialWatched: Boolean,
    initialHidden: Boolean,
    initialColorHex: String?,
    initialWeight: Int,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)?,
    onConfirm: (tagName: String, watched: Boolean, hidden: Boolean, colorHex: String?, weight: Int) -> Unit,
) {
    var tagName by remember { mutableStateOf(initialTagName) }
    var watched by remember { mutableStateOf(initialWatched) }
    var hidden by remember { mutableStateOf(initialHidden) }
    var selectedColor by remember { mutableStateOf(initialColorHex) }
    var weight by remember { mutableIntStateOf(initialWeight.coerceIn(-99, 99)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (isNew) {
                    stringResource(R.string.mytags_add_tag)
                } else {
                    initialTagName
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (isNew) {
                    OutlinedTextField(
                        value = tagName,
                        onValueChange = { tagName = it },
                        singleLine = true,
                        label = { Text(text = stringResource(R.string.mytags_tag_name)) },
                        placeholder = { Text(text = "female:catgirl") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { watched = !watched },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(text = stringResource(R.string.mytags_watched), modifier = Modifier.weight(1f))
                    Switch(checked = watched, onCheckedChange = { watched = it })
                }
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { hidden = !hidden },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(text = stringResource(R.string.mytags_hidden), modifier = Modifier.weight(1f))
                    Switch(checked = hidden, onCheckedChange = { hidden = it })
                }
                Column {
                    Text(
                        text = stringResource(R.string.mytags_weight, weight),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Slider(
                        value = weight.toFloat(),
                        onValueChange = { weight = it.roundToInt().coerceIn(-99, 99) },
                        valueRange = -99f..99f,
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.mytags_highlight_color),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .border(
                                    width = if (selectedColor == null) 2.5.dp else 1.dp,
                                    color = if (selectedColor == null) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.outline
                                    },
                                    shape = CircleShape,
                                )
                                .clickable { selectedColor = null },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                        PresetTagColors.forEach { hex ->
                            val argb = MyTagsParser.parseColorArgbOrNull(hex) ?: return@forEach
                            val isSelected = selectedColor.equals(hex, ignoreCase = true)
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(Color(argb))
                                    .border(
                                        width = if (isSelected) 2.5.dp else 1.dp,
                                        color = if (isSelected) {
                                            MaterialTheme.colorScheme.onSurface
                                        } else {
                                            Color.Transparent
                                        },
                                        shape = CircleShape,
                                    )
                                    .clickable { selectedColor = hex },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(tagName.trim(), watched, hidden, selectedColor, weight) },
                enabled = !isNew || tagName.isNotBlank(),
            ) {
                Text(text = stringResource(android.R.string.ok))
            }
        },
        dismissButton = {
            Row {
                if (onDelete != null) {
                    TextButton(onClick = onDelete) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.delete),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text(text = stringResource(android.R.string.cancel))
                }
            }
        },
    )
}
