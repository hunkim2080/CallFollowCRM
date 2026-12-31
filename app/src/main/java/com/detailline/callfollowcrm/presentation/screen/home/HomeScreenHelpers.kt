package com.detailline.callfollowcrm.presentation.screen.home

import androidx.compose.material.icons.filled.Payments
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import kotlinx.coroutines.flow.first
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallMade
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.HomeWork
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.CallMissed
import androidx.compose.material.icons.filled.CallReceived
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.pulltorefresh.PullToRefreshContainer
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.platform.LocalView
import com.detailline.callfollowcrm.presentation.util.bottomBarClearance
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.detailline.callfollowcrm.CallFollowCrmApplication
import com.detailline.callfollowcrm.presentation.component.TossBadge
import com.detailline.callfollowcrm.presentation.component.NavAppPickerDialog
import com.detailline.callfollowcrm.presentation.component.TossCard
import com.detailline.callfollowcrm.presentation.component.TossChip
import com.detailline.callfollowcrm.presentation.component.tossCardShadow
import com.detailline.callfollowcrm.presentation.theme.TossBlue
import com.detailline.callfollowcrm.presentation.theme.TossBlueDark
import com.detailline.callfollowcrm.presentation.theme.TossBlueSoft
import com.detailline.callfollowcrm.presentation.theme.TossDivider
import com.detailline.callfollowcrm.presentation.theme.TossError
import com.detailline.callfollowcrm.presentation.theme.TossGrayBg
import com.detailline.callfollowcrm.presentation.theme.TossSuccess
import com.detailline.callfollowcrm.presentation.theme.TossTextPrimary
import com.detailline.callfollowcrm.presentation.theme.TossTextSecondary
import com.detailline.callfollowcrm.presentation.theme.TossTextInfo
import com.detailline.callfollowcrm.presentation.theme.TossTextTertiary
import com.detailline.callfollowcrm.presentation.theme.TossWarning
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.graphics.Brush
import com.detailline.callfollowcrm.presentation.theme.AppTheme
import com.detailline.callfollowcrm.presentation.theme.AppSpace
import com.detailline.callfollowcrm.presentation.theme.AppSize
import com.detailline.callfollowcrm.presentation.theme.AppShape
import com.detailline.callfollowcrm.presentation.theme.AppType
import com.detailline.callfollowcrm.presentation.theme.CallFollowCrmTheme
import androidx.compose.ui.tooling.preview.Preview
import com.detailline.callfollowcrm.util.DateTimeUtils
import com.detailline.callfollowcrm.util.PhoneNumberFormatter
import com.detailline.callfollowcrm.util.MoneyFormatter
import androidx.compose.material.icons.filled.ChevronRight
import com.detailline.callfollowcrm.util.PhoneKey

// ======================================================================
//  🍃 상담함의 작은 도우미 — 글자 만들기·전화·날짜 말·짧은 주소
//
//  HomeScreen.kt 에서 **그대로 옮겨온** 조각들이다. (2026-10-02)
//  옮긴 기준: 그 파일의 **다른 private 이름을 하나도 안 쓰는** 잎(leaf) 선언.
//  같은 패키지라 `private` → `internal` 한 글자만 바뀌었고 **부르는 곳은 그대로**다.
//  (Fable 점검 ✋ — 큰 화면을 통째로 쪼개는 건 위험하니 **잎부터** 떼어낸다)
// ======================================================================

/**
 * 업데이트 받기 — **Play 스토어 앱의 우리 앱 페이지**를 바로 연다. 사장님은 [업데이트] 한 번만 누르면 끝. (2026-09-12 사장님)
 *
 * 왜 Play 인가: 앱이 Play 로 설치되면 구글이 재서명하므로, 예전처럼 si0in.kr 에서 받은 APK 는
 *   서명이 안 맞아 **덮어쓰기 설치가 아예 거부**된다(2026-09-03 실측). 업데이트 경로는 Play 가 유일.
 *
 * 순서: ① market:// (Play 앱이 바로 뜸) → ② play.google.com (Play 앱 없으면 브라우저)
 *   → ③ si0in.kr/install (Play 자체가 없는 기기 대비 최후 폴백).
 */
