package com.tosuite.kagetv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tosuite.kagetv.data.I18n

/**
 * Computes the global 3-level breadcrumb segments (Server › Feature › Detail),
 * collapsing deeply nested stacks (e.g. Detail ↔ PersonWorks) to Server › … › Parent › Current.
 */
fun buildBreadcrumbSegments(
    serverName: String,
    backStack: List<Screen>,
    activeDetailTitle: String? = null
): List<String> {
    val current = backStack.lastOrNull() ?: return emptyList()
    if (current is Screen.Home || current is Screen.Player) return emptyList()
    if (serverName.isBlank()) return emptyList()

    val raw = mutableListOf(serverName)

    // Edge case: Home -> Detail (from Continue Watching) inserts virtual level 2
    if (backStack.size == 2 && backStack[0] is Screen.Home && backStack[1] is Screen.Detail) {
        raw += I18n.t("sec_resume")
    }

    backStack.forEachIndexed { idx, screen ->
        val label = when (screen) {
            is Screen.Home, is Screen.Player -> ""
            is Screen.Library -> screen.library.name
            is Screen.Favorites -> I18n.t("tab_favorites")
            is Screen.Search -> I18n.t("tab_search")
            is Screen.Settings -> I18n.t("tab_settings")
            is Screen.PersonWorks -> screen.person.name
            is Screen.Login -> if (screen.editIndex >= 0) I18n.t("sec_servers") else I18n.t("add_server").removePrefix("+ ").trim()
            is Screen.Detail -> {
                if (idx == backStack.lastIndex && !activeDetailTitle.isNullOrBlank()) {
                    activeDetailTitle
                } else if (screen.item.type == "Episode" && screen.item.seriesName.isNotBlank()) {
                    screen.item.seriesName
                } else {
                    screen.item.name
                }
            }
        }
        if (label.isNotBlank()) {
            raw += label
        }
    }

    if (raw.size <= 1) return emptyList()
    return if (raw.size <= 3) {
        raw
    } else {
        listOf(raw.first(), "…", raw[raw.size - 2], raw.last())
    }
}

@Composable
fun BreadcrumbBar(segments: List<String>) {
    if (segments.isEmpty()) return
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(KageColors.Bg)
            .padding(start = 36.dp, end = 36.dp, top = 12.dp, bottom = 0.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        segments.forEachIndexed { idx, seg ->
            if (idx > 0) {
                Text(
                    text = "›",
                    color = KageColors.TextDim.copy(alpha = 0.65f),
                    fontSize = 12.sp,
                    maxLines = 1
                )
            }
            val isLast = idx == segments.lastIndex
            val segMod = when {
                isLast -> Modifier.weight(1f, fill = false)
                idx == 0 -> Modifier.widthIn(max = 180.dp)
                seg == "…" -> Modifier
                else -> Modifier.widthIn(max = 220.dp)
            }
            Text(
                text = seg,
                color = if (isLast) KageColors.Accent else KageColors.TextDim,
                fontSize = 12.sp,
                fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = segMod
            )
        }
    }
}
