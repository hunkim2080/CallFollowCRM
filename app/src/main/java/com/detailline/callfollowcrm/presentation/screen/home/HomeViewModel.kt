package com.detailline.callfollowcrm.presentation.screen.home

import kotlinx.coroutines.flow.asStateFlow
import com.detailline.callfollowcrm.presentation.util.SaveGuard
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.detailline.callfollowcrm.ai.HistoryMessage
import com.detailline.callfollowcrm.ai.SummaryContext
import com.detailline.callfollowcrm.data.AppContainer
import com.detailline.callfollowcrm.data.local.entity.CallRecordEntity
import com.detailline.callfollowcrm.data.local.entity.CustomerEntity
import com.detailline.callfollowcrm.data.repository.SmsRepository
import com.detailline.callfollowcrm.domain.model.HandledStatus
import com.detailline.callfollowcrm.domain.settlement.SettlementCalc
import com.detailline.callfollowcrm.util.DateTimeUtils
import com.detailline.callfollowcrm.util.PhoneNumberFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.detailline.callfollowcrm.util.PhoneKey

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class HomeViewModel(private val container: AppContainer) : ViewModel() {

    /** 하단 탭 빨간 숫자를 (이미 상담함일 때) 누른 신호 — 화면이 '안 챙긴 것만' 으로 거른다. (2026-09-21) */
    val jumpToUnhandled: StateFlow<Long> get() = container.inboxJumpToUnhandled

    // 자정 넘어 앱 재진입 시 날짜 재계산용 tick. refreshSmsContacts() 가 갱신 → todayJobs 재필터링.
    private val _todayTick = MutableStateFlow(System.currentTimeMillis())

    private val bounds = DateTimeUtils.todayBounds()
    private val todayStart = bounds.first
    private val todayEnd = bounds.second

    /** "미확인" 7일 윈도우 시작점 (사장님 결정 2026-05-24). 오늘 포함 7일 = 어제 -6일 + 오늘. */
    private val sevenDayWindowStart = todayStart - 6L * 24 * 60 * 60 * 1000

    /** 어제 0시 — 프로토 today-new 카드의 "어제 M통" 비교용. */
    private val yesterdayStart = todayStart - 24L * 60 * 60 * 1000

    /**
     * '오늘 0시'를 _todayTick(ON_RESUME 마다 갱신)에서 파생 — 자정 넘어도·앱을 며칠 켜둬도 갱신된다.
     *   정적 todayStart 를 쓰던 홈 카드(리마인드·정기문자·견적회신·잔금·다음시공·collab·dismiss)들이 이걸 combine 해서 stale 방지.
     *   (2026-08-13 stale-day 전면수정 — todayNew KPI 에 이어 나머지 홈 카드도 반응형으로.)
     *   public: 상담함 칩 숫자(HomeScreen inboxChipCounts)도 이 값을 remember 키로 써 자정 넘김 stale 방지. (2026-10-22)
     */
    val todayStartFlow: StateFlow<Long> = _todayTick
        .map { DateTimeUtils.startOfDay(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), todayStart)

    private val filter = MutableStateFlow<HomeFilter>(HomeFilter.All)
    val filterState = filter

    /** 사장님 정의 카테고리 목록 — 필터 chip row 에 동적 표시. */
    val categories = container.categoryRepository.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 📮 아직 못 보낸 것 수 — 0 보다 크면 홈 맨 위 주황 띠. 설계 §7.
     *   dead+pending 전부를 보고, **지금 시각·지금 주인**으로 「하루 넘김·보낼 수 있나」를 판단한다
     *   (1분 tick 으로 시간이 흘러도 반영 · 옛 번호 행은 안 셈 — Fable #7). */
    private val outboxTick = flow { while (true) { emit(Unit); kotlinx.coroutines.delay(60_000) } }
    val outboxTroubleCount: StateFlow<Int> =
        combine(container.outbox.observeTroubleRaw(), outboxTick) { rows, _ ->
            val owner = container.preferences.bizPhone.filter { it.isDigit() }
            val now = System.currentTimeMillis()
            rows.count {
                com.detailline.callfollowcrm.domain.outbox.OutboxRules.showsInBand(
                    it.status == com.detailline.callfollowcrm.data.local.entity.OutboxEntity.STATUS_DEAD,
                    it.ownerPhone, it.createdAtMs, owner, now
                )
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    // 🔔 알림 센터 안 읽음(쌓인) 수 — 상담함 우측 상단 종 딱지. (2026-10-13 사장님)
    val notificationCount = container.appNotificationRepository.observeUnreadCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    // 🕐 예약 문자 — 상담함 위 「예약함」 카드·시트에 보여줄 대기 목록. (2026-10-05 사장님)
    val scheduledPending: StateFlow<List<com.detailline.callfollowcrm.data.local.entity.ScheduledSmsEntity>> =
        container.scheduledSmsRepository.observePending()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun cancelScheduled(id: Long) = viewModelScope.launch { container.scheduledSmsRepository.cancel(id) }
    fun rescheduleScheduled(id: Long, sendAtMs: Long) = viewModelScope.launch { container.scheduledSmsRepository.reschedule(id, sendAtMs) }

    private val customers = container.customerRepository.observeAll()

    // ⑦ 오늘 챙길거리 (로직=HomeCareFlow/CareReminders)
    private val _careDaysBefore = MutableStateFlow(container.preferences.careDaysBefore)
    val careDaysBefore: StateFlow<Int> = _careDaysBefore.asStateFlow()
    private val _careDismissed = MutableStateFlow(container.preferences.careDismissed)
    val careItems: StateFlow<List<com.detailline.callfollowcrm.domain.care.CareItem>> =
        careItemsFlow(container, viewModelScope, _todayTick, _careDaysBefore, _careDismissed)
    fun setCareDaysBefore(days: Int) { _careDaysBefore.value = days.coerceIn(0, 14).also { container.preferences.careDaysBefore = it } }
    private fun setCareDismissed(s: Set<String>) { container.preferences.careDismissed = s; _careDismissed.value = s }
    fun dismissCare(key: String) = setCareDismissed(container.preferences.careDismissed + key)
    fun restoreCare(key: String) = setCareDismissed(container.preferences.careDismissed - key)

    /**
     * SMS 만 주고받은 연락처도 HomeScreen 카드로 표시 (2026-05-24 사장님 요청).
     * 통화 기록 없는 SMS-only 번호도 갤럭시 메시지처럼 다 보여야 함.
     *
     * 2026-05-25: ContentObserver 기반 Flow 로 전환 — 갤메시지가 SMS provider 에 INSERT 하면
     *   즉시 새 데이터 emit → HomeScreen 자동 최신화. 화면 진입만으로는 reload 안 잡히던 문제 해결.
     * debounce 300ms — 여러 PDU 가 연속 도착해도 한 번만 재쿼리.
     */
    // 2026-05-28 본격 fix: SmsRepository.observeContacts (매번 17000건 풀스캔) → Room 캐시 observe.
    //   첫 실행 시 Application 이 풀스캔 → sms_contacts_cache 채움. 그 후 instant Room observe.
    //   새 SMS = SmsReceiver 가 upsertOne 으로 즉시 캐시 update → HomeScreen 도 자동 emit.
    //   재시작 후엔 캐시 비어있지 않으면 풀스캔 skip → cold start 도 즉시 표시.
    //   pendingNewSmsContacts 는 그대로 두되 SmsReceiver 가 캐시 upsert 도 하므로 사실상 자연 dedup.
    private val smsContactsState: StateFlow<List<SmsRepository.SmsContact>> =
        container.smsContactCacheRepository
            .observeAll(limit = 500)
            .flowOn(Dispatchers.IO)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * 첫 캐시 emit 전까지 true → HomeScreen 이 상단에 작은 progress bar 표시.
     *   대부분 케이스에서 캐시는 채워져 있어 빠른 emit. 첫 실행 시만 짧게 보임.
     */
    val isInitialSmsLoading: StateFlow<Boolean> = container.smsContactCacheRepository
        .observeAll(limit = 500)
        .map { false }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    /** 최근 7일 내 부재중 통화. 미확인 KPI 의 통화 측 입력. */
    private val missedRecent = container.callRecordRepository.observeMissedSince(sevenDayWindowStart)

    /** 최근 7일 내 들어온 통화(수신·부재중·거절). "오늘/어제 신규 문의" 집계용 — 받은 전화도 포함. */
    private val inboundRecent = container.callRecordRepository.observeInboundSince(sevenDayWindowStart)

    /** 최근 7일 내 통화로 응대한 기록(수신 응답·발신). "답장 기다려요"에서 전화로 처리한 건 빼는 용도. (2026-07-02 사장님) */
    private val handledCallsRecent = container.callRecordRepository.observeHandledCallsSince(sevenDayWindowStart)

    /**
     * missed·inbound·(suffix→통화응대 최신시각) 묶음. 미확인=부재중(missed), 오늘신규=들어온통화(inbound),
     *   그리고 "통화로 응대함" 판정을 위한 handledCallMs 를 한 combine 안에서 함께 공급(combine 5개 한도 회피).
     *   OUTGOING(내가 콜백)은 missed/inbound 어디에도 없어 이 flow 가 있어야 콜백 시 목록이 재계산된다.
     */
    private val callsForFlags = combine(missedRecent, inboundRecent, handledCallsRecent) { m, i, handled ->
        val handledMs = HashMap<String, Long>()
        for (c in handled) {
            val suf = phoneSuffix(c.phoneNumber)
            if (c.endedAt > (handledMs[suf] ?: 0L)) handledMs[suf] = c.endedAt
        }
        Triple(m, i, handledMs as Map<String, Long>)
    }

    /**
     * 사장님이 미확인 카드 swipe 로 "광고/스팸" 마킹한 phone suffix set.
     *   미확인 판정 / KPI 카운트에서 제외 — 다른 탭 (전체/카테고리) 에는 그대로 표시.
     *   2026-05-25 사장님 결정.
     */
    private val spamSuffixes: StateFlow<Set<String>> = container.spamPhoneRepository.suffixes
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())
    /** 스팸 앞자리(070 등) — 미확인/신규/목록에서 제외. (2026-06-07)
     *   prefs 는 비반응형 → StateFlow 로 들고 새로고침(refreshSmsContacts) 때 다시 읽어 즉시 반영. (2026-06-17 사장님) */
    private val spamPrefixesFlow = MutableStateFlow(container.preferences.spamPrefixes)

    /** "이건 광고 아냐" 되살림 목록(끝8자리) — 자동 광고분류 예외. prefs 비반응형 → StateFlow. (2026-07-08 사장님) */
    private val _adAllowlist = MutableStateFlow(container.preferences.adAllowlistSuffixes)
    val adAllowlist: StateFlow<Set<String>> = _adAllowlist

    /** 사장님이 광고함에서 "이건 광고 아냐" → 그 번호를 예외로 등록(상담함으로 복귀). (2026-07-08 사장님) */
    fun markNotAd(phone: String) {
        val s = PhoneKey.of(phone)
        if (s.isBlank()) return
        val next = container.preferences.adAllowlistSuffixes + s
        container.preferences.adAllowlistSuffixes = next
        _adAllowlist.value = next
    }

    // 상단 고정(핀) 거래처 — 카톡식. prefs 비반응형 → StateFlow 로 들고 토글 시 갱신. (2026-08-24 사장님)
    //   고정 목록은 UI(상담함 '고정' 칸 / 문자함 상단)에서 목록을 갈라 쓰고, '답장 기다려요'에선 제외한다.
    private val _pinnedSuffixes = MutableStateFlow(container.preferences.pinnedSuffixes)
    val pinnedSuffixes: StateFlow<Set<String>> = _pinnedSuffixes

    /** 방 꾹 눌러 상단 고정/해제 토글. 반환 = 토글 후 고정 여부(true=고정됨). */
    fun togglePin(phone: String): Boolean {
        val nowPinned = container.preferences.togglePinned(phone)
        _pinnedSuffixes.value = container.preferences.pinnedSuffixes
        return nowPinned
    }

    /**
     * 스팸 판정 = swipe 마킹(suffix) ∪ 앞자리 등록(prefix). 둘 중 하나라도 걸리면 상담함 목록·집계에서 제외.
     *   2026-06-17 사장님: "스팸 등록되면 상담함에 들어오지 못함" — 들어오지 못하니 추천도 준비 안 함.
     */
    /** 👥 지인(옛 「사생활」) 번호 — 문자함 [지인] 이 이걸로 모은다. (2026-10-02 사장님) */
    private val personalSuffixes: StateFlow<Set<String>> =
        container.spamPhoneRepository.personalSuffixes
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /** 📦📢 사장님이 [택배]/[광고]로 직접 옮긴 번호 — 자동 분류를 덮는다. (2026-10-14 틀린 라벨 고치기) */
    private val parcelSuffixes: StateFlow<Set<String>> =
        container.spamPhoneRepository.parcelSuffixes
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())
    private val adSuffixes: StateFlow<Set<String>> =
        container.spamPhoneRepository.adSuffixes
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    private val spamGate: StateFlow<SpamGate> =
        combine(spamSuffixes, spamPrefixesFlow) { suf, pre -> SpamGate(suf, pre) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SpamGate(emptySet(), emptySet()))

    /** 👥 문자함이 보는 문 — **스팸은 막고, 지인은 통과.** + 라벨 교정(택배/광고 override). (2026-10-02 · 2026-10-14) */
    private val generalGate: StateFlow<GeneralGate> =
        combine(spamGate, personalSuffixes, parcelSuffixes, adSuffixes) { g, p, parcel, ad ->
            GeneralGate(g, p, parcel, ad)
        }.stateIn(
            viewModelScope, SharingStarted.WhileSubscribed(5_000),
            GeneralGate(SpamGate(emptySet(), emptySet()), emptySet(), emptySet(), emptySet())
        )

    // ── 상담함/문자함 분류 (2026-07-11 사장님) ───────────────────────────────────────
    /** 분류 전체(suffix→행). 문자함 목록/배지가 GENERAL 행을 쓴다. */
    private val bucketMap: StateFlow<Map<String, com.detailline.callfollowcrm.data.local.entity.ThreadBucketEntity>> =
        container.threadBucketRepository.observeBuckets()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** 문자함(GENERAL)으로 분류된 suffix — 상담함 목록·KPI·답장대기에서 스팸처럼 제외. */
    private val generalSuffixes: StateFlow<Set<String>> = bucketMap
        .map { m -> m.filterValues { it.bucket == com.detailline.callfollowcrm.domain.inbox.BucketPolicy.GENERAL }.keys }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /** 상담함에서 숨길 suffix = 스팸 마킹 ∪ 문자함(GENERAL). KPI·답장대기에 함께 적용. */
    private val hiddenForConsult: StateFlow<Set<String>> =
        combine(spamSuffixes, generalSuffixes) { spam, general -> spam + general }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /** 오늘 이전에 통화 기록이 있는 phone suffix set. "오늘 신규" 판정 negative side. 기준일은 _todayTick 로 매번 갱신. */
    private val phonesWithCallsBeforeToday: StateFlow<Set<String>> = _todayTick
        .flatMapLatest { now -> container.callRecordRepository.observeDistinctPhonesBefore(DateTimeUtils.startOfDay(now)) }
        .map { list -> list.map { phoneSuffix(it) }.toHashSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /**
     * 2026-05-30 사장님 #3 통점 — 시공 일정 등록된 고객 phone suffix set.
     *   사장님 결정: 시공 일정 등록 = "상황 종료" → 미확인 카운트 / NextActionBox / 후속 알림 모두 제외.
     *   D-1 알림은 Phase B 에서 별도.
     */
    private val scheduledCustomerSuffixes: StateFlow<Set<String>> = customers
        .map { list ->
            list.filter { it.scheduledWorkDate != null && it.scheduledWorkDate > 0L }
                .map { phoneSuffix(it.phoneNumber) }
                .toHashSet()
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /**
     * 화면 진입 시 즉시 한 번 강제 갱신용 (Pull-to-refresh 등). ContentObserver 가 못 잡는
     *   edge case (앱 cold start 후 첫 진입) 보강. observeContacts 가 초기 emit 도 하니
     *   대부분 케이스에선 no-op 이지만 안전망.
     */
    fun refreshSmsContacts() {
        // observeContacts 가 초기 + onChange emit 책임. 별도 manual 갱신 필요 없음.
        // 단, 스팸 앞자리(prefs)는 비반응형 → 새로고침 때 다시 읽어 방금 등록한 스팸을 목록에서 즉시 제외. (2026-06-17 사장님)
        spamPrefixesFlow.value = container.preferences.spamPrefixes
        // D-1 토글도 비반응형 prefs → 새로고침 때 재읽기(토글 끄면 홈 D-1 카드 사라지게). (2026-06-18 사장님)
        d1EnabledFlow.value = container.preferences.d1AutoEnabled
        // 자정 넘어 재진입 시 todayJobs 날짜 재계산 트리거.
        _todayTick.value = System.currentTimeMillis()
    }

    /**
     * 시스템 CallLog → Room sync (2026-05-28 사장님 통점):
     *   "통화 끝났는데 RING-GO 목록에 안 들어옴".
     *   원인 = Android 12+ / OneUI 의 정적 BroadcastReceiver 누락 (CallStateReceiver 미트리거).
     *   해결 = HomeScreen 진입 시 + Pull-to-refresh 시 CallLog 폴링 → 누락분 INSERT.
     *
     *   non-blocking + dedup. Room observe 가 자동 emit 하므로 화면 갱신 별도 처리 X.
     */
    fun syncRecentCallLog(context: Context) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                container.callRecordRepository.syncRecentCallLog(context, limit = 30)
            }
        }
    }

    // ────────────────────────────────────────────────────────
    // 4 KPI Flows
    // ────────────────────────────────────────────────────────

    /**
     * 오늘 신규 KPI = 오늘 처음 연락온 번호 수 (당일 첫 문의, "새 번호 기준").
     * 판정: SMS 의 lastDateMs ∈ today AND firstDateMsInScan ∈ today AND 그 phone 이 어제 이전 통화 기록 없음.
     * 또는 들어온 통화(수신·부재중·거절)가 오늘이고 그 phone 의 어제 이전 통화/SMS 기록 없음.
     *   2026-06-02 fix: 통화 측을 부재중→들어온 통화 전체로 확장(받은 전화도 신규 문의로 집계).
     *   주의: "신규"=처음 연락온 번호. 전에 연락온 적 있는 번호는 제외(설계 = 부제 "새 번호 기준").
     */
    //   ⚠️ '오늘' 경계는 _todayTick(ON_RESUME 마다 갱신)로 매번 다시 잡는다. 전엔 todayStart 가 앱 생성 시점 val 이라
    //   앱을 며칠 켜두면 옛 날짜의 신규를 계속 세는 버그(홈=4, 실제=1)가 있었음. (2026-08-13 fix)
    val todayNewInquiryCount: StateFlow<Int> = _todayTick.flatMapLatest { now ->
        val (ts, te) = DateTimeUtils.todayBounds(now)
        combine(
            smsContactsState, inboundRecent, phonesWithCallsBeforeToday, hiddenForConsult, spamPrefixesFlow
        ) { smsContacts, inbound, callsBefore, spam, _ ->
            newTodaySuffixes(smsContacts, inbound, callsBefore, spam, ts, te).size
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /** 어제 이전에 통화 기록이 있는 phone suffix set — "어제 신규" 판정용. 기준일은 _todayTick 로 매번 갱신. */
    private val phonesWithCallsBeforeYesterday: StateFlow<Set<String>> = _todayTick
        .flatMapLatest { now -> container.callRecordRepository.observeDistinctPhonesBefore(DateTimeUtils.startOfDay(now) - 24L * 60 * 60 * 1000) }
        .map { list -> list.map { phoneSuffix(it) }.toHashSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /**
     * 어제 신규 문의 수 (프로토 today-new 카드의 "어제 M통" + ▲▼ 비교용).
     *   판정: 스캔 안 첫 등장(firstDateMsInScan)이 어제 [yesterdayStart, todayStart) AND 어제 이전 통화 기록 없음.
     */
    val yesterdayNewInquiryCount: StateFlow<Int> = _todayTick.flatMapLatest { now ->
        val ts = DateTimeUtils.startOfDay(now)      // 오늘 0시 (매번 갱신)
        val ys = ts - 24L * 60 * 60 * 1000          // 어제 0시
        combine(
            smsContactsState, inboundRecent, phonesWithCallsBeforeYesterday, spamSuffixes, spamPrefixesFlow
        ) { smsContacts, inbound, callsBefore, spam, _ ->
            val bySuffix = smsContacts.associateBy { it.normalizedSuffix }
            val result = HashSet<String>()
            for (c in smsContacts) {
                if (c.normalizedSuffix in spam) continue
                if (com.detailline.callfollowcrm.util.SpamPrefix.isSpam(c.address, spamPrefixesFlow.value)) continue
                if (c.firstDateMsInScan in ys until ts && c.normalizedSuffix !in callsBefore) {
                    result += c.normalizedSuffix
                }
            }
            for (m in inbound) {
                if (m.endedAt !in ys until ts) continue
                val suffix = phoneSuffix(m.phoneNumber)
                if (suffix in spam) continue
                if (com.detailline.callfollowcrm.util.SpamPrefix.isSpam(m.phoneNumber, spamPrefixesFlow.value)) continue
                if (suffix in callsBefore) continue
                val sms = bySuffix[suffix]
                if (sms == null || sms.firstDateMsInScan >= ys) result += suffix
            }
            result.size
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    // 📥 「답장 안 함」 수는 **여기서 따로 세지 않는다.** (2026-10-15 사장님 "왜 1이 떠 있을까?")
    //   전엔 여기 unhandledCount 가 있었다 — 스팸·문자함만 빼고 센 수라, 목록(timelineFlags)이 빼는
    //   고정·정리(확인)·광고를 안 뺐다. 그 수로 하단 탭이 「답장 안 함」으로 뛰면 목록은 비어 있었다.
    //   이제 화면이 보여주는 칩 숫자(inboxUnanswered 한 목록)를 [publishUnansweredCount] 로 받는다.
    /** 칩이 보여주는 「답장 안 함」 수를 하단 탭 점프용(container.inboxUnansweredCount)으로 넘긴다 — 화면이 센 **그 수** 그대로. */
    fun publishUnansweredCount(n: Int) { container.inboxUnansweredCount.value = n }

    /**
     * 🧱 위젯 '답장 안 함' 뱃지 — 수 + **가장 오래 기다린 고객 미리보기**(이름/대기 라벨/마지막 메시지)를
     *   저장하고 위젯을 갱신한다(프로토 뱃지). 화면이 이미 한 계산을 재활용 — 위젯은 다시 안 센다(두 벌 방지).
     *   앱을 열 때마다 최신화. 값이 바뀔 때만 갱신.
     */
    fun publishUnansweredWidget(
        count: Int, name: String, elapsed: String, msg: String,
        phone: String = "", customerId: Long = 0L
    ) {
        container.inboxUnansweredCount.value = count
        val p = container.preferences
        if (p.widgetUnansweredCount != count || p.widgetUnansweredName != name ||
            p.widgetUnansweredElapsed != elapsed || p.widgetUnansweredMsg != msg ||
            p.widgetUnansweredPhone != phone || p.widgetUnansweredCustomerId != customerId
        ) {
            p.widgetUnansweredCount = count
            p.widgetUnansweredName = name
            p.widgetUnansweredElapsed = elapsed
            p.widgetUnansweredMsg = msg
            p.widgetUnansweredPhone = phone
            p.widgetUnansweredCustomerId = customerId
            com.detailline.callfollowcrm.widget.TodayWidgetProvider.refresh(container.appContext)
        }
    }

    /** 오늘 ~ 오늘+6일(7일 윈도우) 시공 예약된 고객 수. */
    val thisWeekScheduledCount = customers.map { list ->
        val now = System.currentTimeMillis()
        val from = DateTimeUtils.startOfDay(now)
        val to = from + 7L * 24 * 60 * 60 * 1000
        list.count { c -> c.scheduledWorkDate?.let { it in from until to } == true }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    // 2026-05-25: estimateSentCount 제거 — KPI "견적 답대기" 카드 폐기.

    // ────────────────────────────────────────────────────────
    // 정산 — 홈 미수금 진입 카드 (정산 Phase 1, 2026-06-01)
    //   계산은 SettlementScreen 과 동일한 SettlementCalc 단일 출처.
    // ────────────────────────────────────────────────────────

    // 📒 **정산 화면과 똑같은 장부를 본다.** (2026-09-28 페이블 지적)
    //   전엔 여기서 **고객 표만** 더했다. 정산 화면은 2026-09-18 부터 **건마다** 세는데.
    //   그래서 1차 잔금이 남았는데 2차를 새로 잡으면 고객 카드엔 2차 금액이 들어가
    //   정산엔 「미수 1건」, 홈엔 「미수 0건」 — **못 받은 돈이 홈에서 사라졌다.**
    private val settleBook: StateFlow<List<com.detailline.callfollowcrm.domain.settlement.SettleBookRow>> =
        combine(customers, container.jobRepository.observeAll()) { list, jobs ->
            SettlementCalc.book(list, jobs)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 아직 못 받은 돈 총액. */
    val outstandingTotal: StateFlow<Long> = settleBook.map { rows ->
        rows.sumOf { it.calc.outstanding }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)

    /** 미수(못 받은 돈 > 0)인 **건** 수 — 정산 화면의 「미수 N건」과 같은 수. */
    val outstandingCount: StateFlow<Int> = settleBook.map { rows ->
        rows.count { it.calc.outstanding > 0 }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    // ────────────────────────────────────────────────────────
    // 부재중 → 자동답장 카드 (상담함, 2026-06-01)
    //   AutoReplyScheduler 가 첫 통화(부재중/수신)에 자동 발송한 기록을 홈 상단에 노출.
    //   "막내 비서가 사장님 대신 첫 인사를 보냈어요" — 투명성/신뢰. 24시간 윈도우 → 자동 만료.
    //   AUTO_SENT(보냄)/AUTO_FAILED(실패)만. CANCELLED 는 사장님 본인 취소라 안 보여줌.
    // ────────────────────────────────────────────────────────
    private val autoReplySinceMs = System.currentTimeMillis() - 24L * 60 * 60 * 1000

    /** 밀어서 정리한 자동답장 배너 id (prefs 영속). 다시 안 뜨게. */
    private val dismissedAutoReplyIds = MutableStateFlow(
        container.preferences.dismissedAutoReplyIds.mapNotNull { it.toLongOrNull() }.toSet()
    )

    /** 홈 배너 "부재중 자동답장 보냄" 밀어서 정리. */
    fun dismissAutoReply(id: Long) {
        val next = dismissedAutoReplyIds.value + id
        dismissedAutoReplyIds.value = next
        container.preferences.dismissedAutoReplyIds = next.map { it.toString() }.toSet()
    }

    // 카운트 배너(견적 회신·정기문자) 밀어서 정리 = 오늘 하루 숨김(다음날 다시).
    private val estimateFollowupDismissedDay = MutableStateFlow(container.preferences.estimateFollowupDismissedDay)
    val estimateFollowupDismissed: StateFlow<Boolean> =
        combine(estimateFollowupDismissedDay, todayStartFlow) { day, ts -> day == ts }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000),
                container.preferences.estimateFollowupDismissedDay == todayStart)
    fun dismissEstimateFollowup() {
        val ts = DateTimeUtils.startOfDay(System.currentTimeMillis())
        estimateFollowupDismissedDay.value = ts
        container.preferences.estimateFollowupDismissedDay = ts
    }

    private val recurringDueDismissedDay = MutableStateFlow(container.preferences.recurringDueDismissedDay)
    val recurringDueDismissed: StateFlow<Boolean> =
        combine(recurringDueDismissedDay, todayStartFlow) { day, ts -> day == ts }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000),
                container.preferences.recurringDueDismissedDay == todayStart)
    fun dismissRecurringDue() {
        val ts = DateTimeUtils.startOfDay(System.currentTimeMillis())
        recurringDueDismissedDay.value = ts
        container.preferences.recurringDueDismissedDay = ts
    }

    /** 부재중 자동답장 카드용 — 그 번호에 사장님이 '전화(콜백/받은전화 응답) 또는 보낸문자'로 응대한 최신 시각(끝8→ms).
     *   이 시각이 자동답장 발송(createdAt) 이후면 사장님이 이미 연락한 것 → 카드 자동 제거. (2026-08-24 사장님) */
    private val respondedMsBySuffix: StateFlow<Map<String, Long>> =
        combine(callsForFlags, smsContactsState) { calls, contacts ->
            val out = HashMap<String, Long>(calls.third)   // 통화 응대(콜백/받은전화 응답) 시각
            for (c in contacts) {
                if (c.lastSent && c.lastDateMs > (out[c.normalizedSuffix] ?: 0L)) {
                    out[c.normalizedSuffix] = c.lastDateMs   // 사장님이 보낸 문자가 마지막이면 그 시각
                }
            }
            out as Map<String, Long>
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val autoReplies: StateFlow<List<AutoReplyItem>> = combine(
        container.messageHistoryRepository.observeRecentAutoReplies(autoReplySinceMs, limit = 5),
        customers,
        dismissedAutoReplyIds,
        respondedMsBySuffix
    ) { histories, custs, dismissed, respondedMs ->
        val bySuffix = custs.associateBy { phoneSuffix(it.phoneNumber) }
        histories.filter { it.id !in dismissed }
            // 2026-08-24 사장님: 그 고객에게 내가 전화/문자로 응대했으면(자동답장 발송 이후) 카드 자동 제거 — 헷갈림 방지.
            //   +15초 margin = 자동답장 문자 자체(sent·createdAt 무렵)를 '내 응대'로 오인 안 하게.
            .filter { (respondedMs[phoneSuffix(it.phoneNumber)] ?: 0L) <= it.createdAt + 15_000L }
            .map { h ->
            val c = h.customerId?.let { id -> custs.firstOrNull { it.id == id } }
                ?: bySuffix[phoneSuffix(h.phoneNumber)]
            AutoReplyItem(
                id = h.id,
                phone = h.phoneNumber,
                customerId = c?.id,
                customerName = c?.name?.takeIf { it.isNotBlank() },
                body = h.messageBody,
                failed = h.status == "AUTO_FAILED",
                createdAt = h.createdAt
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // ────────────────────────────────────────────────────────
    // 팀원 진행 알림 (상담함, 2026-06-06 사장님 요청)
    //   TeamEventCenter 가 서버 폴링으로 채운 오늘 출발/도착/완료를 배너로. 밀어서 정리(event_id 영속).
    // ────────────────────────────────────────────────────────
    private val dismissedTeamDepartIds = MutableStateFlow(
        container.preferences.dismissedTeamDepartIds.mapNotNull { it.toLongOrNull() }.toSet()
    )

    /** 상담함 "팀원 진행" 배너 밀어서 정리. */
    fun dismissTeamUpdate(eventId: Long) {
        val next = dismissedTeamDepartIds.value + eventId
        dismissedTeamDepartIds.value = next
        container.preferences.dismissedTeamDepartIds = next.map { it.toString() }.toSet()
    }

    val teamUpdates: StateFlow<List<com.detailline.callfollowcrm.ai.TeamEventCenter.TeamUpdate>> =
        combine(container.teamEventCenter.todayUpdates, dismissedTeamDepartIds) { list, dismissed ->
            // 출발/도착은 홈 카드에 안 쌓음 — 푸시로만 알림(쿠팡이츠식). 지우는 피로 제거. 완료·메모는 액션이라 유지. (2026-07-13 사장님)
            list.filter { it.eventId !in dismissed && it.kind != "departed" && it.kind != "arrived" }
                .sortedByDescending { it.createdAtMs }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // ────────────────────────────────────────────────────────
    // 협업 진행 알림 (상담함, 2026-06-09)
    //   CollabEventCenter 가 서버 owner-events 로 채운 오늘 출발/도착/완료를 배너로.
    // ────────────────────────────────────────────────────────
    private val dismissedCollabEventIds = MutableStateFlow(container.preferences.dismissedCollabEventIds)

    fun dismissCollabUpdate(eventId: String) {
        val next = dismissedCollabEventIds.value + eventId
        dismissedCollabEventIds.value = next
        container.preferences.dismissedCollabEventIds = next
    }

    /**
     * 일당/협업 완료 알림 → "입금했어요" 시 정산에 일당 지급(지출) 자동 기록 + 알림 정리.
     *   (일당 마켓 Phase 1 — 완료·계좌 = 정산 스위치. docs/PLAN_labor_market.md)
     *   manwon = 만원 단위. 0 이면 금액 없이 알림만 정리.
     */
    private val recordedLaborEventIds = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    fun recordLaborPayment(partnerName: String, manwon: Long, eventId: String) = viewModelScope.launch {
        // 연타/이중 기록 방지 — 같은 eventId 는 한 번만 지출 기록(멱등). dismiss 가 비동기라 연타 창이 있음. (2026-07-30 버그감사)
        if (!recordedLaborEventIds.add(eventId)) return@launch
        if (manwon > 0L) {
            // 🤫 일당은 **나간 돈**이다 — 안 적히면 정산이 틀어진다. (2026-10-02)
            SaveGuard.run("일당 지출", _toast) {
                container.manualCashRepository.add(
                    dayMs = System.currentTimeMillis(),
                    amount = manwon * 10_000L,
                    isIncome = false,
                    isDone = true,
                    label = "일당 지급 · ${partnerName.ifBlank { "협업" }}"
                )
            }
        }
        dismissCollabUpdate(eventId)
    }

    val collabUpdates: StateFlow<List<com.detailline.callfollowcrm.ai.CollabEventCenter.CollabUpdate>> =
        combine(container.collabEventCenter.todayUpdates, dismissedCollabEventIds) { list, dismissed ->
            // 출발/도착은 홈 카드에 안 쌓음 — 푸시로만(쿠팡이츠식). 완료(+계좌=정산)는 결제 액션이라 유지. (2026-07-13 사장님)
            list.filter { it.eventId !in dismissed && it.kind != "departed" && it.kind != "arrived" }
                .sortedByDescending { it.createdAtMs }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 받은 협업 요청(수락 대기) — 상담함 카드. 푸시를 실수로 지워도 여기서 찾아 수락. 응답하면 자동으로 빠짐. (2026-06-14) */
    val pendingCollabInvites: StateFlow<List<com.detailline.callfollowcrm.ai.SharedSiteRepository.SharedSite>> =
        container.collabEventCenter.pendingInvites
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 받은 협업 요청별 '남은 시간(시)' — 홈 카드 딱지를 「N시간 남음」으로(없어지는 요청임을 보여 빨리 누르게). (2026-10-22 사장님)
     *   앵커(서버 공유시각 or 첫 관측)는 상세와 같은 CollabInviteExpiry 규칙. 앵커 모르면 그 shareId 는 빠짐(→ 그냥 '수락 대기'). */
    val pendingInviteHoursLeft: StateFlow<Map<String, Int>> =
        container.collabEventCenter.pendingInvites
            .map { list ->
                val now = System.currentTimeMillis()
                list.mapNotNull { s ->
                    com.detailline.callfollowcrm.domain.collab.CollabInviteExpiry.remainingHoursWithAnchor(
                        s.createdAtMs, container.preferences.collabInviteFirstSeenMs(s.shareId), now
                    )?.let { s.shareId to it }
                }.toMap()
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /**
     * 수락한 협업 현장 — 홈 상단 카드. 오늘·내일 것만 보여줌(모레+ 는 홈에서 빼고 '협업 현장' 탭에서만).
     *   (2026-06-21 사장님: 모레·먼 날짜까지 홈에 계속 떠서 "이게 왜 떠있지" 혼란 → D-1 안내처럼 임박한 것만.)
     */
    val collabUpcoming: StateFlow<List<com.detailline.callfollowcrm.ai.SharedSiteRepository.SharedSite>> =
        combine(container.collabEventCenter.acceptedUpcoming, todayStartFlow) { list, ts ->
                val until = ts + 2L * 24 * 60 * 60 * 1000  // 모레 0시 = 오늘·내일까지만
                list.filter { it.scheduledAtMs <= 0L || it.scheduledAtMs < until }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // 🧹 completeCollabSite + collabCompleteToast 제거(Fable #9) — 호출자 0곳. 홈 협업 카드는
    //   **상대(B)의 진행을 보여주는** 알림 카드지 A 가 완료를 누르는 버튼이 아니다(완료는 SharedSiteScreen.updateProgress).

    /** 협업 진행 알림의 shareId → 내가 그 현장을 공유한 고객 id. A(주인)는 '현장 보기'를 그 고객 상세로 보냄. (2026-06-14) */
    fun customerIdForShareId(shareId: String): Long? {
        if (shareId.isBlank()) return null
        for (e in container.preferences.collabAssignments) {
            val p = e.split('|')
            if (p.size >= 4 && p[3].trim() == shareId) return p[0].trim().toLongOrNull()
        }
        return null
    }

    // ────────────────────────────────────────────────────────
    // 정기문자 "보낼 때 됐어요" 카운트 (상담함, 2026-06-01)
    //   포그라운드 계산 (앱 열 때). 자동발송 X — 사장님이 목록에서 확인 후 보냄.
    // ────────────────────────────────────────────────────────
    val recurringDueCount: StateFlow<Int> = combine(
        container.recurringMessageRepository.observeEnabledRules(),
        customers,
        container.recurringMessageRepository.observeLogs(),
        todayStartFlow
    ) { rules, custs, logs, ts ->
        val keys = logs.map { Triple(it.ruleId, it.customerId, it.occurrenceDayStartMs) }.toSet()
        com.detailline.callfollowcrm.domain.recurring.RecurringDueCalc
            .computeDue(rules, custs, keys, ts).size
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /**
     * 시공 D-1 / 도착 안내 리마인드 카운트 (상담함, 2026-06-01) — 사장님 명시 요청.
     *   내일/오늘 시공 고객에게 "안내 문자 보낼까요?". 정기문자와 같은 로그(음수 sentinel) 재사용.
     */
    /** D-1 안내 토글 — 비반응형 prefs 를 flow 로(새로고침 때 재읽기). OFF 면 홈 "내일 시공 안내" 카드 숨김. (2026-06-18 사장님) */
    private val d1EnabledFlow = MutableStateFlow(container.preferences.d1AutoEnabled)

    /** 설정한 D-1 안내 시각(d1SendHour, 예 오후 6시)이 됐는지 — 그 전엔 홈 D-1 카드 숨김(자정 갑툭 방지). emit 때마다 현재 시각 재평가. (2026-06-18 사장님) */
    private fun d1TimeReachedNow(): Boolean =
        java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) >= container.preferences.d1SendHour

    val scheduleReminderCount: StateFlow<Int> = combine(
        customers,
        container.recurringMessageRepository.observeLogs(),
        d1EnabledFlow,
        todayStartFlow
    ) { custs, logs, d1On, ts ->
        val keys = logs.map { Triple(it.ruleId, it.customerId, it.occurrenceDayStartMs) }.toSet()
        com.detailline.callfollowcrm.domain.reminder.ScheduleReminderCalc
            .compute(
                custs, keys, ts,
                arrivalEnabled = container.preferences.arrivalAutoEnabled,
                arrivalEnteredCustomerIds = arrivalEnteredIdsToday(ts),
                d1Enabled = d1On,
                d1TimeReached = d1TimeReachedNow()
            ).size
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /**
     * 시공 안내 리마인드 상세 (프로토 remind-card) — 이름·시점·문구까지. 홈 상단에 1건 카드로.
     *   문구는 [ScheduleReminderViewModel.renderBody] 와 동일 규칙. 발송/건너뛰기 = 로그 재사용.
     */
    val scheduleReminders: StateFlow<List<HomeReminderUi>> = combine(
        customers,
        container.recurringMessageRepository.observeLogs(),
        d1EnabledFlow,
        todayStartFlow
    ) { custs, logs, d1On, ts ->
        val keys = logs.map { Triple(it.ruleId, it.customerId, it.occurrenceDayStartMs) }.toSet()
        val byId = custs.associateBy { it.id }
        com.detailline.callfollowcrm.domain.reminder.ScheduleReminderCalc
            .compute(
                custs, keys, ts,
                arrivalEnabled = container.preferences.arrivalAutoEnabled,
                arrivalEnteredCustomerIds = arrivalEnteredIdsToday(ts),
                d1Enabled = d1On,
                d1TimeReached = d1TimeReachedNow()
            ).map { item ->
                val c = byId[item.customerId]
                val md = DateTimeUtils.formatDateOnly(item.scheduledDayStartMs)
                val timeStr = c?.scheduledWorkMinutes?.let { " " + DateTimeUtils.formatWorkMinutes(it) } ?: ""
                val d1 = item.kind == com.detailline.callfollowcrm.domain.reminder.ReminderKind.D1
                HomeReminderUi(
                    item = item,
                    body = renderReminderBody(item),
                    name = item.customerName?.takeIf { it.isNotBlank() } ?: item.phone,
                    whenLabel = (if (d1) "내일" else "오늘") + "($md)$timeStr",
                    kindLabel = if (d1) "내일 시공 안내 · D-1" else "오늘 시공 · 도착 안내",
                    addressLabel = com.detailline.callfollowcrm.util.AddressExtractor.siteLabel(c?.address)
                )
            }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * 안 들어온 잔금(미수) — 받을 돈 남았고 시공 후 1일+ 지난 고객. 상담함에 고객마다 카드. (사장님 2026-06-23)
     *   기준/경과일 = [SettlementCalc.overdueDays]. 오래 지난 것부터 위로. "받았어요" 하면 미수 0 → 사라짐.
     */
    val balanceDues: StateFlow<List<HomeBalanceDueUi>> =
        combine(customers, container.jobRepository.observeAll(), todayStartFlow) { list, jobs, ts ->
            // 🔴 **건마다** 따진다. (2026-09-18 · docs/PLAN_job_centric_migration.md Step 3-②)
            //   전엔 고객 카드 하나만 봐서, 1차가 미수인데 2차가 '지금 건'이 되면
            //   고객 카드엔 2차 금액이 들어가 **1차 미수 카드가 아예 안 떴다.** 정산 목록과 같은 병.
            //   건이 하나도 없는 고객(돈만 있고 시공일 없음)은 지금처럼 고객 카드로.
            val byId = list.associateBy { it.id }
            val idsWithJobs = SettlementCalc.customerIdsWithMoneyJobs(jobs)   // 돈 담은 건만(취소/초안 제외·Fable #4)

            fun ui(c: CustomerEntity, jobId: Long?, days: Int, won: Long, addr: String?): HomeBalanceDueUi {
                val realName = c.name?.takeIf { it.isNotBlank() }
                // 제목 = **이름 > 현장 > 번호**. 전엔 현장이 이름을 이겨 "안양 한라비발디…"만 떠서
                //   잘리고(이름도·주소도·연락처도 아닌 조각) 오해됐다. (사장님 2026-10-23 · 옛 2026-06-23 '번호 대신 현장' 보강)
                val shortAddr = com.detailline.callfollowcrm.util.AddressExtractor.roughSite(addr)
                    .takeIf { it.isNotBlank() }
                return HomeBalanceDueUi(
                    customerId = c.id,
                    jobId = jobId,
                    phone = c.phoneNumber,
                    name = realName ?: shortAddr ?: PhoneNumberFormatter.format(c.phoneNumber),
                    whereLabel = shortAddr?.takeIf { realName != null },   // 부제용 현장 — 이름이 제목일 때만(제목=현장이면 중복 X)
                    outstandingWon = won,
                    daysSince = days,
                    body = balanceRequestBody(realName, won)
                )
            }

            val fromJobs = jobs.mapNotNull { j ->
                val c = byId[j.customerId] ?: return@mapNotNull null
                val days = SettlementCalc.overdueDays(j, ts) ?: return@mapNotNull null
                val won = SettlementCalc.rowOf(j).outstanding
                if (won <= 0L) return@mapNotNull null
                ui(c, j.id, days, won, j.address?.takeIf { it.isNotBlank() } ?: c.address)
            }
            val fromCustomers = list.filter { it.id !in idsWithJobs && SettlementCalc.hasMoney(it) }
                .mapNotNull { c ->
                    val days = SettlementCalc.overdueDays(c, ts) ?: return@mapNotNull null
                    ui(c, null, days, SettlementCalc.rowOf(c).outstanding, c.address)
                }
            (fromJobs + fromCustomers).sortedByDescending { it.daysSince }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 잔금 요청 문자 본문 — 이름 + 미수액. (계좌는 prefs 미보유 → 금액만, 완료 흐름과 동일) */
    private fun balanceRequestBody(name: String?, outstandingWon: Long): String {
        val who = name ?: "고객"
        return "${who}님 안녕하세요 😊 지난 시공 잔금 ${com.detailline.callfollowcrm.util.MoneyFormatter.won(outstandingWon)} 입금 부탁드립니다. 감사합니다!"
    }

    /** 오늘 5km 진입한 고객 ID — 지오펜스가 적립한 "arrival:{id}:{오늘자정}" 키에서 파싱. ts=현재 '오늘 0시'(반응형). */
    private fun arrivalEnteredIdsToday(ts: Long): Set<Long> {
        val suffix = ":$ts"
        return container.preferences.arrivalEnteredKeys.mapNotNull { k ->
            if (!k.startsWith("arrival:") || !k.endsWith(suffix)) return@mapNotNull null
            k.removePrefix("arrival:").removeSuffix(suffix).toLongOrNull()
        }.toSet()
    }

    private fun renderReminderBody(item: com.detailline.callfollowcrm.domain.reminder.ReminderItem): String {
        val name = item.customerName?.takeIf { it.isNotBlank() } ?: "고객"
        val biz = container.preferences.bizName.takeIf { it.isNotBlank() }?.let { " $it" } ?: ""
        val fallback = when (item.kind) {
            com.detailline.callfollowcrm.domain.reminder.ReminderKind.D1 -> {
                val date = DateTimeUtils.formatKoreanDate(item.scheduledDayStartMs)
                "${name}님, 안녕하세요$biz 😊 내일 $date 시공 예정입니다. 시간 맞춰 방문드릴게요. 변동 있으시면 편히 말씀 주세요!"
            }
            com.detailline.callfollowcrm.domain.reminder.ReminderKind.ARRIVAL ->
                "${name}님, 오늘 시공 위해 곧 출발합니다!$biz 도착 전 미리 연락드릴게요 😊"
        }
        val raw = when (item.kind) {
            com.detailline.callfollowcrm.domain.reminder.ReminderKind.D1 -> container.preferences.d1AutoText
            com.detailline.callfollowcrm.domain.reminder.ReminderKind.ARRIVAL -> container.preferences.arrivalAutoText
        }.ifBlank { fallback }
        return raw
            .replace("{고객명}", name)
            .replace("{이름}", name)
            .replace("{상호}", container.preferences.bizName)
            .replace("{시공일}", DateTimeUtils.formatKoreanDate(item.scheduledDayStartMs))
    }

    /** 시공 안내 리마인드 — 보냄 처리(로그 SENT → 카드에서 제외). 실제 발송은 화면이 SmsSender 로. */
    fun markReminderSent(item: com.detailline.callfollowcrm.domain.reminder.ReminderItem) =
        logReminder(item, com.detailline.callfollowcrm.data.local.entity.RecurringLogEntity.STATUS_SENT)

    /** 시공 안내 리마인드 — 건너뛰기(로그 DISMISSED). */
    fun dismissReminder(item: com.detailline.callfollowcrm.domain.reminder.ReminderItem) =
        logReminder(item, com.detailline.callfollowcrm.data.local.entity.RecurringLogEntity.STATUS_DISMISSED)

    private fun logReminder(item: com.detailline.callfollowcrm.domain.reminder.ReminderItem, status: String) =
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                container.recurringMessageRepository.logOccurrence(
                    ruleId = com.detailline.callfollowcrm.domain.reminder.ScheduleReminderCalc.ruleIdOf(item.kind),
                    customerId = item.customerId,
                    occurrenceDayStartMs = item.scheduledDayStartMs,
                    status = status
                )
            }
        }

    /**
     * 견적 회신 리마인드 카운트 (상담함, 2026-06-01) — 견적 보낸 지 N일 됐는데 시공일 미등록.
     */
    val estimateFollowupCount: StateFlow<Int> = combine(
        container.messageHistoryRepository.observeEstimateSends(),
        customers,
        container.recurringMessageRepository.observeLogs(),
        todayStartFlow
    ) { sends, custs, logs, ts ->
        val estDays = sends.filter { it.customerId != null }
            .groupBy { it.customerId!! }
            .mapValues { (_, list) -> DateTimeUtils.startOfDay(list.maxOf { it.createdAt }) }
        val keys = logs.map { Triple(it.ruleId, it.customerId, it.occurrenceDayStartMs) }.toSet()
        com.detailline.callfollowcrm.domain.estimate.EstimateFollowupCalc
            .compute(estDays, custs, keys, ts).size
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    // ────────────────────────────────────────────────────────
    // 오늘 시공 히어로 + 다음 시공 (상담함 최상단, 2026-06-01)
    // ────────────────────────────────────────────────────────

    /** 사장님이 꾹 눌러 바꾼 오늘 히어로 카드 수동 순서(고객 ID). 비면 시간순 기본. */
    private val _heroOrder = MutableStateFlow(container.preferences.todayHeroOrder)

    /**
     * 오늘 예약된 시공들. 기본은 시간순이되, 사장님이 트렐로식으로 끌어 바꾼 [_heroOrder] 가 있으면 그 순서 우선.
     * 여러 날 시공(scheduledWorkDays)이 오늘 진행 중이면 포함. 다크 히어로.
     */
    val todayJobs: StateFlow<List<CustomerEntity>> = combine(customers, _heroOrder, _todayTick) { list, order, _ ->
        // todayStart 는 ViewModel 생성 시 캐시돼 자정 넘어도 갱신 안 됨 → 필터 내에서 동적 계산. (2026-06-24 버그픽스)
        val nowTodayStart = DateTimeUtils.startOfDay(System.currentTimeMillis())
        val base = list.filter { c ->
            val s = c.scheduledWorkDate ?: return@filter false
            val start = DateTimeUtils.startOfDay(s)
            val end = start + (c.scheduledWorkDays.coerceAtLeast(1) - 1) * DateTimeUtils.DAY_MS
            if (nowTodayStart !in start..end) return@filter false
            // 완료 처리하면 '오늘의 현장(히어로)'에서 바로 빠짐 — "완료했는데 계속 남아 헷갈린다"는 신고. (2026-09-02 사장님)
            //   (다시 전화는 고객목록·상담함에서 가능하므로 히어로에 회색으로 남길 필요 없음. 2026-06-14 회색카드 룰 대체)
            if (c.workCompletedAt != null) return@filter false
            true
        }.sortedBy { it.scheduledWorkMinutes ?: Int.MAX_VALUE }
        applyHeroOrder(base, order)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 저장된 수동 순서를 적용. 순서에 있는 현장 먼저(그 순서대로), 새로 생긴 현장은 뒤에 시간순. */
    private fun applyHeroOrder(base: List<CustomerEntity>, order: List<Long>): List<CustomerEntity> {
        if (order.isEmpty() || base.size <= 1) return base
        val byId = base.associateBy { it.id }
        val ordered = order.mapNotNull { byId[it] }
        val rest = base.filter { it.id !in order }
        return ordered + rest
    }

    /** 사장님이 히어로 카드를 끌어 순서를 바꿈 → 저장(영속). 화면 즉시 반영. */
    fun reorderTodayJobs(orderedIds: List<Long>) {
        _heroOrder.value = orderedIds
        container.preferences.todayHeroOrder = orderedIds
    }

    /** 다음 시공 = 오늘 이후 가장 가까운 날의 시공들 (1~3곳). 오늘 시공 없을 때 미리보기. */
    val nextJobs: StateFlow<List<CustomerEntity>> = combine(customers, todayStartFlow) { list, ts ->
        val todayEnd = ts + 24L * 60 * 60 * 1000 - 1   // 반응형 오늘 끝
        val future = list.filter { (it.scheduledWorkDate ?: 0L) > todayEnd }
        val minDay = future.mapNotNull { it.scheduledWorkDate }
            .map { DateTimeUtils.startOfDay(it) }.minOrNull() ?: return@combine emptyList()
        future.filter { DateTimeUtils.startOfDay(it.scheduledWorkDate ?: 0L) == minDay }
            .sortedBy { it.scheduledWorkMinutes ?: Int.MAX_VALUE }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 내일 이후 **모든** 예약 시공 — 홈 띠에서 다음 일정을 여러 개 넘겨 보려고(가까운 순, 최대 6). (2026-10-14 사장님) */
    val upcomingJobs: StateFlow<List<CustomerEntity>> = combine(customers, todayStartFlow) { list, ts ->
        val todayEnd = ts + 24L * 60 * 60 * 1000 - 1
        list.filter { (it.scheduledWorkDate ?: 0L) > todayEnd }
            .sortedWith(
                compareBy(
                    { DateTimeUtils.startOfDay(it.scheduledWorkDate ?: 0L) },
                    { it.scheduledWorkMinutes ?: Int.MAX_VALUE }
                )
            )
            .take(6)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * 🔧 오늘 A/S 예약이 덮는 고객 — **무료·시간 미정**. 시공과 별개 필드(asScheduledDate)라
     *   전엔 홈이 아예 안 봐서, 오늘 A/S 가 있어도 "오늘은 일정이 없어요" 라 떴다. (2026-11-11 사장님)
     *   덮는지 판정은 공용 [com.detailline.callfollowcrm.domain.schedule.AsSchedule] 한 곳.
     *   **완료 찍은 A/S(asCompletedAt)는 뺀다** — 오늘 갔다 온 건 '오늘 갈 데'가 아니다. (2026-11-11 사장님 "A/S도 완료처리")
     *   시각이 없어 띠에선 '시간 미정'으로 맨 뒤.
     */
    val asToday: StateFlow<List<CustomerEntity>> = combine(customers, todayStartFlow) { list, ts ->
        list.filter {
            it.asCompletedAt == null &&
                com.detailline.callfollowcrm.domain.schedule.AsSchedule.coversDay(it, ts)
        }.sortedBy { it.asScheduledDate ?: 0L }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * "미확인" 판정 = phone suffix set.
     *
     * 정의 (2026-05-28 사장님 결정):
     *   - SMS: lastSent=false (= 고객 메시지가 마지막) + lastDateMs 7일 윈도우 안 = 미확인
     *     → **답장 보낸 적 있는 phone 도, 그 후 새 메시지가 오면 다시 미확인**.
     *     hasOwnerReply 조건 제거: 사장님이 "새 메시지 올 때마다 알 수 있어야" 한다는 의도.
     *   - 부재중 통화: 7일 윈도우 안 MISSED + 그 phone 의 sent SMS 가 1건도 없음
     *     → 답장한 적 있는 단골 고객의 부재중은 미확인 X (전화 한 통은 알림으로 충분).
     *     필요 시 사장님 추가 보고 받아 SMS 와 동일한 정책으로 일관시킬 수 있음.
     *
     * 스팸 마킹된 phone 은 swipe-to-spam 결과로 영구 제외.
     */
    // 📥 「답장 안 함」 셈은 공용 **UnansweredSuffixes** 한 곳 — 화면·위젯이 같은 걸 쓴다(두 벌 금지 §12, 2026-11-04 추출).
    //   유일한 화면-전용 비순수 의존이던 스팸 앞자리(spamPrefixesFlow.value)만 여기서 주입한다. 규칙·동작은 그대로.
    private fun unconfirmedSuffixes(
        smsContacts: List<SmsRepository.SmsContact>,
        missed: List<CallRecordEntity>,
        spam: Set<String> = emptySet(),
        scheduled: Set<String> = emptySet(),
        handledCallMs: Map<String, Long> = emptyMap(),
        // 7일 윈도우 시작점도 호출부에서 현재 기준으로 넘김(반응형). 정적이면 앱 오래 켜둘 때 창이 7+N일로 늘어남. (2026-08-13)
        sevenStart: Long = sevenDayWindowStart
    ): Set<String> = com.detailline.callfollowcrm.domain.inbox.UnansweredSuffixes.of(
        smsContacts, missed, spam, scheduled, handledCallMs, sevenStart, spamPrefixesFlow.value
    )

    /**
     * "오늘 신규" 판정 = phone suffix set.
     *   - SMS: lastDateMs ∈ today AND firstDateMsInScan ∈ today (스캔 안 첫 등장 = 오늘) AND 어제 이전 통화 기록 없음
     *   - 들어온 통화(수신·부재중·거절): endedAt ∈ today AND 어제 이전 통화 기록 없음 AND SMS 도 어제 이전 기록 없음
     *     (2026-06-02 fix: 받은 전화도 신규 문의에 포함. 전엔 부재중만 세서 받은 전화가 누락됐음.)
     */
    private fun newTodaySuffixes(
        smsContacts: List<SmsRepository.SmsContact>,
        inbound: List<CallRecordEntity>,
        callsBefore: Set<String>,
        spam: Set<String> = emptySet(),
        // '오늘' 경계는 호출부에서 현재시각으로 넘긴다(_todayTick). 정적 todayStart 를 쓰면 앱을 며칠 켜뒀을 때
        //   옛 날짜의 신규를 계속 세는 버그가 있었음. (2026-08-13 stale-day fix)
        ts: Long = todayStart,
        te: Long = todayEnd
    ): Set<String> {
        val bySuffix = smsContacts.associateBy { it.normalizedSuffix }
        val result = HashSet<String>()
        for (c in smsContacts) {
            if (c.normalizedSuffix in spam) continue
            if (com.detailline.callfollowcrm.util.SpamPrefix.isSpam(c.address, spamPrefixesFlow.value)) continue  // 스팸 앞자리(070 등)
            if (c.lastDateMs in ts..te &&
                c.firstDateMsInScan >= ts &&
                c.normalizedSuffix !in callsBefore
            ) {
                result += c.normalizedSuffix
            }
        }
        for (m in inbound) {
            if (m.endedAt !in ts..te) continue
            val suffix = phoneSuffix(m.phoneNumber)
            if (suffix in spam) continue
            if (com.detailline.callfollowcrm.util.SpamPrefix.isSpam(m.phoneNumber, spamPrefixesFlow.value)) continue  // 스팸 앞자리(070 등)
            if (suffix in callsBefore) continue
            val sms = bySuffix[suffix]
            if (sms == null || sms.firstDateMsInScan >= ts) result += suffix
        }
        return result
    }

    // ────────────────────────────────────────────────────────
    // Today list (메인 리스트)
    // ────────────────────────────────────────────────────────

    /**
     * 페이지네이션 — 처음엔 [PAGE_SIZE] 개만 로드. 스크롤 내리면 [loadMore] 가 incrementing.
     * Room 의 Flow 는 query 인자 변하면 다시 emit 되므로 flatMapLatest 로 limit 갈아끼움.
     */
    private val recordsLimit = MutableStateFlow(PAGE_SIZE)
    val recordsLimitState = recordsLimit

    /** UI 가 "더 이상 위로 안 늘어남" 을 판단하려면 현재 row 수가 limit 에 닿았는지 비교. */
    fun loadMore() {
        recordsLimit.value = recordsLimit.value + PAGE_SIZE
    }

    /**
     * 메인 타임라인 — 페이지 크기에 맞춰 통화 기록을 (번호, 날짜) 단위로 묶어 그룹화.
     * 갤럭시 통화 기록처럼 위에서 아래로 오늘 → 어제 → ... 순서.
     */
    private val recentRecords = recordsLimit.flatMapLatest { lim ->
        container.callRecordRepository.observeRecent(limit = lim)
    }

    /** 📇 suffix → 폰 연락처 저장 이름. 일 고객 아니어도 저장한 이름을 목록에 비춰줌(§12 ContactNameResolver 한 곳). 권한 없으면 빈 지도. (2026-11-16 사장님) */
    private val contactNameBySuffix: StateFlow<Map<String, String>> =
        combine(smsContactsState, recentRecords) { contacts, records ->
            if (!com.detailline.callfollowcrm.util.ContactNameResolver.hasPermission(container.appContext))
                return@combine emptyMap<String, String>()
            val out = HashMap<String, String>()
            val seen = HashSet<String>()
            fun add(phone: String?) {
                if (phone.isNullOrBlank()) return
                val suf = phoneSuffix(phone)
                if (suf.isBlank() || !seen.add(suf)) return
                com.detailline.callfollowcrm.util.ContactNameResolver.lookup(container.appContext, phone)
                    ?.let { out[suf] = it }
            }
            contacts.forEach { add(it.address) }
            records.forEach { add(it.phoneNumber) }
            out
        }.flowOn(Dispatchers.IO)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /**
     * 미확인/신규 plus 다른 타임라인 입력을 한 번에 묶기 위해 derived state 로 미리 묶음.
     * combine 의 인자 수 제한 회피 + 한 번 계산해 캐시.
     */
    private data class TimelineFlags(
        val unconfirmedSuffixes: Set<String>,
        val newTodaySuffixes: Set<String>
    )

    /** 스팸 판정 묶음 — swipe 마킹(suffix) + 앞자리 등록(prefix). 상담함 목록 필터에 사용. (2026-06-17) */
    private data class SpamGate(val suffixes: Set<String>, val prefixes: Set<String>) {
        fun isSpam(phone: String, suffix: String): Boolean =
            suffix in suffixes ||
            com.detailline.callfollowcrm.util.SpamPrefix.isSpam(phone, prefixes)
    }

    /** 문자함이 보는 문 — 스팸·지인에 **라벨 교정(택배/광고 override)** 을 더한 묶음. (2026-10-14 사장님) */
    private data class GeneralGate(
        val spam: SpamGate,
        val personal: Set<String>,
        val parcel: Set<String>,
        val ad: Set<String>
    )

    // ── 답장 기다려요 '제외'는 처리 시각과 함께 (2026-07-02 사장님) ─────────────────────────
    //   답장했거나(1탭 발송) 밀어서 정리한 대화에 '새 고객 메시지'가 오면 다시 답장 기다려요로 올라와야 한다.
    //   예전엔 제외가 영구(suffix만 저장)라 새 메시지(사진 등)가 와도 안 풀려 "최근 대화"에 굵게만 떴음.
    //   → suffix→처리시각 으로 저장하고, contact.lastDateMs 가 그 시각보다 최신이면(=새 메시지) 제외 해제.
    /** VM 생성 시각 — 옛 형식(시각 없는) 정리 항목의 기준. 이 이후 새 메시지에만 재노출. */
    private val suppressionLoadMs = System.currentTimeMillis()

    /** 홈 1탭 발송 직후 임시 제외 (suffix → 발송 시각). 이후 새 고객 메시지 오면 자동 해제. */
    private val _repliedAt = MutableStateFlow<Map<String, Long>>(emptyMap())

    /** "지금 답장 기다려요"에서 밀어서 정리한 suffix → 정리 시각 (영속). 이후 새 고객 메시지 오면 자동 재노출. */
    private val _dismissedAt = MutableStateFlow(parseSuppressed(container.preferences.dismissedUnconfirmedSuffixes))

    /** 정리 항목 파싱 — "suffix|ts". 옛 형식(suffix만)은 VM 생성 시각을 처리 시각으로 본다. */
    private fun parseSuppressed(raw: Set<String>): Map<String, Long> =
        raw.associate { e ->
            val i = e.indexOf('|')
            if (i > 0) e.substring(0, i) to (e.substring(i + 1).toLongOrNull() ?: suppressionLoadMs)
            else e to suppressionLoadMs
        }

    private fun encodeSuppressed(m: Map<String, Long>): Set<String> =
        m.map { "${it.key}|${it.value}" }.toSet()

    /**
     * 미확인에서 뺄 suffix = 스팸(영구) ∪ '아직 유효한' 제외(답장/정리).
     *   제외는 처리 시각 이후 새 고객 메시지(contact.lastDateMs 가 더 최신)가 없을 때만 유효.
     *   → 새 메시지 오면 자동으로 다시 "답장 기다려요"에 뜬다.
     */
    private val excludedForUnconfirmed: StateFlow<Set<String>> =
        combine(hiddenForConsult, _repliedAt, _dismissedAt, smsContactsState, _pinnedSuffixes) { spam, replied, dismissed, contacts, pinned ->
            val lastBySuffix = contacts.associate { it.normalizedSuffix to it.lastDateMs }
            val out = HashSet<String>(spam)
            out += pinned   // 2026-08-24 사장님: 고정 거래처는 '답장 기다려요'에서 제외(영업 대기줄 아님·AI 준비도 안 함).
            fun addStillHandled(m: Map<String, Long>) {
                for ((suf, handledMs) in m) if ((lastBySuffix[suf] ?: 0L) <= handledMs) out += suf
            }
            addStillHandled(replied)
            addStillHandled(dismissed)
            out
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    // callsForFlags(missed·inbound·handledMs 묶음)는 위(inboundRecent 아래)에서 선언 — respondedMsBySuffix 와
    //   여기 timelineFlags 둘 다 쓰므로 앞으로 올림.

    private val timelineFlags: StateFlow<TimelineFlags> = _todayTick.flatMapLatest { now ->
        val (ts, te) = DateTimeUtils.todayBounds(now)   // '오늘 신규' 리스트 플래그도 현재 날짜로 (stale-day fix)
        combine(
            smsContactsState, callsForFlags, phonesWithCallsBeforeToday, excludedForUnconfirmed, scheduledCustomerSuffixes
        ) { smsContacts, calls, callsBefore, spam, scheduled ->
            val (missed, inbound, handledMs) = calls
            TimelineFlags(
                unconfirmedSuffixes = unconfirmedSuffixes(smsContacts, missed, spam, scheduled, handledMs, ts - 6L * 24 * 60 * 60 * 1000),
                newTodaySuffixes = newTodaySuffixes(smsContacts, inbound, callsBefore, spam, ts, te)
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TimelineFlags(emptySet(), emptySet()))

    /** timelineFlags + 스팸 게이트 + 문자함(GENERAL) — combine 5개 한도 안에서 목록 필터를 함께 적용. (2026-06-17 / 2026-07-11) */
    private data class TimelineBundle(
        val flags: TimelineFlags,
        val spam: SpamGate,
        val general: Set<String>,
        val contactNames: Map<String, String>,
    )
    private val timelineFlagsAndSpam = combine(
        timelineFlags, spamGate, generalSuffixes, contactNameBySuffix
    ) { flags, spam, general, names -> TimelineBundle(flags, spam, general, names) }

    val timeline = combine(
        recentRecords, customers, filter, smsContactsState, timelineFlagsAndSpam
    ) { records, custs, f, smsContacts, bundle ->
        val (flags, spam, general, contactNames) = bundle
        val byPhone = custs.associateBy { it.phoneNumber }
        // ☎️ **번호는 숫자만 보고 맞춘다.** (2026-09-27 사장님 "as 명단 올렸지만 칩이 안생김")
        //   `byPhone` 은 글자 그대로 비교라 '010-4805-2630' 과 '01048052630' 을 딴 사람으로 봤다.
        //   그 손님은 상담함에서 **고객 카드가 안 붙어** 이름도 딱지도 안 나오고,
        //   A/S·시공 대기·잔금 대기 숫자에서도 통째로 빠졌다(대화방은 끝 8자리로 찾아 멀쩡했다).
        //   뒤에 온 것이 이기게 두지 않으려고, 글자까지 같은 것을 먼저 본다.
        val bySuffix = custs.associateBy { phoneSuffix(it.phoneNumber) }
        fun customerOf(phone: String) = byPhone[phone] ?: bySuffix[phoneSuffix(phone)]
        val callPhonesNormalized = records.map { phoneSuffix(it.phoneNumber) }.toHashSet()
        // 안 A (2026-06-08): 통화 있는 번호도 SMS 의 lastSent/lastBody 가 필요 → suffix 로 조회.
        val smsBySuffix = smsContacts.associateBy { it.normalizedSuffix }

        // 1) CallRecord 기반 HomeItem (기존 로직 — 번호+날짜 묶음)
        val callItems = records
            .groupBy { it.phoneNumber to DateTimeUtils.startOfDay(it.endedAt) }
            .map { (key, list) ->
                val (phone, _) = key
                val suffix = phoneSuffix(phone)
                val sorted = list.sortedByDescending { it.endedAt }
                val sms = smsBySuffix[suffix]
                HomeItem(
                    record = sorted.first(),
                    customer = customerOf(phone),
                    contactName = contactNames[suffix],
                    callCount = list.size,
                    isUnconfirmed = suffix in flags.unconfirmedSuffixes,
                    isNewToday = suffix in flags.newTodaySuffixes,
                    lastSent = sms?.lastSent,
                    lastBody = sms?.lastBody
                )
            }

        // 2) SMS-only HomeItem — CallRecord 에 없는 SMS 연락처들. fake CallRecord 만들어 통일된 UI 사용.
        //    fake id 는 음수 (lastDateMs 부정) — Room insert 안 함, in-memory 표시용. 충돌 방지.
        val smsOnlyItems = smsContacts
            .filter { phoneSuffix(it.address) !in callPhonesNormalized }
            .map { sms ->
                val fakeRecord = CallRecordEntity(
                    id = -sms.lastDateMs,
                    phoneNumber = sms.address,
                    callType = CALL_TYPE_SMS_ONLY,
                    duration = 0L,
                    startedAt = null,
                    endedAt = sms.lastDateMs,
                    handledStatus = HandledStatus.SAVED.name,
                    linkedCustomerId = customerOf(sms.address)?.id
                )
                HomeItem(
                    record = fakeRecord,
                    customer = customerOf(sms.address),
                    contactName = contactNames[sms.normalizedSuffix],
                    callCount = 0,
                    isUnconfirmed = sms.normalizedSuffix in flags.unconfirmedSuffixes,
                    isNewToday = sms.normalizedSuffix in flags.newTodaySuffixes,
                    lastSent = sms.lastSent,
                    lastBody = sms.lastBody
                )
            }

        // 3) 합쳐서 필터 → 날짜 그룹화 → 정렬
        // 2026-06-03 fix(사장님 통점 "문자 와도 순서가 늦게 바뀜"):
        //   기존엔 통화 시각(record.endedAt)으로만 정렬 → 통화 이력 있는 번호는 새 SMS 가 와도
        //   위로 안 올라옴(SMS-only 만 즉시 반영). 정렬·그룹 기준을 "마지막 활동 = max(통화, SMS)"로.
        //   단 SMS bump 는 그 번호의 '가장 최근 통화 아이템'에만 적용(과거 날짜 그룹 오염 방지).
        val smsLatestBySuffix = smsContacts.associate { it.normalizedSuffix to it.lastDateMs }
        val latestCallMsBySuffix = callItems
            .groupBy { phoneSuffix(it.record.phoneNumber) }
            .mapValues { (_, items) -> items.maxOf { it.record.endedAt } }
        fun activityMs(item: HomeItem): Long {
            val suffix = phoneSuffix(item.record.phoneNumber)
            val isLatestCallItem = item.record.endedAt == latestCallMsBySuffix[suffix]
            return if (isLatestCallItem) maxOf(item.record.endedAt, smsLatestBySuffix[suffix] ?: 0L)
            else item.record.endedAt
        }
        (callItems + smsOnlyItems)
            // 스팸 등록(앞자리/마킹) 번호는 상담함 목록에서 제외 — 들어오지도, 추천 준비도 안 함. (2026-06-17 사장님)
            .filterNot { spam.isSpam(it.record.phoneNumber, phoneSuffix(it.record.phoneNumber)) }
            // 문자함(고객 아님)으로 분류된 번호는 상담함에서 제외 → 문자함 탭에만 표시. (2026-07-11 사장님)
            .filterNot { phoneSuffix(it.record.phoneNumber) in general }
            .filter { f.accept(it) }
            .map { item ->
                val suffix = phoneSuffix(item.record.phoneNumber)
                // 마지막 활동이 통화인가 = 통화가 있고, 그 통화가 마지막 SMS 보다 최신(또는 같음). (2026-06-17 사장님)
                val wasCall = item.callCount > 0 && item.record.endedAt >= (smsLatestBySuffix[suffix] ?: 0L)
                item.copy(lastActivityMs = activityMs(item), lastActivityWasCall = wasCall)
            }
            .groupBy { DateTimeUtils.startOfDay(it.lastActivityMs) }
            .toSortedMap(compareByDescending { it })
            .map { (dayStart, items) ->
                DayGroup(dayStartMs = dayStart, items = items.sortedByDescending { it.lastActivityMs })
            }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * 카톡식 읽음 추적 (2026-06-08) — "최근 대화" 파란 점 계산용.
     *   suffix → 마지막으로 그 대화를 연 시각(ms). 채팅 열면 갱신 → 점 사라짐.
     *   HomeScreen 이 collect 해서 row 별 안 읽음 = (lastSent==false && 고객 마지막 메시지 > 읽은 시각) 계산.
     */
    val readStates: StateFlow<Map<String, Long>> = container.readStateStore.readStates

    // ── 문자함(고객 아님) 목록 + 배지 (2026-07-11 사장님) ─────────────────────────
    /** 문자함 스레드 — GENERAL 분류된 SMS 연락처. 삼성 기본 메시지처럼 단순 목록. 스팸은 숨기지 않고 isSpam 으로 태그만(칩에서 본다). */
    private val generalGateAndNames = combine(generalGate, contactNameBySuffix) { gate, names -> gate to names }
    val generalThreads: StateFlow<List<GeneralThread>> = combine(
        smsContactsState, bucketMap, customers, readStates, generalGateAndNames
    ) { contacts, buckets, custs, reads, gateAndNames ->
        val (gate, contactNames) = gateAndNames
        val spam = gate.spam
        val personal = gate.personal
        val custBySuffix = custs.associateBy { phoneSuffix(it.phoneNumber) }
        contacts.mapNotNull { c ->
            // 👥 **지인은 통과시킨다.** (2026-10-02 사장님 "사생활로 찍어둔 번호는 지인함에서 다 볼 수 있어야")
            //   예전 「사생활」 번호는 문자함 통(GENERAL)에 들어온 적이 없고 스팸과 같이 숨겨져 있었다.
            //   지인은 **숨기는 게 아니라 따로 모으는 것**이라 여기선 막지 않는다.
            val isFriendNo = c.normalizedSuffix in personal
            val b = buckets[c.normalizedSuffix]
            if (!isFriendNo) {
                if (b == null) return@mapNotNull null
                if (b.bucket != com.detailline.callfollowcrm.domain.inbox.BucketPolicy.GENERAL) return@mapNotNull null
                // 🚫 스팸은 **숨기지 않고 태그만** — 문자함 [스팸] 칩에서 본다(인증번호도 여기). (2026-10-06 사장님)
            }
            val isSpamNo = !isFriendNo && spam.isSpam(c.address, c.normalizedSuffix)
            // 📦📢 사장님이 직접 옮긴 칸(택배/광고). 있으면 자동 분류(ParcelHeuristics)를 덮는다. (2026-10-14)
            val folderOverrideNo = when {
                c.normalizedSuffix in gate.parcel -> "parcel"
                c.normalizedSuffix in gate.ad -> "ad"
                else -> null
            }
            val readMs = reads[c.normalizedSuffix] ?: 0L
            GeneralThread(
                isSpam = isSpamNo,
                phone = c.address,
                suffix = c.normalizedSuffix,
                displayName = custBySuffix[c.normalizedSuffix]?.name?.takeIf { it.isNotBlank() }
                    ?: contactNames[c.normalizedSuffix],
                lastBody = c.lastBody,
                lastDateMs = c.lastDateMs,
                lastSent = c.lastSent,
                isAd = com.detailline.callfollowcrm.data.repository.ThreadBucketRepository.isAdReason(b?.reason),
                // 👥 사장님이 직접 찍은 것. 글자로는 알 수 없다. (2026-10-02)
                //   옛 「사생활」 번호도 같은 칸을 쓰므로 **한 목록에서 다 보인다.**
                isFriend = isFriendNo,
                folderOverride = folderOverrideNo,
                unread = !c.lastSent && c.lastDateMs > readMs
            )
        }.sortedByDescending { it.lastDateMs }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // 👥 지인도 **상담함 전체 목록**에 시간순으로 보이게. (2026-10-14 사장님 "전체에는 고객과 지인까지")
    //   ⚠️ KPI·답장대기·오늘신규·미수·AI 엔 **안 낀다** — 그것들은 dedupItems 만 쓴다(지인=일 아님).
    //   광고·택배·스팸은 여기 없다(isFriend 만). HomeItem 으로 맞춰 재사용(SMS-only 와 같은 fake record).
    val friendItems: StateFlow<List<HomeItem>> = generalThreads.map { list ->
        list.filter { it.isFriend }.map { t ->
            HomeItem(
                record = CallRecordEntity(
                    id = -t.lastDateMs,
                    phoneNumber = t.phone,
                    callType = CALL_TYPE_SMS_ONLY,
                    duration = 0L,
                    startedAt = null,
                    endedAt = t.lastDateMs,
                    handledStatus = HandledStatus.SAVED.name,
                    linkedCustomerId = null
                ),
                customer = null,
                callCount = 0,
                lastSent = t.lastSent,
                lastBody = t.lastBody,
                lastActivityMs = t.lastDateMs
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 문자함에서 안 읽은 **번호들**. 숫자도 「전부 읽음으로」도 여기서 나온다. */
    private val generalUnreadPhones: StateFlow<List<String>> =
        generalThreads.map { list -> list.filter { it.unread && !it.isSpam }.map { it.phone } }   // 스팸 안읽음은 문자함 배지에 안 센다
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 문자함 배지 = 안 읽은 문자함 스레드 수(크롬 탭 옆 숫자). */
    val generalUnreadCount: StateFlow<Int> =
        generalUnreadPhones.map { it.size }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /**
     * 상담함에서 **안 읽은 번호들**. (2026-10-01 — 전엔 수만 셌다)
     *
     *   숫자와 「전부 읽음으로」가 **같은 줄자**를 쓰게 한다. 따로 세면
     *   「1」인데 비울 게 없거나, 비웠는데 「1」이 남는다.
     *   상담함 = 스팸/문자함(GENERAL) 제외 + 마지막이 고객 메시지 + 그 시각 > 읽은 시각.
     */
    private val consultUnreadPhones: StateFlow<List<String>> = combine(
        smsContactsState, hiddenForConsult, spamGate, readStates
    ) { contacts, hidden, spam, reads ->
        contacts.mapNotNull { c ->
            if (c.normalizedSuffix in hidden) return@mapNotNull null
            if (spam.isSpam(c.address, c.normalizedSuffix)) return@mapNotNull null
            val readMs = reads[c.normalizedSuffix] ?: 0L
            if (!c.lastSent && c.lastDateMs > readMs) c.address else null
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * 상담함 배지 = 안 읽은 상담함 스레드 수. 문자함과 **동일하게 읽으면(챗 열면) 줄어든다**. (2026-07-13 사장님)
     *   ⚠️ 예전엔 unhandledCount(미확인=답장 안 한 문의, 7일 윈도우)를 배지로 썼는데, 그건 '읽어도 안 줄고 답장해야 줄어'
     *      "확인했는데 안 지워진다"는 혼란을 줬음. 배지 = 안 읽음(readState 기준)으로 통일.
     */
    val consultUnreadCount: StateFlow<Int> =
        consultUnreadPhones.map { it.size }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /**
     * 📬 **전부 읽음으로** — 지금 보고 있는 함의 안 읽은 것을 한 번에. (2026-10-01 사장님)
     *
     *   사장님: "상담함 1이 안 사라진데.. 고객이 보내옴. 아마 광고문자 아닐까 싶어.
     *            전부 읽음으로 처리 있어야 하지 않을까"
     *   광고엔 답장을 할 수가 없으니, 답장으로만 지워지던 숫자는 **지울 길이 없었다.**
     *
     *   지우는 건 **빨간 숫자뿐** — 대화도 고객도 그대로다. 새 문자가 오면 다시 안 읽음이 된다.
     */
    private var lastMarkAllRead: Map<String, Long> = emptyMap()

    /** 몇 개를 읽음으로 바꿨는지 돌려준다 — 0 이면 스낵바도 안 띄운다. */
    fun markAllRead(generalBox: Boolean): Int {
        val phones = if (generalBox) generalUnreadPhones.value else consultUnreadPhones.value
        lastMarkAllRead = container.readStateStore.markAllRead(phones)
        return lastMarkAllRead.size
    }

    /** ↩️ 방금 「전부 읽음으로」 한 것 되돌리기. */
    fun undoMarkAllRead() {
        container.readStateStore.restoreReadStates(lastMarkAllRead)
        lastMarkAllRead = emptyMap()
    }

    /**
     * 👥 **지인으로** — 「사생활」을 없애고 이걸로 통일했다. (2026-10-02 사장님)
     *   두 가지가 **같이** 일어난다. 아내·친구에게 바라는 건 결국 둘 다라서다.
     *     ① 상담함에서 빠지고 **문자함 [지인]** 에 모인다 (문자는 그대로 보인다)
     *     ② **시공막내가 안 건드린다** — 자동문자·AI 추천이 가족에게 가면 안 된다
     *   ②는 옛 「사생활」이 하던 일이다. 표시는 `spam_phones.kind='personal'` 그대로 쓴다 —
     *   **예전에 찍어둔 번호가 그대로 지인함에 보이게** 하려면 같은 칸을 써야 한다.
     */
    fun moveToFriend(phoneNumber: String, displayName: String? = null) =
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { container.threadBucketRepository.moveToFriend(phoneNumber) }
            runCatching {
                container.spamPhoneRepository.mark(
                    com.detailline.callfollowcrm.util.PhoneKey.of(phoneNumber),
                    phoneNumber, displayName, kind = "personal"
                )
            }
        }

    // 📦📢 틀린 라벨 고치기 — 문자함 칸끼리 옮기기 + 그 번호 기억(다음부터 자동). (2026-10-14 사장님)
    //   spam_phones PK=suffix 라 kind 를 바꾸면 지인/스팸/택배/광고 중 **하나로** 교체된다(두 칸에 동시에 X).
    //   moveToGeneral 로 문자함(GENERAL)에 있게 먼저 보장 — 지인이던 걸 택배로 옮겨도 안 사라지게.
    /** 📦 [택배]로 — 자동 판정이 놓친 택배를 사장님이 직접. 그 번호는 다음부터 자동 택배. */
    fun moveToParcel(phoneNumber: String, displayName: String? = null) =
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { container.threadBucketRepository.moveToGeneral(phoneNumber) }
            runCatching {
                container.spamPhoneRepository.mark(
                    com.detailline.callfollowcrm.util.PhoneKey.of(phoneNumber),
                    phoneNumber, displayName, kind = "parcel"
                )
            }
        }

    /** 📢 [광고]로 — 자동으로 택배로 잘못 잡힌 걸 사장님이 광고로. */
    fun moveToAd(phoneNumber: String, displayName: String? = null) =
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { container.threadBucketRepository.moveToGeneral(phoneNumber) }
            runCatching {
                container.spamPhoneRepository.mark(
                    com.detailline.callfollowcrm.util.PhoneKey.of(phoneNumber),
                    phoneNumber, displayName, kind = "ad"
                )
            }
        }

    /** 상담함 카드 → 문자함으로(사장님이 "고객 아님"). 영구(OWNER) — 자동 재분류가 못 되돌림. */
    fun moveToGeneral(phoneNumber: String) = viewModelScope.launch(Dispatchers.IO) {
        runCatching { container.threadBucketRepository.moveToGeneral(phoneNumber) }
    }
    /** 문자함 스레드 → 상담함으로(사장님이 "고객 맞음"). 영구(OWNER). */
    fun moveToConsult(phoneNumber: String) = viewModelScope.launch(Dispatchers.IO) {
        runCatching { container.threadBucketRepository.moveToConsult(phoneNumber) }
    }

    private fun phoneSuffix(phone: String): String {
        return PhoneKey.of(phone)
    }

    /**
     * 💬 화면에 한마디 — **고객 상세·협업 화면이 쓰는 그 모양 그대로.** (2026-10-02)
     *   새 방식을 만들지 않는다(§12). 홈엔 이 통로가 아예 없어서 **완료를 못 찍어도 아무 말이 없었다.**
     */
    private val _toast = MutableStateFlow<String?>(null)
    val toast = _toast.asStateFlow()
    fun consumeToast() { _toast.value = null }

    fun setFilter(f: HomeFilter) { filter.value = f }

    /** 오늘 시공 히어로 [완료] → 완료처리. 그 현장을 오늘 히어로에서 제외(완료 반영). (2026-06-08 #2) */
    fun markJobCompleted(customerId: Long) = viewModelScope.launch {
        // 완료를 찍는 길은 WorkCompletionManager 하나뿐 — 화면마다 따로 적으면 한쪽이 빠진다. (2026-09-28)
        // 💾 **못 찍으면 말한다.** 전엔 조용해서, 완료가 안 됐는데 끝난 줄 알고 넘어갔다. (2026-10-02)
        SaveGuard.run("완료", _toast) {
            container.workCompletionManager.setCompleted(customerId, System.currentTimeMillis())
        }
    }
    /** 🔧 오늘 A/S 띠 [완료] → A/S 방문 완료. 오늘 갈 데(홈 띠·위젯)에서 빠진다. (2026-11-11 사장님) */
    fun markAsCompleted(customerId: Long) = viewModelScope.launch {
        SaveGuard.run("A/S 완료", _toast) {
            container.workCompletionManager.setAsCompleted(customerId, System.currentTimeMillis())
        }
    }
    /** A/S 완료 되돌리기 (스낵바 '되돌리기'). */
    fun undoAsCompleted(customerId: Long) = viewModelScope.launch {
        SaveGuard.run("A/S 완료 되돌리기", _toast) {
            container.workCompletionManager.setAsCompleted(customerId, null)
        }
    }
    /** 완료 처리 되돌리기 (스낵바 '되돌리기'). */
    fun undoJobCompleted(customerId: Long) = viewModelScope.launch {
        SaveGuard.run("완료 되돌리기", _toast) {
            container.workCompletionManager.setCompleted(customerId, null)
        }
    }
    /** 완료+완납 되돌리기 — **둘 다** 뗀다. (2026-10-26 보안감사 B5)
     *   전엔 완료만 떼고 잔금은 '받음'으로 남아, 사장님은 되돌린 줄 알고 영영 안 받았다. */
    fun undoJobCompletedBalancePaid(customerId: Long) = viewModelScope.launch {
        SaveGuard.run("되돌리기", _toast) {
            container.workCompletionManager.setBalancePaid(customerId, null)
            container.workCompletionManager.setCompleted(customerId, null)
        }
    }

    /** ⏸️ 보류 정리 — 보류 목록에서 뺀다(onHoldAt 비움). 돈·기록·이유 메모는 그대로(setOnHold 가 안 건드림).
     *   「풀기」(CustomerHoldFlow.release)와 같은 repo 원시연산(setOnHold null) — 역할만 다르다(연락 끊긴 건 닫기). (2026-12-30 사장님) */
    fun clearHold(customerId: Long) = viewModelScope.launch {
        SaveGuard.run("보류 정리", _toast) { container.customerRepository.setOnHold(customerId, null, null) }
    }
    /** 보류 정리 되돌리기 (스낵바 '되돌리기') — 원래 보류 시각·이유로 되돌린다. */
    fun restoreHold(customerId: Long, at: Long, reason: String?) = viewModelScope.launch {
        SaveGuard.run("보류 정리 되돌리기", _toast) { container.customerRepository.setOnHold(customerId, at, reason) }
    }

    /**
     * 완료 + 잔금 완납 처리 — 완료 팝업에서 "잔금 다 받았어요" 선택 시. (2026-06-15 사장님)
     *   balanceAmount 비어 있으면 (총액-계약금)으로 채우고 balancePaidAt=now → 고객상세 '잔금 받음' + 미수금에서 빠짐.
     */
    fun markJobCompletedBalancePaid(customerId: Long) = viewModelScope.launch {
        // 🤫 전엔 조용히 삼켰다 — 실패해도 화면은 성공한 척했다. 돈 자리는 **말해야 한다.** (2026-10-02)
        SaveGuard.run("완료·잔금 받음", _toast) { container.workCompletionManager.setCompletedAndPaid(customerId) }
    }

    /**
     * 상담함 미수 카드 [받았어요] — 잔금 받음 처리. 완료일(workCompletedAt)은 안 건드림(이미 끝난 시공).
     *   balanceAmount 비어 있으면 (총액-계약금)으로 채우고 balancePaidAt=now → 미수 0 → 카드 사라짐. (2026-06-23 사장님)
     */
    fun markBalanceReceived(customerId: Long, jobId: Long? = null) = viewModelScope.launch {
        // 🤫 조용히 삼키면 **고객은 '받음', 정산은 '미수'** 가 되고 다음 날 잘못된 미수 알람이 뜬다.
        //   (2026-09-17 과 같은 모양 — Fable 점검에서 1순위로 꼽힌 자리) (2026-10-02)
        SaveGuard.run("잔금 받음", _toast) {
            // 💵 도장은 WorkCompletionManager.setBalancePaid 한 곳 — 카드와 건(그 건 또는 대표 건)을 같이 찍는다. (2026-10-15)
            //   전엔 고객 경로가 카드에만 찍어 건은 「금액 미입력」으로 남았다(사장님 "완납 안 눌렀는데 완료").
            container.workCompletionManager.setBalancePaid(customerId, System.currentTimeMillis(), jobId)
        }
    }

    /** 미수 카드 받음 처리 되돌리기(스낵바 '되돌리기') — 잔금 다시 미수로. 카드·건 같이(도장 한 곳). */
    fun undoBalanceReceived(customerId: Long, jobId: Long? = null) = viewModelScope.launch {
        SaveGuard.run("잔금 받음 되돌리기", _toast) {
            container.workCompletionManager.setBalancePaid(customerId, null, jobId)
        }
    }

    /**
     * 미확인 카드 swipe → "광고/스팸" 으로 영구 마킹. 미확인 카테고리에서 제외.
     *   suffix 정규화는 ViewModel 안에서 — 호출자는 raw phone 만 넘김.
     *   Snackbar Undo 가 [unmarkSpam] 호출.
     */
    fun markSpam(phoneNumber: String, displayName: String? = null, kind: String = "spam") {
        viewModelScope.launch(Dispatchers.IO) {
            // 전체 번호+이름도 저장 → 더보기 '스팸/사생활 목록'에서 알아보고 복구(해제) 가능. kind=spam/personal. (2026-06-23 사장님)
            container.spamPhoneRepository.mark(phoneSuffix(phoneNumber), phoneNumber, displayName, kind)
            // 스팸/사생활로 빼면 상단 고정도 함께 해제(좀비 핀 방지). (2026-08-24 사장님)
            container.preferences.unpin(phoneNumber)
            _pinnedSuffixes.value = container.preferences.pinnedSuffixes
        }
    }

    fun unmarkSpam(phoneNumber: String) {
        viewModelScope.launch(Dispatchers.IO) {
            container.spamPhoneRepository.unmark(phoneSuffix(phoneNumber))
        }
    }

    /**
     * "지금 답장 기다려요"에서 밀어서 정리 — 미확인 목록에서만 숨김(스팸 아님).
     *   2026-06-07 사장님 통점: 옛날엔 이 밀기가 '스팸 마킹'이라 답장 안 한 진짜 고객이 스팸으로 빠졌음.
     *   이제 정상 고객으로 두고 대기 목록에서만 치움. 신규/최근대화엔 그대로 보임.
     */
    /**
     * 길게 눌러 「대기목록에서 정리」. **읽음도 같이 찍는다.** (2026-10-01)
     *   전엔 카드만 숨고 **빨간 숫자가 남아서**, 정리를 해도 숫자가 안 없어졌다.
     *   사장님이 「정리」를 누른 건 **다 봤다**는 뜻이다.
     */
    fun dismissUnconfirmed(phoneNumber: String) {
        container.readStateStore.markRead(phoneNumber)
        val suf = phoneSuffix(phoneNumber)
        if (suf.isBlank()) return
        // 정리 시각 기록 — 이 이후 새 고객 메시지가 오면 다시 대기목록에 뜬다.
        val next = _dismissedAt.value + (suf to System.currentTimeMillis())
        _dismissedAt.value = next
        container.preferences.dismissedUnconfirmedSuffixes = encodeSuppressed(next)
    }

    /** 정리 취소(Undo). */
    fun undoDismissUnconfirmed(phoneNumber: String) {
        val suf = phoneSuffix(phoneNumber)
        if (suf.isBlank()) return
        val next = _dismissedAt.value - suf
        _dismissedAt.value = next
        container.preferences.dismissedUnconfirmedSuffixes = encodeSuppressed(next)
    }

    /**
     * [ⓘ 고객 카드] 진입용 — Customer entity 없으면 자동 생성하고 id 반환.
     *   사장님 결정 2026-05-25: 카드 펼침의 [ⓘ] 액션 항상 활성화. 빈 Customer 자동 정리는
     *   기존 deleteOrphans (이름/메모/메시지 기록 없는 고아 고객) 가 처리.
     */
    suspend fun ensureCustomerForPhone(phoneNumber: String): Long =
        withContext(Dispatchers.IO) {
            container.customerRepository.upsertByPhone(phoneNumber).id
        }

    /**
     * [📍 길찾기] 가 사용 — phone 에 묶인 목적지 destinationName 추출.
     *
     * 우선순위 (먼저 매칭되는 것 반환):
     *   1) customer.address (사장님 수동 등록, DB v15, 2026-05-28) — **신뢰 최우선**
     *   2) cached SMS 50건에서 AddressExtractor 정규식 매칭 → "서울 강서구 마곡동 740" 같은 풀 주소
     *   3) customer.memo 안의 주소 패턴
     *   4) 다 없음 → null (UI 가 "주소 정보 없음 + 등록 안내" 토스트 + AddressEditDialog 유도)
     *
     * customer.name 은 fallback 에서 **제외** (2026-05-28 결정):
     *   - "김철수" 같은 인명이 destinationName 으로 넘어가면 카카오맵/네이버지도에서 엉뚱한 곳 검색됨
     *   - 사장님이 길찾기 신뢰 잃으면 RING-GO 전체 평가 낮아짐
     *   - "엘테라스" 같은 현장명 케이스는 사장님이 수동 등록(#1) 로 흡수
     *
     * 현재는 좌표 없이 destinationName 만 반환 → NavApp 의 search 모드.
     * §13 (서버 아파트 주소 resolve) 끝나면 ResolvedDestination(name, lat?, lng?) 으로 확장 예정.
     */
    // 🤫 **조용해도 되는 이유**: 번호로 주소를 **찾아보는**(읽기) 일. 못 찾으면 빈칸이고
    //   사장님이 직접 적을 수 있다. (2026-10-02 하나씩 본 결과)
    suspend fun resolveAddressForPhone(phoneNumber: String): String? =
        withContext(Dispatchers.IO) {
            val digits = phoneNumber.filter { it.isDigit() }
            // save-silent-ok: 번호로 **주소를 조회**만 한다(사장님 입력 아님). 실패=null.
            if (digits.length < 7) return@withContext null
            val suffix = PhoneKey.of(digits)

            val customer = runCatching {
                container.customerRepository.findByPhone(phoneNumber)
            }.getOrNull()

            // 1) 사장님 수동 등록 — 최우선 (자동 추출이 부정확해도 사장님이 박은 게 정답)
            customer?.address?.takeIf { it.isNotBlank() }?.let { return@withContext it }

            // 2) cached 메시지에서 추출 — 최신순.
            val cached = runCatching {
                container.cachedMessageRepository.load(suffix, limit = 50)
            }.getOrDefault(emptyList())
            com.detailline.callfollowcrm.util.AddressExtractor.extractFromMessages(
                cached.sortedByDescending { it.dateMs }.map { it.body }
            )?.let { return@withContext it }

            // 3) memo 에서 추출
            customer?.memo?.takeIf { it.isNotBlank() }?.let { memo ->
                com.detailline.callfollowcrm.util.AddressExtractor.extractOne(memo)
                    ?.let { return@withContext it }
            }

            return@withContext null
        }

    /** + 버튼 다이얼로그에서 사장님이 카테고리 추가. 추가 후 자동 선택. */
    fun addCategory(name: String, emoji: String?) {
        if (name.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            // 🤫 사장님이 적어 만드는 분류 — 실패하면 **말한다.** 전엔 조용히 아무 일도 안 일어났다. (2026-10-02)
            val entity = SaveGuard.run("분류 만들기", _toast) {
                container.categoryRepository.upsert(name, emoji)
            } ?: return@launch
            filter.value = HomeFilter.Category(entity.id, entity.name, entity.emoji)
        }
    }

    /**
     * HomeScreen 의 가시 카드 변경 알림.
     *  - SMS 캐시 백그라운드 prefetch (기존)
     *  - AI 카드 요약 백그라운드 ensure (P0 — server 미구현이면 silent fail, 캐시는 그대로)
     *
     * 마우스 휠 / 빠른 fling 으로 짧은 시간 안 폭주성 호출 방지:
     *  - 같은 set 으로 호출 시 skip (lastVisibleHash)
     *  - 직전 ensure job 이 아직 도는 중이면 cancel + 새 job
     */
    private var lastVisibleHash: Int = 0
    private var ensureJob: kotlinx.coroutines.Job? = null

    /**
     * 카드요약(Haiku) 자동 생성 cutoff = 앱 설치 시각(firstInstallTime).
     *   이 시각 **이전** 마지막 문자 = 가입 전부터 폰에 쌓여있던 backlog → 자동 요약하지 않는다.
     *   이유: 첫 접속 때 홈에 뜨는 기존 고객 수백 명 카드가 전부 stale → 스크롤하는 족족 카드마다
     *     Haiku 1콜씩 = 비용 폭주. 통화요약의 connectedAt cutoff 와 동일 철학. (2026-07-31 사장님)
     *   설치 후 새 활동이 생긴 카드(latest >= cutoff)는 정상 자동 요약. 옛 카드는 챗을 열면(ensureFullSummary) 그때 생성.
     *   기존 사용자는 firstInstallTime 이 오래전 → 모든 카드가 cutoff 이후라 무영향(신규 설치만 backlog 스킵).
     */
    private val cardSummaryCutoffMs: Long by lazy {
        // firstInstallTime 조회 실패 시 0L 이면 컷오프가 무력화돼 backlog 전부 요약(비용) → fail-closed 로 now 사용
        //   (실패 시엔 모든 옛 카드 스킵 = 비용 안전). 정상 기기에선 항상 firstInstallTime 있음. (2026-08-02 비용감사 하드닝)
        runCatching {
            container.appContext.packageManager
                .getPackageInfo(container.appContext.packageName, 0).firstInstallTime
        }.getOrDefault(System.currentTimeMillis())
    }

    fun onVisiblePhones(phoneNumbers: Collection<String>) {
        if (phoneNumbers.isEmpty()) return
        val hash = phoneNumbers.toSet().hashCode()
        if (hash == lastVisibleHash) return
        lastVisibleHash = hash

        container.smsCachePrefetcher.prefetchForNumbers(phoneNumbers)

        ensureJob?.cancel()
        ensureJob = viewModelScope.launch(Dispatchers.IO) {
            for (phone in phoneNumbers) {
                val ctx = buildCardSummaryContext(phone) ?: continue
                // 가입 전 옛 backlog(설치 이전 마지막 문자)는 자동 요약 스킵 — 첫 접속 Haiku 폭주 방지. (2026-07-31)
                //   설치 후 새 활동 카드(latest >= cutoff)만 생성. 옛 카드는 열면 그때 생성.
                if (ctx.latestMessageTimestampMs < cardSummaryCutoffMs) continue
                runCatching { container.conversationAiRepository.ensureCardSummary(ctx) }
            }
        }
    }

    /**
     * AI 카드 요약 호출용 SummaryContext 구성. 시스템 SMS 캐시에서 최근 20건 + 사장님 톤 코퍼스.
     * 캐시에 메시지 1건도 없으면 null (서버 호출해도 의미 없음).
     */
    private suspend fun buildCardSummaryContext(phoneNumber: String): SummaryContext? {
        val digits = phoneNumber.filter { it.isDigit() }
        if (digits.length < 7) return null
        val suffix = PhoneKey.of(digits)

        val cached = runCatching { container.cachedMessageRepository.load(suffix, limit = 20) }
            .getOrDefault(emptyList())
        if (cached.isEmpty()) return null

        val latestTs = cached.maxOf { it.dateMs }
        val customer = runCatching { container.customerRepository.findByPhone(phoneNumber) }.getOrNull()
        val tone = runCatching { container.smsRepository.querySentMessages(limit = 50) }.getOrDefault(emptyList())

        return SummaryContext(
            phone = phoneNumber,
            phoneSuffix = suffix,
            customerName = customer?.name,
            customerMemo = customer?.memo?.takeIf { it.isNotBlank() },
            leadHeat = customer?.leadHeat,
            depositPaid = (customer?.depositAmount ?: 0L) > 0L,
            scheduledWorkDate = customer?.scheduledWorkDate,
            recentMessages = cached.map { sms ->
                HistoryMessage(
                    role = if (sms.sent) "owner" else "customer",
                    body = sms.body,
                    timestampMs = sms.dateMs
                )
            }.reversed(),
            ownerToneSamples = tone,
            latestMessageTimestampMs = latestTs
        )
    }

    /**
     * HomeRow 가 카드별 AI 요약을 표시하려면 phone → cardSummary 매핑이 필요.
     * combine 으로 전체 카드의 summary 한 번에 구독 (Dao 가 List<Entity> 반환).
     * 실시간 — 서버 응답이 dao.upsert 되면 자동 emit.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val cardSummariesByPhoneSuffix: kotlinx.coroutines.flow.StateFlow<Map<String, String>> =
        timeline.flatMapLatest { dayGroups ->
            val suffixes = dayGroups.flatMap { it.items }.map { phoneSuffix(it.record.phoneNumber) }.distinct()
            if (suffixes.isEmpty()) {
                flowOf(emptyMap())
            } else {
                // SMS 대화 AI 요약 + 통화요약을 합침. 문자만/통화만 어느 쪽이든 상담함에 한 줄이 뜨게.
                //   (2026-06-14 사장님: 통화만 한 고객은 한줄기록이 비어 있었음 → 통화요약을 한 줄로)
                kotlinx.coroutines.flow.combine(
                    container.conversationAiRepository.observeMany(suffixes),
                    container.callSummaryRepository.observeAll()
                ) { convList, callList ->
                    // 옛 요약 앞에 붙어 있던 이모지는 떼어낸다 — 줄 앞의 ✨ 와 겹친다. (2026-09-20 사장님)
                    val smsMap = convList.mapNotNull { e ->
                        com.detailline.callfollowcrm.util.SummaryText.stripLeadingEmoji(e.cardSummary)?.let { e.phoneSuffix to it }
                    }.toMap()
                    // 번호별 최신 통화요약 한 줄 — SMS 요약 없는 번호(통화만)만 채움.
                    val callMap = callList
                        .groupBy { phoneSuffix(it.phoneNumber ?: "") }
                        .mapNotNull { (suf, rows) ->
                            if (suf.isBlank() || suf in smsMap) return@mapNotNull null
                            val latest = rows.maxByOrNull { it.recordedAt ?: it.updatedAt }
                            val line = latest?.let { callSummaryOneLine(it) }
                            if (line.isNullOrBlank()) null else suf to ("$line")
                        }.toMap()
                    callMap + smsMap   // SMS 요약 우선
                }
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** ⑩ 상담함 제목 「번호↔현장명」 토글 — prefs 동기화. 셈은 [buildHomeDisplayLabels]·`CustomerDisplayLabel`. (2026-12-30) */
    private val _showCustomerSite = MutableStateFlow(container.preferences.customerShowSite)
    val showCustomerSite: StateFlow<Boolean> = _showCustomerSite.asStateFlow()
    fun toggleCustomerSite() {
        _showCustomerSite.value = !_showCustomerSite.value
        container.preferences.customerShowSite = _showCustomerSite.value
    }
    /** 번호뒷자리 → 표시 제목(이름→현장명→✨요약→번호, 겹치면 뒷자리). 겹침은 목록 전체에서 판정. */
    val displayLabelsByPhoneSuffix: StateFlow<Map<String, String>> =
        combine(timeline, cardSummariesByPhoneSuffix, _showCustomerSite) { dayGroups, summaries, showSite ->
            buildHomeDisplayLabels(dayGroups.flatMap { it.items }, summaries, showSite, ::phoneSuffix)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** 통화요약을 상담함 한 줄로 — 제목 우선, 없으면 요약 본문 첫 줄(불릿 기호 제거). */
    private fun callSummaryOneLine(e: com.detailline.callfollowcrm.data.local.entity.CallSummaryEntity): String? {
        e.title?.takeIf { it.isNotBlank() }?.let { return it.trim() }
        return e.summaryText
            ?.lineSequence()
            ?.map { it.trim().removePrefix("•").removePrefix("-").trim() }
            ?.firstOrNull { it.isNotBlank() }
    }

    // 대기 카드 AI 추천 답변 흐름은 2026-10-13 제거(대기 카드 삭제). 답변 추천은 채팅 화면이 맡는다.

    /** 새 버전 배너 — 하루 1회 체크 결과(서버 mtime_ms vs BUILD_TIMESTAMP). (2026-06-16) */
    private val _updateAvailable = MutableStateFlow(false)
    val updateAvailable: StateFlow<Boolean> = _updateAvailable
    /** 서버가 알려준 최신 versionCode (0 = 모름). 배너에 "현재→최신" 표시용. */
    private val _latestVersionCode = MutableStateFlow(0)
    val latestVersionCode: StateFlow<Int> = _latestVersionCode
    /** 최신 버전 변경 내역 — 배너에서 "무엇이 바뀌었나" 표시. 서버 notes 없으면 빈 목록. (2026-07-18 사장님) */
    private val _latestReleaseNotes = MutableStateFlow<List<String>>(emptyList())
    val latestReleaseNotes: StateFlow<List<String>> = _latestReleaseNotes
    /** 최신 버전 배포 날짜 라벨 ("8월 24일") — 배너에 "오늘 고친 거구나" 신뢰감 주려고. (2026-08-24 사장님) */
    private val _updateDateLabel = MutableStateFlow("")
    val updateDateLabel: StateFlow<String> = _updateDateLabel

    /** '새로워졌어요' 시트를 이 버전에 대해 아직 안 띄웠으면 true. (한 버전당 한 번만 '짠'). (2026-07-18 사장님) */
    fun shouldShowUpdateSheet(latestCode: Int): Boolean =
        latestCode > 0 && container.preferences.updateSheetShownForCode != latestCode
    /** 시트를 띄웠음(또는 사용자가 닫음) 기록 — 같은 버전엔 다시 안 뜸. */
    // 🤫 **조용해도 되는 이유**: 「업데이트 안내창을 봤다」는 **화면 상태 표시**뿐이다.
    //   실패하면 다음에 한 번 더 뜨는 게 전부. (2026-10-02 하나씩 본 결과)
    fun markUpdateSheetShown(latestCode: Int) {
        // save-silent-ok: **업데이트 시트 봤음** UI 상태(prefs)뿐. 사장님 데이터 아님.
        if (latestCode > 0) container.preferences.updateSheetShownForCode = latestCode
    }

    /** 이 앱이 Google Play 로 설치됐나 → 그러면 업데이트는 플레이가 자동 처리(우리 사이드로드 배너 X).
     *   getInstallerPackageName = 구식이지만 minSdk26 포함 전 버전 호환. 플레이 = "com.android.vending". (2026-07-18) */
    private fun isInstalledFromPlayStore(): Boolean = runCatching {
        val ctx = container.appContext
        @Suppress("DEPRECATION")
        val installer = ctx.packageManager.getInstallerPackageName(ctx.packageName)
        installer == "com.android.vending"
    }.getOrDefault(false)

    init {
        // 📮 하단 탭 배지로 흘려보낸다. **WhileSubscribed 가 아니라** viewModelScope 로 모으는 이유 —
        //   상담함 화면을 떠나면 구독이 끊겨 값이 멈춘다. 탭바는 다른 탭에서도 숫자를 보여야 한다.
        //
        // 🔴 **빨간 숫자 = 안 읽은 수.** (2026-10-01 사장님 "상담함 1이 안 사라진데")
        //   전엔 [unhandledCount](답장 안 한 수)를 보냈다 — **읽어도, 정리해도 안 줄었다.**
        //   광고 문자엔 답장을 할 수가 없으니 **없앨 방법이 아예 없었다.**
        //   2026-07-13 에 「배지=안 읽음」으로 정해놓고 화면 안 숫자만 고치고
        //   **하단 탭을 빠뜨린 것**이다. 같은 규칙을 두 곳에 적어서 한 곳만 고쳐졌다.
        viewModelScope.launch {
            consultUnreadCount.collect { container.inboxUnreadCount.value = it }
        }
        // 숫자를 눌렀을 때 「답장 안 함」으로 걸러주는 수(container.inboxUnansweredCount)는 **화면이 넘긴다**
        //   ([publishUnansweredCount] — 칩 숫자와 같은 목록). 여기서 따로 세면 또 두 벌이 된다. (2026-10-15)
        // (대기 카드용 AI 추천답변 프리페치는 2026-10-13 제거 — 카드가 없어졌다. 서버비도 아낀다.
        //   답변 추천은 채팅 화면에서 필요할 때만 받는다.)

        // 새 버전 체크 — 앱 열 때마다(홈 진입) 체크하되 10분 연타만 방지. (2026-06-21 사장님: 베타 빨리 받게)
        //   서버 mtime_ms > BUILD_TIMESTAMP(+여유) 면 배너 ON. (기존 24시간 throttle → 테스터가 하루 늦게 받던 것)
        viewModelScope.launch {
            // 2026-09-12 사장님: 배포를 Play 로 일원화 + "업데이트 버튼만 누르면 되게".
            //   예전엔 Play 설치면 배너를 아예 숨겼다(si0in APK 는 구글 재서명과 서명이 안 맞아 설치 자체가 거부되므로
            //   눌러봐야 실패 → 혼란). 이제 [지금 받기] 가 **Play 스토어 앱의 우리 앱 페이지**를 직접 열어
            //   사장님이 [업데이트] 한 번만 누르면 되므로, Play 설치에도 배너를 띄운다.
            //   (최신 버전 판단은 아래 UpdateChecker — 서버가 올라간 빌드의 versionCode 를 그대로 알려줌)
            val prefs = container.preferences
            val now = System.currentTimeMillis()
            if (now - prefs.lastUpdateCheckMs > 10L * 60 * 1000) {
                prefs.lastUpdateCheckMs = now
                val info = com.detailline.callfollowcrm.util.UpdateChecker.checkUpdate()
                prefs.updateAvailable = info.available
                if (info.latestCode > 0) prefs.latestVersionCode = info.latestCode
                prefs.latestReleaseNotes = info.notes   // 변경 내역 저장(서버가 주면). 없으면 빈 목록.
                if (info.mtimeMs > 0) prefs.latestVersionMtimeMs = info.mtimeMs   // 배포 날짜 저장(배너 표시용). (2026-08-24)
            }
            // 🔴 Play 로 설치한 앱에는 이 배너를 띄우지 않는다. (2026-09-15 사장님 신고)
            //   이 배너는 **우리 서버에 올려둔 APK** 의 versionCode 를 보고 판단한다.
            //   Play 설치자는 Play 가 주는 버전을 쓰는데(내부테스트 1699), 서버 APK 는 1700 이라
            //   "방금 업데이트했는데 또 업데이트하라" 가 된다. 채널이 다른 걸 비교하니 당연히 어긋난다.
            //   → Play 설치자는 InAppUpdater(앱 켤 때 Play 시트가 올라오는 그것)가 맡는다.
            //     사이드로드(USB 설치) 사용자에게만 이 배너가 필요하다.
            if (isInstalledFromPlayStore()) {
                prefs.updateAvailable = false
                _updateAvailable.value = false
                _latestReleaseNotes.value = emptyList()
                _updateDateLabel.value = ""
                return@launch
            }
            // 배너 판단은 '캐시된 boolean' 이 아니라 항상 최신코드 vs 내 버전으로 다시 계산 (UpdateChecker.shouldShowBanner 주석 참고).
            val latest = prefs.latestVersionCode
            val stillOld = com.detailline.callfollowcrm.util.UpdateChecker.shouldShowBanner(
                latestCode = latest,
                myCode = com.detailline.callfollowcrm.BuildConfig.VERSION_CODE,
                cachedAvailable = prefs.updateAvailable
            )
            if (!stillOld) prefs.updateAvailable = false   // 낡은 true 즉시 청소(다음 화면·다음 실행에도 안 뜨게)
            _updateAvailable.value = stillOld
            _latestVersionCode.value = latest
            _latestReleaseNotes.value = if (stillOld) prefs.latestReleaseNotes else emptyList()
            _updateDateLabel.value = if (stillOld && prefs.latestVersionMtimeMs > 0)
                java.text.SimpleDateFormat("M월 d일", java.util.Locale.KOREA).format(java.util.Date(prefs.latestVersionMtimeMs))
            else ""
        }
    }

    // onWaitingReplySent / prefillChatDraft (대기 카드 전용) 는 2026-10-13 제거 — 카드 삭제.

    companion object {
        /** 한 페이지 = 20개. 사장님 요청 (2026-05-24). */
        const val PAGE_SIZE = 20

        /** SMS 만 주고받은 가짜 CallRecord 의 callType 마커. HomeScreen 의 callTypeLabel 분기에 사용. */
        const val CALL_TYPE_SMS_ONLY = "SMS_ONLY"
    }
}

/** 날짜별 그룹 — 헤더 라벨용 dayStartMs + 그 날 통화 묶음 items. */
data class DayGroup(
    val dayStartMs: Long,
    val items: List<HomeItem>
)

/** 문자함 스레드 한 줄 (고객 아님). 삼성 기본 메시지처럼 단순. (2026-07-11 사장님) */
data class GeneralThread(
    val phone: String,
    val suffix: String,
    val displayName: String?,
    val lastBody: String,
    val lastDateMs: Long,
    val lastSent: Boolean,
    val isAd: Boolean,        // 광고로 걸러진 것 → '광고' 딱지
    /** 👥 사장님이 「지인으로」 찍은 것 — 문자함 [지인] 칸에 모인다. (2026-10-02) */
    val isFriend: Boolean = false,
    /** 📦📢 사장님이 직접 옮긴 칸 — "parcel"(택배)·"ad"(광고)·null(자동). 자동 분류를 덮는다. (2026-10-14) */
    val folderOverride: String? = null,
    /** 🚫 스팸 앞자리(02·070 등)·스팸 마킹 — 문자함 [스팸] 칸에 모인다(OTP도 여기). (2026-10-06 사장님) */
    val isSpam: Boolean = false,
    val unread: Boolean
)

/**
 * 홈 리스트의 한 행. 같은 번호의 오늘자 통화를 묶어서 보여준다.
 *
 *  - record: 가장 최근 통화 (시간/타입 표시용)
 *  - callCount: 묶인 통화 건수
 *  - isUnconfirmed: 미확인 (7일 내 문의 + 답장 0) — 사장님 결정 2026-05-24
 *  - isNewToday: 오늘 신규 (당일 첫 문의 + 어제 이전 기록 없음)
 */
data class HomeItem(
    val record: CallRecordEntity,
    val customer: CustomerEntity?,
    val contactName: String? = null,   // 📇 폰 연락처 저장 이름(고객 아님). customer 이름 비면 번호 대신. (2026-11-16)
    val callCount: Int = 1,
    val isUnconfirmed: Boolean = false,
    val isNewToday: Boolean = false,
    /** 마지막 활동 시각 = max(최근 통화, 최근 SMS). 정렬·행 시각 표시에 사용. 0L = 미설정(record.endedAt 사용). */
    val lastActivityMs: Long = 0L,
    /**
     * 이 번호의 마지막 SMS 를 사장님이 보냈는지(true)·고객이 보냈는지(false). null = SMS 없음(통화만).
     * "최근 대화" 안 읽음 표시(안 A, 2026-06-08): false = 고객이 마지막 = 새 메시지(파란 점 + 굵게 + 위로).
     */
    val lastSent: Boolean? = null,
    /** 이 번호의 마지막 SMS 본문(표시용). 안 읽음 줄은 요약 대신 이 "실제 한 말"을 보여준다. */
    val lastBody: String? = null,
    /**
     * 마지막 활동이 '통화'인가 (통화가 마지막 SMS 보다 최신) — 통화로 끝난 대화 판정.
     *   true 면 답할 문자가 없으므로 대기 카드가 "AI 답변 준비 중" 대신 통화 안내를 보여준다. (2026-06-17 사장님)
     */
    val lastActivityWasCall: Boolean = false
)

/** 홈 시공 안내 remind-card 표시 모델 (프로토 remind-card). */
data class HomeReminderUi(
    val item: com.detailline.callfollowcrm.domain.reminder.ReminderItem,
    val body: String,
    val name: String,
    val whenLabel: String,
    val kindLabel: String,
    /** 간략 주소(지역+건물) — "이 번호가 내일 고객 맞나?" 눈으로 확인용. 주소 없으면 "". (2026-06-21 사장님) */
    val addressLabel: String
)

/** 상담함 "안 들어온 잔금" 미수 카드 모델 — 프로토 settle 푸시를 카드화. (2026-06-23 사장님) */
data class HomeBalanceDueUi(
    val customerId: Long,
    /** 어느 건의 미수인지. null = 건이 없는 고객. (2026-09-18) */
    val jobId: Long? = null,
    val phone: String,
    /** 스낵바용 — 이름 없으면 하이픈 번호. */
    val name: String,
    /** 카드 표시용 = 짧은 현장주소 ?: 이름. 둘 다 없으면 null → 카드엔 잔금만(번호 X). */
    val whereLabel: String?,
    val outstandingWon: Long,
    val daysSince: Int,
    val body: String
)

/**
 * 부재중 → 자동답장 카드 한 줄 (2026-06-01).
 *   AutoReplyScheduler 가 자동 발송한 한 건. failed=true 면 발송 실패(사장님이 직접 보내야 함).
 */
data class AutoReplyItem(
    val id: Long,
    val phone: String,
    val customerId: Long?,
    val customerName: String?,
    val body: String,
    val failed: Boolean,
    val createdAt: Long
)

/**
 * 홈 메인 리스트에 적용되는 필터.
 *
 * 2026-05-25: 갤메시지 식 — 시스템 필터 (전체/미확인) + 사장님 정의 카테고리.
 *   미확인 = 7일 내 처음 연락 + 답장 X (자동 계산, 사장님이 못 지움).
 *   카테고리 = AI 자동 분류 + 수동.
 */
sealed class HomeFilter(val label: String) {
    object All : HomeFilter("전체")
    object Unconfirmed : HomeFilter("미확인")
    /** 2026-05-30 사장님 #12 통점 — 오늘 신규 KPI 카드 클릭 시 적용. */
    object TodayNew : HomeFilter("오늘 신규")
    data class Category(val id: Long, val name: String, val emoji: String?) : HomeFilter(name)

    fun accept(item: HomeItem): Boolean = when (this) {
        is All -> true
        is Unconfirmed -> item.isUnconfirmed
        is TodayNew -> item.isNewToday   // 2026-05-30 #12
        is Category -> item.customer?.categoryId == id
    }
}
