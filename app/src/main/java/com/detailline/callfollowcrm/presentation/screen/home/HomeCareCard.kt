package com.detailline.callfollowcrm.presentation.screen.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.detailline.callfollowcrm.domain.care.CareItem
import com.detailline.callfollowcrm.domain.care.CareKind
import com.detailline.callfollowcrm.presentation.theme.AppTheme
import com.detailline.callfollowcrm.presentation.theme.AppType
import com.detailline.callfollowcrm.presentation.theme.TossBlue
import com.detailline.callfollowcrm.presentation.theme.TossBlueSoft
import com.detailline.callfollowcrm.presentation.theme.TossTextPrimary
import com.detailline.callfollowcrm.presentation.theme.TossTextSecondary
import com.detailline.callfollowcrm.presentation.util.showBrief
import com.detailline.callfollowcrm.util.DateTimeUtils
import com.detailline.callfollowcrm.util.PhoneNumberFormatter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * ⑦ 홈 「오늘 챙길거리」 — 손님이 말한 날 며칠 전부터 올라오는 제안 카드. (2026-12-31 사장님)
 *   - 각 줄은 홈의 다른 알림과 같은 틀([InboxAlert]) — 탭하면 그 손님 대화로(거기서 전화·문자).
 *   - 길게 누르면 「나중에」(접기, 되돌리기 가능). 띄울 날짜 범위는 머리의 「N일 전부터 ▾」로 바꾼다.
 *   - 날짜 뽑기·창·중복은 전부 `domain/care` — 안 뽑히면 안 띄운다(지어내기 0).
 */
@Composable
internal fun HomeCareSection(
    viewModel: HomeViewModel,
    snackbar: SnackbarHostState,
    scope: CoroutineScope,
    nowMs: Long = System.currentTimeMillis(),
    onOpen: (phone: String, customerId: Long?) -> Unit
) {
    val items by viewModel.careItems.collectAsState()
    if (items.isEmpty()) return
    val daysBefore by viewModel.careDaysBefore.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("오늘 챙길거리", style = AppType.title, color = TossTextPrimary)
            Spacer(Modifier.width(6.dp))
            Text("${items.size}", style = AppType.title, color = TossBlue)
            Spacer(Modifier.weight(1f))
            CareDaysSelector(daysBefore) { viewModel.setCareDaysBefore(it) }
        }
        val todayStart = DateTimeUtils.startOfDay(nowMs)
        for (item in items) {
            val dName = item.name?.takeIf { it.isNotBlank() }
                ?: PhoneNumberFormatter.format(item.phone)
            InboxAlert(
                accent = TossBlue,
                accentTint = TossBlueSoft,
                icon = Icons.Default.EventAvailable,
                title = dName,
                tagText = dLabel(item.dueDateMs, todayStart),
                tagBg = AppTheme.colors.primaryBg,
                tagFg = TossBlue,
                sub = careSub(item),
                goLabel = "열기",
                onClick = { onOpen(item.phone, item.customerId) },
                onLongClick = {
                    viewModel.dismissCare(item.key)
                    scope.launch {
                        val r = snackbar.showBrief("나중에 챙길게요", actionLabel = "되돌리기")
                        if (r == SnackbarResult.ActionPerformed) viewModel.restoreCare(item.key)
                    }
                }
            )
        }
    }
}

/** 남은 날 딱지: 오늘 / 내일 / D-N. */
private fun dLabel(dueMs: Long, todayStart: Long): String {
    val days = ((DateTimeUtils.startOfDay(dueMs) - todayStart) / (24L * 60 * 60 * 1000)).toInt()
    return when {
        days <= 0 -> "오늘"
        days == 1 -> "내일"
        else -> "D-$days"
    }
}

/** 부제: 손님이 한 말 + 어디서(통화/문자). */
private fun careSub(item: CareItem): String {
    val src = if (item.kind == CareKind.CALL) "통화" else "문자"
    val q = item.quote.take(40)
    return if (q.isBlank()) "$src 에서 날짜 얘기" else "“$q” · $src"
}

@Composable
private fun CareDaysSelector(daysBefore: Int, onSet: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            modifier = Modifier
                .clickable { open = true }
                .height(28.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("${daysBefore}일 전부터", style = AppType.caption, color = TossTextSecondary)
            Icon(
                Icons.Default.ArrowDropDown, null,
                tint = TossTextSecondary, modifier = Modifier.width(18.dp)
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (d in listOf(3, 5, 7, 10, 14)) {
                DropdownMenuItem(
                    text = { Text("${d}일 전부터", style = AppType.body) },
                    onClick = { onSet(d); open = false }
                )
            }
        }
    }
}
