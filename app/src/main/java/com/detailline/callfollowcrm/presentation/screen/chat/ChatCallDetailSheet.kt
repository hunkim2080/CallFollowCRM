@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.detailline.callfollowcrm.presentation.screen.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import com.detailline.callfollowcrm.data.local.entity.CallRecordEntity
import com.detailline.callfollowcrm.data.local.entity.CallSummaryEntity
import com.detailline.callfollowcrm.domain.model.CallType
import com.detailline.callfollowcrm.presentation.theme.AppShape
import com.detailline.callfollowcrm.presentation.theme.AppSpace
import com.detailline.callfollowcrm.presentation.theme.AppTheme
import com.detailline.callfollowcrm.presentation.theme.AppType
import com.detailline.callfollowcrm.presentation.theme.Pretendard
import com.detailline.callfollowcrm.presentation.theme.TossBlue
import com.detailline.callfollowcrm.presentation.theme.TossGrayBg
import com.detailline.callfollowcrm.presentation.theme.TossTextPrimary
import com.detailline.callfollowcrm.presentation.theme.TossTextSecondary
import com.detailline.callfollowcrm.presentation.theme.TossTextTertiary
import com.detailline.callfollowcrm.presentation.util.bottomBarClearance
import com.detailline.callfollowcrm.util.DateTimeUtils
import kotlinx.coroutines.launch

/**
 * 한 통화의 **파생 상태** — 요약(matched)·요약중·다시요약중·녹음·녹음없음 판정 한 묶음.
 *   채팅 통화카드와 통화상세 시트가 **같은 셈**(ChatScreen 의 callViewFor)으로 만든다 — 두 벌 금지(§12).
 */
internal data class CallCardView(
    val summary: CallSummaryEntity?,
    val summarizing: Boolean,
    val redoing: Boolean,
    val audioUri: String?,
    val audioDurationMs: Long?,
    val noRecordingHere: Boolean,
    val noRecordingWhy: String?,
)

/**
 * 통화 상세 — 요약·할 일·후속문자·재생기·전문. **그리는 곳은 여기 한 군데.**
 *   (전엔 CallSegment 안 ModalBottomSheet 에 박혀 있었다. 이 고객의 통화들을 좌우로 쓸어 넘기려면
 *    한 곳에서 그려야 해서 뺐다 — §12-F 잎 분리. 입구는 CallDetailPagerSheet 하나.)
 *   onClose = 시트 전체 닫기(후속문자 담을 때 등).
 */
