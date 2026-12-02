package com.tosuite.kagetv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tosuite.kagetv.BuildConfig
import com.tosuite.kagetv.data.I18n

@Composable
fun SettingsScreen(vm: KageViewModel) {
    val active = vm.cfg.currentServer()?.displayName().orEmpty()
    val firstFocusRequester = remember { FocusRequester() }
    val langFocusRequester = remember { FocusRequester() }
    var focusRestored by remember(vm.langVersion) { mutableStateOf(false) }
    var versionTaps by remember { mutableIntStateOf(0) }
    var versionFocused by remember { mutableStateOf(false) }

    LaunchedEffect(vm.cfg.servers.size, vm.langVersion) {
        if (!focusRestored) {
            val targetReq = if (vm.settingsLastFocusKey == "lang") langFocusRequester else firstFocusRequester
            if (targetReq.requestFocusSafely()) {
                focusRestored = true
            }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(KageColors.Bg)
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
                    onClick = { vm.deleteServer(srv) }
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
            TvChip(
                label = I18n.t("setting_clear_cache"),
                onClick = { vm.clearAllCache() }
            )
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
}
