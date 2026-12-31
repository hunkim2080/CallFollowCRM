package com.detailline.callfollowcrm.service

import android.content.BroadcastReceiver
import android.content.BroadcastReceiver.PendingResult
import android.content.Context
import android.content.Intent
import android.telephony.TelephonyManager
import android.util.Log
import com.detailline.callfollowcrm.util.LogRedact
import com.detailline.callfollowcrm.CallFollowCrmApplication
import com.detailline.callfollowcrm.domain.model.CallType
import com.detailline.callfollowcrm.util.CallLogHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 통화 상태 변경 BroadcastReceiver.
 *
 * 동작 정책:
 *  - OFFHOOK(통화 중) → IDLE(종료) 전이를 통화 종료로 본다.
 *  - IDLE 직후 CallLog 가 비어있을 수 있어 1초 ~ 1.5초 정도 약하게 지연 후 조회한다.
 *  - 권한이 없거나 row 가 없으면 phoneNumber=null 알림으로 fallback (수동 입력).
 *
 * Android 버전 제약 (주석):
 *  - Android 10+ 부터 EXTRA_INCOMING_NUMBER 는 일반 앱에 차단됨 → 우리는 CallLog 만 사용.
 *  - Android 11+ 패키지 가시성 정책으로 일부 OEM은 PHONE_STATE 브로드캐스트 신호가 늦거나 누락.
 *  - 일부 OEM(샤오미/오포 등)은 백그라운드 자동시작 허용이 꺼져 있으면 정적 receiver 가 호출되지 않는다.
 *    → 그 경우 사용자에게 "자동시작 허용" 또는 "배터리 최적화 제외" 안내가 필요. (Settings 화면에 표기)
 */
class CallStateReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
        val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE) ?: return

        val prev = lastState
        lastState = state

        // 전화 오는 순간 "상대 정보 카드" 오버레이 (2026-07-01 사장님) —
        //   RINGING 진입 시 EXTRA_INCOMING_NUMBER 로 카드 표시(READ_CALL_LOG 있어야 번호 옴).
        //   응답(OFFHOOK)/종료(IDLE) 시 카드 제거. 권한·토글 없으면 onRinging 이 조용히 무시.
        when (state) {
            TelephonyManager.EXTRA_STATE_RINGING -> {
                val incoming = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER)
                IncomingCallOverlay.onRinging(context, incoming)
            }
            // 받았다고 내리지 않는다 — 통화하면서 주소·잔금을 봐야 한다. (2026-09-17 사장님)
            TelephonyManager.EXTRA_STATE_OFFHOOK -> {
                // ☎️ **내가 건 전화에도 같은 카드.** (2026-09-30 사장님)
                //   "전화를 걸어도 이게 똑같이 떴으면 좋겠어… 내가 전화하면서도 메모나 일정 같은 걸 볼 수 있잖아"
                //
                //   받는 전화는 **벨(RINGING)** 에 번호가 실려 온다. 그런데 **거는 전화엔 벨이 없다** —
                //   안드로이드는 「통화 중」이라고만 알려주고 번호는 안 준다(Android 10 부터 막힘).
                //   그래서 **앱에서 다이얼러를 열 때 적어둔 번호**([PhoneDialer])를 쓴다.
                //
                //   ⚠️ 벨을 거쳐 온 것(= 받은 전화)은 이미 카드가 떠 있다. 덮어쓰지 않는다.
                if (prev != TelephonyManager.EXTRA_STATE_RINGING) {
                    com.detailline.callfollowcrm.util.PhoneDialer.take()?.let { dialed ->
                        IncomingCallOverlay.onRinging(context, dialed)
                    }
                }
                IncomingCallOverlay.onAnswered(context)
            }
            TelephonyManager.EXTRA_STATE_IDLE -> {
                // 안 쓴 기억은 버린다 — 다이얼러만 열고 안 걸었을 수도 있다.
                com.detailline.callfollowcrm.util.PhoneDialer.clear()
                IncomingCallOverlay.onCallGone(context)
            }
        }

        // 통화 종료 시점 판정:
        //  - OFFHOOK → IDLE: 일반 통화 종료 (수신 응답 후 끊음, 발신 후 끊음)
        //  - RINGING → IDLE: 부재중 (응답 안 함). 이 경우 CallLog type 이 MISSED 로 남는다.
        //    응답을 매우 빨리 해서 OFFHOOK 전이를 놓친 경우도 RINGING → IDLE 로 보이지만,
        //    CallLog 의 type 을 신뢰해서 INCOMING 으로 처리하면 됨.
        val callEnded = state == TelephonyManager.EXTRA_STATE_IDLE &&
            (prev == TelephonyManager.EXTRA_STATE_OFFHOOK || prev == TelephonyManager.EXTRA_STATE_RINGING)
        if (callEnded) {
            val app = context.applicationContext as? CallFollowCrmApplication ?: return

            // 통화 자동 요약 (2026-06-14 사장님) — 통화 끝나면 에이닷 폴더(녹음/텍스트) 스캔해 자동 요약.
            //   에이닷이 파일 쓰는 데 시간이 걸려 ~15초 지연 후 워커 실행. prefs OFF/폴더 미연결이면 워커가 no-op.
            //   REPLACE: 연달아 통화하면 마지막 통화 기준 15초 뒤 한 번만 스캔(폴더 전체를 훑어 다 챙김).
            // 토글은 켜져 있는데 **동의만 안 된** 상태면 조용히 멈추지 말고 알린다. (2026-09-17)
            //   자동으로 켜면 정책 위반(동의 전 수집 금지)이라 알리기만 한다. 하루 한 번.
            val prefs0 = app.container.preferences
            if (prefs0.autoSummaryEnabled && !prefs0.callSummaryConsented) {
                val now0 = System.currentTimeMillis()
                if (now0 - prefs0.callSummaryConsentPromptedAt > 24L * 60 * 60 * 1000) {
                    prefs0.callSummaryConsentPromptedAt = now0
                    runCatching { NotificationHelper.showCallSummaryConsentNeeded(context) }
                }
            }
            if (app.container.preferences.callSummaryAllowed) {
                runCatching {
                    val req = androidx.work.OneTimeWorkRequestBuilder<CallSummaryScanWorker>()
                        .setInitialDelay(15, java.util.concurrent.TimeUnit.SECONDS)
                        .setConstraints(
                            androidx.work.Constraints.Builder()
                                .setRequiredNetworkType(androidx.work.NetworkType.CONNECTED)
                                .build()
                        )
                        .build()
                    androidx.work.WorkManager.getInstance(context).enqueueUniqueWork(
                        CallSummaryScanWorker.UNIQUE_WORK,
                        androidx.work.ExistingWorkPolicy.REPLACE,
                        req
                    )
                }
            }

            // Kotlin은 슈퍼클래스의 nested type을 unqualified로 해석하지 않으므로 BroadcastReceiver.PendingResult 로 명시한다.
            val pendingResult: BroadcastReceiver.PendingResult? = try { goAsync() } catch (_: Throwable) { null }

            scope.launch {
                try {
                    // 일부 기기에서 CallLog row가 비동기로 작성되므로 짧게 대기.
                    delay(1500)
                    val recent = CallLogHelper.queryLatest(context)
                    val newRecordId: Long = if (recent != null) {
                        app.container.callRecordRepository.create(
                            phoneNumber = recent.phoneNumber.ifBlank { "(번호없음)" },
                            callType = recent.type,
                            duration = recent.duration,
                            startedAt = recent.date,
                            endedAt = System.currentTimeMillis()
                        )
                    } else {
                        // 권한 없거나 못 가져왔을 때도 끊김 자체는 기록한다.
                        app.container.callRecordRepository.create(
                            phoneNumber = "(번호없음)",
                            callType = CallType.UNKNOWN,
                            duration = 0,
                            startedAt = null,
                            endedAt = System.currentTimeMillis()
                        )
                    }
                    // 정책 (2026-06-03, ⓑ — 사장님 결정):
                    //  - 부재중: "첫 통화"가 아니어도, 이 번호로 최근 24h 내 보낸 문자가 없으면 자동발송 경로.
                    //    (기존 "callCount==1 첫 통화만" → 단골/재문의 고객은 영영 자동발송 안 되던 문제 수정.)
                    //    24h 내 발송 이력(자동/수동) 있으면 = 이미 응대 중/직전 자동발송 → 조용한 알림(스팸 방지).
                    //  - 수신(응답): 기존대로 첫 통화만 카드(반복은 조용히).
                    val phone = recent?.phoneNumber
                    val phoneOk = phone != null && phone.isNotBlank() && phone != "(번호없음)"
                    if (phoneOk) {
                        // 2026-06-16 사장님: 통화 끝 후속 카드/"RING-GO 캐치!" 알림 제거.
                        //   답한 통화(수신·발신 5초+)는 통화요약 워커(위)만 돌고 별도 UI 없음.
                        //   첫 부재중/미응대만 자동문자 경로, 재통화는 조용한 알림.
                        val answered = (recent?.type == CallType.INCOMING || recent?.type == CallType.OUTGOING) &&
                            (recent?.duration ?: 0L) >= 5L
                        Log.i("PostCall", "call end phone=${LogRedact.phone(phone)} type=${recent?.type} dur=${recent?.duration} answered=$answered")
                        if (!answered) {
                            val isMissedType = recent?.type == CallType.MISSED
                            if (isMissedType) {
                                val lastSent = app.container.messageHistoryRepository.lastSentAtForPhone(phone!!)
                                val withinCooldown = lastSent != null &&
                                    (System.currentTimeMillis() - lastSent) < AUTO_REPLY_COOLDOWN_MS
                                // ⑥ 이 번호에 자동 안내(명함)가 이미 나간 적 있나 — 평생 1회. (2026-12-31 사장님)
                                //   있으면 같은 안내를 또 보내지 않고 "직접 보낼래요?" 알림만.
                                val greetedBefore = app.container.messageHistoryRepository.hasAutoGreeted(phone)
                                when {
                                    // 최근 24h 왕래 중 — 조용한 후속 알림 (기존 ⓑ).
                                    withinCooldown -> dispatchRepeatCallUi(context, app, newRecordId, phone, recent!!.type)
                                    // 안내 이미 보낸 번호가 또 전화 — 자동발송 없이 "직접 보낼래요?" 알림만 (⑥).
                                    greetedBefore -> dispatchGreetedRepeatUi(context, app, newRecordId, phone, recent!!.type)
                                    // 처음 — 자동 안내 (기존).
                                    else -> dispatchFirstCallUi(context, app, newRecordId, phone, recent!!.type)
                                }
                            } else {
                                // 수신(미응답) — 기존대로 첫 통화만 자동, 반복은 조용히.
                                val callCount = app.container.callRecordRepository.countByPhone(phone!!)
                                if (callCount == 1) {
                                    dispatchFirstCallUi(context, app, newRecordId, phone, recent!!.type)
                                } else {
                                    dispatchRepeatCallUi(context, app, newRecordId, phone, recent!!.type)
                                }
                            }
                        } else {
                            // 답한 통화(수신 응답·발신 5초+) — 통화 후 문자 보내기 피커. (2026-07-12 사장님)
                            maybeShowPostCallPicker(context, app, phone!!, recent!!.type)
                        }
                    }
                } catch (_: Throwable) {
                    // 어떠한 경우에도 절대 throw 하지 않는다.
                } finally {
                    pendingResult?.finish()
                }
            }
        }
    }

    /**
     * 첫 통화 UI 디스패치 (2026-06-16: 후속 카드/"RING-GO 캐치!" 알림 제거 후 = 자동문자 전용).
     *
     * 동작:
     *  - 자동문자(autoFirstReply) ON + 본문 있음 → AutoReplyScheduler 10초 카운트다운 발송(취소 가능).
     *  - OFF 또는 본문 없음 → 아무 UI 없음 (통화요약은 별도 워커가 채팅 통화카드에 채움).
     *
     * 통화 타입 필터:
     *  - INCOMING / MISSED 만 자동문자 대상. OUTGOING/REJECTED/UNKNOWN 은 기록만 남기고 return.
     */
    private suspend fun dispatchFirstCallUi(
        context: Context,
        app: CallFollowCrmApplication,
        newRecordId: Long,
        phoneNumber: String,
        callType: CallType
    ) {
        val isMissed = when (callType) {
            CallType.INCOMING -> false
            CallType.MISSED -> true
            // OUTGOING/REJECTED/UNKNOWN — 자동문자 대상 아님. 후속 카드/알림 제거됨(2026-06-16). 기록만 남김.
            else -> return
        }

        val prefs = app.container.preferences
        val autoOnPolicy = prefs.autoFirstReplyEnabled
        val autoTemplateId = if (isMissed) prefs.firstReplyMissedTemplateId else prefs.firstReplyIncomingTemplateId
        val autoTemplate = if (autoTemplateId > 0) {
            app.container.messageTemplateRepository.findById(autoTemplateId)
        } else null

        // 자동응답 본문 해석 — AutoReplyScheduler 와 동일 규칙으로 통일 (오버레이/알림 경로가 같은 문구를 쓰도록).
        //  - 부재중: 프로토 자동문자 인라인 문구(신규/단골) 우선, 비면 템플릿ID fallback.
        //  - 수신: 템플릿ID 본문.
        // 2026-06-03 fix: 기존엔 오버레이가 템플릿ID(firstReplyMissedTemplateId)만 봤는데
        //   자동문자 설정은 인라인 문구(autoMissedNewText)에만 저장 → 부재중 자동발송이 영영 안 나가던 버그.
        val autoBody: String = when {
            !autoOnPolicy -> ""
            isMissed -> {
                val isReturning = runCatching {
                    app.container.customerRepository.findByPhone(phoneNumber)
                }.getOrNull() != null
                val inline = if (isReturning) prefs.autoMissedReturnText else prefs.autoMissedNewText
                inline.ifBlank { autoTemplate?.body.orEmpty() }
            }
            else -> autoTemplate?.body.orEmpty()
        }
        // 통화 끝 후속 카드/"RING-GO 캐치!" 알림은 제거됨(2026-06-16 사장님). 자동문자만 유지:
        //   자동문자 ON + 본문 있으면 10초 카운트다운 발송(알림에서 취소 가능). 본문은 스케줄러가 동일 규칙으로 재해석.
        if (autoOnPolicy && autoBody.isNotBlank()) {
            AutoReplyScheduler.schedule(
                context = context,
                callRecordId = newRecordId,
                phoneNumber = phoneNumber,
                isMissed = isMissed
            )
        }
    }

    /**
     * 통화 후 문자 보내기 피커 (2026-07-12 사장님) — '통화한'(수신 응답 or 내가 건 전화, 5초+) 새 번호에.
     *   답한 통화 경로에서 호출(부재중/미응대는 자동문자 담당). 자동발송 아님(버튼 탭 → 채팅에 채워짐 → 확인 발송).
     *   조건: 토글 ON + INCOMING/OUTGOING + 새 번호(저장 고객 아님) + 개인휴대폰(010) + 스팸앞자리 아님 + 템플릿/사진 있음.
     */
    private suspend fun maybeShowPostCallPicker(
        context: Context,
        app: CallFollowCrmApplication,
        phoneNumber: String,
        callType: CallType
    ) {
        val prefs = app.container.preferences
        if (!prefs.postCallPickerEnabled) { Log.i("PostCall", "skip: 토글 OFF"); return }
        if (callType != CallType.INCOMING && callType != CallType.OUTGOING) { Log.i("PostCall", "skip: type=$callType"); return }
        val items = prefs.postCallItems
        if (items.isEmpty()) { Log.i("PostCall", "skip: 템플릿 0개"); return }
        // '새 번호' = 이름 붙은 진짜 고객이 아님. 통화/부재중으로 자동 생성된 이름 없는 stub 은 여전히 새 번호로 본다.
        //   (부재중 자동문자가 stub 을 만들어 정작 통화 땐 '이미 고객'이 되던 문제. 2026-07-12 사장님 실측)
        val cust = runCatching { app.container.customerRepository.findByPhone(phoneNumber) }.getOrNull()
        val isNew = cust == null || cust.name.isNullOrBlank()
        if (!isNew) { Log.i("PostCall", "skip: 이름 붙은 고객(새 번호 아님)"); return }
        if (!com.detailline.callfollowcrm.domain.inbox.NonCustomerHeuristics.isPersonalMobile(phoneNumber)) { Log.i("PostCall", "skip: 개인휴대폰(010) 아님 — ${LogRedact.phone(phoneNumber)}"); return }
        if (com.detailline.callfollowcrm.util.SpamPrefix.isSpam(phoneNumber, prefs.spamPrefixes)) { Log.i("PostCall", "skip: 스팸앞자리"); return }
        Log.i("PostCall", "SHOW picker: ${LogRedact.phone(phoneNumber)} items=${items.size}")
        // 큼직한 오버레이 우선(사장님 2026-07-12) — '다른 앱 위에 표시' 권한 있으면 화면 위에 크게.
        //   권한 없으면 알림으로 폴백(작지만 뜨긴 뜸).
        val shownAsOverlay = runCatching {
            PostCallTemplateOverlay.show(context, phoneNumber, null, items)
        }.getOrDefault(false)
        if (!shownAsOverlay) {
            NotificationHelper.showPostCallTemplatePicker(context, phoneNumber, null, items)
        }
    }

    /**
     * 2번째 이후 통화의 UI 분기:
     *  - 사장님이 이미 답장(INLINE_SENT/AUTO_SENT/MANUAL_MARK_SENT/DRAFT_OPENED)을 했거나
     *    leadHeat 분류를 했으면 = "처리됨" → 아무 알림 X
     *  - 그렇지 않으면 = "미처리 재통화" → 조용한 알림 (헤드업 X, 알림함만)
     *
     * 통화 타입 필터: INCOMING/MISSED 만 (OUTGOING 은 사장님이 본인이 걸었으니 알림 의미 X)
     */
    private suspend fun dispatchRepeatCallUi(
        context: Context,
        app: CallFollowCrmApplication,
        newRecordId: Long,
        phoneNumber: String,
        callType: CallType
    ) {
        val isMissed = when (callType) {
            CallType.INCOMING -> false
            CallType.MISSED -> true
            else -> return
        }
        val customer = app.container.customerRepository.findByPhone(phoneNumber)
        val classified = customer?.leadHeat != null
        val replied = app.container.messageHistoryRepository.hasHandledRecord(phoneNumber)
        // 2026-05-30 사장님 #3 통점 — 시공 일정 등록된 고객 = "상황 종료" → 후속 알림 X.
        //   사장님 결정: 일정 잡혔으니 다른 고객에 집중. D-1 알림은 Phase B 에서 별도.
        val scheduled = (customer?.scheduledWorkDate ?: 0L) > 0L
        if (classified || replied || scheduled) return  // 처리됨 / 일정 등록 — 알림 X

        NotificationHelper.showQuietFollowUpNotification(
            context = context,
            callRecordId = newRecordId,
            phoneNumber = phoneNumber,
            isMissed = isMissed,
            customerId = customer?.id
        )
    }

    /**
     * ⑥ 이미 자동 안내(명함)가 나간 번호가 또 부재중 — 자동발송 않고 "직접 보낼래요?" 알림만. (2026-12-31 사장님)
     *   첫 통화엔 지금처럼 자동 안내가 나가고, 같은 번호가 또 전화하면 같은 명함을 또 보내지 않는다.
     *   일정이 이미 잡힌 번호는 상황 종료로 보고 알림 X (기존 repeat 정책과 같은 결).
     *   [문자 보내기]엔 "단골 손님" 자동문구를 미리 채워 연다(없으면 빈 채팅).
     */
    private suspend fun dispatchGreetedRepeatUi(
        context: Context,
        app: CallFollowCrmApplication,
        newRecordId: Long,
        phoneNumber: String,
        callType: CallType
    ) {
        if (callType != CallType.MISSED) return
        val customer = app.container.customerRepository.findByPhone(phoneNumber)
        val scheduled = (customer?.scheduledWorkDate ?: 0L) > 0L
        if (scheduled) return  // 일정 잡힘 — 상황 종료, 알림 X
        GreetedRepeatNotifier.show(
            context = context,
            callRecordId = newRecordId,
            phoneNumber = phoneNumber,
            customerId = customer?.id,
            displayName = customer?.name?.takeIf { it.isNotBlank() },
            prefillBody = app.container.preferences.autoMissedReturnText
        )
    }

    companion object {
        // BroadcastReceiver 인스턴스는 매번 새로 생성되므로 static 으로 직전 상태를 유지.
        @Volatile private var lastState: String = TelephonyManager.EXTRA_STATE_IDLE
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        // ⓑ 부재중 자동발송 쿨다운 — 같은 번호엔 24h 에 1번만 (이미 응대/직전 자동발송이면 skip).
        private const val AUTO_REPLY_COOLDOWN_MS = 24L * 60 * 60 * 1000
    }
}
