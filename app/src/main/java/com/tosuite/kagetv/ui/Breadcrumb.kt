package com.tosuite.kagetv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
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

fun KageViewModel.breadcrumbParentSegments(): List<String> {
    val serverName = cfg.currentServer()?.displayName().orEmpty()
    val activeDetailTitle = if (currentScreen is Screen.Detail) detailItem?.name else null
    val full = buildBreadcrumbSegments(serverName, backStack.toList(), activeDetailTitle)
    return if (full.size > 1) full.dropLast(1) else emptyList()
}

/**
 * Inline merged header: dim parent breadcrumb segments + bold current screen title + optional count suffix.
 * Shares the same single row as page controls without consuming an extra top bar.
 */
@Composable
fun BreadcrumbTitle(
    prefixSegments: List<String>,
    title: String,
    suffix: String = "",
    titleFontSize: TextUnit = 20.sp,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        prefixSegments.forEachIndexed { idx, seg ->
            val segMod = when {
                seg == "…" -> Modifier
                idx == 0 -> Modifier.widthIn(max = 130.dp)
                else -> Modifier.widthIn(max = 150.dp)
            }
            Text(
                text = seg,
                color = KageColors.TextDim,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = segMod
            )
            Text(
                text = "›",
                color = KageColors.TextDim.copy(alpha = 0.65f),
                fontSize = 13.sp,
                maxLines = 1
            )
        }
        Text(
            text = title,
            color = KageColors.Accent,
            fontSize = titleFontSize,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
        if (suffix.isNotBlank()) {
            Text(
                text = suffix,
                color = KageColors.TextDim,
                fontSize = 13.sp,
                maxLines = 1
            )
        }
    }
}

/**
 * Compact dim parent-only breadcrumb trail (e.g. placed directly above DetailScreen's movie title).
 */
@Composable
fun BreadcrumbPrefixRow(
    segments: List<String>,
    modifier: Modifier = Modifier
) {
    if (segments.isEmpty()) return
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        segments.forEachIndexed { idx, seg ->
            if (idx > 0) {
                Text(
                    text = "›",
                    color = KageColors.TextDim.copy(alpha = 0.6f),
                    fontSize = 12.sp,
                    maxLines = 1
                )
            }
            val segMod = when {
                seg == "…" -> Modifier
                idx == 0 -> Modifier.widthIn(max = 160.dp)
                else -> Modifier.widthIn(max = 200.dp)
            }
            Text(
                text = seg,
                color = KageColors.TextDim,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = segMod
            )
        }
    }
}
