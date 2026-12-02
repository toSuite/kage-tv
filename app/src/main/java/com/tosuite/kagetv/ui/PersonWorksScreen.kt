package com.tosuite.kagetv.ui

import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tosuite.kagetv.data.AiReviewResult
import com.tosuite.kagetv.data.EmbyItem
import com.tosuite.kagetv.data.I18n
import com.tosuite.kagetv.data.PersonRef
import kotlinx.coroutines.launch

@Composable
fun PersonWorksScreen(vm: KageViewModel, person: PersonRef) {
    val client = vm.client ?: return
    val scope = rememberCoroutineScope()
    val aiBioFocusRequester = remember { FocusRequester() }

    val getCachedPeople: (EmbyItem) -> List<PersonRef>? = remember(client) {
        { target ->
            val id = if (target.type == "Episode" && target.seriesId.isNotBlank()) target.seriesId else target.id
            client.getCachedItem(id)?.people
        }
    }
    val loadPeople: suspend (EmbyItem) -> List<PersonRef> = remember(client) {
        { target ->
            val id = if (target.type == "Episode" && target.seriesId.isNotBlank()) target.seriesId else target.id
            client.getItem(id).people
        }
    }
    val personAvatarUrl: (String) -> String = remember(client) {
        { pid -> client.personThumbUrl(pid, 160) }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LocalMediaCollectionView(
            title = person.name,
            breadcrumbPrefix = vm.breadcrumbParentSegments(),
            stateKey = person.id,
            items = vm.personWorks,
            loading = vm.loading,
            initialState = vm.getPersonWorksState(person.id),
            onPersistState = { vm.updatePersonWorksState(person.id, it) },
            posterUrl = { client.posterUrl(it, 260) },
            getCachedPeople = getCachedPeople,
            loadPeople = loadPeople,
            personAvatarUrl = personAvatarUrl,
            headerAction = if (vm.cfg.geminiApiKey.isNotBlank()) {
                {
                    TvChip(
                        label = I18n.t("ai_review_btn"),
                        onClick = { vm.openPersonAiBio(person) },
                        modifier = Modifier.focusRequester(aiBioFocusRequester)
                    )
                }
            } else null,
            onItemClick = { vm.navigateTo(Screen.Detail(it)) }
        )

        if (vm.personAiBioOpen) {
            BackHandler(enabled = true) {
                vm.closePersonAiBio()
                scope.launch { aiBioFocusRequester.requestFocusSafely() }
            }
            PersonAiBioOverlay(
                personName = person.name,
                loading = vm.personAiBioLoading,
                bio = vm.personAiBio,
                errorMsg = vm.personAiBioError,
                onClose = {
                    vm.closePersonAiBio()
                    scope.launch { aiBioFocusRequester.requestFocusSafely() }
                }
            )
        }
    }
}

@Composable
private fun PersonAiBioOverlay(
    personName: String,
    loading: Boolean,
    bio: AiReviewResult?,
    errorMsg: String,
    onClose: () -> Unit
) {
    val closeFocusRequester = remember { FocusRequester() }
    val scrollState = rememberScrollState()
    val overlayScope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        closeFocusRequester.requestFocusSafely()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xB8000000))
            .onPreviewKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (ev.nativeKeyEvent.keyCode) {
                    AndroidKeyEvent.KEYCODE_DPAD_UP -> {
                        overlayScope.launch {
                            scrollState.animateScrollTo((scrollState.value - 140).coerceAtLeast(0))
                        }
                        true
                    }
                    AndroidKeyEvent.KEYCODE_DPAD_DOWN -> {
                        overlayScope.launch {
                            scrollState.animateScrollTo((scrollState.value + 140).coerceAtMost(scrollState.maxValue))
                        }
                        true
                    }
                    else -> false
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = 580.dp, max = 760.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(KageColors.Surface)
                .border(1.5.dp, KageColors.Border, RoundedCornerShape(16.dp))
                .padding(horizontal = 26.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${I18n.t("ai_review_btn")} · $personName",
                    color = KageColors.Accent,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (bio != null && !loading) {
                    val badge = if (bio.fromCache) I18n.t("ai_review_cached") else I18n.t("ai_review_live")
                    val scrollHint = if (scrollState.maxValue > 0) "↑↓ · " else ""
                    Text(
                        text = "$scrollHint$badge",
                        color = KageColors.TextDim,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(start = 12.dp)
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 140.dp, max = 380.dp)
                    .verticalScroll(scrollState),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                when {
                    loading -> {
                        Text(
                            text = I18n.t("ai_review_loading"),
                            color = KageColors.TextDim,
                            fontSize = 15.sp
                        )
                    }
                    errorMsg.isNotBlank() -> {
                        Text(
                            text = errorMsg,
                            color = KageColors.Error,
                            fontSize = 14.sp,
                            lineHeight = 20.sp
                        )
                    }
                    bio != null -> {
                        val lines = bio.text.lines().map { it.trim() }.filter { it.isNotBlank() }
                        lines.forEach { line ->
                            val isFact = line.startsWith("✦")
                            Text(
                                text = line,
                                color = if (isFact) KageColors.Accent else KageColors.Text,
                                fontSize = if (isFact) 13.5.sp else 14.sp,
                                lineHeight = 22.sp
                            )
                        }
                        if (bio.sources.isNotEmpty()) {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "${I18n.t("ai_review_live")}: ${bio.sources.joinToString(" · ")}",
                                color = KageColors.TextDim,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TvChip(
                    label = I18n.t("close_btn"),
                    active = true,
                    onClick = onClose,
                    modifier = Modifier.focusRequester(closeFocusRequester)
                )
            }
        }
    }
}