@Composable
internal fun CallDetailBody(
    record: CallRecordEntity,
    summary: CallSummaryEntity?,
    isSummarizing: Boolean,
    isRedoing: Boolean,
    generatingFollowup: Boolean,
    audioUri: String?,
    audioDurationMs: Long?,
    recordingConnected: Boolean,
    noRecordingHere: Boolean,
    noRecordingWhy: String?,
    onUseAsDraft: (String) -> Unit,
    onDraftFromSummary: () -> Unit,
    onSummarizeCall: () -> Unit,
    onEditSummary: (String) -> Unit,
    onToggleTodo: (String) -> Unit,
    onRedoSummary: () -> Unit,
    onConnectRecording: () -> Unit,
    onClose: () -> Unit,
) {
    // 잘못된 요약을 직접 고치는 인라인 편집 상태. (2026-06-23 사장님)
    var editing by remember(summary?.id) { mutableStateOf(false) }
    var editText by remember(summary?.id) { mutableStateOf("") }
    // 탭재생 — 요약의 시각·전문 말풍선 둘 다 이걸 쓴다. tick 은 같은 데 또 눌러도 다시 트리거.
    var seekReqMs by remember(summary?.id) { mutableStateOf<Int?>(null) }
    var seekReqTick by remember(summary?.id) { mutableStateOf(0) }

    val type = runCatching { CallType.valueOf(record.callType) }.getOrNull()
    val teal = Color(0xFF1E6E6A); val tealDark = Color(0xFF154D4A)
    val tealBg = AppTheme.colors.bg; val tealLine = Color(0xFFD6E6E4)
    val label = when (type) {
        CallType.INCOMING -> "수신 통화"
        CallType.OUTGOING -> "발신 통화"
        CallType.MISSED -> "부재중 전화"
        CallType.REJECTED -> "거절한 전화"
        CallType.MANUAL -> "수동 기록 통화"
        else -> "통화"
    }
    val isMissed = type == CallType.MISSED || type == CallType.REJECTED
    val callIconBg = if (isMissed) AppTheme.colors.unpaidBg else AppTheme.colors.primaryBg
    val callIconTint = if (isMissed) AppTheme.colors.unpaid else AppTheme.colors.primary
    val callLabelColor = if (isMissed) AppTheme.colors.unpaidText else AppTheme.colors.text
    val durLabel = formatCallDuration(record.duration)
    val tags = remember(summary?.id, summary?.tagsJson) {
        parseCallTags(summary?.tagsJson).ifEmpty {
            listOfNotNull(summary?.space, summary?.problem, summary?.schedule)
        }.map { it.trim() }.filter { it.isNotBlank() }.take(3)
    }
    val transcript = summary?.transcriptText?.trim()?.takeIf { it.isNotBlank() }

    Column(
        Modifier.fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .bottomBarClearance(extra = 20.dp)
    ) {
        // shead — 📞 통화 · 길이 · 시각 (프로토 .shead)
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 8.dp)) {
            Box(Modifier.size(32.dp).clip(RoundedCornerShape(50)).background(callIconBg), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Phone, contentDescription = null, tint = callIconTint, modifier = Modifier.size(15.dp))
            }
            Spacer(Modifier.width(9.dp))
            Column {
                Text(label, fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold, color = callLabelColor)
                Text(
                    buildString { durLabel?.let { append(it); append(" · ") }; append(DateTimeUtils.formatShort(record.endedAt)) },
                    fontSize = 11.sp, color = AppTheme.colors.textSub, fontWeight = FontWeight.Medium
                )
            }
        }

        // ⏱ 시간 구간을 버리지 않는다 — 원본 줄(시각·화자 붙은 채)을 들고 그릴 때 넘긴다. (2026-09-25)
        val rawSummaryLines =
            com.detailline.callfollowcrm.util.CallSummaryLines.rawLines(summary?.summaryText)
        val summaryTitle = summary?.title?.takeIf { it.isNotBlank() }

        // ── 다시 요약하는 중 ── (옛 요약 바로 위 띠, 2026-09-25 사장님)
        if (isRedoing) {
            Row(
                Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFFDFF1ED)).padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator(color = Color(0xFF0E9E90), strokeWidth = 2.dp, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(8.dp))
                Column {
                    Text(
                        "다시 요약하는 중…",
                        color = Color(0xFF0A7D72), fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        "통화가 길면 몇 분 걸려요. 다 되면 알려드릴게요.",
                        color = Color(0xFF3E8C82), fontSize = 11.sp, fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        // 부재중·거절·0초는 요약할 내용이 없음 → 요약 버튼 숨김.
        val summarizable = type != CallType.MISSED && type != CallType.REJECTED && record.duration > 0

        val bullets = rawSummaryLines.mapNotNull {
            com.detailline.callfollowcrm.util.CallSummaryLines.parseOne(it)?.text
        }

        if (bullets.isEmpty()) {
            when {
                isSummarizing -> {
                    Row(
                        Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFFDFF1ED)).padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(color = Color(0xFF0E9E90), strokeWidth = 2.dp, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("통화 내용 요약 중…", color = Color(0xFF0A7D72), fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold)
                    }
                }
                // 🈳 찾아봤는데 녹음이 없던 통화 (2026-09-28 사장님)
                summarizable && recordingConnected && noRecordingHere -> {
                    Column(
                        Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(10.dp))
                            .background(AppTheme.colors.bg).padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Text("이 통화는 녹음이 없어요 · 요약할 내용이 없어요",
                            style = AppType.caption, color = AppTheme.colors.textSub)
                        Spacer(Modifier.height(2.dp))
                        Text(noRecordingWhy ?: "짧은 통화나 안 받은 전화는 녹음이 안 남을 때가 있어요",
                            style = AppType.caption, color = AppTheme.colors.textHint)
                        Spacer(Modifier.height(7.dp))
                        Text("다시 찾아보기",
                            style = AppType.label, color = Color(0xFF0A7D72),
                            modifier = Modifier.clip(RoundedCornerShape(8.dp))
                                .clickable { onSummarizeCall() }.padding(horizontal = 8.dp, vertical = 4.dp))
                    }
                }
                summarizable && recordingConnected -> {
                    Box(
                        Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(10.dp))
                            .background(Color.White).border(1.dp, Color(0xFFBCE0D8), RoundedCornerShape(10.dp))
                            .clickable { onSummarizeCall() }.padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            com.detailline.callfollowcrm.presentation.theme.AiMark(Color(0xFF0A7D72), 14.dp, 6.dp)
                            Text("이 통화 요약하기", color = Color(0xFF0A7D72), fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
                summarizable -> {
                    Column(
                        Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(10.dp))
                            .background(AppTheme.colors.bg).padding(12.dp)
                    ) {
                        Text("통화 녹음을 연결하면 요약까지 해드려요",
                            color = TossTextSecondary, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, lineHeight = 18.sp)
                        Spacer(Modifier.height(8.dp))
                        Text("연결 설정하러 가기 ›", color = TossBlue, fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.clip(RoundedCornerShape(9.dp)).clickable { onConnectRecording() }.padding(vertical = 4.dp))
                    }
                }
                // 🈳 요약이 안 되는 통화는 왜 안 되는지를 적는다 (2026-09-27 사장님)
                else -> {
                    Text(
                        when {
                            type == CallType.MISSED ->
                                "부재중이라 남은 녹음이 없어요 · 요약할 내용이 없어요"
                            type == CallType.REJECTED ->
                                "거절한 전화라 남은 녹음이 없어요 · 요약할 내용이 없어요"
                            else ->
                                "연결되지 않은 전화라 남은 녹음이 없어요 · 요약할 내용이 없어요"
                        },
                        style = AppType.caption, color = AppTheme.colors.textHint,
                        modifier = Modifier.padding(top = AppSpace.s8)
                    )
                }
            }
        } else if (editing) {
            // 사장님이 잘못된 요약을 직접 고침 — 한 줄에 한 항목. (2026-06-23 사장님)
            Column(Modifier.padding(top = 10.dp)) {
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color.White)
                        .border(1.dp, Color(0xFFBCE0D8), RoundedCornerShape(10.dp)).padding(10.dp)
                ) {
                    BasicTextField(
                        value = editText,
                        onValueChange = { editText = it },
                        textStyle = TextStyle(fontFamily = Pretendard, fontSize = 12.5.sp, color = TossTextPrimary, lineHeight = 19.sp),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp)
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text("한 줄에 한 가지씩 적으면 깔끔해요.", fontSize = 10.5.sp, color = TossTextTertiary)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(TossGrayBg)
                            .clickable { editing = false }.padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) { Text("취소", color = TossTextSecondary, fontSize = 12.5.sp, fontWeight = FontWeight.Bold) }
                    Box(
                        Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(Color(0xFF0E9E90))
                            .clickable { onEditSummary(editText); editing = false }.padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) { Text("저장", color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold) }
                }
            }
        } else {
            // 프로토 ① (artifact SCpXieKcjBfxvRB5db9RP9) 1:1: 분류칩 → 설명형 제목 → 깔끔 불릿 → 할 일 → 파란 문자버튼.
            val firstRow = rawSummaryLines.firstOrNull()
                ?.let { com.detailline.callfollowcrm.util.CallSummaryLines.parseOne(it) }
            val oneLineTitle = firstRow?.takeIf { it.time.isBlank() && it.speaker.isBlank() }
                ?.text?.takeIf { it.isNotBlank() }
            val cardTitle = oneLineTitle ?: summaryTitle
            Column(Modifier.padding(top = 12.dp)) {
                val callCat = summary?.category?.takeIf { it.isNotBlank() }
                if (callCat != null || tags.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (callCat != null) {
                            Text(
                                callCat, style = AppType.label, color = AppTheme.colors.primaryText,
                                maxLines = 1,
                                modifier = Modifier.clip(AppShape.pill).background(AppTheme.colors.primaryBg)
                                    .padding(horizontal = AppSpace.s12, vertical = AppSpace.s4)
                            )
                        }
                        tags.forEach { t ->
                            Text(
                                "#$t", style = AppType.label, color = AppTheme.colors.textSub,
                                maxLines = 1,
                                modifier = Modifier.clip(AppShape.pill).background(AppTheme.colors.surfaceMuted)
                                    .padding(horizontal = AppSpace.s12, vertical = AppSpace.s4)
                            )
                        }
                    }
                    Spacer(Modifier.height(AppSpace.s12))
                }
                if (cardTitle != null) {
                    Text(cardTitle, style = AppType.title, color = AppTheme.colors.text)
                    Spacer(Modifier.height(AppSpace.s12))
                }
                // 🔒 그리는 곳은 CallSummaryBody 한 군데. plain=true 로 시간 뗀 깔끔 불릿.
                com.detailline.callfollowcrm.presentation.component.CallSummaryBody(
                    rawLines = rawSummaryLines,
                    skipText = oneLineTitle,
                    plain = true,
                    textColor = AppTheme.colors.text,
                    bulletColor = AppTheme.colors.primary,
                    timeColor = AppTheme.colors.textHint,
                    ownerDot = AppTheme.colors.primary,
                    customerDot = AppTheme.colors.textSub
                )
                // 📋 꼭 챙겨야 할 일(서버 todos) — 비면 아무것도 안 그림.
                com.detailline.callfollowcrm.presentation.component.CallTodoChecklist(
                    summary?.todosJson,
                    summary?.todosDoneJson,
                    modifier = Modifier.padding(top = AppSpace.s16),
                    onToggle = onToggleTodo
                )
            }
            // 「요약 수정」(작은 링크) + 「다시 요약」(돈·시간 드는 쪽, 회색). 큰 문자버튼과 떼어 오탭 방지.
            Row(
                Modifier.fillMaxWidth().padding(top = AppSpace.s4),
                horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.End)
            ) {
                if (recordingConnected && !isRedoing) {
                    Box(
                        Modifier.clip(AppShape.sm)
                            .clickable { onRedoSummary() }
                            .padding(horizontal = 10.dp, vertical = 9.dp)
                    ) {
                        Text("다시 요약", color = AppTheme.colors.textHint, style = AppType.label)
                    }
                }
                Box(
                    Modifier.clip(AppShape.sm)
                        .clickable { editText = summary?.summaryText.orEmpty(); editing = true }
                        .padding(horizontal = 10.dp, vertical = 9.dp)
                ) {
                    Text("요약 수정", color = AppTheme.colors.primaryText, style = AppType.label)
                }
            }
            // 후속 문자 — 요약 바로 아래 파란 버튼. **요약이 있으면 늘 뜬다.** (2026-12-07 사장님: 초안 유무로 숨기니 "버튼 없어졌다")
            //   · 초안(recommendedMessage) 있으면 → 시트 닫고 바로 입력칸에 담기.
            //   · 초안 없으면 → 그 자리에서 서버로 '통화요약 → 문자' 한 번 정리해 담기(onDraftFromSummary · 생성 중 스피너).
            if (bullets.isNotEmpty()) {
                val draft = summary?.recommendedMessage?.takeIf { it.isNotBlank() }
                Box(
                    Modifier.fillMaxWidth().padding(top = AppSpace.s8).clip(AppShape.md)
                        .background(AppTheme.colors.primary)
                        .clickable(enabled = !generatingFollowup) {
                            if (draft != null) { onClose(); onUseAsDraft(draft) } else onDraftFromSummary()
                        }
                        .padding(vertical = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (generatingFollowup) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(color = AppTheme.colors.textOnPrimary, strokeWidth = 2.dp, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("문자로 정리하는 중…", color = AppTheme.colors.textOnPrimary, style = AppType.headline)
                        }
                    } else {
                        Text("이 통화로 후속 문자 쓰기", color = AppTheme.colors.textOnPrimary, style = AppType.headline)
                    }
                }
            }
        }
        // 🗣️ 통화 전문 — 녹음 대화록 느낌. 재생기는 전문 위.
        val callSegments = remember(summary?.id, summary?.transcriptSegmentsJson) {
            parseTranscriptSegments(summary?.transcriptSegmentsJson)
        }
        if (audioUri != null) {
            Spacer(Modifier.height(12.dp))
            CallRecordingPlayer(audioUri = audioUri, durationHintMs = audioDurationMs,
                seekReqMs = seekReqMs, seekReqTick = seekReqTick)
        }
        var transcriptOpen by remember(summary?.id) { mutableStateOf(false) }
        if (transcript != null || callSegments.isNotEmpty()) {
            Column(Modifier.padding(top = 12.dp)) {
                // 통화 전문은 길어서 기본 접힘 — 「보기 ▾」 누르면 펼침. (2026-11-19 사장님)
                Row(
                    Modifier.fillMaxWidth().clip(AppShape.sm)
                        .clickable { transcriptOpen = !transcriptOpen }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("통화 전문", color = teal, fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.2.sp)
                    Spacer(Modifier.width(6.dp))
                    Text(if (transcriptOpen) "접기 ▴" else "보기 ▾", color = teal, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                }
                androidx.compose.animation.AnimatedVisibility(visible = transcriptOpen) {
                  Column {
                    Spacer(Modifier.height(6.dp))
                    if (callSegments.isNotEmpty()) {
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(AppTheme.colors.surface)
                            .border(1.dp, AppTheme.colors.surfacePressed, RoundedCornerShape(12.dp)).padding(9.dp)
                    ) {
                        // 범례 — 나(티얼) / 손님(흰)
                        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(8.dp).clip(RoundedCornerShape(3.dp)).background(tealBg).border(1.dp, Color(0xFFD6E6E6), RoundedCornerShape(3.dp)))
                            Spacer(Modifier.width(4.dp)); Text("나", fontSize = 9.5.sp, color = TossTextTertiary, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.width(13.dp))
                            Box(Modifier.size(8.dp).clip(RoundedCornerShape(3.dp)).background(Color.White).border(1.dp, AppTheme.colors.surfacePressed, RoundedCornerShape(3.dp)))
                            Spacer(Modifier.width(4.dp)); Text("손님", fontSize = 9.5.sp, color = TossTextTertiary, fontWeight = FontWeight.Bold)
                        }
                        if (callSegments.any { it.third != null }) {
                            Text("말풍선을 누르면 그 부분부터 들려요", fontSize = 9.5.sp, color = TossTextTertiary,
                                modifier = Modifier.padding(bottom = 5.dp))
                        }
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            // 1분 눈금 — 받아쓰기에 시각이 있는 문장에만 찍힌다.
                            var lastMin = -1
                            callSegments.forEach { (speaker, text, startMs) ->
                                val mn = startMs?.let { (it / 60000L).toInt() }
                                if (mn != null && mn > lastMin) {
                                    lastMin = mn
                                    Row(
                                        Modifier.fillMaxWidth().padding(top = if (mn == 0) 0.dp else 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("$mn:00", fontSize = 9.5.sp, fontWeight = FontWeight.ExtraBold,
                                            color = TossTextTertiary)
                                        Spacer(Modifier.width(7.dp))
                                        Box(Modifier.weight(1f).height(1.dp).background(AppTheme.colors.line))
                                    }
                                }
                                val mine = speaker == "나"
                                val shape = RoundedCornerShape(
                                    topStart = 10.dp, topEnd = 10.dp,
                                    bottomStart = if (mine) 10.dp else 3.dp,
                                    bottomEnd = if (mine) 3.dp else 10.dp
                                )
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
                                    Box(
                                        Modifier.widthIn(max = 250.dp).clip(shape)
                                            .background(if (mine) tealBg else Color.White)
                                            .border(1.dp, if (mine) tealLine else AppTheme.colors.surfacePressed, shape)
                                            .let { m -> if (startMs != null) m.clickable { seekReqMs = startMs.toInt(); seekReqTick++ } else m }
                                            .padding(start = 9.dp, end = 9.dp, top = 6.dp, bottom = 5.dp)
                                    ) {
                                        Text(text, fontSize = 12.sp, lineHeight = 17.sp,
                                            color = if (mine) tealDark else Color(0xFF3A4A4A))
                                    }
                                }
                            }
                        }
                    }
                } else if (transcript != null) {
                    Box(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(AppTheme.colors.surface)
                            .border(1.dp, AppTheme.colors.surfacePressed, RoundedCornerShape(12.dp)).padding(11.dp)
                    ) {
                        Text(transcript, fontSize = 11.5.sp, color = Color(0xFF3A4A4A), lineHeight = 17.sp)
                    }
                }
                    Text("※ 받아쓰기라 오타·구분이 정확하지 않을 수 있어요", fontSize = 9.5.sp, color = TossTextTertiary, modifier = Modifier.padding(top = 6.dp))
                  }
                }
            }
        }
    }
}

