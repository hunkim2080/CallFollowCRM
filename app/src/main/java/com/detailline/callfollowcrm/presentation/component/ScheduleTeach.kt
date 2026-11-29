package com.detailline.callfollowcrm.presentation.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import com.detailline.callfollowcrm.presentation.theme.AppShape
import com.detailline.callfollowcrm.presentation.theme.AppSpace
import com.detailline.callfollowcrm.presentation.theme.AppTheme
import com.detailline.callfollowcrm.presentation.theme.AppType
import com.detailline.callfollowcrm.presentation.theme.TossBlue

/**
 * 📅 **"문자 속 날짜로 일정 등록" 알려주기 — "더 잘 쓰게" 1호** (2026-11-29 사장님 승인 · 프로토 GRtkkYbdvtYevKPHydonLh)
 *
 * 기능(문자 속 날짜 = 파란 링크 → 톡 누르면 시공일 등록)은 이미 있다. 처음 쓰는 분이 **그게 눌리는 줄 모르는 것**만 푼다.
 *   ① [ScheduleCoachCard] — 날짜 링크 든 대화를 **처음 열 때** 채팅 위에 한 번(본 것은 hintSeen 에 기록).
 *   ② [ScheduleTabTip] — 일정 탭에 어렵게 온 사람(빈 날)에게 더 쉬운 길 안내.
 * 둘 다 같은 생각이라 여기 한곳에(§12). "본 것" 기억은 화면이 prefs.hintSeen 으로.
 */

/** 채팅 상단 코치 — 날짜 링크 든 대화 처음 열 때 한 번. [알겠어요] 로 닫음(화면이 hintSeen 기록). */
@Composable
fun ScheduleCoachCard(onClose: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = AppSpace.s16, vertical = AppSpace.s8)
            .clip(AppShape.md)
            .background(AppTheme.colors.primaryBg)
            .padding(start = AppSpace.s12, end = AppSpace.s12, top = AppSpace.s12, bottom = AppSpace.s12),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.DateRange, contentDescription = null, tint = TossBlue, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(AppSpace.s12))
        Column(Modifier.weight(1f)) {
            Text(
                "문자 속 파란 날짜를 톡 눌러보세요",
                style = AppType.headline,
                color = AppTheme.colors.text
            )
            Spacer(Modifier.height(AppSpace.s2))
            Text(
                "바로 이 고객 시공일로 등록돼요 — 일정 탭 안 가도 돼요",
                style = AppType.caption,
                color = AppTheme.colors.textSub
            )
        }
        Spacer(Modifier.width(AppSpace.s8))
        Row(
            Modifier
                .clip(AppShape.sm)
                .background(TossBlue)
                .clickable { onClose() }
                .padding(horizontal = AppSpace.s12, vertical = AppSpace.s8),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("알겠어요", style = AppType.label, color = Color.White)
        }
    }
}

/** 일정 탭 빈 날 — "더 쉬운 방법" 안내. [알겠어요] 로 닫음(화면이 hintSeen 기록). '직접 추가'는 막지 않는다. */
@Composable
fun ScheduleTabTip(onClose: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = AppSpace.s16, vertical = AppSpace.s8)
            .clip(AppShape.lg)
            .background(AppTheme.colors.primaryBg)
            .padding(AppSpace.s16)
    ) {
        Text(
            "더 쉬운 방법이 있어요",
            style = AppType.headline,
            color = AppTheme.colors.primaryText
        )
        Spacer(Modifier.height(AppSpace.s8))
        Text(
            "고객 문자 속 날짜(파란 글자)를 톡 누르면, 그 날짜가 여기 일정으로 자동 등록돼요. 일일이 입력 안 해도 돼요.",
            style = AppType.body,
            color = AppTheme.colors.text
        )
        Spacer(Modifier.height(AppSpace.s12))
        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
            Row(
                Modifier
                    .clip(AppShape.sm)
                    .background(TossBlue)
                    .clickable { onClose() }
                    .padding(horizontal = AppSpace.s16, vertical = AppSpace.s8),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("알겠어요", style = AppType.label, color = Color.White)
            }
        }
    }
}