internal fun openInstallPage(context: android.content.Context) {
    val pkg = context.packageName
    // ① Play 앱 직행 — 설치된 Play 로만 열리게 setPackage 고정(브라우저 선택창 안 뜸).
    val market = android.content.Intent(
        android.content.Intent.ACTION_VIEW,
        android.net.Uri.parse("market://details?id=$pkg")
    ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        .setPackage("com.android.vending")
    if (runCatching { context.startActivity(market); true }.getOrDefault(false)) return

    // ② Play 웹 페이지 (Play 앱이 없거나 막힌 기기)
    val web = android.content.Intent(
        android.content.Intent.ACTION_VIEW,
        android.net.Uri.parse("https://play.google.com/store/apps/details?id=$pkg")
    ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
    if (runCatching { context.startActivity(web); true }.getOrDefault(false)) return

    // ③ 최후 폴백 — 예전 설치 페이지(Play 미탑재 기기용).
    runCatching {
        context.startActivity(
            android.content.Intent(
                android.content.Intent.ACTION_VIEW,
                android.net.Uri.parse("https://si0in.kr/install")
            ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}

/**
 * 앱을 **새로 켠 것인지** 알려주는 표식. (2026-09-24 사장님)
 *
 * 전역 변수는 앱 프로세스와 함께 태어나고 함께 죽는다 — 그래서 이 값이 아직 true 면
 * "이번 실행에서 상담함을 처음 여는 것" 이다. 한 번 쓰고 false 로 눕힌다.
 *
 * 왜 필요한가: 칩은 `rememberSaveable` 이라 **앱을 닫아도 남는다.** [오늘 신규] 를 켠 채 닫으면
 *   다음에 열 때 그날 새 문의가 0 이라 목록이 텅 비고, 사장님 눈엔 **문자가 다 날아간 화면**이다.
 */
internal var homeChipFreshLaunch = true

/** "다음 · 9/22(화) 09:00 · 협업 · 안산" — 다음이 협업일 때의 띠 둘째 줄. (2026-09-21) */
internal fun collabNextLine(s: com.detailline.callfollowcrm.ai.SharedSiteRepository.SharedSite): String {
    val d = s.scheduledAtMs
    if (d <= 0L) return "다음 · 협업 · 날짜 미정"
    val t = s.timeLabel?.takeIf { it.isNotBlank() }?.let { " $it" } ?: ""
    val region = com.detailline.callfollowcrm.util.RegionName.shortRegion(s.addr)
    return "다음 · " + DateTimeUtils.formatScheduledDate(d) + t + " · 협업" + (region?.let { " · $it" } ?: "")
}

/** "다음 · 9/28(월) 오후 1시 · 동대문" — 띠 둘째 줄. */
internal fun nextLine(c: com.detailline.callfollowcrm.data.local.entity.CustomerEntity): String {
    val d = c.scheduledWorkDate ?: return "다음 시공"
    val when0 = DateTimeUtils.formatScheduledDate(d)
    val t = c.scheduledWorkMinutes?.let { " " + DateTimeUtils.formatWorkMinutes(it) } ?: ""
    val region = com.detailline.callfollowcrm.util.RegionName.shortRegion(c.address)
    return "다음 · " + when0 + t + (region?.let { " · $it" } ?: "")
}

/** 협업 상대 표기 — "사업자명 사장님". 여러 협업자도 안 헷갈리게. 이미 '사장' 들어가면 그대로. (2026-06-14) */
internal fun bossLabel(name: String): String = when {
    name.isBlank() -> "협업 사장님"
    name.contains("사장") -> name
    else -> "$name 사장님"
}

/** 프로토 shortAddr — 주소에서 "구/시" + "동" 만 추려 짧게. 없으면 "주소 미입력". */
/**
 * '다음 시공' 한 줄 — **어디로 가는지**를 먼저 말한다. (2026-09-18 사장님)
 *   주소가 있으면 주소(동·호수까지), 없으면 그때만 이름·번호로 대신한다.
 *   `shortAddr`(구·동만) 는 오늘 시공 다크 카드용이라 여기선 안 쓴다 — "화성시" 만 봐선 어딘지 모른다.
 */
internal fun nextJobHeadline(j: com.detailline.callfollowcrm.data.local.entity.CustomerEntity): String {
    val addr = j.address?.trim()?.takeIf { it.isNotBlank() }
    if (addr != null) return addr.removePrefix("경기 ").removePrefix("서울 ").removePrefix("인천 ")
    return j.name?.takeIf { it.isNotBlank() } ?: PhoneNumberFormatter.format(j.phoneNumber)
}

/** 주소를 크게 쓴 줄 아래 작게 붙는 '누구' — 주소가 없으면(이미 이름을 썼으면) 안 붙인다. */
internal fun nextJobWho(j: com.detailline.callfollowcrm.data.local.entity.CustomerEntity): String? {
    if (j.address.isNullOrBlank()) return null
    return j.name?.takeIf { it.isNotBlank() } ?: PhoneNumberFormatter.format(j.phoneNumber)
}

internal fun shortAddr(a: String?): String {
    if (a.isNullOrBlank()) return "주소 미입력"
    val gu = Regex("([가-힣]+[구시])").find(a)?.value
    val dong = Regex("([가-힣]+동)").find(a)?.value
    val parts = listOfNotNull(gu, dong)
    return if (parts.isNotEmpty()) parts.joinToString(" ") else a
}

/** 프로토 word — 다음 시공일이 오늘 기준 내일/모레/그 외 "M/D". */
internal fun relativeDayWord(epoch: Long, now: Long = System.currentTimeMillis()): String {
    val today = DateTimeUtils.startOfDay(now)
    val target = DateTimeUtils.startOfDay(epoch)
    val diff = ((target - today) / DateTimeUtils.DAY_MS).toInt()
    val md = DateTimeUtils.formatMonthDay(target)   // 짧은 날짜는 공용 한 곳 (2026-10-18)
    return when (diff) {
        1 -> "내일($md)"
        2 -> "모레($md)"
        else -> md
    }
}

/** 최근 활동 시각 말 — 오늘/어제/N일 전/짧은 날짜. (HomeScreen 에서 옮김, §12-F) */
internal fun recentTimeLabel(ms: Long): String {
    val today = DateTimeUtils.startOfDay(System.currentTimeMillis())
    return when (val days = ((today - DateTimeUtils.startOfDay(ms)) / DateTimeUtils.DAY_MS).toInt()) {
        0 -> "오늘"
        1 -> "어제"
        in 2..6 -> "${days}일 전"
        else -> DateTimeUtils.formatMonthDay(ms)
    }
}

internal fun callTypeLabel(raw: String): String = when (raw) {
    "INCOMING" -> "수신"
    "OUTGOING" -> "발신"
    "MISSED" -> "부재중"
    "REJECTED" -> "거절"
    "MANUAL" -> "수동 등록"
    HomeViewModel.CALL_TYPE_SMS_ONLY -> "문자만"
    else -> "통화"
}

/**
 * 칩을 켰는데 아무것도 없을 때 할 말. (2026-09-20 실기)
 *
 * "여기 아무도 없어요" 하나로 때우면 **왜 비었는지**를 모른다. 특히 [미수] 는 글자조차 없어서
 * 앱이 죽은 줄 아신다. 칩마다 *지금 무엇이 없는지* 와 *언제 여기 채워지는지* 를 같이 말한다.
 */
internal fun chipEmptyText(chip: String): Pair<String, String?> = when (chip) {
    "pending" -> "다 챙기셨네요" to "답장 안 한 손님이 없어요"
    "today" -> "오늘 새로 온 문의가 없어요" to "저장 안 된 번호에서 연락이 오면 여기 쌓여요"
    "wait" -> "잡혀 있는 시공이 없어요" to "날짜를 잡으면 여기 모여요"
    "owe" -> "기다리는 잔금이 없어요" to "시공이 끝났는데 잔금이 남으면 여기 떠요"
    "as" -> "A/S 해드릴 손님이 없어요" to null
    "onhold" -> "보류 중인 손님이 없어요" to "계약은 됐는데 날짜를 미룬 손님이 생기면 여기 모여요"
    "done" -> "시공을 끝낸 손님이 아직 없어요" to null
    else -> "여기 아무도 없어요" to null
}

/**
 * 📦 각 상담함 칩에 **멤버가 있나** — 칩을 띄울지(seen 에 추가할지) 판단. (2026-10-08 사장님)
 *   목록 필터(HomeScreen chipItems)와 **같은 조건**이어야 한다 — 칩이 생겼는데 열면 비면 둘 다 못 믿는다.
 */
internal fun inboxChipMembers(all: List<HomeItem>, dueIds: Set<Long>, todayStart: Long): Set<String> = buildSet {
    // 🔧 A/S 찍힌 손님·⏸️ 보류 손님은 다른 일 칩에서 빠진다 — 숫자(HomeScreen inboxChipCounts)·목록(chipItems)과 **같은 규칙**.
    fun aside(it: HomeItem) = it.customer?.asPendingAt != null || it.customer?.isOnHold == true
    if (all.any { it.isNewToday && !aside(it) }) add("today")
    if (all.any { val c = it.customer; c != null && !aside(it) && isWaitlistSchedule(c.scheduledWorkDate, c.isWorkDone, todayStart) }) add("wait")
    if (all.any { it.customer?.id in dueIds && !aside(it) }) add("owe")
    if (all.any { it.customer?.isOnHold == true }) add("onhold")
    if (all.any { it.customer?.isWorkDone == true && it.customer?.asPendingAt == null }) add("done")
}

/**
 * 📢 상담함 줄 하나가 **광고인가** — 목록에서 숨기는 자와 숫자에서 빼는 자가 **같은 자**다. (2026-10-15)
 *   매우 보수적(오탐 방지 3중 가드): 저장 안 된 낯선 번호 + 내가 답장 안 함 + "광고 아냐" 예외 아님 + 내용이 뻔한 광고.
 *   하나라도 아니면 상담함에 그대로 남긴다. (2026-07-08 사장님)
 *
 *   ⚠️ 전엔 이 네 줄이 HomeScreen 에 **두 벌**(숫자용·목록용)로 있었다. 2026-10-14 에 한쪽(숫자)에 빠져
 *   「답장 안 함 1 인데 열면 빈 목록」이 났다 — 한 벌로 합쳐 다시 못 갈라지게 한다.
 */
internal fun isInboxAd(item: HomeItem, adAllowlist: Set<String>): Boolean {
    val suffix = PhoneKey.of(item.record.phoneNumber)
    return item.customer == null && item.lastSent != true && suffix !in adAllowlist &&
        com.detailline.callfollowcrm.util.isLikelyAd(item.lastBody ?: "", item.record.phoneNumber)
}

/**
 * 📥 **「답장 안 함」 한 목록.** 칩 숫자 = 이 목록의 크기, 칩을 열면 이 목록, 하단 탭을 눌렀을 때
 *   「답장 안 함」으로 뛸지도 이 목록의 크기로 정한다. (2026-10-15 사장님 "왜 1이 떠 있을까?")
 *
 *   셋이 각자 세면 한쪽만 고쳐져 **숫자는 1인데 보여줄 손님은 0** 이 된다 — 10-14 에 그렇게 났다.
 *   그래서 세는 곳은 여기 하나다. `all` 은 번호당 1줄로 거른 상담함 목록(지인·문자함·스팸 제외)을 넣는다.
 *
 *   들어가는 것: `isUnconfirmed`(7일 내 고객 마지막 메시지/부재중 + 답장·통화응대·정리·고정 없음) 이고 광고가 아닌 줄.
 *   A/S 잡힌 손님도 **답 안 했으면 들어간다** — 다른 일 칩(오늘 신규·시공 대기·잔금 대기)은 A/S 를 빼지만,
 *   「답장 안 함」은 '내가 답해야 할 사람' 이라 A/S 든 아니든 답 안 했으면 할 일이다.
 */
internal fun inboxUnanswered(all: List<HomeItem>, adAllowlist: Set<String>): List<HomeItem> =
    all.filter { it.isUnconfirmed && !isInboxAd(it, adAllowlist) }

/** 🧱 위젯 '답장 안 함' 뱃지에 넘길 미리보기 — 수 + 가장 오래 기다린 고객(이름/대기 라벨/마지막 메시지). (프로토 뱃지, 2026-11-04) */
data class WidgetUnansweredPreview(
    val count: Int, val name: String, val elapsed: String, val msg: String,
    val phone: String = "", val customerId: Long = 0L   // 위젯 뱃지 탭 → 그 고객 대화 딥링크용
)

internal fun widgetUnansweredPreview(
    all: List<HomeItem>, adAllowlist: Set<String>, count: Int, now: Long
): WidgetUnansweredPreview {
    val top = inboxUnanswered(all, adAllowlist)
        .minByOrNull { it.lastActivityMs.takeIf { t -> t > 0L } ?: it.record.endedAt }
    val name = top?.let { it.customer?.name?.takeIf { s -> s.isNotBlank() } ?: it.contactName ?: it.record.phoneNumber } ?: ""
    val ms = top?.let { it.lastActivityMs.takeIf { t -> t > 0L } ?: it.record.endedAt } ?: 0L
    val mins = if (ms > 0L) ((now - ms) / 60000L).toInt() else -1
    val elapsed = when {
        mins < 0 -> ""
        mins < 60 -> "${mins.coerceAtLeast(1)}분째 대기"
        mins < 60 * 24 -> "${mins / 60}시간째 대기"
        else -> "${mins / (60 * 24)}일째 대기"
    }
    return WidgetUnansweredPreview(
        count, name, elapsed, top?.lastBody?.takeIf { it.isNotBlank() } ?: "",
        phone = top?.record?.phoneNumber ?: "", customerId = top?.customer?.id ?: 0L
    )
}

/**
 * 📦 칩이 **처음 나타날 때 딱 한 번** 그 밑에 띄우는 안내. (2026-10-08 사장님 "자연스럽게 스며들게")
 *   나타나는 순간이 궁금한 바로 그때라, 여기서 "이 칸이 뭔지" 한 줄로 알려준다.
 */
internal fun inboxChipFirstNote(chip: String): String? = when (chip) {
    "today" -> "오늘 새로 문의 온 고객이 여기 모여요"
    "wait" -> "예약은 잡혔는데 아직 시공 전인 고객이 여기 모여요"
    "owe" -> "시공은 끝났는데 잔금을 아직 못 받은 고객이 여기 모여요"
    // ⏸️ 프로토 `.note` 그대로 (artifact/D4EwQSrXk4TFPzc9gjW6Cs)
    "onhold" -> "계약은 됐는데 날짜는 미룬 손님이 여기 모여요"
    // "done"(종료 고객)은 칩을 평소 숨기므로(InboxChips whoShown) 안내도 안 한다 — 안 그러면 「안내 떴는데 칩 없음」. (2026-10-20 사장님)
    else -> null
}

/** 칩 키 → 사람이 읽는 이름(안내 제목용). */
internal fun inboxChipLabel(chip: String): String = when (chip) {
    "today" -> "오늘 신규"; "wait" -> "시공 대기"; "owe" -> "잔금 대기"; "onhold" -> "보류"; "done" -> "종료 고객"; else -> chip
}

/** "540,000원" 은 딱지에 넣기엔 길다 → "54만원". 딱 떨어지지 않으면 원래대로. 글자는 MoneyFormatter 한 곳. */
internal fun shortWon(won: Long): String = MoneyFormatter.manwonOrWon(won)

internal fun dialHome(context: android.content.Context, phone: String) {
    // ☎️ 전화 거는 자리는 **한 곳**이다 — 거는 번호를 기억해 두어야
    //   통화가 시작될 때 그 손님 카드를 띄운다. (2026-09-30 사장님)
    com.detailline.callfollowcrm.util.PhoneDialer.open(context, phone)
}

// 아바타 색표는 presentation/component/AvatarTints **한 곳**(손님 = SINGLE 한 색 — 2026-09-20 사장님 "색은 상태에만"). 여기 있던 한 칸짜리 사본은 지움. (2026-10-17)

/**
 * 📥 상담함 아이콘에 켜는 **상태 불** — 색은 상태에만 쓴다(2026-09-20 사장님, AvatarTints.SINGLE 주석). (2026-10-15 사장님 "아이콘 색으로 빠른 눈대중")
 *   NONE = 상담함 밖 호출부(예: 오늘 일정)용 — 옛 한 색 그대로. 상담함 줄은 아래 [inboxAvatarStatus] 로 늘 하나를 받는다.
 */
enum class InboxAvatarStatus { NONE, URGENT, WAITING, UNREAD, SCHEDULED, QUIET }

/**
 * 한 줄 아이콘에 켤 불 — **급함 > 대기 > 새것 > 조율 > 조용** 순. (2026-10-15 사장님)
 *   · URGENT(빨강) = 「답장 안 함」인데 고객 마지막 메시지가 **하루 넘게** 방치됨
 *   · WAITING(노랑) = 「답장 안 함」(오늘·최근, 아직 확인 전) — 「확인」 누르면 미답에서 빠져 꺼진다
 *   · UNREAD(파랑) = 안 읽은 새 메시지
 *   · SCHEDULED(초록) = 앞으로 시공 일정이 잡힘(아직 완료 전)
 *   · QUIET(회색) = 할 일 없음(기본)
 *   미답 여부는 [inboxUnanswered] 와 **같은 잣대**를 멤버십으로 받는다(칩·숫자와 한 목록). 날짜 경계는 [DateTimeUtils].
 */
/**
 * 🔨 **'시공대기'(앞으로 할 시공) 판정 — 칩·숫자·목록·아바타가 다 이걸 쓴다(§12).**
 *   예정일이 **미래**면 무조건(그날 건이 아직 안 끝남), **오늘**이면 아직 안 끝났을 때만.
 *   전엔 `>= today && !isWorkDone` 이라, **과거 1차 완료**로 isWorkDone=true 인 고객의 **새 2차 예정 건이 가려졌다**.
 *   (2026-10-22 사장님: "수원 금아타일 D-4 인데 시공대기 칩에 없음" — 과거 완료가 미래 예정을 가림)
 */
internal fun isWaitlistSchedule(scheduledWorkDate: Long?, isWorkDone: Boolean, todayStart: Long): Boolean {
    val d = scheduledWorkDate ?: 0L
    return d >= todayStart && (d > todayStart || !isWorkDone)
}

internal fun inboxAvatarStatus(
    unanswered: Boolean,
    lastActivityMs: Long,
    nowMs: Long,
    unread: Boolean,
    scheduledWorkDate: Long?,
    isWorkDone: Boolean
): InboxAvatarStatus {
    val oneDayAgo = nowMs - 24L * 60 * 60 * 1000
    val hasFutureSchedule =
        isWaitlistSchedule(scheduledWorkDate, isWorkDone, com.detailline.callfollowcrm.util.DateTimeUtils.startOfDay(nowMs))
    return when {
        unanswered && lastActivityMs in 1 until oneDayAgo -> InboxAvatarStatus.URGENT
        unanswered -> InboxAvatarStatus.WAITING
        unread -> InboxAvatarStatus.UNREAD
        hasFutureSchedule -> InboxAvatarStatus.SCHEDULED
        else -> InboxAvatarStatus.QUIET
    }
}