/**
 * 통화 상세 시트 — 이 고객의 통화들을 **좌우로 쓸어** 넘긴다(갤러리처럼). 부재중·거절은 빠진 목록.
 *   프로토 artifact/Ee6uhPwnbd2q7xqXutMU4D (2026-12-02 사장님 "쓸어넘기면 다음 통화 내용이 나왔으면").
 *   맨 위 = 위치 표시(‹ N/M번째 통화 · 날짜 › + 점). 그리는 내용은 CallDetailBody 한 곳.
 *
 * @param calls   이 고객 통화(시간 오름차순 · 상세가 열리는 것만 = 부재중/거절 제외)
 * @param startRecordId  탭한 통화 — 여기서 열린다
 * @param viewFor 한 통화의 파생 상태(요약·요약중 …) — 채팅카드와 같은 셈
 */
@Composable
internal fun CallDetailPagerSheet(
    calls: List<CallRecordEntity>,
    startRecordId: Long,
    viewFor: (CallRecordEntity) -> CallCardView,
    recordingConnected: Boolean,
    generatingFollowupFor: Long?,
    onUseAsDraft: (String) -> Unit,
    onDraftFromSummary: (CallSummaryEntity) -> Unit,
    onSummarizeCall: (CallRecordEntity) -> Unit,
    onEditSummary: (CallSummaryEntity, String) -> Unit,
    onToggleTodo: (CallSummaryEntity, String) -> Unit,
    onRedoSummary: (CallRecordEntity) -> Unit,
    onConnectRecording: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (calls.isEmpty()) return
    val startIdx = remember(startRecordId, calls) {
        calls.indexOfFirst { it.id == startRecordId }.coerceAtLeast(0)
    }
    val pagerState = rememberPagerState(initialPage = startIdx) { calls.size }
    val scope = rememberCoroutineScope()
    val total = calls.size

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Color.White,
        tonalElevation = 0.dp
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.94f)) {
            // ── 위치 표시(통화가 둘 이상일 때만) — ‹ N/M번째 통화 · 날짜 › + 점 ──
            if (total > 1) {
                val cur = pagerState.currentPage.coerceIn(0, total - 1)
                val rec = calls[cur]
                val type = runCatching { CallType.valueOf(rec.callType) }.getOrNull()
                val shortLabel = when (type) {
                    CallType.OUTGOING -> "발신"
                    CallType.MANUAL -> "수동 기록"
                    else -> "수신"
                }
                Row(
                    Modifier.fillMaxWidth().padding(start = 12.dp, top = 4.dp, end = 12.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PagerNavButton(chevron = "‹", enabled = cur > 0) {
                        scope.launch { pagerState.animateScrollToPage(cur - 1) }
                    }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            "${cur + 1} / $total 번째 통화",
                            fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = AppTheme.colors.text
                        )
                        Text(
                            "${DateTimeUtils.formatShort(rec.endedAt)} · $shortLabel",
                            fontSize = 11.sp, color = AppTheme.colors.textSub, fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(top = 1.dp)
                        )
                        if (total <= 8) {
                            Row(
                                Modifier.padding(top = 5.dp),
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                repeat(total) { i ->
                                    val on = i == cur
                                    Box(
                                        Modifier.height(5.dp).width(if (on) 15.dp else 5.dp)
                                            .clip(RoundedCornerShape(50))
                                            .background(if (on) AppTheme.colors.primary else AppTheme.colors.line)
                                    )
                                }
                            }
                        }
                    }
                    PagerNavButton(chevron = "›", enabled = cur < total - 1) {
                        scope.launch { pagerState.animateScrollToPage(cur + 1) }
                    }
                }
            }

            HorizontalPager(
                state = pagerState,
                verticalAlignment = Alignment.Top,
                modifier = Modifier.fillMaxWidth().weight(1f)
            ) { page ->
                val rec = calls[page]
                val v = viewFor(rec)
                CallDetailBody(
                    record = rec,
                    summary = v.summary,
                    isSummarizing = v.summarizing,
                    isRedoing = v.redoing,
                    generatingFollowup = (v.summary?.id != null && v.summary?.id == generatingFollowupFor),
                    audioUri = v.audioUri,
                    audioDurationMs = v.audioDurationMs,
                    recordingConnected = recordingConnected,
                    noRecordingHere = v.noRecordingHere,
                    noRecordingWhy = v.noRecordingWhy,
                    onUseAsDraft = onUseAsDraft,
                    onDraftFromSummary = { v.summary?.let { onDraftFromSummary(it) } },
                    onSummarizeCall = { onSummarizeCall(rec) },
                    onEditSummary = { t -> v.summary?.let { onEditSummary(it, t) } },
                    onToggleTodo = { todo -> v.summary?.let { onToggleTodo(it, todo) } },
                    onRedoSummary = { onRedoSummary(rec) },
                    onConnectRecording = onConnectRecording,
                    onClose = onDismiss,
                )
            }
        }
    }
}

@Composable
private fun PagerNavButton(
    chevron: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        Modifier.size(30.dp).clip(RoundedCornerShape(50))
            .background(if (enabled) TossGrayBg else Color.Transparent)
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        Text(
            chevron,
            fontSize = 20.sp, fontWeight = FontWeight.Bold,
            color = if (enabled) AppTheme.colors.textSub else AppTheme.colors.line
        )
    }
}
