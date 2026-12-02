package com.tosuite.kagetv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tosuite.kagetv.BuildConfig
import com.tosuite.kagetv.data.I18n
import com.tosuite.kagetv.data.ServerConfig
import kotlinx.coroutines.launch

private sealed interface SettingsConfirmAction {
    data object ClearMetaCache : SettingsConfirmAction
    data object ClearImageCache : SettingsConfirmAction
    data class DeleteServer(val server: ServerConfig) : SettingsConfirmAction
}

private fun formatCacheSize(bytes: Long): String = when {
    bytes <= 0L -> "0 B"
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> String.format("%.1f KB", bytes / 1024.0)
    bytes < 1024L * 1024L * 1024L -> String.format("%.1f MB", bytes / (1024.0 * 1024.0))
    else -> String.format("%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
}

@Composable
fun SettingsScreen(vm: KageViewModel) {
    val active = vm.cfg.currentServer()?.displayName().orEmpty()
    val scope = rememberCoroutineScope()
    val firstFocusRequester = remember { FocusRequester() }
    val langFocusRequester = remember { FocusRequester() }
    val geminiKeyFocusRequester = remember { FocusRequester() }
    val metaCacheFocusRequester = remember { FocusRequester() }
    val imageCacheFocusRequester = remember { FocusRequester() }
    var focusRestored by remember(vm.langVersion) { mutableStateOf(false) }
    var versionTaps by remember { mutableIntStateOf(0) }
    var versionFocused by remember { mutableStateOf(false) }
    var confirmAction by remember { mutableStateOf<SettingsConfirmAction?>(null) }
    var showGeminiKeyDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        vm.refreshCacheSizes()
    }

    LaunchedEffect(vm.cfg.servers.size, vm.langVersion) {
        if (!focusRestored && confirmAction == null) {
            val targetReq = if (vm.settingsLastFocusKey == "lang") langFocusRequester else firstFocusRequester
            if (targetReq.requestFocusSafely()) {
                focusRestored = true
            }
        }
    }

    fun dismissConfirm(action: SettingsConfirmAction) {
        confirmAction = null
        scope.launch {
            val returnReq = when (action) {
                is SettingsConfirmAction.ClearMetaCache -> metaCacheFocusRequester
                is SettingsConfirmAction.ClearImageCache -> imageCacheFocusRequester
                is SettingsConfirmAction.DeleteServer -> firstFocusRequester
            }
            returnReq.requestFocusSafely()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(KageColors.Bg)
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 36.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(bottom = 32.dp)
        ) {
            item {
                BreadcrumbTitle(
                    prefixSegments = vm.breadcrumbParentSegments(),
                    title = "⚙ ${I18n.t("settings_title")}",
                    titleFontSize = 22.sp
                )
            }

            // Section 1: Servers
            item {
                Text(I18n.t("sec_servers"), color = KageColors.TextDim, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            items(vm.cfg.servers.size) { idx ->
                val srv = vm.cfg.servers[idx]
                val isCur = srv.displayName() == active
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TvChip(
                        label = srv.displayName() + (if (isCur) I18n.t("active_tag") else "") + "  (${srv.username})",
                        active = isCur,
                        onClick = { vm.switchServer(srv) },
                        modifier = if (idx == 0) Modifier.focusRequester(firstFocusRequester) else Modifier
                    )
                    TvChip(
                        label = "✎",
                        onClick = { vm.navigateTo(Screen.Login(editIndex = idx)) }
                    )
                    TvChip(
                        label = I18n.t("delete_btn"),
                        onClick = { confirmAction = SettingsConfirmAction.DeleteServer(srv) }
                    )
                }
            }
            item {
                TvChip(
                    label = I18n.t("add_server"),
                    onClick = { vm.navigateTo(Screen.Login(editIndex = -1)) },
                    modifier = if (vm.cfg.servers.isEmpty()) Modifier.focusRequester(firstFocusRequester) else Modifier
                )
            }

            // Section 2: General
            item {
                Spacer(Modifier.height(6.dp))
                Text(I18n.t("sec_general"), color = KageColors.TextDim, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            item {
                val opts = I18n.SUPPORTED_PREFS
                val shownLang = (vm.pendingLanguage ?: vm.cfg.language).ifBlank { "auto" }
                val langPos = opts.indexOf(shownLang).coerceAtLeast(0) + 1
                val pendingSuffix = if (vm.pendingLanguage != null) " …" else ""
                TvChip(
                    label = "${I18n.t("setting_lang")} [$langPos/${opts.size}]: ${I18n.langDisplayName(shownLang)}$pendingSuffix",
                    onClick = { vm.cycleLanguage() },
                    modifier = Modifier.focusRequester(langFocusRequester)
                )
            }
            item {
                val apLabel = if (vm.cfg.autoPlayNext) I18n.t("on") else I18n.t("off")
                TvChip(
                    label = "${I18n.t("setting_autoplay")}: $apLabel",
                    onClick = { vm.toggleAutoPlayNext() }
                )
            }
            item {
                val rawKey = vm.cfg.geminiApiKey.trim()
                val keyStatus = when {
                    rawKey.isBlank() -> I18n.t("gemini_key_unset")
                    rawKey.length > 10 -> "${rawKey.take(4)}…${rawKey.takeLast(4)}"
                    else -> "••••"
                }
                TvChip(
                    label = "${I18n.t("setting_gemini_key")}: $keyStatus",
                    active = rawKey.isNotBlank(),
                    onClick = { showGeminiKeyDialog = true },
                    modifier = Modifier.focusRequester(geminiKeyFocusRequester)
                )
            }
            item {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TvChip(
                        label = "${I18n.t("setting_clear_meta_cache")} (${formatCacheSize(vm.metadataCacheBytes)})",
                        onClick = { confirmAction = SettingsConfirmAction.ClearMetaCache },
                        modifier = Modifier.focusRequester(metaCacheFocusRequester)
                    )
                    TvChip(
                        label = "${I18n.t("setting_clear_image_cache")} (${formatCacheSize(vm.imageCacheBytes)})",
                        onClick = { confirmAction = SettingsConfirmAction.ClearImageCache },
                        modifier = Modifier.focusRequester(imageCacheFocusRequester)
                    )
                }
            }
            if (vm.statusMsg.isNotBlank()) {
                item {
                    Text("• ${vm.statusMsg}", color = KageColors.Focus, fontSize = 13.sp)
                }
            }

            // Section 3: About (dynamic version + GitHub repo URL; 5x click on version unlocks backup tools)
            item {
                Spacer(Modifier.height(8.dp))
                Text(I18n.t("sec_about"), color = KageColors.TextDim, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "${I18n.t("version_label")}: ${BuildConfig.VERSION_NAME}",
                    color = if (versionFocused) KageColors.Focus else KageColors.Text,
                    fontSize = 14.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .onFocusChanged { versionFocused = it.isFocused }
                        .clickable {
                            if (versionTaps < 5) versionTaps++
                        }
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                )
                Text("${I18n.t("github_label")}: ${BuildConfig.REPO_URL}", color = KageColors.TextDim, fontSize = 14.sp)
            }

            if (versionTaps >= 5) {
                item {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TvChip(
                            label = "⬆ Export Backup",
                            onClick = { vm.exportUserData() }
                        )
                        TvChip(
                            label = "⬇ Import Backup",
                            onClick = { vm.importUserData() }
                        )
                    }
                }
                if (vm.errorMsg.isNotBlank()) {
                    item {
                        Text("• ${vm.errorMsg}", color = KageColors.Error, fontSize = 13.sp)
                    }
                }
            }
        }

        // Confirmation dialog overlay for destructive actions (Delete Server / Clear Cache)
        val pending = confirmAction
        if (pending != null) {
            BackHandler(enabled = true) {
                dismissConfirm(pending)
            }
            val message = when (pending) {
                is SettingsConfirmAction.ClearMetaCache ->
                    I18n.tf("confirm_clear_meta", formatCacheSize(vm.metadataCacheBytes))
                is SettingsConfirmAction.ClearImageCache ->
                    I18n.tf("confirm_clear_image", formatCacheSize(vm.imageCacheBytes))
                is SettingsConfirmAction.DeleteServer ->
                    I18n.tf("confirm_delete_server", pending.server.displayName())
            }
            SettingsConfirmOverlay(
                title = I18n.t("confirm_title"),
                message = message,
                onCancel = { dismissConfirm(pending) },
                onConfirm = {
                    when (pending) {
                        is SettingsConfirmAction.ClearMetaCache -> vm.clearMetadataCache()
                        is SettingsConfirmAction.ClearImageCache -> vm.clearImageCache()
                        is SettingsConfirmAction.DeleteServer -> vm.deleteServer(pending.server)
                    }
                    dismissConfirm(pending)
                }
            )
        }

        if (showGeminiKeyDialog) {
            BackHandler(enabled = true) {
                showGeminiKeyDialog = false
                scope.launch { geminiKeyFocusRequester.requestFocusSafely() }
            }
            GeminiKeyOverlay(
                initialKey = vm.cfg.geminiApiKey,
                onDismiss = {
                    showGeminiKeyDialog = false
                    scope.launch { geminiKeyFocusRequester.requestFocusSafely() }
                },
                onSave = { newKey ->
                    vm.setGeminiApiKey(newKey)
                    showGeminiKeyDialog = false
                    scope.launch { geminiKeyFocusRequester.requestFocusSafely() }
                }
            )
        }
    }
}

@Composable
private fun GeminiKeyOverlay(
    initialKey: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var text by remember(initialKey) { mutableStateOf(initialKey) }
    val fieldFocusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        fieldFocusRequester.requestFocusSafely()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xAA000000)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = 460.dp, max = 600.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(KageColors.Surface)
                .border(1.5.dp, KageColors.Border, RoundedCornerShape(14.dp))
                .padding(horizontal = 28.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = I18n.t("setting_gemini_key"),
                color = KageColors.Accent,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text(I18n.t("gemini_key_hint"), color = KageColors.TextDim, fontSize = 13.sp) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onSave(text) }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = KageColors.Focus,
                    unfocusedBorderColor = KageColors.Border,
                    focusedTextColor = KageColors.Text,
                    unfocusedTextColor = KageColors.Text,
                    cursorColor = KageColors.Focus
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(fieldFocusRequester)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)
            ) {
                if (initialKey.isNotBlank()) {
                    TvChip(
                        label = I18n.t("clear_btn"),
                        onClick = { onSave("") }
                    )
                }
                TvChip(
                    label = I18n.t("cancel_btn"),
                    onClick = onDismiss
                )
                TvChip(
                    label = I18n.t("save_btn"),
                    active = true,
                    onClick = { onSave(text) }
                )
            }
        }
    }
}

@Composable
private fun SettingsConfirmOverlay(
    title: String,
    message: String,
    onCancel: () -> Unit,
    onConfirm: () -> Unit
) {
    val cancelFocusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        cancelFocusRequester.requestFocusSafely()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xAA000000)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = 380.dp, max = 520.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(KageColors.Surface)
                .border(1.5.dp, KageColors.Border, RoundedCornerShape(14.dp))
                .padding(horizontal = 28.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = title,
                color = KageColors.Accent,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = message,
                color = KageColors.Text,
                fontSize = 14.sp,
                lineHeight = 20.sp
            )
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)
            ) {
                TvChip(
                    label = I18n.t("cancel_btn"),
                    onClick = onCancel,
                    modifier = Modifier.focusRequester(cancelFocusRequester)
                )
                TvChip(
                    label = I18n.t("confirm_btn"),
                    active = true,
                    onClick = onConfirm
                )
            }
        }
    }
}
