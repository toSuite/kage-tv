package com.tosuite.kagetv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tosuite.kagetv.BuildConfig
import com.tosuite.kagetv.data.I18n

@Composable
fun LoginScreen(vm: KageViewModel, editIndex: Int) {
    val existing = vm.cfg.servers.getOrNull(editIndex)
    var url by remember(editIndex) { mutableStateOf(existing?.url ?: "https://") }
    var username by remember(editIndex) { mutableStateOf(existing?.username ?: "") }
    var password by remember(editIndex) { mutableStateOf("") }
    var alias by remember(editIndex) { mutableStateOf(existing?.name ?: "") }
    var customUa by remember(editIndex) { mutableStateOf(existing?.userAgent ?: "") }
    var versionTaps by remember { mutableIntStateOf(0) }
    var versionFocused by remember { mutableStateOf(false) }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = KageColors.Focus,
        unfocusedBorderColor = KageColors.Border,
        focusedTextColor = KageColors.Text,
        unfocusedTextColor = KageColors.Text,
        focusedLabelColor = KageColors.Focus,
        unfocusedLabelColor = KageColors.TextDim,
        cursorColor = KageColors.Focus
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(KageColors.Bg)
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 620.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(KageColors.Surface)
                .verticalScroll(rememberScrollState())
                .padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .onFocusChanged { versionFocused = it.isFocused }
                    .clickable {
                        if (versionTaps < 5) versionTaps++
                    }
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            ) {
                Text("▶ kage", color = if (versionFocused) KageColors.Focus else KageColors.Accent, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Text(BuildConfig.VERSION_NAME, color = if (versionFocused) KageColors.Focus else KageColors.TextDim, fontSize = 14.sp)
            }
            if (versionTaps >= 5) {
                TvChip(
                    label = "⬇ Import Backup",
                    onClick = { vm.importUserData() }
                )
            }
            BreadcrumbTitle(
                prefixSegments = vm.breadcrumbParentSegments(),
                title = I18n.t("login_title"),
                titleFontSize = 18.sp
            )

            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text(I18n.t("login_url")) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = username,
                onValueChange = { username = it },
                label = { Text(I18n.t("login_user")) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text(I18n.t("login_pass")) },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = alias,
                onValueChange = { alias = it },
                label = { Text(I18n.t("login_alias")) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = customUa,
                onValueChange = { customUa = it },
                label = { Text(I18n.t("login_ua")) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth()
            )

            if (vm.errorMsg.isNotBlank()) {
                Text(vm.errorMsg, color = KageColors.Error, fontSize = 13.sp)
            }

            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvChip(
                    label = if (vm.loading) I18n.t("loading") else I18n.t("login_submit"),
                    active = true,
                    onClick = {
                        if (!vm.loading) {
                            vm.loginServer(url, username, password, alias, customUa, editIndex)
                        }
                    }
                )
                if (vm.backStack.size > 1) {
                    TvChip(
                        label = I18n.t("login_cancel"),
                        onClick = { vm.goBack() }
                    )
                }
            }
        }
    }
}
