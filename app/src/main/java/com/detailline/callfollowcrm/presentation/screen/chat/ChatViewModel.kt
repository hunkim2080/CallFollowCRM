package com.detailline.callfollowcrm.presentation.screen.chat

import com.detailline.callfollowcrm.presentation.util.SaveGuard
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.detailline.callfollowcrm.ai.CustomerHint
import com.detailline.callfollowcrm.ai.HistoryMessage
import com.detailline.callfollowcrm.ai.PrepareContext
import com.detailline.callfollowcrm.ai.ReplySuggestions
import com.detailline.callfollowcrm.ai.SuggestionStatus
import com.detailline.callfollowcrm.data.AppContainer
import com.detailline.callfollowcrm.data.local.entity.CustomerEntity
import com.detailline.callfollowcrm.data.local.entity.ImportantMessageEntity
import com.detailline.callfollowcrm.data.local.entity.MessageTemplateEntity
import com.detailline.callfollowcrm.data.repository.SmsRepository
import com.detailline.callfollowcrm.domain.model.MessageStatus
import com.detailline.callfollowcrm.util.SmsSender
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.detailline.callfollowcrm.util.PhoneKey

/**
 * 대시보드에서 번호 클릭 시 진입하는 채팅 화면의 ViewModel.
 *
 * 책임:
 *  - 해당 번호로 주고받은 시스템 SMS/MMS 로드 + observe (수동 갱신)
 *  - 사장님이 입력한 본문을 SEND_SMS 로 직접 발송 (optimistic UI)
 *  - 등록된 메시지 템플릿 목록 제공 (가로 알약 칩)
 *  - [ⓘ] 정보 버튼 → Customer 없으면 upsert 후 id 반환 (CustomerDetail 진입용)
 *
 * 정책 (project-ringo):
 *  - SEND_SMS 는 명시 액션 경로 (사장님이 ▶ 누름). 자동 발송 아님.
 *  - 번호만 알고 Customer 없는 경우도 화면 표시 가능. 사장님이 처음 발송/[ⓘ] 누를 때 upsert.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModel(
    private val container: AppContainer,
    val phoneNumber: String,
    initialCustomerId: Long?
) : ViewModel() {

    // customer id 의 single source of truth. 처음엔 인자 또는 phone lookup 으로 채워짐.
    // 발송 / [ⓘ] 탭 시 upsert 결과 id 가 여기로 들어오면서 customer flow 가 자동 재구독됨.
    private val _customerId = MutableStateFlow<Long?>(initialCustomerId)

    init {
        // 카톡식 읽음 처리 (2026-06-08): 채팅 열면 그 대화를 "읽음"으로 → 홈 "최근 대화" 파란 점 사라짐.
        //   답장 안 해도 열기만 하면 해제. (모든 진입 경로가 ChatViewModel 을 거치므로 여기 한 곳.)
        if (phoneNumber.isNotBlank()) {
            container.readStateStore.markRead(phoneNumber)
        }
        // initialCustomerId 가 없으면 phone 으로 한 번 lookup (없으면 그대로 null 유지).
        if (initialCustomerId == null && phoneNumber.isNotBlank()) {
            viewModelScope.launch {
                val found = container.customerRepository.findByPhone(phoneNumber)
                if (found != null) _customerId.value = found.id
            }
        }
        // 🖼 사진 문자(MMS) 실제 전달 결과 듣기 — **내가 보낸 것(token)만**. 실패면 가짜 '보냄'을 빨간 '다시 보내기'로.
        viewModelScope.launch {
            container.mmsSendResult.collect { (token, ok) ->
                val p = pendingMmsSends.firstOrNull { it.optimisticId == token } ?: return@collect
                pendingMmsSends.remove(p)
                if (ok) return@collect   // 성공 — 임시 '보냄' 말풍선 그대로 두면 됨(그게 증거)
                // 실패 — 그 임시 말풍선을 빼고 빨간 '다시 보내기'로.
                _messages.value = _messages.value.filterNot { it.id == p.optimisticId }
                addFailedSend(p.body, p.uris)
            }
        }
    }

    /** id 변경되면 자동으로 다시 observe. id null 이면 null flow. */
    val customer: kotlinx.coroutines.flow.StateFlow<CustomerEntity?> = _customerId
        .flatMapLatest { id ->
            if (id == null) flowOf(null)
            else container.customerRepository.observeById(id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * 이 대화 상대의 분류(카테고리) — 앱바에 태그로 띄운다. (2026-09-16 사장님)
     *   "문자내용에 카테고리 정한게 안보이네. **일당인데 고객인줄 착각**할 수 있거든."
     *   홈 목록엔 보라색 태그가 뜨는데 대화방엔 없어서, 들어오는 순간 누구인지 알 수가 없었다.
     *   자동 분류(시공 대기/완료)는 제외 — 그건 모든 사람에게 붙어서 '일당' 이 안 도드라진다(홈과 같은 규칙).
     */
    val category: StateFlow<com.detailline.callfollowcrm.data.local.entity.CategoryEntity?> =
        kotlinx.coroutines.flow.combine(
            customer,
            container.categoryRepository.observeAll()
        ) { c, cats ->
            val id = c?.categoryId ?: return@combine null
            // // 자동 카테고리는 이제 없다(2026-09-20 제거) → 숨기던 코드 걷어냄.
            cats.firstOrNull { it.id == id }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * 문자함(고객 아님) 대화인가 — GENERAL 분류면 true. (2026-07-12 사장님)
     *   true 면 AI 답변 추천·고객 정보 카드 등 상담 기능을 전부 끄고 순수 문자 송수신만.
     *   반응형 — 사장님이 ⋮로 상담함/문자함 이동하면 즉시 반영.
     */
    private val mySuffix = phoneNumber.filter { it.isDigit() }.let { PhoneKey.of(it) }
    val isPlainThread: StateFlow<Boolean> = container.threadBucketRepository.observeBuckets()
        .map { it[mySuffix]?.bucket == com.detailline.callfollowcrm.domain.inbox.BucketPolicy.GENERAL }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val templates = container.messageTemplateRepository.observeActive()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList<MessageTemplateEntity>())

    /** 💬 대표질문(FAQ) — ⊕ 「대표질문」 시트 목록(관리 화면에서 정한 순서). (2026-11-21) */
    val repQuestions = container.repQuestionRepository.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 문구ID → 그 문구의 **첫 사진 URI**. 문구 넣기 목록 썸네일용. 셈은 공용(문구 관리 화면과 같이 쓴다). (2026-07-18 · 2026-10-12 공용화) */
    val templatePhotoByTemplate: StateFlow<Map<Long, String>> =
        container.templateAttachmentRepository.observeFirstImageUriByTemplate()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** 문구 넣기 시트에서 바로 문구 삭제 (2026-06-07). */
    /** 문구 본문 수정 — 꾹 누르기 > [문구 수정]. (2026-09-16 사장님 개편) */
    fun updateTemplateBody(id: Long, body: String) = viewModelScope.launch {
        val t = container.messageTemplateRepository.findById(id) ?: return@launch
        val b = body.trim()
        if (b.isBlank() || b == t.body) return@launch
        container.messageTemplateRepository.update(t.copy(body = b))
        _toast.value = "문구를 고쳤어요"
    }

    /** 문구 이름 수정 — 꾹 누르기 > [이름 바꾸기]. */
    fun updateTemplateTitle(id: Long, title: String) = viewModelScope.launch {
        val t = container.messageTemplateRepository.findById(id) ?: return@launch
        val n = title.trim()
        if (n.isBlank() || n == t.title) return@launch
        container.messageTemplateRepository.update(t.copy(title = n))
        _toast.value = "이름을 바꿨어요"
    }

    fun deleteTemplate(id: Long) = viewModelScope.launch {
        runCatching { container.messageTemplateRepository.deleteById(id) }
        _toast.value = "문구를 지웠어요"
    }

    /**
     * 입력창에 쓴 내용 + **붙인 사진**을 새 문구(템플릿)로 저장 — 키보드 없이, 채팅 흐름 그대로. (2026-06-07 / 사진 2026-07-18 사장님)
     *   사진은 앱 내부로 복사해 영구 보관(TemplatePhotoStore) → 나중에 그 문구 쓸 때도 딸려감.
     */
    fun saveTextAsTemplate(text: String, photoUris: List<String> = emptyList()) = viewModelScope.launch {
        val body = text.trim()
        if (body.isBlank() && photoUris.isEmpty()) { _toast.value = "입력창에 문구를 먼저 쓰세요"; return@launch }
        // 같은 본문 문구가 이미 있으면 새로 안 만듦 — "누르는 만큼 저장" 중복 방지(가드 시간 지나 또 눌러도). (2026-07-18 사장님)
        //   사진만(본문 없음)인 경우는 본문 비교 불가 → 이 dedup 건너뜀.
        if (body.isNotBlank() && templates.value.any { it.body.trim() == body }) {
            _toast.value = "이미 저장된 문구예요"; return@launch
        }
        val now = System.currentTimeMillis()
        val title = body.replace("\n", " ").trim().take(13).ifBlank { "사진 문구" }   // 제목 13자 제한(SYNC 추가81b)
        val result = runCatching {
            val id = container.messageTemplateRepository.insert(
                MessageTemplateEntity(
                    title = title, body = body,
                    category = com.detailline.callfollowcrm.domain.model.TemplateCategory.CUSTOM.name,
                    isDefault = false, isActive = true, createdAt = now, updatedAt = now
                )
            )
            // 붙인 사진을 앱 내부로 복사 후 이 문구에 첨부 (IO).
            if (photoUris.isNotEmpty()) withContext(Dispatchers.IO) {
                photoUris.forEach { u ->
                    val copied = com.detailline.callfollowcrm.util.TemplatePhotoStore
                        .copyToAppStorage(container.appContext, android.net.Uri.parse(u)) ?: return@forEach
                    container.templateAttachmentRepository.add(
                        templateId = id, fileUri = copied.uri,
                        displayName = copied.displayName, mimeType = copied.mimeType
                    )
                }
            }
        }
        result.onSuccess {
            _toast.value = if (photoUris.isEmpty()) "문구로 저장했어요" else "문구+사진 저장했어요"
        }.onFailure { _toast.value = "저장하지 못했어요 — 다시 해주세요" }
    }

    /**
     * 채팅 중 "내 일정 확인" 시트용 — 시공일이 잡힌 모든 고객 (여러 날 시공 포함).
     *   고객과 대화하며 빈 날·가까운 현장을 바로 확인해 약속 잡기 좋게. (2026-06-01)
     */
    val scheduledJobs: StateFlow<List<CustomerEntity>> =
        container.customerRepository.observeAll()
            .map { list -> list.filter { it.scheduledWorkDate != null && it.scheduledWorkDate > 0L } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 견적서 작성기용 가격표. 사장님이 설정 → 가격표 관리 에서 CRUD 한 결과. */
    val pricingItems = container.pricingItemRepository.observeActive()
        .stateIn(
            viewModelScope, SharingStarted.WhileSubscribed(5_000),
            emptyList<com.detailline.callfollowcrm.data.local.entity.PricingItemEntity>()
        )

    /**
     * 견적 만들기에서 항목 가격을 그 자리에서 고침 → 가격표(단일 기준)에 바로 저장.
     *   마지막으로 바꾼 값이 다음에도 그대로 뜸(가격표=한 곳에서만 관리). (2026-06-25 사장님)
     *   priceWon=원 단위(이미 *10000 된 값). 0 이하면 무시.
     */
    /**
     * ↕️ 시공 항목 순서 — 접수서에서 끌어 바꾼 것을 **가격표에 저장**한다. (2026-09-27 사장님)
     *   순서를 접수서용으로 따로 두지 않는다 — 두 벌이 되면 접수서·견적서·문자 견적이 서로 다른
     *   차례로 나간다. 저장하는 칸은 가격표 화면이 쓰는 그 칸(displayOrder) 하나다.
     */
    fun reorderItems(orderedIds: List<Long>) {
        viewModelScope.launch {
            orderedIds.forEachIndexed { i, id ->
                val cur = container.pricingItemRepository.findById(id) ?: return@forEachIndexed
                // 안 바뀐 줄은 굳이 쓰지 않는다 — 쓸 때마다 목록이 다시 그려진다.
                if (cur.displayOrder != i) {
                    container.pricingItemRepository.update(cur.copy(displayOrder = i))
                }
            }
        }
    }

    /**
     * ➕ 직접 넣은 시공 항목을 **가격표에 등록**한다. (2026-09-27 사장님)
     *   "가격표에서 기재한것처럼 등록되어야하는데말야" · "추가 하고 나갔다오면 저장안되고 지워짐"
     *   전엔 그 시트 안에서만 살아 있다가 닫으면 사라졌다. 이제 진짜 항목이 되어
     *   다음 접수서에도, 순서 바꾸기에도, 가격표 화면에도 그대로 있다.
     *   같은 이름이 이미 있으면 **새로 만들지 않는다** — 쓸 때마다 같은 항목이 쌓인다.
     */
    fun addPricingItem(title: String, priceWon: Long) {
        val t = title.trim()
        if (t.isBlank() || priceWon <= 0L) return
        viewModelScope.launch {
            val all = container.pricingItemRepository.observeAll().first()
            if (all.any { it.title.trim() == t }) return@launch
            container.pricingItemRepository.insert(
                title = t, price = priceWon,
                category = all.firstOrNull()?.category ?: "",
                displayOrder = (all.maxOfOrNull { it.displayOrder } ?: -1) + 1
            )
        }
    }

    fun updateItemPrice(id: Long, priceWon: Long) {
        if (id <= 0L || priceWon <= 0L) return
        viewModelScope.launch {
            val item = container.pricingItemRepository.findById(id) ?: return@launch
            if (item.price == priceWon) return@launch
            container.pricingItemRepository.update(item.copy(price = priceWon))
        }
    }

    /**
     * 견적 만들기에서 항목 이름(라벨)을 그 자리에서 고침 → 가격표에 바로 저장(가격 수정과 동일 패턴). (2026-07-10 사장님)
     *   빈 이름은 무시(실수로 다 지우면 원래 이름 유지).
     */
    fun updateItemTitle(id: Long, title: String) {
        val t = title.trim()
        if (id <= 0L || t.isBlank()) return
        viewModelScope.launch {
            val item = container.pricingItemRepository.findById(id) ?: return@launch
            if (item.title == t) return@launch
            container.pricingItemRepository.update(item.copy(title = t))
        }
    }

    /** ⭐ 별표된 메시지 목록 (이 번호 한정). */
    val starred: kotlinx.coroutines.flow.StateFlow<List<ImportantMessageEntity>> =
        container.importantMessageRepository.observeByPhone(phoneNumber)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _messages = MutableStateFlow<List<SmsRepository.SmsMessage>>(emptyList())
    val messages = _messages.asStateFlow()

    /**
     * 채팅 통화 구간 (2026-06-01) — 이 번호와 주고받은 통화 기록. 메시지와 시간순으로 병합 표시.
     *   suffix 매칭 (저장 포맷 차이 흡수). 통화 0건이면 빈 리스트 → 화면엔 안 보임.
     *   요약 가져오기(에이닷/서버)는 별개 — 여기선 통화 자체(유형·시간·길이) 노출까지.
     */
    val callRecords: StateFlow<List<com.detailline.callfollowcrm.data.local.entity.CallRecordEntity>> = run {
        // 짧은 번호(114 등)도 통화 카드가 보이게 — 남의 통화 섞임은 repository(PhoneMatch.isShort→정확일치)가 막는다. (2026-10-27)
        container.callRecordRepository.observeByPhoneSuffix(PhoneKey.of(phoneNumber))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // ── '이 사람 고객인가요?' 조용한 줄 (2026-07-18 사장님) ── (callRecords 아래 선언 = 초기화 순서 NPE 방지)
    //   모르는 새 번호가 한 번(문자·통화) 오간 뒤 물어본다. 저장 고객·문자함(대표번호/광고)·이미 답한 번호는 안 물음.
    //   "고객 아님" 이면 고객상담 AI(페르소나·추천)만 끄고 통화요약은 유지.
    private val _customerAskDismissed = MutableStateFlow(false)
    val showCustomerAsk: StateFlow<Boolean> =
        combine(customer, messages, isPlainThread, callRecords, _customerAskDismissed) { cust, msgs, plain, calls, dismissed ->
            val suffix = PhoneKey.of(phoneNumber)
            // 확실한 고객(시공일·금액·계약금 있음)은 안 물음 — 물어볼 필요 없음. 앱은 모든 연락처에 record 를 만들어서
            //   'record 있음'만으론 고객 확정이 아니다. 미확정(문의 단계) 번호에만 물어 협업/거래처/지인을 걸러낸다.
            val confirmedCustomer = cust != null &&
                (cust.scheduledWorkDate != null || (cust.totalAmount ?: 0L) > 0L || cust.depositAmount != null)
            !dismissed && suffix.length >= 7 &&
                suffix !in container.preferences.customerAskedSuffixes &&
                !container.preferences.isNonCustomer(phoneNumber) &&
                !confirmedCustomer && !plain &&
                (msgs.isNotEmpty() || calls.isNotEmpty())
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** '고객인가요?' 답 — isNonCustomer=true 면 고객상담 AI 끔, false 면 고객(기본). 양쪽 다 다시 안 물음. (2026-07-18 사장님) */
    fun answerCustomerAsk(isNonCustomer: Boolean) {
        container.preferences.answerCustomerAsk(phoneNumber, isNonCustomer)
        _customerAskDismissed.value = true
        if (isNonCustomer) { _suggestions.value = null; _suggestionsLoading.value = false }
        _toast.value = if (isNonCustomer)
            "고객 아님으로 표시했어요 — 추천 답변·고객 분석은 안 만들어요 (통화 요약은 그대로)"
        else "고객으로 뒀어요"
    }


    /** 통화 녹음 첨부 (2026-06-16) — 통화 카드에 재생 플레이어를 띄우기 위함. suffix 매칭. */
    val recordings: StateFlow<List<com.detailline.callfollowcrm.data.local.entity.RecordingAttachmentEntity>> = run {
        // 짧은 번호도 녹음 재생 카드가 보이게 — 섞임 방지는 repository 가 정확일치로 처리. (2026-10-27)
        container.recordingRepository.observeByPhoneSuffix(PhoneKey.of(phoneNumber))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * 통화요약 (2026-06-08) — 에이닷 txt 자동 import 또는 붙여넣기로 저장된 CallSummary.
     *   통화기록과 같은 suffix 매칭. 통화 카드(CallSegment)가 시각으로 짝지어 "AI 요약됨" 상태로 표시.
     */
    val callSummaries: StateFlow<List<com.detailline.callfollowcrm.data.local.entity.CallSummaryEntity>> = run {
        // 짧은 번호도 통화요약이 보이게 — 섞임 방지는 repository 가 정확일치로 처리. (2026-10-27)
        container.callSummaryRepository.observeByPhoneSuffix(PhoneKey.of(phoneNumber))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * 지금 서버에서 요약 중인 통화의 녹음시각(recordedAt) 집합 — 이 채팅 번호 한정.
     *   통화카드(CallSegment)가 자기 통화 시간대와 겹치면 "요약 중…" 스피너를 띄운다.
     *   (녹음 공유 → 서버 요약은 백그라운드라 전역 [CallSummaryProgress] 로만 진행 상태가 보임.)
     */
    val summarizingRecordedAt: StateFlow<Set<Long>> =
        com.detailline.callfollowcrm.recording.CallSummaryProgress.inProgress
            .map { keys ->
                val suffix = PhoneKey.of(phoneNumber)
                keys.mapNotNull { k ->
                    val parts = k.split("@")
                    if (parts.size == 2 && parts[0] == suffix) parts[1].toLongOrNull() else null
                }.toSet()
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /**
     * 통화가 끝나면 곧 자동요약 워커가 도는 상황인지(설정 ON + 녹음폴더 연결). 방금 끝난 통화 카드에
     *   미리 "요약 중…"을 띄워, 정적 '요약하기' 버튼만 보이던 문제를 없앤다. (2026-06-20 사장님)
     */
    val autoSummaryActive: Boolean
        get() = container.preferences.callSummaryAllowed &&
            com.detailline.callfollowcrm.recording.AdotFolderScanner.isConnected(container.appContext)

    /**
     * 🈳 **녹음을 못 찾은 통화들**(callRecordId). 카드에 그 사실을 남긴다. (2026-09-28 사장님)
     *   전엔 토스트로만 말하고 사라져서 「눌렀는데 아무 일도 안 남」으로 보였다.
     *   ⚠️ 화면에서만 기억한다 — 나중에 에이닷에 녹음이 생길 수도 있으니 영구히 못 박지 않는다.
     */
    private val _noRecording = MutableStateFlow<Set<Long>>(emptySet())
    val noRecording: StateFlow<Set<Long>> = _noRecording

    /** 못 찾은 이유 한 줄 — 카드에 그대로 적는다. (2026-09-28 사장님) */
    private val _noRecordingWhy = MutableStateFlow<String?>(null)
    val noRecordingWhy: StateFlow<String?> = _noRecordingWhy

    /**
     * 통화 카드 탭 → 그 통화 한 건을 연결된 녹음 폴더에서 찾아 즉시 요약. (2026-06-14 사장님)
     *   에이닷 들어가 '공유' 안 해도 됨. 진행 중엔 CallSummaryProgress 로 스피너, 결과는 토스트.
     */
    fun summarizeCall(record: com.detailline.callfollowcrm.data.local.entity.CallRecordEntity, context: android.content.Context) {
        val phone = record.phoneNumber
        val at = record.startedAt ?: record.endedAt
        // 탭 즉시(메인 스레드) 스피너 ON — "통화 내용 요약 중…"이 바로 떠 반응이 빠르게 느껴지게. (2026-06-18 사장님)
        //   begin 은 StateFlow 갱신뿐이라 메인에서도 즉시·안전. 실제 무거운 작업은 아래 IO 에서.
        com.detailline.callfollowcrm.recording.CallSummaryProgress.begin(phone, at)
        // Dispatchers.IO 필수 — summarizeCallNow 가 SAF 폴더 스캔(tree.listFiles)·DB 를 하므로 메인에서 돌면
        //   "통화 요약하기 눌러도 반응 없음 + 앱 꺼짐(ANR)". (2026-06-18 사장님 B폰). viewModelScope 기본=Main.immediate.
        viewModelScope.launch(Dispatchers.IO) {
            val res = runCatching {
                // callRecordId 전달 — 찾은 요약을 '탭한 그 통화'에 직접 연결해 카드에 즉시 표시(시각 드리프트로 안 보이던 버그 fix).
                com.detailline.callfollowcrm.recording.AdotFolderScanner.summarizeCallNow(context, container, phone, at, callRecordId = record.id)
            }.getOrDefault(com.detailline.callfollowcrm.recording.AdotFolderScanner.SummarizeResult.FAILED)  // 호출 자체가 throw = 실패(파일 없음 아님)
            com.detailline.callfollowcrm.recording.CallSummaryProgress.end(phone, at)
            // 녹음을 못 찾았으면 **카드에 남긴다.** 찾았으면 지운다(에이닷에 뒤늦게 생겼을 수 있다).
            _noRecording.value =
                if (res == com.detailline.callfollowcrm.recording.AdotFolderScanner.SummarizeResult.NO_FILE)
                    _noRecording.value + record.id
                else _noRecording.value - record.id
            _noRecordingWhy.value =
                com.detailline.callfollowcrm.recording.AdotFolderScanner.lastNoFileWhy
            _toast.value = when (res) {
                com.detailline.callfollowcrm.recording.AdotFolderScanner.SummarizeResult.OK -> "통화 내용을 요약했어요"
                com.detailline.callfollowcrm.recording.AdotFolderScanner.SummarizeResult.ALREADY -> "이미 요약돼 있어요"
                com.detailline.callfollowcrm.recording.AdotFolderScanner.SummarizeResult.NO_FOLDER -> "통화 녹음 폴더를 먼저 연결해주세요 (설정 → 통화 자동 요약)"
                com.detailline.callfollowcrm.recording.AdotFolderScanner.SummarizeResult.NO_FILE ->
                    // 왜 못 찾았는지를 그대로 말한다. (2026-09-28 사장님 "토스트가 깜빡하고 끝나")
                    com.detailline.callfollowcrm.recording.AdotFolderScanner.lastNoFileWhy
                        ?: "이 통화의 녹음 파일을 못 찾았어요. 통화 녹음이 켜져 있는지 확인해주세요."
                com.detailline.callfollowcrm.recording.AdotFolderScanner.SummarizeResult.FAILED -> "통화 요약을 끝내지 못했어요. 잠시 후 다시 시도해주세요. (계속되면 알려주세요)"
            }
        }
    }

    /**
     * 이미 요약된 통화를 **처음부터 다시** 요약. (2026-09-25 사장님 승인)
     *   요약이 엉뚱할 때 에이닷에 들어가 녹음을 다시 공유하지 않아도 되게.
     *   [summarizeCall] 과 같은 길인데 `redo=true` 라 "이미 요약돼 있어요" 로 돌아서지 않는다.
     */
    fun resummarizeCall(record: com.detailline.callfollowcrm.data.local.entity.CallRecordEntity, context: android.content.Context) {
        val phone = record.phoneNumber
        val at = record.startedAt ?: record.endedAt
        com.detailline.callfollowcrm.recording.CallSummaryProgress.begin(phone, at)
        viewModelScope.launch(Dispatchers.IO) {
            val res = runCatching {
                com.detailline.callfollowcrm.recording.AdotFolderScanner.summarizeCallNow(
                    context, container, phone, at, callRecordId = record.id, redo = true
                )
            }.getOrDefault(com.detailline.callfollowcrm.recording.AdotFolderScanner.SummarizeResult.FAILED)
            com.detailline.callfollowcrm.recording.CallSummaryProgress.end(phone, at)
            // 성공 토스트는 안 띄운다 — 끝나면 CallSummaryProgress.justDone 이 "요약을 새로 했어요" 를 띄운다.
            _toast.value = when (res) {
                com.detailline.callfollowcrm.recording.AdotFolderScanner.SummarizeResult.OK -> null
                com.detailline.callfollowcrm.recording.AdotFolderScanner.SummarizeResult.ALREADY -> null
                com.detailline.callfollowcrm.recording.AdotFolderScanner.SummarizeResult.NO_FOLDER -> "통화 녹음 폴더를 먼저 연결해주세요 (설정 → 통화 자동 요약)"
                com.detailline.callfollowcrm.recording.AdotFolderScanner.SummarizeResult.NO_FILE ->
                    // 왜 못 찾았는지를 그대로 말한다. (2026-09-28 사장님 "토스트가 깜빡하고 끝나")
                    com.detailline.callfollowcrm.recording.AdotFolderScanner.lastNoFileWhy
                        ?: "이 통화의 녹음 파일을 못 찾았어요. 오래된 통화는 녹음이 지워졌을 수 있어요."
                com.detailline.callfollowcrm.recording.AdotFolderScanner.SummarizeResult.FAILED -> "다시 요약하지 못했어요. 잠시 후 한 번 더 해주세요."
            }
        }
    }

    /** 통화 요약을 사장님이 직접 고침(잘못된 요약 정정). summaryText 교체 → 채팅·고객정보·미리보기 자동 반영.
     *   + 후속문자(recommendedMessage)도 **수정본 기준으로 재생성**. (2026-06-23 요약 교체 / 2026-07-22 버그fix)
     *   ⚠️ fix 전: 요약을 고쳐도 '이 통화 내용으로 후속 문자 쓰기'가 통화 직후 만든 recommendedMessage(원본)를 써서
     *      수정 전 내용으로 문자가 나왔음(베타 신고). → 요약 수정 시 후속문자도 새 요약으로 다시 정리한다. */
    /** 챗 통화카드 '꼭 챙겨야 할 일' 탭 = **완료 표시 토글**(취소선). 삭제가 아니라 todosDoneJson 에 넣다 뺐다 → 다시 탭하면 해제.
     *   (2026-11-19 사장님 "아예 없어지니 당황 — 취소선으로 남아야") ⚠️ 저장 실패하면 토스트(§13①). */
    fun toggleCallTodo(summary: com.detailline.callfollowcrm.data.local.entity.CallSummaryEntity, todoText: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val done = com.detailline.callfollowcrm.presentation.component.parseCallTodos(summary.todosDoneJson).toMutableList()
            if (todoText in done) done.remove(todoText) else done.add(todoText)
            val json = if (done.isEmpty()) null else org.json.JSONArray(done).toString()
            val ok = runCatching {
                container.callSummaryRepository.update(
                    summary.copy(todosDoneJson = json, updatedAt = System.currentTimeMillis())
                )
            }.isSuccess
            if (!ok) _toast.value = "할 일 표시 저장에 실패했어요. 다시 해주세요"
        }
    }

    fun updateCallSummary(summary: com.detailline.callfollowcrm.data.local.entity.CallSummaryEntity, newText: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val trimmed = newText.trim()
            val edited = summary.copy(summaryText = trimmed, updatedAt = System.currentTimeMillis())
            container.callSummaryRepository.update(edited)   // 요약 즉시 반영
            _toast.value = "통화 요약 수정 · 후속문자도 다시 정리 중…"
            // 수정본 기준 후속문자 재생성(공용 CallFollowupDrafter — DB observe → 카드 버튼 새 문자).
            val fresh = com.detailline.callfollowcrm.ai.CallFollowupDrafter.regenerate(container, edited, trimmed)
            _toast.value = if (fresh != null) "요약·후속문자 새로 정리 완료" else "통화 요약을 수정했어요"
        }
    }

    // 요약은 있는데 후속문자 초안이 없는 통화 — 눌렀을 때 서버로 정리해 입력칸에 담는다(onReady=메인 1회). 연타는 플래그로 막음(§13③).
    //   (2026-12-07 사장님: 초안 유무로 버튼 숨기니 "없어졌다" → 요약 있으면 늘 띄우고 없으면 그때 만든다.)
    private val _followupGenFor = MutableStateFlow<Long?>(null)   // '문자로 정리' 중인 통화요약 id (버튼 스피너)
    val followupGenFor = _followupGenFor.asStateFlow()
    fun draftFollowupFromSummary(
        summary: com.detailline.callfollowcrm.data.local.entity.CallSummaryEntity, onReady: (String) -> Unit,
    ) {
        if (_followupGenFor.value != null) return
        _followupGenFor.value = summary.id
        viewModelScope.launch {
            val text = com.detailline.callfollowcrm.ai.CallFollowupDrafter
                .regenerate(container, summary, summary.summaryText?.trim().orEmpty())
            if (text != null) onReady(text) else _toast.value = "통화 요약으로 문자를 못 만들었어요. 잠시 후 다시 해주세요"
            _followupGenFor.value = null
        }
    }

    /**
     * 시공접수서 제출 이벤트 (2026-06-05) — 고객이 접수서를 작성 완료하면 IntakeSyncManager 가 기록.
     *   채팅 타임라인에 통화 카드처럼 "📋 접수서 작성 완료" 이벤트 카드로 표시(제출 시각 기준).
     */
    val intakeEvents: StateFlow<List<com.detailline.callfollowcrm.data.local.entity.IntakeEventEntity>> = run {
        // 조회가 `phoneSuffix = :suffix` 정확일치라 짧은 번호도 남의 것 안 섞임 → 가드 불필요. (2026-10-27)
        container.intakeEventRepository.observe(PhoneKey.of(phoneNumber))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * 변경/처리 이력 이벤트 (2026-06-30 사장님) — 고객 상세에서 일정/금액/잔금을 바꾸면
     *   채팅 타임라인에 "📅 일정 변경 / 💰 금액 변경 / 💵 잔금 받음" 카드로 표시(처리 시각 기준).
     */
    val timelineEvents: StateFlow<List<com.detailline.callfollowcrm.data.local.entity.TimelineEventEntity>> = run {
        // 조회가 `phoneSuffix = :suffix` 정확일치라 짧은 번호도 안전 → 가드 불필요. (2026-10-27)
        container.timelineEventRepository.observe(PhoneKey.of(phoneNumber))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * 발행 이력 (2026-07-07 사장님) — 이 번호로 발행한 견적서/시공접수서를 채팅 타임라인에
     *   "📜 견적서 발행 / 📋 시공접수서 발행" 카드로(발행 시각 기준). 탭하면 다시 열람.
     */
    val issuedDocs: StateFlow<List<com.detailline.callfollowcrm.data.local.entity.IssuedDocEntity>> = run {
        // 조회가 `phoneSuffix = :suffix` 정확일치라 짧은 번호도 안전 → 가드 불필요. (2026-10-27)
        container.issuedDocRepository.observeBySuffix(PhoneKey.of(phoneNumber))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * P0/P1/P2 AI 요약 — ChatScreen 상단 박스와 AI 제안 박스가 구독.
     * Room observe — 서버 응답이 캐시되면 자동 emit.
     * 서버 미구현이면 영구히 null → 화면에 아무 박스도 안 보임 (조용히 숨김).
     */
    val aiSummary: StateFlow<com.detailline.callfollowcrm.data.local.entity.AiSummaryEntity?> = run {
        // 조회가 `phoneSuffix = :suffix` 정확일치라 짧은 번호도 안전 → 가드 불필요. (2026-10-27)
        container.conversationAiRepository.observe(PhoneKey.of(phoneNumber))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _toast = MutableStateFlow<String?>(null)
    val toast = _toast.asStateFlow()
    fun consumeToast() { _toast.value = null }

    /**
     * Composer 임시저장 (2026-05-27 사장님 통점 — 뒤로갔다 재진입 시 입력 날아감).
     *   AppContainer 의 ChatDraftStore 에 phone 별 보관. 앱 살아있는 동안만.
     *   ChatScreen 이 init 시 loadDraft(), 입력 변경마다 saveDraft(), 전송 성공 시 clearDraft().
     */
    fun loadDraft(): String = container.chatDraftStore.get(phoneNumber)
    fun saveDraft(text: String) { container.chatDraftStore.set(phoneNumber, text) }
    fun clearDraft() { container.chatDraftStore.clear(phoneNumber) }

    /**
     * [문구 넣기] 로 고른 문구에 **붙여둔 사진**들. 글자만 오고 사진이 안 따라오던 것 fix. (2026-07-16 사장님)
     *   통화 후 문자(오버레이·알림)는 이미 이 사진들을 같이 보내는데, 채팅 문구 넣기만 빠져 있었다.
     *   URI 는 문구 편집 때 persistable 권한을 잡아둬서(TemplateEditViewModel.addAttachment) 나중에도 읽힌다.
     * @param onLoaded 사진 URI 목록(없으면 빈 목록) — 메인 스레드에서 호출됨(입력창 첨부에 바로 얹음).
     */
    fun loadTemplatePhotos(templateId: Long, onLoaded: (List<String>) -> Unit) {
        viewModelScope.launch {
            val uris = runCatching {
                container.templateAttachmentRepository.findByTemplate(templateId)
            }.getOrDefault(emptyList())
                .filter { it.mimeType.startsWith("image/") }   // 사진만 (문서 등이 섞여 있어도 안전)
                .sortedBy { it.sortOrder }
                .map { it.fileUri }
            onLoaded(uris)
        }
    }

    /** 진입 시 1회 소비 — 통화 후 템플릿이 넣어둔 미리 붙일 사진 URI 목록(없으면 빈 목록). (2026-07-12 사장님) */
    fun loadPhotoDrafts(): List<String> {
        val uris = container.chatDraftStore.getPhotos(phoneNumber)
        if (uris.isNotEmpty()) container.chatDraftStore.clearPhoto(phoneNumber)
        return uris
    }

    // AI 다듬기 ✨ 진행 중 여부. ChatScreen 의 ✨ 버튼이 이 값을 구독해서 로딩 인디케이터 표시.
    // 첫 호출은 모델 로드 ~10초 + 추론 3~5초까지 걸릴 수 있어 시각 피드백 필수.
    private val _aiPolishing = MutableStateFlow(false)
    val aiPolishing = _aiPolishing.asStateFlow()

    // ─── 2026-05-29 킬러콘텐츠 3단계 — chip 행동 시그널 capture ────────────────────
    // 사장님 chip 탭 → set. send 성공 시 SENT_AS_IS/EDITED/REFINED_THEN_SENT 판정 기준.
    // onCleared 시 picked != null && !pickedActioned 면 DISMISSED.
    private var pickedChoice: com.detailline.callfollowcrm.ai.ReplyChoice? = null
    // chip 탭 직후 ✨ 다듬기 호출 했는지 (pickedRefined → REFINED_THEN_SENT 판정).
    private var pickedRefined: Boolean = false
    // chip 탭 후 send 됐는지 (true 면 onCleared 에서 DISMISSED 안 박음).
    private var pickedActioned: Boolean = false
    // chip 탭 시점의 ReplySuggestions snapshot (scenario / scenario_confidence 추출용).
    private var pickedSuggestionsSnapshot: ReplySuggestions? = null

    /**
     * SMS/MMS 발송 중 — Composer 의 ▶ 자리에 spinner 표시.
     *   2026-05-27 진행감 fix: 사장님이 ▶ 누른 후 "보내는 중" 시각 피드백.
     */
    private val _isSending = MutableStateFlow(false)
    val isSending = _isSending.asStateFlow()

    // 🔴 보낸 문자 '실패' — 말풍선에 ⚠️ + '다시 보내기' 로 남긴다(토스트만으론 못 보낸 걸 모르던 것). (2026-10-22 사장님)
    //   세션 메모리(v1) — 재시도 성공·지우기면 빠진다. 재시도 성공 시 진짜 보낸 말풍선이 그 자리에 뜬다.
    //   photoUris 가 있으면 사진 문자였던 것 — '다시 보내기'가 사진까지 다시 보낸다. (2026-12-02 사장님)
    data class FailedSend(val id: Long, val body: String, val timeMs: Long, val photoUris: List<android.net.Uri> = emptyList())
    private val _failedSends = MutableStateFlow<List<FailedSend>>(emptyList())
    val failedSends = _failedSends.asStateFlow()
    private fun addFailedSend(body: String, photoUris: List<android.net.Uri> = emptyList()) {
        val now = System.currentTimeMillis()
        _failedSends.value = _failedSends.value + FailedSend(now, body, now, photoUris)
    }
    fun dismissFailedSend(id: Long) { _failedSends.value = _failedSends.value.filterNot { it.id == id } }
    fun retryFailedSend(context: Context, id: Long) {
        val f = _failedSends.value.firstOrNull { it.id == id } ?: return
        dismissFailedSend(id)   // 먼저 뺀다 — 또 실패하면 발송 경로가 다시 추가(중복 방지)
        if (f.photoUris.isNotEmpty()) sendMessageWithPhotos(context, f.body, f.photoUris) {}
        else sendMessage(context, f.body) {}
    }

    // 🖼 방금 보낸 사진 문자(MMS) — 비동기라 발송 당시엔 '요청 접수'만 안다. 실제 결과(MmsSentReceiver →
    //   container.mmsSendResult)가 올 때까지 (화면 말풍선 id · 본문 · 사진)을 잠깐 들고 있다가, 실패면 그
    //   임시 '보냄' 말풍선을 빼고 빨간 '다시 보내기'로 바꾼다. 세션 메모리(_failedSends 와 같은 급).
    private data class PendingMms(val optimisticId: Long, val body: String, val uris: List<android.net.Uri>)
    private val pendingMmsSends = mutableListOf<PendingMms>()

    /**
     * 대화 요약 / 카드 요약 갱신 중 — 헤더에 spinner 표시.
     *   2026-05-27 사장님 보고 fix: aiSummary 가 옛 cache 면서 새 LLM 호출 중일 때
     *   "갱신 중" 시각 표시 없어 사장님이 헤더 먹통으로 오인 → spinner 추가.
     */
    private val _isSummaryRefreshing = MutableStateFlow(false)
    val isSummaryRefreshing = _isSummaryRefreshing.asStateFlow()

    // 요약 생성 실패 — 서버 장애/타임아웃/크레딧 등. true 면 "요약을 못 만들었어요 · 다시" 표시
    //   (옛 무한 shimmer 방지 — 추천 영역의 _suggestionsFailed 와 동일 UX). (2026-06-30)
    private val _summaryFailed = MutableStateFlow(false)
    val summaryFailed = _summaryFailed.asStateFlow()

    // 답변 추천 (Phase 1). 맥미니 캐시에서 가져온 마지막 ReplySuggestions.
    // ChatScreen 진입 시 loadSuggestions 로 채워짐. ↻ 누르면 regenerateSuggestions.
    //
    // 초기값 = AppContainer 의 SuggestionsCacheStore 에서 phone 으로 즉시 복원 (2026-05-28).
    //   재진입 시 chips 가 잠시 사라졌다 다시 채워지는 끊김을 0ms 로 단축.
    //   낡은 chips 위험은 effectiveSuggestions 의 stale 차단 (basedOnReceivedAtMs < latest.dateMs) 이 처리.
    private val _suggestions = MutableStateFlow<ReplySuggestions?>(
        container.suggestionsCacheStore.get(phoneNumber)
    )

    // _suggestions 변경 → 자동 cache put. 다음 재진입 때 instant 복원.
    private val cachePersistJob = viewModelScope.launch {
        _suggestions.collect { container.suggestionsCacheStore.put(phoneNumber, it) }
    }

    // 표시용 effective suggestions:
    //  - 가장 최신 메시지가 고객 수신 메시지여야 함 (사장님이 마지막 발신 = 추천 숨김)
    //  - 2026-05-28 사장님 통점 fix: 기존 stale 차단 (basedOnReceivedAtMs < latest.dateMs) 제거.
    //    이유: 알림에서 본 답변이 ChatScreen 진입 시 사라짐. "왜 사라지냐" 일관성 통점.
    //    대안: stale 여부를 별도 [suggestionsAreStale] 로 노출 → ChatScreen 에서 "📨 새 메시지 도착,
    //    ↻ 갱신" 안내. 사장님이 보고 직접 ↻ 결정 (자동 호출 X = 사장님 명시 의도 존중).
    val effectiveSuggestions: StateFlow<ReplySuggestions?> =
        combine(_suggestions, _messages) { sug, msgs ->
            val latest = msgs.firstOrNull() ?: return@combine null
            if (latest.sent) return@combine null
            sug
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * 답변 추천이 stale 인지 — 마지막 고객 메시지 시각보다 추천이 더 오래된 경우.
     * UI 는 chip 자체는 그대로 보여주되 작은 인디케이터로 "📨 새 메시지 도착" 안내.
     */
    val suggestionsAreStale: StateFlow<Boolean> =
        combine(_suggestions, _messages) { sug, msgs ->
            val latest = msgs.firstOrNull() ?: return@combine false
            if (latest.sent) return@combine false
            if (sug == null) return@combine false
            sug.basedOnReceivedAtMs < latest.dateMs
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /**
     * 마지막 대화가 '통화'로 끝났는지 — 마지막 문자보다 더 최근에 통화가 있었던 경우.
     *   true 면 답할 문자가 없음 → 추천을 준비하지 않고(스피너 X), ↻ 눌러도 "문자가 오면 준비할게요" 안내만.
     *   (2026-06-17 사장님: "통화로 끝났는데도 막내가 답변을 준비한다고 나오네")
     */
    val lastActivityIsCall: StateFlow<Boolean> =
        combine(_messages, callRecords) { msgs, calls ->
            val latestMsgMs = msgs.firstOrNull()?.dateMs ?: 0L
            val latestCallMs = calls.maxOfOrNull { it.endedAt } ?: 0L
            latestCallMs > 0L && latestCallMs > latestMsgMs
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    // ↻ 재생성 진행 중. ChatScreen 이 ↻ 버튼 자리 로딩 인디케이터에 사용.
    private val _suggestionsLoading = MutableStateFlow(false)
    val suggestionsLoading = _suggestionsLoading.asStateFlow()
    // 추천 생성 취소용 Job — '작성 중' 띠 탭 시 멈춤. 다듬기(polishJob·cancelPolish)와 동일 UX. (2026-08-15 UX감사#1)
    private var suggestionJob: kotlinx.coroutines.Job? = null
    /** '작성 중' 띠 탭 → 추천 생성 취소(스피너 멈춤). 서버는 이미 시작했을 수 있어 그 비용은 나감 — 화면 취소만. */
    // ── 업종 물어보기 (2026-09-16 사장님) ────────────────────────────────
    //   "자연스럽게 자기 업종을 선택하게 만드는 방법… 추천답변을 처음 눌렀을 때
    //    추측되는 업종을 몇 개 보여주는 거지. 선택하라고."
    //   업종은 지금 **AI 답변의 말투**를 바꾼다(서버가 "{업종} 사장님 비서"로 역할을 잡음).
    //   그러니 묻기 가장 자연스러운 자리가 **답변을 만들려는 바로 그 순간**이다.
    //   온보딩에서 물으면 "이걸 왜 묻지?" 지만, 여기선 왜 묻는지가 화면에 이미 있다.

    /** 물어볼까? (업종 미설정 + 아직 ✕ 로 닫지 않음) */
    private val _tradeAskVisible = MutableStateFlow(
        container.preferences.ownerTrades.isEmpty() && !container.preferences.tradeAskDismissed
    )
    val tradeAskVisible = _tradeAskVisible.asStateFlow()

    /** 문자로 추측한 업종 후보(최대 3). 비면 화면이 '직접 고르기'만 보여준다. */
    private val _tradeGuesses = MutableStateFlow<List<String>>(emptyList())
    val tradeGuesses = _tradeGuesses.asStateFlow()

    private var tradeGuessStarted = false

    /**
     * 문자를 훑어 업종을 추측한다. **앱 생애 한 번**만 돈다(화면 들어올 때마다 1,800통을 다시 읽지 않게).
     * 못 맞히면 빈 리스트 — 사장님 말대로 "추측 못 하겠으면 안 하면 되는 거야. 물어보면 되는 거지."
     */
    fun ensureTradeGuess() {
        if (tradeGuessStarted || !_tradeAskVisible.value) return
        tradeGuessStarted = true
        viewModelScope.launch(Dispatchers.IO) {
            val guesses = runCatching {
                val (sent, received) = container.smsRepository.queryForTradeGuess()
                com.detailline.callfollowcrm.util.TradeGuesser.guess(sent, received).map { it.trade }
            }.getOrDefault(emptyList())
            _tradeGuesses.value = guesses
        }
    }

    /** 후보를 골랐다 → 저장하고, 그 자리에서 답변을 다시 만든다(고른 보상이 눈앞에 보이게). */
    fun pickTrade(trade: String) {
        container.preferences.ownerTrades = listOf(trade)
        // 📋 업종 저장 즉시 설정 스냅샷을 서버로 → 관제실에 바로 반영(앱 재시작 안 기다림). (2026-11-06 사장님 "즉시")
        (container.appContext as? com.detailline.callfollowcrm.CallFollowCrmApplication)?.reportSetupSnapshot()
        _tradeAskVisible.value = false
        regenerateSuggestions()
    }

    /** ✕ — 다시 안 묻는다. 상단 [○ 시공 AI] 칩으로 언제든 고를 수 있다. */
    fun dismissTradeAsk() {
        container.preferences.tradeAskDismissed = true
        _tradeAskVisible.value = false
    }

    // ── 고객이 "입금했다"고 한 문자 (2026-09-17 사장님) ──────────────
    //   실측: 받은 문자 1,085통 중 50통. 지금은 사장님이 그걸 보고 정산에 들어가 직접 눌러야 한다.
    //   ⚠️ **자동으로 처리하지 않는다.** 잘못 잡으면 안 받은 돈이 '받음'이 되고 미수금이 사라진다.
    //      항상 물어보고, 사장님이 누를 때만 기록한다.

    /** 이 대화에서 사장님이 "아니요"로 넘긴 문자들 — 다시 안 묻는다. */
    private val _payClaimDismissed = MutableStateFlow<Set<Long>>(emptySet())
    val payClaimDismissed = _payClaimDismissed.asStateFlow()

    fun dismissPayClaim(messageMs: Long) {
        _payClaimDismissed.value = _payClaimDismissed.value + messageMs
        container.preferences.addDismissedPayClaim(phoneNumber, messageMs)
    }

    init {
        _payClaimDismissed.value = container.preferences.dismissedPayClaims(phoneNumber)
    }

    /** [네, 받았어요] — 잔금 받음으로 기록. 고객 상세의 '잔금 확인'과 같은 처리. */
    // ── 🔨 「시공일이 지났는데 끝났나요?」 (2026-09-28 사장님) ──────────────
    //   짐작하지 않는다. 「입금했습니다」 카드와 **같은 규칙**이다 —
    //   못 물어보면 손해가 없고(예전처럼 홈에서 직접 누르면 된다),
    //   **잘못 찍으면** 안 한 일이 「끝난 일」이 돼 잔금 독촉이 나간다.
    //   ⚠️ init 블록은 이 선언보다 **위**에 있다 — 거기서 채우면 아직 없는 걸 만지게 된다.
    //      그래서 선언 자리에서 바로 읽는다. (2026-09-28, Kotlin 선언 순서 함정)
    private val _workDoneAsked =
        MutableStateFlow(container.preferences.workDoneAsked(phoneNumber))
    val workDoneAsked = _workDoneAsked.asStateFlow()

    /** 「아직이에요」 — 그 시공일로는 다시 안 묻는다. 날짜를 새로 잡으면 다시 묻는다. */
    fun dismissWorkDoneAsk(workDayMs: Long) {
        _workDoneAsked.value = _workDoneAsked.value + workDayMs
        container.preferences.addWorkDoneAsked(phoneNumber, workDayMs)
    }

    fun reloadWorkDoneAsked() {
        _workDoneAsked.value = container.preferences.workDoneAsked(phoneNumber)
    }

    /** 「네, 끝났어요」 — 고객 카드와 대표 건 둘 다 찍는다(WorkCompletionManager 한 곳). */
    fun markWorkCompleted(onDone: (Boolean) -> Unit = {}) {
        val c = customer.value
        if (c == null) { _toast.value = "고객 정보가 없어요"; onDone(false); return }
        viewModelScope.launch {
            val ok = runCatching {
                withContext(kotlinx.coroutines.NonCancellable) {
                    container.workCompletionManager.setCompleted(c.id, System.currentTimeMillis())
                }
            }.isSuccess
            _toast.value = if (ok) "시공 완료로 기록했어요" else "기록하지 못했어요"
            onDone(ok)
        }
    }

    /**
     * 「입금했습니다」 카드가 **계약금**이라고 판단했을 때의 [네, 받았어요]. (2026-10-17 사장님 실기)
     *   계약금 받음만 찍는다 — 잔금은 그대로 미수로 남고 완료도 안 찍힌다.
     *   💵 도장은 WorkCompletionManager.setDepositPaid 한 곳 — 카드+건을 같이 찍는다. (2026-10-30 §13④)
     *     전엔 updateDepositPaidAt 로 고객 카드만 찍어, 건 카드 버튼이 "계약금 받았어요"로 남았다.
     */
    fun markDepositPaid(onDone: (Boolean) -> Unit = {}) {
        val c = customer.value
        if (c == null) { _toast.value = "고객 정보가 없어요"; onDone(false); return }
        viewModelScope.launch {
            val ok = runCatching {
                withContext(kotlinx.coroutines.NonCancellable) {
                    container.workCompletionManager.setDepositPaid(c.id, System.currentTimeMillis())
                    container.autoCategoryClassifier.reclassify(c.id)
                }
            }.isSuccess
            _toast.value = if (ok) "계약금 받음으로 기록했어요" else "기록하지 못했어요"
            onDone(ok)
        }
    }

    fun markBalancePaid(onDone: (Boolean) -> Unit = {}) {
        val c = customer.value
        if (c == null) { _toast.value = "고객 정보가 없어요"; onDone(false); return }
        viewModelScope.launch {
            val ok = runCatching {
                withContext(kotlinx.coroutines.NonCancellable) {
                    // 💵 잔금 받음은 **건까지** 내려야 '내 기록'(건 기준)에 번호가 붙고 "완료 누르기"가 안 남는다.
                    //   (2026-10-12 사장님 동남) → 도장은 WorkCompletionManager.setBalancePaid **한 곳**(카드+대표 건). (2026-10-15)
                    container.workCompletionManager.setBalancePaid(c.id, System.currentTimeMillis())
                    container.autoCategoryClassifier.reclassify(c.id)
                }
            }.isSuccess
            _toast.value = if (ok) "잔금 받음으로 기록했어요" else "기록하지 못했어요"
            onDone(ok)
        }
    }

    fun cancelSuggestions() {
        suggestionJob?.cancel()
        suggestionJob = null
        _suggestionsLoading.value = false
    }

    // 추천 생성 실패 — 서버 장애/타임아웃/크레딧 등. true 면 "못 만들었어요 — 다시 시도" 표시(옛것만 계속 보이지 않게). (2026-06-27 추천 정합성 개선)
    private val _suggestionsFailed = MutableStateFlow(false)
    val suggestionsFailed = _suggestionsFailed.asStateFlow()

    // stale 자동 새로고침 무한루프/중복 방지 — 이 '최신 고객 메시지 시각'으로 이미 자동 시도했으면 다시 안 함. (수동 ↻ 는 별개)
    private var autoRefreshAttemptedForMs = 0L

    /**
     * 추천이 stale(최신 고객 메시지보다 옛 기준)이면 (A 정책) 자동으로 새 추천 생성.
     *   - 이미 생성 중이거나, 이 메시지로 이미 자동 시도했으면 안 함(중복 폭탄 방지).
     *   - 수동 ↻(regenerateSuggestions)는 이 가드와 무관하게 항상 동작.
     * @return 자동 새로고침을 실제로 시작했으면 true.
     */
    fun refreshIfStale(): Boolean {
        if (lastActivityIsCall.value || _suggestionsLoading.value) return false
        val latestCustomer = _messages.value.firstOrNull { !it.sent } ?: return false
        val cur = _suggestions.value ?: return false
        if (cur.basedOnReceivedAtMs >= latestCustomer.dateMs) return false   // 이미 최신
        if (autoRefreshAttemptedForMs == latestCustomer.dateMs) return false // 이 메시지로 이미 자동 시도
        autoRefreshAttemptedForMs = latestCustomer.dateMs
        regenerateSuggestions(auto = true)
        return true
    }

    /** 화면의 옛 추천이 지금 고객 메시지 기준 몇 개를 못 담았나 — "고객 새 문자 N개 안 반영" 표시용. */
    val unreflectedCustomerCount: StateFlow<Int> =
        combine(_suggestions, _messages) { sug, msgs ->
            val latest = msgs.firstOrNull() ?: return@combine 0
            if (latest.sent || sug == null) return@combine 0
            msgs.count { !it.sent && it.dateMs > sug.basedOnReceivedAtMs }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    // ── 원칙 발견 (Phase 2, 2026-06-17 사장님) ────────────────────────────────
    //   추천 ≠ 사장님 실제 답이 확실할 때 서버가 추론한 '원칙 후보'. null 이면 카드 없음.
    //   초기값 = 영속된 미결정 발견 복원(뒤로가기로 사라졌던 것). 선언 시점 계산이라 init 순서 NPE 없음
    //   (constructor 파라미터 phoneNumber/container 만 읽음). (2026-06-18 사장님)
    private val _principleDiscovery = MutableStateFlow(computeInitialPendingPrinciple())
    val principleDiscovery: StateFlow<PrincipleDiscovery?> = _principleDiscovery.asStateFlow()

    /**
     * 화면 진입 또는 새로고침 시 호출. READ_SMS 권한 + 토글 모두 OK 여야 실제 조회.
     *
     * 3-stage 로드 (체감 즉시 + 점진 최신화):
     *   stage 1: Room 캐시 통째 즉시 표시 — prefetch 가 돌고 있어 보통 채워져 있음
     *   stage 2: 시스템 SMS 만 빠르게 (~100ms) → SMS 부분 캐시 교체 + UI emit (기존 MMS 유지)
     *   stage 3: 시스템 MMS 백그라운드 (~수초) → MMS 부분 캐시 교체 + UI emit (전체 합쳐서)
     *
     * 효과:
     *  - 첫 진입 (prefetch 안 끝났으면 빈 캐시) → stage 2 의 SMS 가 가장 먼저 보임 (사진은 늦게)
     *  - 두 번째 진입 → stage 1 캐시로 즉시 모두 보임 → stage 2/3 가 조용히 갱신
     */
    /**
     * @param fullScan true(첫 진입) = MMS 전역 2000행 스캔 후 authoritative replace(삭제까지 반영).
     *   false(화면 대기 중 provider 변화로 재조회) = 최근 소량만 얕게 스캔 → 캐시에 merge.
     *   전체 스캔은 2000행 각각 주소조회라 사장님 폰(MMS 8900건)에서 수 초 걸림 → 재조회마다 돌면
     *   "사진 하나 보냈는데 오래 걸림". 캐시가 옛 사진을 이미 갖고 있으니 재조회는 얕게. (2026-07-02 사장님)
     */
    fun loadMessages(fullScan: Boolean = true) {
        // SMS 권한은 onboarding 에서 기본 승인 (PermissionHelper.requiredPermissions()).
        // 그래도 시스템 설정에서 사장님이 끄면 silent skip.
        if (!container.smsRepository.hasReadPermission()) {
            _messages.value = emptyList()
            return
        }
        val digits = phoneNumber.filter { it.isDigit() }
        // ⚠️ 짧은 번호(114·100 같은 서비스 번호)도 방을 열면 메시지가 보여야 한다.
        //   저장소 매칭은 2026-09-23 에 PhoneMatch(짧으면 번호 전체 일치)로 이미 고쳤는데,
        //   여기 '7자리 미만이면 빈 화면' 옛 가드만 남아 114 방이 통째로 비어 보였다. (2026-10-27 사장님)
        //   비어 있을 때만 막는다 — AI 추천·요약은 각자 자기 가드로 서비스 번호를 알아서 끈다(§12-I 다른 판단).
        if (digits.isEmpty()) {
            _messages.value = emptyList()
            return
        }
        val suffix = PhoneKey.of(digits)

        viewModelScope.launch(Dispatchers.IO) {
            // stage 1: 캐시 즉시 표시 (SMS + MMS 모두 포함)
            val cached = runCatching {
                container.cachedMessageRepository.load(suffix)
            }.getOrDefault(emptyList())
            if (cached.isNotEmpty()) {
                _messages.value = cached
            }

            // 앱에서 보냈지만 시스템 문자함엔 없는 발신 보존본(기본 문자앱이 아닐 때). provider 결과에 합쳐 유지.
            val localSent = runCatching {
                container.cachedMessageRepository.loadLocalSent(suffix)
            }.getOrDefault(emptyList())

            // stage 2: SMS 만 빠르게 새로고침. MMS 는 캐시값(정확) 그대로 유지하고 합쳐서 emit.
            val freshSms = runCatching {
                container.smsRepository.querySmsOnly(phoneNumber)
            }.getOrDefault(emptyList())
            val cachedMmsOnly = runCatching {
                container.cachedMessageRepository.loadMmsOnly(suffix)
            }.getOrDefault(emptyList())
            if (freshSms.isNotEmpty() || cached.isNotEmpty()) {
                _messages.value = mergeWithLocalSent(freshSms, localSent, cachedMmsOnly)
                runCatching {
                    container.cachedMessageRepository.replaceSmsOnlyForSuffix(suffix, freshSms)
                }
            }

            // stage 3: MMS — fullScan(첫 진입)=깊게 2000, 아니면 얕게(재조회). 둘 다 캐시에 '누적(merge)'만 하고
            //   화면엔 항상 '캐시 전체'를 보여준다.
            //   ⚠️ 예전엔 첫 진입에서 replace(clear+insert)로 덮었는데, 사장님 폰(MMS 8900건 + 계속 전송)에서 2000 스캔이
            //      provider 경합으로 '불완전'(일부 사진 누락)하게 돌아오면 좋은 캐시를 부수어, 그 불완전한 결과가 화면·캐시를
            //      덮어써 "재진입하면 사진 싹 없어졌다가 시간지나면 다시 뜸" 버그가 났다. 빈-결과 가드는 '완전 빈 것'만 막고
            //      '일부만 온 것'은 못 막았음. → merge 는 절대 캐시를 줄이지 않으므로 스캔이 불완전해도 사진이 안 사라진다.
            //      화면도 freshMms(그때그때 스캔) 말고 mergedMms(누적 캐시)를 보여줘 항상 전체 유지.
            //      (삭제 즉시반영은 포기 — 사진 보존이 우선. 캐시는 다음 마일스톤에 trimOldest 로 상한 관리 가능.) (2026-07-02 사장님)
            val mmsScan = if (fullScan) 2000 else RECENT_MMS_SCAN_LIMIT
            val freshMms = runCatching {
                container.smsRepository.queryMmsOnly(phoneNumber, scanLimit = mmsScan)
            }.getOrDefault(emptyList())
            if (freshMms.isNotEmpty()) {
                runCatching { container.cachedMessageRepository.mergeMmsForSuffix(suffix, freshMms) }
            }
            val mergedMms = runCatching {
                container.cachedMessageRepository.loadMmsOnly(suffix)
            }.getOrDefault(cachedMmsOnly)
            _messages.value = mergeWithLocalSent(freshSms, localSent, mergedMms)
        }
    }

    /**
     * provider 결과 + 로컬 발신 보존본 + (MMS) 를 합쳐 최신순 정렬.
     * 중복 방지: provider 가 이미 같은 발신(같은 본문 ±2분)을 가졌으면 로컬 보존본은 제외
     *   — RING-GO 가 기본 문자앱이 되는 미래엔 provider 가 정본이라 로컬본이 군더더기가 됨.
     */
    private fun mergeWithLocalSent(
        providerSms: List<SmsRepository.SmsMessage>,
        localSent: List<SmsRepository.SmsMessage>,
        other: List<SmsRepository.SmsMessage>
    ): List<SmsRepository.SmsMessage> {
        val filteredLocal = localSent.filter { ls ->
            providerSms.none { p ->
                p.sent && p.body == ls.body && kotlin.math.abs(p.dateMs - ls.dateMs) < 120_000L
            }
        }
        return (providerSms + filteredLocal + other).sortedByDescending { it.dateMs }
    }

    /**
     * 본문 전송. 성공 시 optimistic 으로 _messages 에 prepend.
     * Customer 없으면 NEW_INQUIRY 로 자동 생성 (첫 발송이 = 첫 후속 처리이므로).
     */
    /**
     * 접수서 회신 카드에서 사장님이 [확인했어요] → 고객에게 확인 문자 발송 + 확인 시각 기록(버튼 1회). (2026-06-28 사장님)
     *   발송은 일반 문자 발송(sendMessage) 재사용 → 대화 타임라인에도 보낸 문자로 그대로 남음.
     *   시공일정·시공내용·시공현장주소 3개 필수 포함.
     */
    /** 접수서 확인 → 고객 안내 문자 본문(미리보기 + 발송 공용). */
    fun intakeConfirmBody(event: com.detailline.callfollowcrm.data.local.entity.IntakeEventEntity): String = buildString {
        append("✅ 사장님이 접수서를 확인했어요!\n")
        append("-\n")
        append("시공일정: ${event.dateLabel?.takeIf { it.isNotBlank() } ?: "협의 예정"}\n")
        append("시공내용: ${event.itemsText?.takeIf { it.isNotBlank() } ?: "협의 예정"}\n")
        append("시공 현장 주소: ${event.address?.takeIf { it.isNotBlank() } ?: "미입력"}\n")
        append("-\n")
        append("감사합니다.")
    }

    fun confirmIntake(context: Context, event: com.detailline.callfollowcrm.data.local.entity.IntakeEventEntity) {
        if (event.confirmedAt != null) return  // 이미 확인·발송함 — 중복 방지
        val body = intakeConfirmBody(event)
        sendMessage(context, body) { ok ->
            // 확인 발송 기록은 채팅 닫혀도(VM 취소) 반드시 커밋 — applicationScope. 안 그러면 재발송→고객 중복 문자. (2026-06-30 점검)
            if (ok) container.applicationScope.launch {
                runCatching { container.intakeEventRepository.markConfirmed(event.token, System.currentTimeMillis()) }
            }
        }
    }

    /**
     * 변경/처리 이력 카드의 [고객에게 알리기] — 사장님이 누르면 고객에게 안내 문자(확인 후 발송). 1회. (2026-06-30 사장님)
     *   이유(reason)는 사장님 기억용이라 고객 문자엔 안 실음.
     */
    /** 변경 이력 → 고객 안내 문자 본문(미리보기 + 발송 공용). null = 보낼 게 없음. */
    fun eventNotifyBody(event: com.detailline.callfollowcrm.data.local.entity.TimelineEventEntity): String? = when (event.type) {
        "schedule" -> buildString {
            append("📅 시공일정을 안내드려요\n")
            append("-\n")
            append("시공일정: ${event.newValue?.takeIf { it.isNotBlank() } ?: "협의 예정"}\n")
            append("-\n")
            append("위 일정으로 진행하겠습니다. 감사합니다.")
        }
        "amount" -> buildString {
            append("💰 시공금액을 안내드려요\n")
            append("-\n")
            append("시공금액: ${event.newValue?.takeIf { it.isNotBlank() } ?: "협의 예정"}\n")
            append("-\n")
            append("감사합니다.")
        }
        "balance_paid" -> buildString {
            append("💵 잔금 입금을 확인했습니다")
            event.newValue?.takeIf { it.isNotBlank() }?.let { append(" ($it)") }
            append("\n시공 마무리까지 잘 챙기겠습니다. 감사합니다!")
        }
        else -> null
    }

    fun notifyEvent(context: Context, event: com.detailline.callfollowcrm.data.local.entity.TimelineEventEntity) {
        if (event.notifiedAt != null) return  // 이미 알림 보냄 — 중복 방지
        val body = eventNotifyBody(event) ?: return
        sendMessage(context, body) { ok ->
            // "알림 보냄" 기록은 채팅 닫혀도(VM 취소) 반드시 커밋 — applicationScope. 안 그러면 재발송→고객 중복 문자. (2026-06-30 점검)
            if (ok) container.applicationScope.launch {
                runCatching { container.timelineEventRepository.markNotified(event.id, System.currentTimeMillis()) }
            }
        }
    }

    fun sendMessage(context: Context, body: String, onResult: (Boolean) -> Unit) {
        container.journeyEventRepository.track("button_click", screen = "chat", target = "send")
        val trimmed = body.trim()
        if (trimmed.isEmpty()) { onResult(false); return }
        if (phoneNumber.isBlank()) {
            _toast.value = "고객 번호가 없어요"
            onResult(false); return
        }
        if (!SmsSender.hasPermission(context)) {
            _toast.value = "SMS 발송 권한이 필요해요"
            onResult(false); return
        }
        viewModelScope.launch {
            _isSending.value = true
            try {
            // 1) Customer 보장. status 인자 생략 → 기존 customer 면 보존, 신규면 NEW_INQUIRY 기본.
            val c = withContext(Dispatchers.IO + NonCancellable) {
                container.customerRepository.upsertByPhone(phoneNumber = phoneNumber)
            }
            _customerId.value = c.id

            // 2) 실제 발송 — 로컬 보존은 여기(VM)서 동기로 직접(아래). SmsSender 비동기 보존은 끔(race·중복 방지).
            val ok = withContext(Dispatchers.IO) {
                SmsSender.sendDirect(context, phoneNumber, trimmed, persistLocalOnFail = false)
            }
            // 📵 장문이 LMS(텍스트 MMS)로 나갔으면 **MMS 발신함이 정본** → 아래 SMS 캐시 보존을 건너뛴다.
            //   안 그러면 발신함+캐시 두 곳에 같은 글이 저장돼 화면에 **두 번** 보인다(사진 MMS 경로와 같게 맞춤). (2026-11-12 사장님 신고)
            val viaMms = withContext(Dispatchers.IO) { SmsSender.willSendAsMms(context, trimmed) }

            // 3) optimistic UI: 보낸 메시지 즉시 리스트 맨 앞에. id 충돌 피하려 음수 임시 id.
            //    ⚠️ 보존본(localSent)을 *동기로 먼저* 저장한 뒤 화면에 올린다 — 직후 loadMessages 가 돌아도 안 지워지게.
            //    (예전 버그: SmsSender 가 보존을 applicationScope 비동기 저장 → 그 사이 reload 가 발신을 지웠다가
            //     몇 초 뒤 다시 뜸. 그동안 OX 발견카드만 보여 "문자 안 가고 OX부터" 처럼 보임. 2026-06-18 사장님 보고)
            if (ok) {
                val nowMs = System.currentTimeMillis()
                val optimistic = SmsRepository.SmsMessage(
                    id = -nowMs,
                    address = phoneNumber,
                    body = trimmed,
                    dateMs = nowMs,
                    sent = true
                )
                if (!viaMms) withContext(Dispatchers.IO + NonCancellable) {
                    runCatching {
                        val digits = phoneNumber.filter { it.isDigit() }
                        val suffix = PhoneKey.of(digits)
                        if (suffix.length >= 7) container.cachedMessageRepository.persistLocalSent(suffix, optimistic)
                    }
                }
                _messages.value = listOf(optimistic) + _messages.value
            }

            // 4) MessageHistory 기록 (성공/실패 둘 다 — 통계 + handled-check 용)
            withContext(Dispatchers.IO + NonCancellable) {
                runCatching {
                    container.messageHistoryRepository.recordAutoSend(
                        phoneNumber = phoneNumber,
                        customerId = c.id,
                        templateId = null,
                        body = trimmed,
                        status = if (ok) MessageStatus.INLINE_SENT else MessageStatus.INLINE_FAILED
                    )
                }
            }

            // 5) 2026-05-28: sms_contacts_cache 즉시 upsert → HomeScreen 카드 lastBody/lastSent/hasOwnerReply 즉시 갱신.
            if (ok) {
                val digits = phoneNumber.filter { it.isDigit() }
                val suffix = PhoneKey.of(digits)
                val nowMs = System.currentTimeMillis()
                withContext(Dispatchers.IO + NonCancellable) {
                    runCatching {
                        container.smsContactCacheRepository.upsertOne(
                            SmsRepository.SmsContact(
                                address = phoneNumber,
                                normalizedSuffix = suffix,
                                lastBody = trimmed,
                                lastDateMs = nowMs,
                                lastSent = true,
                                hasOwnerReply = true,  // 사장님 발신 = 답장한 적 있음 true
                                firstDateMsInScan = nowMs
                            )
                        )
                    }
                }
            }

            // 2026-05-29 킬러콘텐츠 3단계 — 사장님 행동 시그널 capture.
            //   ok 든 ok 아니든 user intent (보내려 했음) 자체는 발생 → 발송 실패면 안 박음 (잡음).
            if (ok) {
                captureSendSignal(trimmed)
                maybeInferPrinciple(trimmed)  // (Phase 2) 추천과 다르게 보냈으면 '원칙' 추론. (2026-06-17 사장님)
            }

            // 성공하면 **아무 말도 안 한다**. (2026-09-16 사장님 "이게 대화창을 가려버리더라고")
            //   보낸 말풍선이 그 자리에 바로 뜬다 — 그게 이미 증거다.
            //   그 위에 "보냈어요" 를 또 덮으면, 방금 보낸 내 문자를 가린다.
            //   실패는 그대로 크게 말한다 — 그건 화면이 안 알려주니까.
            if (!ok) {
                _toast.value = "문자를 못 보냈어요 — 신호 확인하고 다시 눌러주세요"
                addFailedSend(trimmed)   // 🔴 말풍선에 ⚠️+'다시 보내기' 로 남긴다 (2026-10-22 사장님)
            }
            onResult(ok)
            } finally {
                _isSending.value = false
            }
        }
    }

    /**
     * 2026-05-29 킬러콘텐츠 3단계 — chip 행동 시그널 DB record.
     *
     * 호출 시점: sendMessage 성공 직후.
     * 분류:
     *   - pickedChoice != null:
     *       sentText == picked.text → SENT_AS_IS
     *       pickedRefined           → REFINED_THEN_SENT
     *       else                    → EDITED + Levenshtein 거리
     *   - pickedChoice == null + suggestions 노출됐었음 → IGNORED
     *   - 둘 다 아님 → 시그널 안 박음 (잡음)
     *
     * DB 박은 후 pickedActioned = true 로 set → onCleared 에서 DISMISSED 중복 차단.
     */
    private fun captureSendSignal(sentText: String) {
        val picked = pickedChoice
        val sugs = pickedSuggestionsSnapshot ?: _suggestions.value
        val phoneSuffix = PhoneKey.of(phoneNumber)
        val nowMs = System.currentTimeMillis()
        val event = when {
            picked != null -> {
                val action = when {
                    sentText == picked.text -> com.detailline.callfollowcrm.data.local.entity.SuggestionEventAction.SENT_AS_IS
                    pickedRefined -> com.detailline.callfollowcrm.data.local.entity.SuggestionEventAction.REFINED_THEN_SENT
                    else -> com.detailline.callfollowcrm.data.local.entity.SuggestionEventAction.EDITED
                }
                val editDist = if (action == com.detailline.callfollowcrm.data.local.entity.SuggestionEventAction.EDITED) {
                    levenshtein(picked.text, sentText)
                } else null
                com.detailline.callfollowcrm.data.local.entity.SuggestionEventEntity(
                    phoneSuffix = phoneSuffix,
                    scenario = sugs?.scenario,
                    scenarioConfidence = sugs?.scenarioConfidence,
                    intentKey = picked.intentKey,
                    intentLabel = picked.label,
                    suggestionText = picked.text,
                    action = action,
                    finalSentText = if (action == com.detailline.callfollowcrm.data.local.entity.SuggestionEventAction.SENT_AS_IS) null else sentText,
                    editDistance = editDist,
                    createdAtMs = nowMs
                )
            }
            sugs != null && sugs.suggestions.isNotEmpty() -> {
                // IGNORED — chip 보였지만 사장님이 안 누르고 직접 typing → 전송.
                com.detailline.callfollowcrm.data.local.entity.SuggestionEventEntity(
                    phoneSuffix = phoneSuffix,
                    scenario = sugs.scenario,
                    scenarioConfidence = sugs.scenarioConfidence,
                    intentKey = null,
                    intentLabel = null,
                    suggestionText = null,
                    action = com.detailline.callfollowcrm.data.local.entity.SuggestionEventAction.IGNORED,
                    finalSentText = sentText,
                    editDistance = null,
                    createdAtMs = nowMs
                )
            }
            else -> null
        }
        if (event != null) {
            viewModelScope.launch(Dispatchers.IO) {
                runCatching { container.suggestionEventRepository.record(event) }
            }
        }
        if (picked != null) {
            pickedActioned = true
        }
    }

    // ════════════════════════ 원칙 발견 (Phase 2, 2026-06-17 사장님) ════════════════════════
    /**
     * 사장님이 추천과 '다르게' 보냈고, 그 추천이 확신 있는 추천이었을 때만 서버 LLM 에
     *   "왜 이렇게 했는지" 한 줄 원칙 추론을 요청 → 후보가 나오면 발견 카드(⭕/❌/나중에)를 띄운다.
     *   콜드스타트 자동 억제(확신 게이트) + 하루 한도 + 이미 거절/보유한 원칙 제외.
     *   호출 시점: sendMessage 성공 직후(captureSendSignal 다음) — picked/snapshot 아직 살아있음.
     */
    private fun maybeInferPrinciple(sentText: String) {
        if (!PRINCIPLE_DISCOVERY_ENABLED) return   // '막내가 배웠어요' 카드 끔 (2026-08-08 사장님) — 서버 추론 호출도 함께 차단.
        val sugs = pickedSuggestionsSnapshot ?: _suggestions.value ?: return
        if (sugs.suggestions.isEmpty()) return
        val conf = sugs.scenarioConfidence ?: return                 // 확신 점수 없으면 패스
        if (conf < PRINCIPLE_MIN_CONFIDENCE) return                  // 확신 있을 때만(사례 적으면 자연히 안 물음)
        val aiText = (pickedChoice?.text ?: sugs.suggestions.firstOrNull()?.text)?.trim().orEmpty()
        if (aiText.isBlank()) return
        val mine = sentText.trim()
        if (mine == aiText) return                                   // 그대로 보냄 = 의도 없음
        if (levenshtein(aiText, mine) < PRINCIPLE_MIN_EDIT_DISTANCE) return  // 거의 같으면 패스
        val customerMsg = sugs.basedOnMessage.takeIf { it.isNotBlank() }
            ?: _messages.value.firstOrNull { !it.sent }?.body ?: return
        if (!canAskPrincipleToday()) return                          // 하루 한도
        viewModelScope.launch(Dispatchers.IO) {
            val existing = runCatching { container.principleRepository.enabledTexts() }.getOrDefault(emptyList())
            val candidate = runCatching {
                container.suggestionRepository.inferPrinciple(
                    customerMessage = customerMsg,
                    aiSuggestion = aiText,
                    ownerReply = mine,
                    scenario = sugs.scenario,
                    existingPrinciples = existing,
                    deviceId = container.preferences.deviceId,
                    ownerTrade = container.preferences.ownerTrades.firstOrNull()
                ).getOrNull()
            }.getOrNull() ?: return@launch
            val text = candidate.principle.trim()
            if (text.isBlank()) return@launch
            // 이미 ❌ 했거나 보유 중인 원칙이면 다시 안 띄움.
            if (text in container.preferences.dismissedPrincipleCandidates) return@launch
            if (existing.any { it.equals(text, ignoreCase = true) }) return@launch
            markPrincipleAsked()
            val disc = PrincipleDiscovery(principle = text, question = candidate.question)
            _principleDiscovery.value = disc
            persistPendingPrinciple(disc)  // 뒤로가기로 사라져도 ⭕/❌/나중에 고를 때까지 다시 뜨게. (2026-06-18 사장님)
        }
    }

    /** 발견 카드 ⭕ — 원칙 저장(막내가 이제 이렇게 생각). 카드는 '기억했어요'로 잠깐 바뀐 뒤 자동 사라짐. */
    fun acceptPrinciple() {
        val d = _principleDiscovery.value ?: return
        _principleDiscovery.value = d.copy(resolved = PrincipleResolved.OK)
        clearPendingPrinciple()  // 선택 완료 → 영속본 제거
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { container.principleRepository.add(d.principle, source = "discovered") }
        }
    }

    /** ❌ — 잊고 다시 안 물음(후보 기록). */
    fun rejectPrinciple() {
        val d = _principleDiscovery.value ?: return
        container.preferences.dismissedPrincipleCandidates =
            container.preferences.dismissedPrincipleCandidates + d.principle
        _principleDiscovery.value = d.copy(resolved = PrincipleResolved.NO)
        clearPendingPrinciple()  // 선택 완료 → 영속본 제거
    }

    /** 나중에 — 그냥 닫기(거절 아님, 다음에 또 보이면 물음). */
    fun laterPrinciple() {
        val d = _principleDiscovery.value ?: return
        _principleDiscovery.value = d.copy(resolved = PrincipleResolved.LATER)
        clearPendingPrinciple()  // 선택 완료(나중에도 결정) → 영속본 제거
    }

    /** resolved 메시지를 잠깐 보여준 뒤 카드 완전 해제 (카드 composable 이 호출). */
    fun clearPrincipleDiscovery() { _principleDiscovery.value = null }

    // ── 대기 중 발견 카드 영속화 (2026-06-18 사장님: 뒤로가기로 화면 나가도 ⭕/❌/나중에 고를 때까지 유지) ──
    //   항목 = 번호 끝 8자리(고정폭) + 원칙. 구분자 없이 앞 8자리=번호 키. (질문은 복원 시 카드가 템플릿으로 재생성)
    private val principlePhoneKey: String get() = PhoneKey.of(phoneNumber)

    /** 발견 카드 띄울 때 같이 저장 — 화면 나갔다 와도(VM 재생성) 그대로 복원. 같은 번호 기존 항목은 교체. */
    private fun persistPendingPrinciple(d: PrincipleDiscovery) {
        val key = principlePhoneKey
        if (key.length != 8) return
        val kept = container.preferences.pendingPrincipleDiscoveries.filterNot { it.take(8) == key }
        container.preferences.pendingPrincipleDiscoveries = (kept + (key + d.principle)).toSet()
    }

    /** ⭕/❌/나중에 결정되면(선택 완료) 영속본 제거 — 더는 복원 안 함. */
    private fun clearPendingPrinciple() {
        val key = principlePhoneKey
        if (key.length != 8) return
        container.preferences.pendingPrincipleDiscoveries =
            container.preferences.pendingPrincipleDiscoveries.filterNot { it.take(8) == key }.toSet()
    }

    /**
     * VM 생성 시 _principleDiscovery 초기값 — 이 번호의 미결정 발견이 있으면 복원(뒤로가기로 사라졌던 것).
     *   _principleDiscovery 를 안 만지고 값만 반환 → 선언 초기화 시점에 안전(init 순서 NPE 없음).
     *   constructor 파라미터(phoneNumber 기반 getter, container)만 읽음.
     */
    private fun computeInitialPendingPrinciple(): PrincipleDiscovery? {
        if (!PRINCIPLE_DISCOVERY_ENABLED) return null   // 카드 끔 — 과거 저장된 미결정 발견도 다시 안 띄움. (2026-08-08 사장님)
        val key = principlePhoneKey
        if (key.length != 8) return null
        val entry = container.preferences.pendingPrincipleDiscoveries.firstOrNull { it.take(8) == key } ?: return null
        val principle = entry.drop(8).takeIf { it.isNotBlank() } ?: return null
        return PrincipleDiscovery(principle = principle)
    }

    /** 오늘 원칙을 더 물어도 되는지 (하루 한도). 새 날이면 리셋. */
    private fun canAskPrincipleToday(): Boolean {
        val today = com.detailline.callfollowcrm.util.DateTimeUtils.startOfDay(System.currentTimeMillis())
        val p = container.preferences
        if (p.principleAskDayStart != today) return true
        return p.principleAskCountToday < PRINCIPLE_MAX_PER_DAY
    }

    private fun markPrincipleAsked() {
        val today = com.detailline.callfollowcrm.util.DateTimeUtils.startOfDay(System.currentTimeMillis())
        val p = container.preferences
        if (p.principleAskDayStart != today) {
            p.principleAskDayStart = today
            p.principleAskCountToday = 1
        } else {
            p.principleAskCountToday = p.principleAskCountToday + 1
        }
    }

    /**
     * 2026-05-29 킬러콘텐츠 3단계 — Levenshtein 거리 (편집 거리).
     * 짧은 SMS 문장 (< 200자) 기준이라 단순 DP 충분. 길이 max 1000 cutoff 안전망.
     */
    private fun levenshtein(a: String, b: String): Int {
        val s1 = a.take(1000)
        val s2 = b.take(1000)
        if (s1.isEmpty()) return s2.length
        if (s2.isEmpty()) return s1.length
        val prev = IntArray(s2.length + 1) { it }
        val curr = IntArray(s2.length + 1)
        for (i in 1..s1.length) {
            curr[0] = i
            for (j in 1..s2.length) {
                val cost = if (s1[i - 1] == s2[j - 1]) 0 else 1
                curr[j] = minOf(
                    curr[j - 1] + 1,        // insertion
                    prev[j] + 1,            // deletion
                    prev[j - 1] + cost      // substitution
                )
            }
            System.arraycopy(curr, 0, prev, 0, curr.size)
        }
        return prev[s2.length]
    }

    /**
     * 2026-05-29 킬러콘텐츠 3단계 — ChatScreen 의 chip 탭 콜백.
     * chip 의 ReplyChoice 와 현재 suggestions snapshot 저장. composer 채움은 호출자 책임.
     */
    fun onSuggestionTapped(choice: com.detailline.callfollowcrm.ai.ReplyChoice) {
        pickedChoice = choice
        pickedRefined = false
        pickedActioned = false
        pickedSuggestionsSnapshot = _suggestions.value
    }

    /**
     * [ⓘ] 정보 버튼용. Customer 없으면 NEW_INQUIRY 로 upsert 후 id 반환 → CustomerDetail 진입.
     * 항상 non-null id 반환.
     */
    /**
     * 사진 첨부 메시지 발송 — klinker MMS 직접 발송 ((c)안의 1차 시도).
     *
     * 성공 시: optimistic 으로 _messages 에 prepend + Customer upsert + MessageHistory 기록.
     * 실패 시: onResult(false) — 호출자가 SmsIntentHelper 갤럭시 메시지 fallback 으로 빠짐.
     */
    fun sendMessageWithPhotos(
        context: android.content.Context,
        body: String,
        uris: List<android.net.Uri>,
        onResult: (Boolean) -> Unit
    ) {
        if (phoneNumber.isBlank()) {
            _toast.value = "고객 번호가 없어요"
            onResult(false); return
        }
        if (uris.isEmpty()) {
            // 사진 없으면 그냥 텍스트 경로
            sendMessage(context, body, onResult); return
        }
        viewModelScope.launch {
            // Customer 보장 (status 보존)
            val c = withContext(Dispatchers.IO + NonCancellable) {
                container.customerRepository.upsertByPhone(phoneNumber = phoneNumber)
            }
            _customerId.value = c.id

            // 이 발송의 고유 번호(= 임시 말풍선 id). 실제 결과(MmsSentReceiver)가 이 번호로 되짚어온다.
            val nowMs = System.currentTimeMillis()
            val optId = -nowMs

            val ok = withContext(Dispatchers.IO) {
                com.detailline.callfollowcrm.util.SmsSender.sendMms(
                    context = context,
                    phoneNumber = phoneNumber,
                    body = body,
                    uris = uris,
                    resultToken = optId
                )
            }

            if (ok) {
                // optimistic UI — 사진 첨부도 imageUris 로 즉시 화면에 표시
                val optimistic = SmsRepository.SmsMessage(
                    id = optId,
                    address = phoneNumber,
                    body = body,
                    dateMs = nowMs,
                    sent = true,
                    imageUris = uris
                )
                _messages.value = listOf(optimistic) + _messages.value
                // 🖼 실제 전달 결과(성공/실패)가 올 때까지 들고 있기 — 실패면 이 말풍선을 빨간 '다시 보내기'로 바꾼다.
                pendingMmsSends.add(PendingMms(optId, body, uris))
                if (pendingMmsSends.size > 10) pendingMmsSends.removeAt(0)

                withContext(Dispatchers.IO + NonCancellable) {
                    runCatching {
                        container.messageHistoryRepository.recordAutoSend(
                            phoneNumber = phoneNumber,
                            customerId = c.id,
                            templateId = null,
                            body = com.detailline.callfollowcrm.domain.sms.photoSendBody(body, uris.size),
                            status = MessageStatus.INLINE_SENT
                        )
                    }
                }
                // MMS 는 비동기 — 여기 ok 는 '요청 접수'일 뿐 실제 전달 성공이 아니다. 지하·약신호에서 실제 실패해도
                //   '보냈어요'로 확정하면 거짓 성공(고객은 못 받음)이 된다. 최종 결과는 MmsSentReceiver 가 확정(실패 시 알림).
                //   (2026-08-11 오프라인 감사 rank1)
                _toast.value = "사진 보내는 중…"
            }
            // 실패 시 토스트 안 띄움 — 호출자가 fallback 다이얼로그 띄울 거라 노이즈 방지
            onResult(ok)
        }
    }

    /**
     * 메시지 ⭐ 토글. 채팅 말풍선 길게 누름 시 호출.
     * 같은 (dateMs, sent) 가 있으면 해제, 없으면 등록.
     */
    /**
     * 🕐 예약 발송 — 지금 쓴 글·사진을 [sendAtMs] 에 자동으로 보낸다. (저장 실패는 조용히 안 넘기고 토스트, §13①)
     *   실제 발송은 ScheduledSmsSender, 알림은 ScheduledSmsScheduler 가 한다.
     */
    /** 이 번호의 대기 예약 — 대화창에 '발송 대기' 회색 말풍선으로 보여준다. (2026-10-05 사장님) */
    val scheduledPending: StateFlow<List<com.detailline.callfollowcrm.data.local.entity.ScheduledSmsEntity>> =
        container.scheduledSmsRepository.observePendingForPhone(phoneNumber)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 대화창에서 예약 취소. */
    fun cancelScheduledSms(id: Long) = viewModelScope.launch {
        container.scheduledSmsRepository.cancel(id)
        _toast.value = "예약을 취소했어요"
    }

    fun scheduleSms(body: String, photos: List<android.net.Uri>, sendAtMs: Long, onDone: (Boolean) -> Unit) {
        if (phoneNumber.isBlank()) { _toast.value = "고객 번호가 없어요"; onDone(false); return }
        if (body.isBlank() && photos.isEmpty()) { _toast.value = "보낼 내용이 없어요"; onDone(false); return }
        viewModelScope.launch {
            runCatching {
                val name = customer.value?.name?.takeIf { it.isNotBlank() } ?: phoneNumber
                container.scheduledSmsRepository.schedule(
                    phoneNumber = phoneNumber,
                    recipientName = name,
                    body = body,
                    photoUris = photos.map { it.toString() },
                    sendAtMs = sendAtMs
                )
            }.onSuccess { onDone(true) }
                .onFailure { _toast.value = "예약 저장에 실패했어요 — 다시 해주세요"; onDone(false) }
        }
    }

    fun toggleStar(messageBody: String, messageDateMs: Long, sent: Boolean) = viewModelScope.launch {
        withContext(Dispatchers.IO + NonCancellable) {
            container.importantMessageRepository.toggle(
                phone = phoneNumber,
                customerId = customer.value?.id,
                messageBody = messageBody,
                messageDateMs = messageDateMs,
                sent = sent
            )
        }
    }

    /**
     * 사장님이 입력한 본문을 AI 가 사장님 톤으로 다듬어 돌려줌.
     *
     * 백엔드 = 맥미니 공개 서버 api.si0in.kr POST /api/refine (RemoteRefineRepository).
     * aiPolishing StateFlow 가 true 동안 ChatScreen 이 로딩 표시.
     * 실패의 절대다수는 인터넷 끊김 / 서버 일시 다운 (ConnectException/UnknownHost). 사장님 입장 단순화 위해 한 메시지로 통합.
     */
    /** 다듬기 진행 중인 코루틴 — [cancelPolish] 로 취소. (2026-07-08 사장님) */
    private var polishJob: kotlinx.coroutines.Job? = null

    /** 다듬는 중 취소 — 진행 코루틴 취소 + 상태 원복. 본문은 그대로 둠. (2026-07-08 사장님) */
    fun cancelPolish() {
        polishJob?.cancel()
        polishJob = null
        _aiPolishing.value = false
    }

    fun aiPolish(rawBody: String, onPolished: (String) -> Unit) {
        if (rawBody.isBlank()) {
            _toast.value = "다듬을 본문이 비어 있어요"
            return
        }
        if (_aiPolishing.value) return
        // 2026-05-29 킬러콘텐츠 3단계 — picked 가 set 된 상태에서 다듬기 호출 →
        //   send 시 REFINED_THEN_SENT 로 분류. picked 가 null 이면 사장님이 직접 친 거 다듬는 거라 무관.
        if (pickedChoice != null) pickedRefined = true
        _aiPolishing.value = true
        polishJob = viewModelScope.launch {
            // 2026-08-24 사장님: 다듬기 실패 시 '그냥 꺼짐' 신고 → 어떤 실패(예외 포함)든 반드시 안내 뜨고
            //   로딩(_aiPolishing)이 항상 풀리게 try/catch/finally 로 감쌈. (전엔 refine 이 던지면 토스트 없이 로딩만 멈춤)
            try {
                // 2026-05-28 사장님 결정: ✨ 다듬기에도 컨텍스트 전송 → "사장님 톤 + 흐름 맞춤".
                //   - recent_messages: 최근 20건 (AI chips 와 동일 규모)
                //   - owner_tone_samples: 다른 고객들에게 보낸 SMS 50건 (톤 학습 코퍼스)
                //   - customer: 이름 + 메모 (호칭 + 맥락)
                //   서버 endpoint (/api/refine, cowork 작업) 가 Gemini 2.5 Flash 로 처리.
                val history = _messages.value
                    .take(20)
                    .map { sms ->
                        com.detailline.callfollowcrm.ai.HistoryMessage(
                            role = if (sms.sent) "owner" else "customer",
                            body = sms.body,
                            timestampMs = sms.dateMs
                        )
                    }
                    .reversed()
                val tone = runCatching {
                    container.smsRepository.querySentMessages(limit = 50)
                }.getOrDefault(emptyList())
                val c = customer.value
                // 📞 **가장 최근 통화 요약**을 재료로 — 통화로 상담하고 문자는 손으로 치는 사장님이
                //   다듬기를 누르면 통화 내용까지 반영되게. listByCustomer 는 최신순(DESC)이라 첫 번째가 최근. (2026-10-06 사장님)
                val recentCall = c?.id?.let { cid ->
                    runCatching {
                        container.callSummaryRepository.listByCustomer(cid)
                            .firstOrNull()?.summaryText?.takeIf { it.isNotBlank() }
                    }.getOrNull()
                }
                val ctx = com.detailline.callfollowcrm.ai.RefineContext(
                    recentMessages = history,
                    ownerToneSamples = tone,
                    customerName = c?.name,
                    customerMemo = c?.memo?.takeIf { it.isNotBlank() },
                    callSummary = recentCall
                )
                val result = container.refineRepository.refine(rawBody, ctx)
                result.fold(
                    onSuccess = { polished -> onPolished(polished) },
                    onFailure = { e ->
                        // 왜 안 되는지를 말해준다 — "실패" 한 마디면 고장으로 오해한다. (2026-09-18 사장님)
                        _toast.value = when {
                            e is com.detailline.callfollowcrm.ai.RefineQuotaException && e.daily ->
                                "오늘 다듬기를 다 썼어요 — 내일 다시 돼요"
                            e is com.detailline.callfollowcrm.ai.RefineQuotaException ->
                                "다듬기가 잠깐 몰렸어요 — 1분 뒤 다시 해보세요"
                            else ->
                                "AI 서버에 잠깐 연결이 안 돼요 — 인터넷 확인 후 잠시 뒤 다시 해보세요"
                        }
                    }
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e   // 사장님이 취소한 거면 조용히(실패 아님)
            } catch (e: Exception) {
                android.util.Log.e("ChatVM", "aiPolish failed", e)
                _toast.value = "다듬기에 실패했어요 — 잠시 후 다시 해보세요"
            } finally {
                _aiPolishing.value = false   // 성공·실패·예외 어떤 경우든 로딩 항상 해제
            }
        }
    }

    /**
     * ChatScreen 진입 시 한 번 호출. 맥미니 캐시에서 기존 추천 답변 가져옴.
     * SMS 수신 즉시 SmsReceiver 가 prepare 트리거했으면 보통 READY 상태.
     *
     * 2026-05-26 사장님 보고 fix:
     *   사장님이 알림 polling 완료 전에 ChatScreen 진입하면 server cache 가 GENERATING →
     *   기존엔 한 번 fetch 실패 후 끝 → "↻ 눌러서 받기" placeholder.
     *   이제 polling (2초 × 5회 = 10초) 으로 자동 wait → READY 되면 즉시 채움.
     *   사장님이 ↻ 안 눌러도 됨. _suggestionsLoading=true 가 ChatScreen 의 스피너 트리거.
     */
    /** 사용자 여정 이벤트 적재(채팅 화면). 30초 배치로 서버 전송. (2026-06-23 사장님) */
    fun trackJourney(eventName: String, target: String? = null) =
        container.journeyEventRepository.track(eventName, screen = "chat", target = target)

    /** 'AI 답변 준비' 스위치(더보기 → 설정). OFF 면 추천 준비/로딩/마스코트 전부 안 함. (2026-07-16 사장님)
     *   '고객 아님'(협업사장·거래처 등) 번호도 고객상담 추천을 안 만든다. (2026-07-18 사장님) */
    val aiReplyPrepEnabled: Boolean
        get() = container.preferences.aiReplyPrepEnabled && !container.preferences.isNonCustomer(phoneNumber)

    /** 앱 설치 시각. 마지막 문자가 이 시각 **이전**인 대화 = 설치 전부터 폰에 쌓여있던 옛 대화(backlog).
     *   backlog 는 '열어도' AI(추천·요약)를 자동 생성하지 않는다 — 신규 유입 시 옛 문자 대량 AI = 비용 폭탄 방지.
     *   ↻(regenerateSuggestions)·요약 재시도(onRetry) 등 **사장님이 직접 누르는 건 가드 안 함**(원할 때만 생성).
     *   새 문자가 오면 마지막 문자 시각이 설치 이후 → 자동 정상 동작. 기존 사용자는 설치가 오래전이라 무영향.
     *   홈 카드요약 cardSummaryCutoffMs 와 동일 철학. (2026-08-02 사장님: 신규 설치서 옛 대화 열 때마다 자동 요약·추천=비용) */
    private val installTimeMs: Long by lazy {
        // firstInstallTime 조회 실패 시 now 로 fail-closed — 실패해도 옛 대화는 backlog 취급해 자동 AI 스킵(비용 안전). (2026-08-02 비용감사 하드닝)
        runCatching {
            container.appContext.packageManager
                .getPackageInfo(container.appContext.packageName, 0).firstInstallTime
        }.getOrDefault(System.currentTimeMillis())
    }
    private suspend fun isBacklogConversation(): Boolean {
        if (installTimeMs <= 0L) return false
        val suffix = PhoneKey.of(phoneNumber)
        if (suffix.length < 7) return false
        val latest = runCatching { container.cachedMessageRepository.load(suffix, limit = 1) }
            .getOrDefault(emptyList()).firstOrNull()?.dateMs ?: return false
        return latest < installTimeMs
    }

    fun loadSuggestions() = viewModelScope.launch {
        // 'AI 답변 준비' OFF 또는 '고객 아님' 번호 — 추천을 아예 안 만든다. (2026-07-16/18 사장님)
        if (!aiReplyPrepEnabled) {
            _suggestions.value = null
            _suggestionsLoading.value = false
            return@launch
        }
        // 문자함(고객 아님) 대화면 AI 답변 추천을 아예 안 함 — 순수 문자만. (2026-07-12 사장님)
        if (runCatching { container.threadBucketRepository.isGeneral(phoneNumber) }.getOrDefault(false)) {
            _suggestions.value = null
            return@launch
        }
        // 통화로 끝난 대화면 답할 문자가 없음 → 추천 준비 안 함(스피너 X). (2026-06-17 사장님)
        if (lastActivityIsCall.value) return@launch
        // ⚠️ (2026-08-14 사장님) '볼 때만 생성' — 진입 시 자동 생성/폴링 제거.
        //   이번 달 Claude API 비용의 68%(prepare-reply 484콜)가 '문자마다 미리 Sonnet 생성 + 진입 시 stale 재생성'이었음.
        //   이제 여기선 서버 캐시만 한 번 읽어(공짜 GET) 이미 만들어둔 답이 있으면 보여줌. 없으면 사장님이
        //   문자방 '✨ AI 답변 추천받기' 띠를 탭할 때 regenerateSuggestions 로 생성. refreshIfStale(자동)·폴링 제거.
        _suggestionsLoading.value = false
        val cached = container.suggestionRepository.fetch(phoneNumber).getOrNull()
        if (cached?.status == SuggestionStatus.READY && (cached.suggestions?.suggestions?.size ?: 0) > 0) {
            _suggestions.value = cached.suggestions
        }
    }

    /**
     * ChatScreen 진입 시 호출 — 상단 요약 박스 + AI 제안 박스 데이터 ensure.
     * 서버 (RINGGO_SERVER_P0P1P2_UPGRADE.md) 가 구현되어야 실제 결과 옴.
     * 미구현 시 silent — 박스 안 보임. 기존 캐시 있으면 그대로 표시.
     */
    fun loadFullSummary() = viewModelScope.launch(Dispatchers.IO) {
        // 문자함(고객 아님)은 AI 대화요약도 안 만듦. (2026-07-12 사장님)
        if (runCatching { container.threadBucketRepository.isGeneral(phoneNumber) }.getOrDefault(false)) return@launch
        val digits = phoneNumber.filter { it.isDigit() }
        if (digits.length < 7) return@launch
        val suffix = PhoneKey.of(digits)

        val msgs = runCatching { container.cachedMessageRepository.load(suffix, limit = 20) }
            .getOrDefault(emptyList())
        if (msgs.isEmpty()) return@launch
        // 설치 전 옛 대화(backlog: 마지막 문자가 설치 이전)는 요약 자동 생성 X — 신규 유입 시 비용 폭탄 방지.
        //   사장님이 요약 영역을 직접 누르면(onRetry) 그때 생성. (2026-08-02 사장님)
        if (installTimeMs > 0L && msgs.maxOf { it.dateMs } < installTimeMs) return@launch

        _isSummaryRefreshing.value = true
        _summaryFailed.value = false   // 새 시도 시작 — 실패 표시 초기화
        try {
        val latestTs = msgs.maxOf { it.dateMs }
        val c = runCatching { container.customerRepository.findByPhone(phoneNumber) }.getOrNull()
        val tone = runCatching { container.smsRepository.querySentMessages(limit = 50) }.getOrDefault(emptyList())

        // P3 — 다른 시공 일정 (현재 고객 제외, 14일 내). 일정 답변 + AI 제안 근거.
        val otherSchedules = runCatching {
            container.customerRepository.getOtherUpcomingScheduleDates(phoneNumber)
        }.getOrDefault(emptyList())

        val ctx = com.detailline.callfollowcrm.ai.SummaryContext(
            phone = phoneNumber,
            phoneSuffix = suffix,
            customerName = c?.name,
            customerMemo = c?.memo?.takeIf { it.isNotBlank() },
            leadHeat = c?.leadHeat,
            depositPaid = (c?.depositAmount ?: 0L) > 0L,
            scheduledWorkDate = c?.scheduledWorkDate,
            recentMessages = msgs.map { sms ->
                HistoryMessage(
                    role = if (sms.sent) "owner" else "customer",
                    body = sms.body,
                    timestampMs = sms.dateMs
                )
            }.reversed(),
            ownerToneSamples = tone,
            otherUpcomingSchedulesMs = otherSchedules,
            latestMessageTimestampMs = latestTs
        )
        // 결과가 실패면(또는 row 가 끝내 안 써져 aiSummary 가 계속 null 이면) 실패 표시 —
        //   안 그러면 "✨ 대화 요약 작성 중…" shimmer 가 영원히 돈다(추천 영역 _suggestionsFailed 와 동일 처리).
        val summaryResult = runCatching {
            container.conversationAiRepository.ensureFullSummary(ctx).getOrThrow()
        }
        if (summaryResult.isFailure && aiSummary.value == null) {
            _summaryFailed.value = true
        }

        // 갤메시지 식 카테고리 자동 분류 (휴리스틱 1차) — 사장님이 이미 분류한 고객은 보존.
        //   서버 endpoint 정식 도입 전 임시 substring 매칭. 점수 0 이면 미분류 유지.
        //   ⚠️ categoryManualAt != null = 사장님이 **직접 고른** 분류(미분류 포함) → 절대 안 덮는다.
        //      (이거 없으면 「미분류」로 바꿔도 categoryId==null 이라 여기서 '택배' 키워드에 재매칭돼 되돌아갔다. DB v79)
        if (c != null && c.categoryId == null && c.categoryManualAt == null) {
            val cats = runCatching {
                container.categoryRepository.observeAll().first()
            }.getOrDefault(emptyList())
            if (cats.isNotEmpty()) {
                // 2026-06-07 사장님 통점: "신규 고객이 '일당'으로 분류됨".
                //   원인 = 사장님 발신 서명("직영팀만 시공 (외주/일당 절대 X)")까지 분류 본문에 들어가 "일당" 카테고리에 매칭.
                //   해결: 분류는 고객이 보낸 말(수신, !sent)만 본다. 사장님 보낸 정형문구/서명은 분류 신호에서 제외.
                val text = msgs.filter { !it.sent }.joinToString(" ") { it.body }
                // 2026-06-07 사장님 통점: "상담만 해도 시공대기로 분류됨".
                //   원인 = 키워드 분류기가 "시공 대기" 를 ["시공","대기"] 로 쪼개 → 상담문 "시공 문의…" 의 "시공" 에 매칭.
                //   해결: 상태 카테고리("시공 대기"/"시공 완료")는 키워드 분류 대상에서 제외(이건 날짜·입금으로만 자동).
                val systemNames = setOf(
                    com.detailline.callfollowcrm.data.local.seed.DefaultCategories.NAME_PENDING_WORK,
                    com.detailline.callfollowcrm.data.local.seed.DefaultCategories.NAME_DONE_WORK
                )
                val matched = com.detailline.callfollowcrm.category.CategoryAutoClassifier
                    .classify(text, cats.filter { it.name !in systemNames })
                if (matched != null) {
                    runCatching {
                        container.categoryRepository.assignCustomer(c.id, matched.id)
                    }
                }
            }
        }
        } finally {
            _isSummaryRefreshing.value = false
        }
    }

    /**
     * ↻ 재생성. 사장님이 명시적으로 누름.
     * 흐름: PrepareContext 구성 → POST /prepare-reply → 2초 간격 폴링 (최대 10초) → READY 면 표시.
     * 컨텍스트 구성은 SmsReceiver 와 같은 로직 (최근 20건 + customer hint).
     */
    /**
     * @return **시작했으면 true.** 안 시작했으면 false — 부르는 쪽이 "만드는 중" 같은 말을 하면 안 된다.
     *   (2026-09-20 사장님 "다른 대답을 하는 느낌": 꺼져 있는데 "만드는 중" 토스트가 같이 떴다)
     */
    fun regenerateSuggestions(auto: Boolean = false): Boolean {
        // 'AI 답변 준비' OFF 또는 '고객 아님' 번호 — 자동 재생성(stale)·↻ 모두 안 함. (2026-07-16/18 사장님)
        if (!aiReplyPrepEnabled) {
            _suggestionsLoading.value = false
            if (!auto) _toast.value = if (container.preferences.isNonCustomer(phoneNumber))
                "'고객 아님'으로 표시된 번호예요 — 추천은 안 만들어요"
            else "AI 답변 준비를 꺼두셨어요 — 더보기 → 설정에서 켤 수 있어요"
            return false
        }
        // 통화로 끝난 대화 — 답할 문자가 없으니 준비하지 않고 안내만. (2026-06-17 사장님)
        if (lastActivityIsCall.value) {
            if (!auto) _toast.value = "통화로 끝난 대화예요 — 고객이 문자를 보내면 추천 답변을 준비할게요"
            return false
        }
        val latestReceived = _messages.value.firstOrNull { !it.sent } ?: run {
            if (!auto) _toast.value = "고객 마지막 문자가 없어요"
            return false
        }
        if (_suggestionsLoading.value) return true   // 이미 만드는 중 — "만드는 중" 은 참이다
        _suggestionsLoading.value = true
        _suggestionsFailed.value = false   // 새 시도 시작 — 실패 표시 초기화
        // 🔴 화면을 나가도 **만들던 건 끝까지 만든다.** (2026-09-18 사장님:
        //   "추천답변 클릭하고 너무 기다려야해서 뒤로가기 누르고 다른 고객 상대하다가
        //    다시 들어가서 완료됐나 봤는데 취소가 된거같더라고.. 토큰만 날린느낌인데")
        //   전엔 viewModelScope 라 대화방을 나가는 순간 취소됐다. 서버는 이미 돈을 들여 만들기
        //   시작했는데 앱이 연결을 끊어 **결과를 버리는** 셈이었다.
        //   앱 전체 수명 스코프로 돌리면, 나갔다 들어와도 서버 캐시에서 완성된 답이 바로 뜬다
        //   (진입 시 fetch 가 READY 면 그대로 보여줌 — :1407 참고).
        //   사장님이 직접 [✕ 중지] 를 누르면 그때는 cancelSuggestions 가 취소한다.
        val liveScope = (container.appContext.applicationContext
            as? com.detailline.callfollowcrm.CallFollowCrmApplication)?.applicationScope ?: viewModelScope
        suggestionJob = liveScope.launch {
            try {
                val history = _messages.value
                    .take(20)
                    .map { sms ->
                        HistoryMessage(
                            role = if (sms.sent) "owner" else "customer",
                            body = sms.body,
                            timestampMs = sms.dateMs
                        )
                    }
                    .reversed()
                val c = customer.value
                val hint = c?.let {
                    CustomerHint(
                        name = it.name,
                        memo = it.memo.takeIf { m -> m.isNotBlank() },
                        leadHeat = it.leadHeat,
                        depositPaid = (it.depositAmount ?: 0L) > 0L,
                        scheduledWorkDateMs = it.scheduledWorkDate
                    )
                }
                val ownerToneSamples = withContext(Dispatchers.IO) {
                    runCatching {
                        container.smsRepository.querySentMessages(limit = 50)
                    }.getOrDefault(emptyList())
                }
                // P3 — 다른 시공 일정. 일정 질문 답변 근거.
                val otherSchedules = withContext(Dispatchers.IO) {
                    runCatching {
                        container.customerRepository.getOtherUpcomingScheduleDates(phoneNumber)
                    }.getOrDefault(emptyList())
                }
                // 2026-05-30 사장님 #2 통점 fix: 마지막 사장님 발신 이후 모든 고객 메시지 묶음.
                //   regenerate 케이스라 newIncomingBody = null (history 가 이미 모두 포함).
                val mergedLatest = com.detailline.callfollowcrm.ai.PrepareContextHelpers
                    .joinCustomerStreakAfterLastOwner(history, newIncomingBody = null)
                val ctx = PrepareContext(
                    phone = phoneNumber,
                    latestMessage = mergedLatest.ifBlank { latestReceived.body },
                    latestMessageReceivedAtMs = latestReceived.dateMs,
                    recentHistory = history,
                    customer = hint,
                    ownerToneSamples = ownerToneSamples,
                    otherUpcomingSchedulesMs = otherSchedules,
                    deviceId = container.preferences.deviceId,
                    ownerTrade = container.preferences.ownerTrades.firstOrNull(),
                    priceList = withContext(Dispatchers.IO) {
                        runCatching { container.pricingItemRepository.priceListText() }.getOrDefault("")
                    }.takeIf { it.isNotBlank() },
                    principles = withContext(Dispatchers.IO) {
                        runCatching { container.principleRepository.enabledTexts() }.getOrDefault(emptyList())
                    }.takeIf { it.isNotEmpty() }
                )
                // 새로고침은 손해 X (2026-06-29 사장님): 기존에 잘 나온 답변은 절대 안 지움.
                //   실패/시간초과여도 기존 답변 유지 → 실패 플래그/에러토스트는 "보여줄 게 아무것도 없을 때"만.
                val hadSuggestions = _suggestions.value?.suggestions?.isNotEmpty() == true

                val prep = container.suggestionRepository.requestPrepare(ctx)
                if (prep.isFailure) {
                    if (hadSuggestions) {
                        // 기존 답변 그대로 두고 조용히 안내만 (수동일 때만). 실패 플래그 X = 칩 안 흐려지고 에러 안 뜸.
                        if (!auto) _toast.value = "연결이 잠깐 안 돼요 — 기존 답변은 그대로 둘게요"
                    } else {
                        _suggestionsFailed.value = true   // 보여줄 게 없을 때만 "못 만들었어요"
                        if (!auto) _toast.value = "AI 서버에 잠깐 연결이 안 돼요 — 인터넷 확인 후 잠시 뒤 다시 해보세요"
                    }
                    return@launch
                }
                // 2초 간격 폴링 — 최대 10회 (20초). LLM(gemini/sonnet) 생성이 10초 넘기 쉬워 창을 넓힘. (2026-06-29)
                repeat(10) {
                    delay(2_000)
                    val fetch = container.suggestionRepository.fetch(phoneNumber).getOrNull()
                    if (fetch?.status == SuggestionStatus.READY && fetch.suggestions != null) {
                        _suggestions.value = fetch.suggestions   // 준비되면 살짝 바꿔치기
                        _suggestionsFailed.value = false
                        return@launch
                    }
                }
                // 시간 초과: 기존 답변 있으면 그대로 유지(무서운 에러 X), 없을 때만 실패 표시.
                if (hadSuggestions) {
                    if (!auto) _toast.value = "아직 만드는 중이에요 — 기존 답변은 그대로 둘게요. 잠시 후 ↻ 다시"
                } else {
                    _suggestionsFailed.value = true
                    if (!auto) _toast.value = "추천 답변 생성 시간 초과"
                }
            } finally {
                _suggestionsLoading.value = false
            }
        }
        return true
    }

    /**
     * 견적 작성/공유 시점 기록 (2026-06-01) — 견적 회신 리마인드의 기준 시각.
     *   Customer 보장 후 MessageHistory 에 ESTIMATE_SENT 마커. 발송 여부와 무관(준비=강한 의도).
     */
    // 🤫 **조용해도 되는 이유**: 이건 사장님이 적은 게 아니라 **앱이 남기는 이력 표시**다.
    //   실패해도 문자 발송·견적 자체엔 영향이 없고, 사장님이 다시 할 일도 없다.
    //   (2026-10-02 조용한 저장 13곳을 하나씩 본 결과 — 그대로 둠)
    fun recordEstimateSent(body: String) = viewModelScope.launch {
        // save-silent-ok: **보냈다는 이력**만 남긴다. 원본 문자는 문자함에 이미 있고 발송엔 영향 없다.
        val cid = ensureCustomerId()
        withContext(Dispatchers.IO + NonCancellable) {
            runCatching { container.messageHistoryRepository.recordEstimateSent(phoneNumber, cid, body) }
        }
    }

    suspend fun ensureCustomerId(): Long {
        customer.value?.let { return it.id }
        val c = withContext(Dispatchers.IO + NonCancellable) {
            container.customerRepository.upsertByPhone(phoneNumber = phoneNumber)
        }
        _customerId.value = c.id
        return c.id
    }

    /**
     * 시공접수서 링크 발급 (맥미니 §19). 성공 시 SMS 본문(안내 + URL) 반환, 실패 시 null.
     *   자동발송 X — 호출부가 composer 에 prefill → 사장님이 ▶ 직접 발송.
     */
    suspend fun issueIntakeForm(): String? {
        val name = customer.value?.name?.takeIf { it.isNotBlank() }
        val issued = container.intakeFormRepository.issue(
            phone = phoneNumber,
            customerName = name
        ).getOrNull() ?: return null
        return "아래 링크에서 주소·시공 범위를 확인 부탁드려요 😊\n${issued.url}"
    }

    // ⏳ 접수서 발급 진행 중 — 버튼 잠금 + "보내는 중…". 서버 왕복이라 연타로 두 번 발급되는 걸 막는다. (2026-10-26 기본 UX)
    private val _issuingIntake = MutableStateFlow(false)
    val issuingIntake: StateFlow<Boolean> = _issuingIntake

    /**
     * 시공접수서 발급 v2 (맥미니 §19.2, 2026-06-03) — 견적 시트 [시공접수서 링크 보내기].
     *   견적 데이터 + 사업자정보(AppPreferences) → POST /api/quote/issue → smsDraft 반환.
     *   자동발송 X — 호출부가 composer 에 prefill → 사장님이 ▶.
     */
    fun issueQuoteIntake(
        items: List<com.detailline.callfollowcrm.ai.IntakeFormRepository.QuoteIssueItem>,
        total: Int, workYear: Int, workMonth: Int, workDay: Int, workDays: Int,
        depositMode: String, depositValue: Int,
        ownerMemo: String,
        vatIncluded: Boolean,
        onResult: (Result<Pair<String, Boolean>>) -> Unit   // (smsDraft, reused=기존 링크 갱신)
    ) = viewModelScope.launch {
        if (_issuingIntake.value) return@launch   // 이미 발급 중이면 무시 — 연타 막기
        _issuingIntake.value = true
        try {
        val prefs = container.preferences
        // 이름 없으면 전화번호 대신 "고객" — 안 그러면 서버 인사말이 "안녕하세요 01012345678님…"이 되고
        //   앱이 그 번호를 링크(파란 밑줄)로 잡아 문장과 뭉개짐(사장님 지적 2026-08-14). D-1 알림 관례(renderReminderBody)와 통일.
        val name = customer.value?.name?.takeIf { it.isNotBlank() } ?: "고객"
        // 서버 /api/quote/issue 계약: depositValue 는 fixed=원, ratio=%. 앱 depVal 은 만원 단위라
        //   fixed 는 원으로 환산해 보낸다. 안 하면 서버가 계약금 10(만원)을 '10원'으로 렌더 → 고객 접수서 오표기. (2026-07-04 사장님 보고)
        val depositValueForServer = if (depositMode == "fixed") depositValue * 10000 else depositValue
        val res = container.intakeFormRepository.issueQuote(
            customerName = name, customerPhone = phoneNumber,
            items = items, total = total,
            workYear = workYear, workMonth = workMonth, workDay = workDay, workDays = workDays,
            depositMode = depositMode, depositValue = depositValueForServer,
            bizName = prefs.bizName, bizOwner = prefs.bizOwner, bizNo = prefs.bizNo,
            bizAddr = prefs.bizAddr, bizPhone = prefs.displayPhone, bizSeal = prefs.bizSeal,   // 접수서 표시=대표번호 (2026-07-04)
            bizValidDays = prefs.bizQuoteValidDays,
            devicePhone = prefs.bizPhone, deviceId = prefs.deviceId,
            ownerMemo = ownerMemo, vatIncluded = vatIncluded
        )
        // 발행 이력 — 접수서 링크 발급 성공 시 스냅샷 저장(고객상세 발행 이력 + 채팅 카드). (2026-07-07 사장님)
        res.onSuccess { issued ->
            val workMs = workDateMsOf(workYear, workMonth, workDay)
            val docLines = items.map { it ->
                val amt = it.price.toLong() * 10_000L * (it.area?.toLong() ?: 1L)
                val spec = if (it.unit == "pyeong") "${it.price}만원/평 × ${(it.area ?: 0.0).toInt()}평" else "1식"
                QuoteLine(it.name, spec, amt)
            }
            val docJson = QuoteDocData(
                docLines, total.toLong() * 10_000L, depositMode, depositValue,
                vatIncluded = vatIncluded, workDateMs = workMs, recipient = name,
                memo = ownerMemo.ifBlank { null },
                // 발행 당시 이름표·날짜 얼림 — url 없을 때 QuoteDocScreen 폴백 재열람도 그때 그대로. (2026-10-31 사장님 §12-K)
                biz = QuoteBiz(
                    name = prefs.bizName.ifBlank { "상호 미설정" },
                    owner = prefs.bizOwner, no = prefs.bizNo, addr = prefs.bizAddr,
                    phone = prefs.displayPhone, validDays = prefs.bizQuoteValidDays.takeIf { it > 0 } ?: 14
                ),
                issuedDateMs = System.currentTimeMillis()
            ).toIssuedJson()
            recordIssued(
                kind = "intake", recipient = name, totalWon = total.toLong() * 10_000L,
                workDateMs = workMs,
                itemsText = items.joinToString(", ") { it.name }.takeIf { s -> s.isNotBlank() },
                memo = ownerMemo.ifBlank { null }, docJson = docJson, url = issued.url, token = issued.token
            )
        }
        onResult(res.map { it.smsDraft.ifBlank { "시공접수서 링크를 보냈어요." } to it.reused })
        } finally { _issuingIntake.value = false }
    }

    // 🤫 **조용해도 되는 이유**: 발행 '이력' 스냅샷이다. 실패해도 **보낸 견적서는 그대로**고,
    //   다시 열람만 안 될 뿐이라 사장님이 손쓸 게 없다. (2026-10-02 하나씩 본 결과 — 그대로 둠)
    /** 발행 이력 — 견적서(직인 이미지) 보낼 때 스냅샷 저장. QuoteDocScreen 재열람용 docJson 포함. (2026-07-07 사장님) */
    fun recordIssuedQuote(data: QuoteDocData) = viewModelScope.launch {
        // save-silent-ok: **발행 스냅샷** 이력. 발행 문서는 서버에도 있고 발송엔 영향 없다(주석대로).
        recordIssued(
            kind = "quote", recipient = data.recipient, totalWon = data.totalWon,
            workDateMs = data.workDateMs,
            itemsText = data.lines.joinToString(", ") { it.name }.takeIf { s -> s.isNotBlank() },
            memo = data.memo, docJson = data.toIssuedJson(), url = null, token = null
        )
    }

    /** 발행 스냅샷 1건 저장 — customerId(ensure)+끝8자리. 실패해도 조용히(발송엔 영향 X). */
    private suspend fun recordIssued(
        kind: String, recipient: String?, totalWon: Long, workDateMs: Long?,
        itemsText: String?, memo: String?, docJson: String, url: String?, token: String?
    ) {
        val cid = runCatching { ensureCustomerId() }.getOrNull()
        val suffix = PhoneKey.of(phoneNumber)
        runCatching {
            // "수정"은 서버가 같은 링크(token)를 재사용 → 카드도 새로 만들지 말고 기존 카드를 갱신해야 함.
            //   같은 token 카드가 있으면 그 id 재사용(REPLACE=갱신) + 중복(2개 이상)은 정리 → 카드 하나로 유지. (2026-07-13 사장님)
            val existing = token?.takeIf { it.isNotBlank() }
                ?.let { runCatching { container.issuedDocRepository.findAllByToken(it) }.getOrNull() }
                .orEmpty()
            val keepId = existing.firstOrNull()?.id ?: 0L
            container.issuedDocRepository.record(
                com.detailline.callfollowcrm.data.local.entity.IssuedDocEntity(
                    id = keepId,
                    phoneSuffix = suffix, customerId = cid, kind = kind, recipient = recipient,
                    totalWon = totalWon, workDateMs = workDateMs, itemsText = itemsText, memo = memo,
                    docJson = docJson, url = url, token = token, issuedAtMs = System.currentTimeMillis()
                )
            )
            // 예전에 중복 발행돼 쌓인 같은 링크 카드들 정리(맨 앞 1개만 남김).
            existing.drop(1).forEach { runCatching { container.issuedDocRepository.delete(it.id) } }
        }
    }

    private fun workDateMsOf(y: Int, mo: Int, d: Int): Long? =
        if (y > 0 && mo in 1..12 && d in 1..31)
            java.util.Calendar.getInstance().apply { clear(); set(y, mo - 1, d, 12, 0, 0) }.timeInMillis
        else null

    /**
     * AI 제안 박스의 [시공일 등록] 액션 (action_type=register_schedule) hookup.
     * Customer 없으면 upsert 후 등록. 다음 캐시 갱신 때 nextActionJson 도 다음 단계로 자동 전환됨.
     */
    fun setScheduledWorkDate(timestampMs: Long) = viewModelScope.launch {
        val id = ensureCustomerId()
        // 💾 **안 됐는데 「등록했어요」라고 말하면 안 된다.** (2026-10-02)
        //   전얻 저장이 실패해도 아래 말이 그대로 떴다 —
        //   사장님은 일정이 잡힌 줄 알고 그날 다른 일을 받는다.
        val saved = withContext(Dispatchers.IO + NonCancellable) {
            SaveGuard.run("시공일", _toast) {
                container.customerRepository.updateScheduledWorkDate(id, timestampMs)
                // 일정 탭·달력은 jobs 를 본다 — 같이 밀어넣어야 화면에 반영된다. (2026-09-15 사장님)
                container.jobRepository.syncRepresentativeFromCustomer(id, System.currentTimeMillis())
            } != null
        }
        if (!saved) return@launch
        // 캘린더 등록 KPI — 채팅 AI제안 [시공일 등록]도 한 건으로 집계. (2026-06-25 cowork 요청)
        container.journeyEventRepository.track(
            "schedule_create", screen = "chat", target = "…" + phoneNumber.filter { it.isDigit() }.takeLast(4)
        )
        _toast.value = "시공일을 등록했어요"
    }

    /**
     * 문자에서 감지한 주소를 **지도에서 찾아본다.** (2026-09-16 사장님)
     *   못 찾으면 null — 실패가 아니라 "지도가 모른다"일 뿐이다. 문자에 적힌 그대로 등록하면 된다.
     *   등록 확인창이 열릴 때 1회만 부른다(사장님이 탭했을 때만 = 비용·트래픽 최소).
     */
    // 🤫 **조용해도 되는 이유**: 주소를 **찾아보는**(읽기) 일이다. 못 찾으면 화면이 그대로여서
    //   사장님이 직접 적으면 된다 — 저장이 사라지는 게 아니다. (2026-10-02 하나씩 본 결과)
    suspend fun lookupAddress(
        detected: String, contextBody: String?
    ): com.detailline.callfollowcrm.ai.AddressResolveRepository.Resolved? {
        // save-silent-ok: 주소를 **지도에서 조회**만 한다(사장님 입력 아님). 실패=null → 조회 실패일 뿐.
        val parts = com.detailline.callfollowcrm.util.AddressExtractor.splitDongHo(detected)
        // 동·호수를 뗀 앞부분이 지도 검색에 더 잘 맞는다("래미안 101동 1502호" 보다 "천호동 래미안").
        val candidates = listOfNotNull(parts.base.takeIf { it.isNotBlank() }, detected)
        return runCatching {
            container.addressResolveRepository.resolve(candidates, contextBody)
        }.getOrNull()
    }

    /**
     * 문자 속 주소 링크 → **사장님이 확인한 뒤** 현장 주소로 등록. (2026-09-16 사장님)
     *   ⚠️ 자동 저장 아님. 확인창에서 [이 주소로 등록]을 눌러야만 여기 온다.
     *      (예전엔 감지되면 확인 없이 저장되고 협업 사장에게까지 전파됐다 — 그걸 없앴다)
     */
    fun setSiteAddress(address: String) = viewModelScope.launch {
        val clean = address.trim()
        if (clean.isBlank()) return@launch
        val id = ensureCustomerId()
        withContext(Dispatchers.IO + NonCancellable) {
            SaveGuard.run("현장 주소", _toast) { container.customerRepository.updateAddress(id, clean) }
        }
        _toast.value = "현장 주소를 등록했어요"
    }

    /** 문자 속 날짜 링크 → A/S 예약일 등록(하루). Customer 없으면 upsert 후. (2026-08-04 사장님) */
    fun setAsScheduleDate(timestampMs: Long) = viewModelScope.launch {
        val id = ensureCustomerId()
        withContext(Dispatchers.IO + NonCancellable) {
            SaveGuard.run("A/S 일정", _toast) {
                container.customerRepository.updateAsSchedule(id, timestampMs, 1)
            }
        }
        _toast.value = "A/S 예약일을 등록했어요"
    }

    /** 시공 시간(자정부터 분, null=미정) 설정 — 시공일 등록 후 시간 칩에서 호출. (2026-06-23 사장님) */
    fun setScheduledWorkMinutes(minutes: Int?) = viewModelScope.launch {
        val id = ensureCustomerId()
        withContext(Dispatchers.IO + NonCancellable) {
            SaveGuard.run("시공 시각", _toast) {
                container.customerRepository.updateScheduledWorkMinutes(id, minutes)
                container.jobRepository.syncRepresentativeFromCustomer(id, System.currentTimeMillis())
            }
        }
    }

    /** 시공 시간 + 기간(며칠) 동시 설정 — 시공일 등록 후 시간·기간 칩에서 호출. DB v24. (2026-08-01 사장님) */
    fun setScheduledWorkTiming(minutes: Int?, days: Int) = viewModelScope.launch {
        val id = ensureCustomerId()
        withContext(Dispatchers.IO + NonCancellable) {
            SaveGuard.run("시공 시간·기간", _toast) {
                container.customerRepository.updateScheduledWorkTiming(id, minutes, days)
                container.jobRepository.syncRepresentativeFromCustomer(id, System.currentTimeMillis())
            }
        }
    }

    /**
     * 2026-05-29 킬러콘텐츠 3단계 — 화면 떠날 때 DISMISSED 시그널.
     *
     * pickedChoice 있고 사장님이 send 안 하고 떠남 → 그 답변 가치 없다고 판단했다는 시그널.
     * viewModelScope 가 cancel 된 시점이라 applicationScope 로 비동기 박기.
     */
    override fun onCleared() {
        super.onCleared()
        val picked = pickedChoice
        if (picked != null && !pickedActioned) {
            val sugs = pickedSuggestionsSnapshot ?: _suggestions.value
            val phoneSuffix = PhoneKey.of(phoneNumber)
            val event = com.detailline.callfollowcrm.data.local.entity.SuggestionEventEntity(
                phoneSuffix = phoneSuffix,
                scenario = sugs?.scenario,
                scenarioConfidence = sugs?.scenarioConfidence,
                intentKey = picked.intentKey,
                intentLabel = picked.label,
                suggestionText = picked.text,
                action = com.detailline.callfollowcrm.data.local.entity.SuggestionEventAction.DISMISSED,
                finalSentText = null,
                editDistance = null,
                createdAtMs = System.currentTimeMillis()
            )
            container.applicationScope.launch {
                runCatching { container.suggestionEventRepository.record(event) }
            }
        }
    }

    companion object {
        /**
         * 2026-08-08 사장님 지시 — '💡 막내가 하나 배웠어요'(원칙 발견) 카드 비활성화.
         *   이유: 쓸모없음(⭕/❌ 숙제만 늘고, 확인해도 답변이 나아지는 게 눈에 안 보임) + 서버 /infer-principle 미완성.
         *   되살리려면 이 값을 true 로. (카드 UI·accept/reject 로직은 dead code 로 보존 — principleDiscovery 가 항상 null 이라 안 뜸.)
         */
        private val PRINCIPLE_DISCOVERY_ENABLED = false
        /** 원칙 추론 게이트 — 추천 확신(scenario_confidence)이 이 이상일 때만. 사례 적으면 자연히 안 물음. */
        private const val PRINCIPLE_MIN_CONFIDENCE = 0.6
        /** 추천과 사장님 답의 편집거리가 이 미만이면 "거의 같음"으로 보고 안 물음. */
        private const val PRINCIPLE_MIN_EDIT_DISTANCE = 12
        /** 하루 최대 원칙 묻기 횟수 — 귀찮게 안 하기. */
        private const val PRINCIPLE_MAX_PER_DAY = 2

        /**
         * 화면 대기 중 재조회(fullScan=false)의 MMS 얕은 스캔 상한. 방금 보낸/받은 MMS 는 전역에서도
         *   최근이라 이 안에 들어옴. 전체 2000 스캔(행마다 주소조회)을 피해 즉시 표시. (2026-07-02 사장님)
         */
        private const val RECENT_MMS_SCAN_LIMIT = 80
    }
}

/** (Phase 2) 발견 카드 상태. resolved=null 이면 질문 중, 아니면 결과 메시지 잠깐 보여준 뒤 자동 해제. */
data class PrincipleDiscovery(
    val principle: String,
    val question: String? = null,
    val resolved: PrincipleResolved? = null
)

enum class PrincipleResolved { OK, NO, LATER }
