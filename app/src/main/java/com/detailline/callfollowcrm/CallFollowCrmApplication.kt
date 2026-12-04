package com.detailline.callfollowcrm

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Build
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.detailline.callfollowcrm.data.AppContainer
import com.detailline.callfollowcrm.data.local.seed.DefaultPricingItems
import com.detailline.callfollowcrm.service.NotificationHelper
import com.detailline.callfollowcrm.util.CallLogHelper
import com.detailline.callfollowcrm.domain.model.HandledStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class CallFollowCrmApplication : Application() {

    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 🔗 저절로 합쳐도 되는 쌍의 최대 개수. 이보다 많으면 규칙이 이상한 것이라 아무것도 안 한다. */
    private val SURE_MERGE_MAX = 30

    /** 앱 수명 동안 도는 IO 스코프 — SmsSender 등 컴포넌트의 fire-and-forget 보존 작업용. */
    val applicationScope: CoroutineScope get() = appScope

    /**
     * 📋 설정 스냅샷을 **지금 즉시** 서버로 — 업종·상호·지역 등을 저장한 그 순간 관제실에 바로 뜨게.
     *   (2026-11-06 사장님: "업종 고르면 즉시 반영돼야". 전엔 앱 켤 때만 올라가 재시작해야 보였다.)
     *   [SetupSnapshotReporter.report] 가 **바뀐 것만** 보내므로(지문 비교) 자주 불러도 안전·중복 전송 없음. 셈은 한 곳.
     */
    fun reportSetupSnapshot() {
        appScope.launch {
            runCatching {
                val n = container.customerRepository.count()
                com.detailline.callfollowcrm.util.SetupSnapshotReporter.report(
                    this@CallFollowCrmApplication, container.preferences, container.journeyEventRepository, n
                )
            }
        }
    }

    /**
     * 이 앱을 **어디서 깔았나** — 플레이스토어냐 APK 직접이냐. (2026-09-23 사장님)
     *
     * 서버가 "진짜 바깥 회원" 과 "내부 테스터" 를 갈라 세려면 이게 있어야 한다.
     * 안드로이드 11+ 는 getInstallSourceInfo, 그 아래는 옛 API. 못 알아내면 **빈 값**으로 둔다 —
     * 모르는 걸 '직접 설치' 라고 단정하면 통계가 거짓말을 한다.
     */
    private fun detectInstallSource(): String = runCatching {
        val installer = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            packageManager.getInstallSourceInfo(packageName).installingPackageName
        } else {
            @Suppress("DEPRECATION")
            packageManager.getInstallerPackageName(packageName)
        }
        when {
            installer == "com.android.vending" -> "play"
            // 빈 값 = adb·파일에서 직접. 그 밖의 값 = 다른 스토어·패키지 설치기.
            installer.isNullOrBlank() -> "sideload"
            else -> "sideload"
        }
    }.getOrDefault("")

    companion object {
        /** 앱이 포그라운드(화면에 보임)인지 — 백그라운드 폴링/헬스 ping 네트워크 낭비를 막는 게이트. (2026-08-11 성능감사 rank1·4) */
        @Volatile @JvmStatic var isForeground: Boolean = false

        /** 🔔 지금 **열어서 보고 있는 대화**의 번호키(`PhoneKey.of`). 이 번호로 문자가 와도 알림을 안 울린다(카톡식) —
         *   보고 있는데 푸시가 쌓이던 것. ChatScreen 이 ON_RESUME 에 넣고 ON_PAUSE/닫을 때 비운다. null=없음. (2026-10-22 사장님) */
        @Volatile @JvmStatic var openChatPhoneKey: String? = null
    }

    /** 시작/정지된 액티비티 수로 포그라운드 여부 추적 — lifecycle-process 의존성 없이. */
    private fun registerForegroundTracking() {
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            private var started = 0
            override fun onActivityStarted(activity: Activity) {
                val cameToForeground = started <= 0
                started++; isForeground = true
                // 📇 앱이 앞으로 올 때(백→포) 폰 연락처 이름 새로고침 — 폰에 막 저장한 이름을 바로 비춰준다.
                //   (2026-11-16 사장님: "폰에 저장된 이름이 여전히 번호로 뜬다") 캐시 비우고 빈 고객 이름만 채움(공용, §12).
                //   권한 없으면 no-op·수동 이름은 안 건드림. 60초 폴링이 아니라 복귀 때만이라 낭비 없음.
                if (cameToForeground) {
                    appScope.launch {
                        com.detailline.callfollowcrm.util.ContactNameResolver.clearCache()
                        runCatching { container.customerRepository.fillBlankNamesFromContacts(this@CallFollowCrmApplication) }
                    }
                    // 📋 포그라운드로 돌아올 때 **설정 스냅샷 재전송** — 권한/기본앱을 켜고 앱으로 돌아오면 관제실에 바로 반영.
                    //   (2026-12-04 사장님: 옆에서 폰 받아 인증·설정 다 해줬는데 대시보드엔 아침 "위험·전부 거부"로 남아 착시.
                    //    전엔 앱 시작·업종선택·온보딩·채팅 때만 보내 — 설정 끝내고 돌아온 순간을 못 잡았다.)
                    //   바뀐 것만 보낸다(지문 비교, SetupSnapshotReporter) — 안 바뀌었으면 네트워크 안 탐. 전송 자리는 한 곳(§12).
                    this@CallFollowCrmApplication.reportSetupSnapshot()
                }
            }
            override fun onActivityStopped(activity: Activity) { started--; if (started <= 0) { started = 0; isForeground = false } }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }

    override fun onCreate() {
        super.onCreate()
        // 💥 **제일 먼저 단다.** 이 줄 뒤에 죽는 것만 잡힌다 — 앞에서 죽으면 못 잡는다.
        com.detailline.callfollowcrm.util.CrashCatcher.install(this)
        registerForegroundTracking()  // 앱 포그라운드 여부 추적(백그라운드 폴링/헬스 낭비 게이트). (2026-08-11 성능감사)
        // 어디서 깔았나(Play/직접) — 서버가 '진짜 바깥 회원' 을 갈라 세는 데 쓴다. 한 번만 읽는다. (2026-09-23 사장님)
        com.detailline.callfollowcrm.ai.SessionAuthInterceptor.installSource = detectInstallSource()
        installMainThreadHoverCrashGuard()  // 마우스 휠/hover 크래시(Compose) 안전망 — 다이얼로그·바텀시트 등 모든 윈도우 커버
        container = AppContainer(this)
        // 📱 폰마다 다른 표식 — 번호 하나에 폰 두 대여도 서버가 갈라 세게. (2026-09-26)
        //   ⚠️ container 가 만들어진 **다음**이라야 한다. 위에 두면 아직 없어서 죽는다.
        com.detailline.callfollowcrm.ai.SessionAuthInterceptor.deviceId =
            runCatching { container.preferences.deviceId }.getOrDefault("")
        NotificationHelper.ensureChannels(this)
        // 막내 단계(변신) 복원 — 설정 안 열어도 앱 곳곳 막내가 현재 단계로 보이게. (2026-06-14)
        // 수신 MMS 알림 기준선 — 첫 실행/업데이트 시 now 로 잡아, 설치 전 과거 MMS 는 알림 안 함. (2026-07-03 사장님)
        if (container.preferences.lastNotifiedMmsMs == 0L) {
            container.preferences.lastNotifiedMmsMs = System.currentTimeMillis()
        }

        // One subscription covers edits, completion, jobs, collaboration and FCM invalidation.
        appScope.launch {
            kotlinx.coroutines.flow.combine(
                container.customerRepository.observeScheduled(),
                container.jobRepository.observeAll(),
                container.collabEventCenter.acceptedUpcoming,
                container.collabEventCenter.collabChanged
            ) { customers, jobs, sites, changed -> listOf(customers, jobs, sites, changed) }
                .collect {
                    com.detailline.callfollowcrm.widget.TodayWidgetProvider.refresh(this@CallFollowCrmApplication)
                    // 📍 '오늘의 현장' 고정 알림도 **같은 변화에 따라** 갱신 — 일정을 옮기거나 취소하면 알림이 즉시 따라온다.
                    //   전엔 refreshTodaySites 가 앱시작·3h워커·완료·숨기기 때만 돌아, **날짜만 옮기면 옛 현장 알림이 그대로** 남았다.
                    //   고정 알림(ongoing)이라 손으로 밀 수도 없어 갇혔다. (2026-11-30 사장님: "시공을 내일로 옮겼는데 푸시가 계속 떠있다")
                    //   위젯이 이미 쓰는 이 구독(편집·완료·건·협업 다 포함)에 한 줄만 더 — 저장소마다 훅을 두지 않는다(§12).
                    runCatching {
                        com.detailline.callfollowcrm.service.ReminderWorker.refreshTodaySites(this@CallFollowCrmApplication, container)
                    }
                }
        }

        appScope.launch {
            // 2026-07-02 기본 문자 템플릿 자동 시드 중단(사장님). 새 사장님은 빈 템플릿으로 시작 →
            //   설정 → 문자 템플릿 → "✨ 찾기"로 자기 문자에서 자주 쓰는 걸 불러오거나 직접 추가.
            //   (가격표와 동일 방침. 기존 폰엔 이미 들어있어 영향 없음 — 필요하면 목록에서 삭제)
            // DefaultTemplates.seedIfEmpty(container.messageTemplateRepository)
            // 2026-06-17 멀티업종: 줄눈 기본 가격표 자동 시드 중단. 새 사장님(어느 업종이든)은 빈 가격표로
            //   시작해 직접 입력 → 서버 AI 가 그 가격을 씀. (기존 사장님 폰은 이미 입력돼 있어 영향 없음)
            // DefaultPricingItems.seedIfEmpty(container.pricingItemRepository)  // 줄눈 전용이라 비활성
            // 🧹 자동 카테고리(🔨시공 대기 · ✅시공 완료) 지워내기 — 1회. (2026-09-20 사장님 확정)
            //   앱이 일정·돈만 보면 아는 것이라 칩·상태딱지가 이미 말하고 있었다. 세 군데서 다른 이름으로
            //   부르다 보니 화면 네 곳에 '안 보이게 숨기는' 코드까지 달려 있었다.
            //   ⚠️ 사장님이 직접 만든 분류(일당·인테리어 등)는 한 개도 안 건드린다.
            //   (옛 backfill 세 번은 이제 안 돈다 — 카테고리 자체가 없어지므로 할 일이 없다.)
            //   ⚠️ **1회가 아니라 켤 때마다.** 카테고리는 [서버에서 복원] 으로 되돌아온다
            //      ("🏷️ 카테고리·태그만 복원"). 1회 플래그로 막아두면 옛 백업을 복원했을 때
            //      두 카테고리가 되살아나고, 이젠 숨기는 코드도 없어서 **보라 딱지로 튀어나온다.**
            //      지울 게 없으면 조회 두 번에 끝나므로 켤 때마다 돌려도 싸다.
            runCatching { container.autoCategoryClassifier.removeAutoCategories() }
            // 🔒 **번호 모양을 한 줄로.** 모든 사장님 폰에서 저절로 1회. (2026-09-29 사장님)
            //   "내 폰만 고치는 게 아니라 사용자들도 모두 고쳐져야 하는 일인 거지."
            //   글자만 바꾸므로 **줄이 사라지지 않는다** — 그래서 안 물어보고 돌려도 된다.
            //   (줄이 사라지는 '갈라진 손님 합치기' 는 지금도 사장님 확인 뒤에만 한다.)
            //   마이그레이션으로 안 하는 이유: unique 충돌이면 **앱이 안 켜진다**(2026-09-17 전례).
            //   여기서 실패하면 플래그를 안 세워 다음 실행에 다시 해본다.
            // 🔎 **지난번에 죽었으면 지금 보낸다.** (2026-09-30 사장님)
            //   "사람들 오류날 때 우리가 그 로그를 보고 고쳐줄 수 있어야 하는데"
            //   죽는 순간엔 못 보낸다(앱이 무너지는 중) → 파일에 적어두고 **다음 켤 때** 보낸다.
            //   개인정보는 안 담는다 — 어디서 왜 죽었는지와 버전·기기뿐.
            runCatching {
                com.detailline.callfollowcrm.util.CrashCatcher
                    .takeSaved(this@CallFollowCrmApplication)?.let { report ->
                        container.journeyEventRepository.track(
                            "app_crash", screen = "app",
                            extra = mapOf("report" to report.take(4000))
                        )
                        android.util.Log.w("CrashCatcher", "지난번 죽은 기록을 보냅니다")
                    }
            }
            // 🧊 **강제종료(ANR·네이티브)도 잡는다.** (2026-11-25 사장님 "앱 강제종료되면 잡히게")
            //   위 핸들러는 예외(크래시)만 본다. 멈춤(ANR)·네이티브는 OS 가 적어둔 종료사유를 다음 켤 때 읽어
            //   진단함(💥상자)으로 자동 전송(에뮬 제외·중복 1회). ANR 이면 멈춘 메인스레드 덤프까지 온다.
            runCatching {
                com.detailline.callfollowcrm.util.CrashCatcher
                    .lastAbnormalExit(this@CallFollowCrmApplication)?.let { report ->
                        container.journeyEventRepository.track(
                            "app_force_exit", screen = "app",
                            extra = mapOf("report" to report.take(4000))
                        )
                        appScope.launch {
                            com.detailline.callfollowcrm.util.DiagnosticsReporter.sendForceExit(
                                this@CallFollowCrmApplication, container.preferences, report
                            )
                        }
                        android.util.Log.w("CrashCatcher", "지난번 강제종료(ANR/네이티브) 기록을 보냅니다")
                    }
            }
            // 🔎 **버전이 바뀌었으면 여정에 찍는다.** (2026-09-30 사장님)
            //   "이 부분에도 날짜 부분에 업데이트한 게 찍히면 좋겠네."
            //   관리자 여정에서 「이 사람 그때 올렸구나 → 그 뒤로 이게 터졌네」가 보인다.
            runCatching {
                val now = com.detailline.callfollowcrm.BuildConfig.VERSION_NAME
                val before = container.preferences.lastSeenVersion
                if (before != now) {
                    container.preferences.lastSeenVersion = now
                    container.journeyEventRepository.track(
                        "app_update", screen = "app",
                        target = if (before.isBlank()) now else "$before → $now",
                        extra = mapOf("from" to before, "to" to now, "first" to before.isBlank())
                    )
                }
            }
            // 📋 **설정 스냅샷** — 이 사장님이 어떻게 설정했는지(업종·기본앱·권한·사업자정보·고객수)를 서버로. (2026-10-29 사장님)
            //   관리자 대시보드가 「이 사람 설정 상태 + 업종별 통계」를 보게 — "여기 잘못 설정돼 오류 난 거예요" 짚어주려고.
            //   손님 데이터는 안 보낸다(설정·수치만). 바뀌었을 때만 보낸다. 자리: util/SetupSnapshotReporter.kt
            runCatching {
                val n = container.customerRepository.count()
                com.detailline.callfollowcrm.util.SetupSnapshotReporter.report(
                    this@CallFollowCrmApplication, container.preferences, container.journeyEventRepository, n
                )
            }
            // 🔓 통화요약 '녹음 서버 전송 동의'를 계정에서 복원 — 업뎃/재설치로 토글이 풀리지 않게. (2026-11-27 사장님)
            //   서버가 '동의함'이면 로컬 복원 · 서버에 없고 로컬이 동의면 올려둠. 자리: util/CallSummaryConsentSync
            runCatching {
                com.detailline.callfollowcrm.util.CallSummaryConsentSync.restore(this@CallFollowCrmApplication)
            }
            // 🌙 마감 브리핑 기본값을 **한 번만** 정한다. (2026-09-30 사장님)
            //   새로 깐 폰 = 꺼진 채로(놀라지 않게). 이미 쓰시던 폰 = 켜둔 채로(갑자기 사라지면 안 되니).
            //   판단은 「손님이 한 명이라도 있나」 — 빈 폰이면 방금 깐 것이다.
            if (!container.preferences.briefDefaultDecided) {
                runCatching {
                    val fresh = com.detailline.callfollowcrm.util.DataBackup
                        .isLedgerEmpty(this@CallFollowCrmApplication)
                    container.preferences.dailyBriefEnabled = !fresh
                    container.preferences.briefDefaultDecided = true
                }
            }
            if (!container.preferences.phoneShapesTidied) {
                runCatching { container.customerMergeManager.tidyPhoneShapes() }
                    .onSuccess { n ->
                        container.preferences.phoneShapesTidied = true
                        if (n > 0) android.util.Log.i("PhoneTidy", "번호 모양 ${n}개를 한 모양으로 맞췄다")
                    }
            }
            // 🔗 **확실한 쌍은 저절로 합친다.** (2026-09-30 사장님 "굳이 왜 내가 눌러야 해?")
            //   「통일하면 글자까지 똑같아지는 것」만 — 그런 쌍은 같은 사람일 수밖에 없다.
            //   끝 8자리만 같은 애매한 쌍(02 유선 vs 010 휴대폰)은 **손 안 댄다.**
            //     그건 남남일 수 있어서 설정 화면에서 미리보기·백업을 거쳐야 한다.
            //   ⚠️ 합치기 전에 **서버 백업을 먼저 뜬다.** 되돌릴 수 없는 일이라,
            //     백업이 안 되면 아무것도 안 한다. (설정 화면이 하는 것과 같은 순서)
            if (!container.preferences.surePairsMerged) {
                runCatching {
                    val plans = container.customerMergeManager.findSurePlans()
                    if (plans.isEmpty()) {
                        container.preferences.surePairsMerged = true
                    } else if (plans.size > SURE_MERGE_MAX) {
                        // 🛑 **너무 많으면 손대지 않는다.** 규칙이 잘못됐다는 뜻일 수 있다.
                        //   자동으로 합치는 건 되돌릴 수 없어서, 이상하면 **아무것도 안 하는 쪽**이 맞다.
                        //   설정 화면의 손버튼은 그대로 쓸 수 있다(미리보기·백업을 거친다).
                        android.util.Log.w(
                            "PhoneMerge",
                            "확실한 쌍이 ${plans.size}개나 된다 — 이상해서 자동으로 안 합친다"
                        )
                    } else {
                        val backedUp = runCatching {
                            val bytes = com.detailline.callfollowcrm.util.DataBackup.serverBlobBytes(this@CallFollowCrmApplication)
                            val b64 = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
                            container.backupRepository.push(b64)
                        }.getOrDefault(false)
                        if (backedUp) {
                            val r = container.customerMergeManager.merge(plans)
                            container.preferences.surePairsMerged = true
                            android.util.Log.i(
                                "PhoneMerge",
                                "갈라진 손님 ${r.mergedPairs}쌍을 저절로 합쳤다 (일정 ${r.movedJobs}건 옮김)"
                            )
                        } else {
                            android.util.Log.w("PhoneMerge", "백업이 안 돼서 합치지 않았다 — 다음에 다시")
                        }
                    }
                }
            }
            // 2026-06-07 — 견적 기록 버그 수정 전(6/6 이전) 잘못 쌓인 "견적 회신 챙기기" 데이터 1회 정리.
            if (!container.preferences.estimateSentLegacyCleaned) {
                // DELETE 성공했을 때만 플래그 세우기 — 중간 실패 시 다음 실행에 재시도(영영 안 지워지는 것 방지). (2026-08-11 데이터안전 감사)
                runCatching { container.messageHistoryRepository.deleteEstimateSentBefore(1780671600000L) }
                    .onSuccess { container.preferences.estimateSentLegacyCleaned = true }
            }
            // 2026-06-07 — 발신 서명("직영팀만 시공 (외주/일당 절대 X)")이 분류 본문에 섞여 고객이 '일당'
            //   카테고리로 잘못 분류된 것 1회 해제(미분류로). '일당'은 수첩 개념이라 고객 카테고리에 있으면 안 됨.
            // 🛑 **이제 돌리면 안 된다.** (2026-09-26 사장님)
            //   2026-06-07 엔 「일당」이 수첩 개념이라 고객 카테고리에 있으면 안 된다고 봤다.
            //   지금은 반대다 — 고객을 「일당·협업 사장」으로 분류해두면 그걸로 **부른다.**
            //   새로 깔면 이게 돌아 사장님 분류를 통째로 지워버린다 — 아예 안 돌게 막는다.
            @Suppress("ConstantConditionIf")
            if (false && !container.preferences.dailyWageCategoryCleanedV1) {
                runCatching {
                    val cats = container.categoryRepository.observeAll().first()
                    val wageCatIds = cats.filter { it.name.trim() == "일당" }.map { it.id }.toHashSet()
                    if (wageCatIds.isNotEmpty()) {
                        container.customerRepository.observeAll().first().forEach { cust ->
                            if (cust.categoryId in wageCatIds) {
                                container.categoryRepository.assignCustomer(cust.id, null)
                            }
                        }
                    }
                }.onSuccess { container.preferences.dailyWageCategoryCleanedV1 = true }  // 재분류 성공 시에만(중간 실패 재시도). (2026-08-11 데이터안전 감사)
            }
            // 2026-06-07 — 옛 '밀어서 정리=스팸' 버그로 잘못 스팸 처리된 번호들(답장 안 한 진짜 고객)을
            //   '정리됨'으로 이관(미확인에서만 숨김) + 스팸 해제. → 신규/목록에 정상 고객으로 복귀.
            if (!container.preferences.spamSweptToDismissedV1) {
                runCatching {
                    val sufs = container.spamPhoneRepository.suffixes.first()
                    if (sufs.isNotEmpty()) {
                        container.preferences.dismissedUnconfirmedSuffixes =
                            container.preferences.dismissedUnconfirmedSuffixes + sufs
                        sufs.forEach { container.spamPhoneRepository.unmark(it) }
                    }
                }
                container.preferences.spamSweptToDismissedV1 = true
            }
        }

        // 2026-06-26 — schedule_create 백필. 추적 도입 전부터 잡혀있던 시공일 일정을 admin KPI 에 1회 채움. (cowork 요청)
        //   ⚠️ 독립 코루틴 + '전송 성공해야만 flag': 예전엔 버퍼에 쌓고 flag 만 박은 뒤 30초 flush 전에 앱이 죽어
        //      이벤트가 통째로 유실되고 flag 때문에 영영 skip 됐다(서버 0건의 진짜 원인). 이제 쌓고 즉시 flush,
        //      성공(또는 보낼 것 없음)일 때만 flag. 실패(오프라인/번호없음)면 다음 실행에 재시도.
        appScope.launch {
            val log = "backfill"
            if (container.preferences.scheduleBackfilledV2) {
                android.util.Log.i(log, "flag 이미 박혀있음 skip")
                return@launch
            }
            val phone = container.preferences.bizPhone
            if (phone.filter { it.isDigit() }.length < 9) {
                android.util.Log.i(log, "bizPhone 없음 — 다음 실행에 재시도")
                return@launch
            }
            android.util.Log.i(log, "시작")
            val scheduled = runCatching {
                container.customerRepository.observeAll().first()
                    .filter { it.scheduledWorkDate != null && it.scheduledWorkDate > 0L }
            }.getOrDefault(emptyList())
            android.util.Log.i(log, "DB 에서 ${scheduled.size}건 로드")
            for (c in scheduled) {
                val label = c.name?.trim()?.takeIf { it.isNotBlank() }
                    ?: ("…" + c.phoneNumber.filter { ch -> ch.isDigit() }.takeLast(4))
                // ⚠️ extra 는 빼야 함 — 서버 /api/event 가 extra 필드 들어오면 HTTP 500 을 내고, 그러면 그 배치 전체가
                //   실패+재버퍼되어 버퍼가 영구 오염(이후 모든 이벤트 전송 막힘)된다(서버 0건의 진짜 원인). cowork 서버 fix 전까지
                //   백필 구분은 screen="backfill" 로만 한다. (2026-06-26)
                container.journeyEventRepository.track(
                    "schedule_create", screen = "backfill", target = label
                )
            }
            android.util.Log.i(log, "${scheduled.size}건 발사 → flush 시도")
            val ok = container.journeyEventRepository.flush(phone)
            if (ok) {
                container.preferences.scheduleBackfilledV2 = true
                android.util.Log.i(log, "flush 성공 → flag 박음 (완료)")
            } else {
                android.util.Log.i(log, "flush 실패 → flag 안 박음, 다음 실행에 재시도")
            }
        }

        // 주소 보정 — 고객 카드에서 고친 주소가 '건'에 안 내려가 일정·달력이 옛 주소이던 것.
        //   (2026-09-22 사장님 "주소를 고덕으로 했다가 수정했는데 일정에 주소가 안 바뀌네")
        //   미러 자체는 고쳤지만 **이미 어긋난 것**은 안 고쳐져서, 앱 켤 때 한 번 훑는다. 싸다(로컬 비교).
        appScope.launch {
            runCatching { container.customerRepository.repairAddressMirror() }
                .onSuccess { n -> android.util.Log.i("AddrRepair", "주소 어긋난 건 ${n}개 맞춤") }
                .onFailure { android.util.Log.w("AddrRepair", "주소 보정 실패", it) }
            // 🩹 돈이 카드에만 있고 건엔 없던 옛 고객을 건으로 끌어올린다 — recomputeMirror 가 돈까지 미러하기 전 보호. (2026-10-05)
            //   같은 코루틴에서 주소 보정 **다음에** 돌려, 돈 미러보다 먼저 치유되게. 멱등이라 매번 켜도 안전.
            runCatching { container.jobRepository.repairMoneyMirror() }
                .onSuccess { n -> if (n > 0) android.util.Log.i("MoneyRepair", "카드-전용 돈 ${n}개 건으로 끌어올림") }
                .onFailure { android.util.Log.w("MoneyRepair", "돈 보정 실패", it) }
            // 🩹 미래 건에 잘못 찍힌 완료 도장을 뗀다 — 옛 버그(완료를 미래 대표 건에 찍음)로 「미래+미수+완료」가 된 것. (2026-10-23 사장님)
            runCatching { container.jobRepository.healFutureFalseCompletions() }
                .onSuccess { n -> if (n > 0) android.util.Log.i("CompleteHeal", "미래 거짓 완료 ${n}개 품") }
                .onFailure { android.util.Log.w("CompleteHeal", "완료 치유 실패", it) }
        }

        // SMS/MMS 캐시 prefetch — 최근 20개 번호. ChatScreen 첫 진입을 즉시 보이게 하는 토대.
        // READ_SMS 권한 없으면 silent skip.
        //   ⚠️ 콜드 스타트 직후 몇 초 미룸(2026-07-02 사장님): 재실행 직후 사용자가 사진방을 바로 열면 Coil 이 그 사진들을
        //      MMS provider 에서 새로 읽어야 하는데(메모리 이미지캐시는 재실행 때 비워짐), 이 무거운 prefetch(20연락처×MMS스캔)가
        //      같은 provider 를 동시에 두들겨 이미지 로딩과 경합 → "앱 재실행하면 사진이 회색으로 안 뜸". 캐시는 이미 영속돼
        //      stage-1 즉시표시엔 지장 없어(prefetch 는 갱신용) 몇 초 양보해도 안전.
        appScope.launch {
            delay(4_000)
            container.smsCachePrefetcher.prefetchRecentContacts(contactLimit = 20)
        }

        // 2026-05-28 사장님 통점 fix: SMS 풀스캔 (17000건) 가 매번 느림.
        //   해결: sms_contacts_cache 테이블 (DB v16). 첫 실행 시 풀스캔 → 캐시 채움.
        //   그 후 HomeScreen 은 Room observe 만 → instant 갱신 (재시작 후에도 빠름).
        //   새 SMS 도착 = SmsReceiver 가 upsertOne 으로 incremental update.
        appScope.launch {
            // 캐시 비어있을 때만 풀스캔 (재시작 후엔 skip — 기존 데이터 유효).
            val cached = runCatching { container.smsContactCacheRepository.count() }.getOrDefault(0)
            if (cached == 0) {
                val contacts = runCatching {
                    container.smsRepository.queryContactsOnce(scanLimit = 10000, contactLimit = 500)
                }.getOrDefault(emptyList())
                if (contacts.isNotEmpty()) {
                    runCatching {
                        container.smsContactCacheRepository.rebuildFromFullScan(contacts)
                    }
                    // 풀스캔이 위 '6초 분류'보다 늦게 끝나면(문자 많은 폰) 문자함이 '다음 앱 실행'까지 덜 채워짐 →
                    //   스캔 직후 문자함 분류 1회 더(무료 로컬 규칙, classifyLocal 은 idempotent). 신규 설치 대기 단축. (2026-08-02 사장님 Q2)
                    runCatching {
                        val fresh = container.smsContactCacheRepository.observeAll(limit = 500).first()
                        classifyCachedContacts(fresh)
                    }
                }
            }
        }

        // 2026-06-16 사장님 — 첫 실행 "최근 7일 통화 따라잡기".
        //   새 사장님이 깔면 통화 기록은 0부터라 전화로만 연락한 최근 고객이 상담함에 안 보임.
        //   설치 직후 1회만 최근 7일 통화기록을 가져와 상담함을 채운다. (부재중·미답장은 '미확인'에 자동 반영)
        //   ⚠️ 서버 추천 생성은 하지 않음 = 비용 0. 과거 깊은 데이터/녹음은 그대로 안 건드림.
        //   권한(READ_CALL_LOG) 없으면 flag 안 세우고 다음 실행에 재시도(온보딩 grant 후 채워짐).
        appScope.launch {
            if (!container.preferences.initialCallLogImported) {
                val granted = ContextCompat.checkSelfPermission(
                    this@CallFollowCrmApplication, Manifest.permission.READ_CALL_LOG
                ) == PackageManager.PERMISSION_GRANTED
                if (granted) {
                    val sevenDaysAgo = System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000
                    runCatching {
                        container.callRecordRepository.importCallLogSince(
                            this@CallFollowCrmApplication, sevenDaysAgo
                        )
                    }
                    container.preferences.initialCallLogImported = true
                }
            }
        }

        // 말투 사례집 자동 동기화 (2026-06-17 사장님) — 한 번 '동기화'(동의)했으면, 이후엔 앱 켤 때
        //   하루 1번 새로 보낸 문자만 조용히 올려 사례집을 최신 유지. 사장님이 다시 안 눌러도 됨.
        //   동의 전(toneUploadConsented=false)엔 자동 X(명시 동의 후에만). 폰별 deviceId 로 격리 업로드.
        appScope.launch {
            val prefs = container.preferences
            if (!prefs.toneUploadConsented) return@launch
            val now = System.currentTimeMillis()
            if (now - prefs.toneLastAutoSyncMs < 24L * 60 * 60 * 1000) return@launch
            if (!container.smsRepository.hasReadPermission()) return@launch
            prefs.toneLastAutoSyncMs = now   // 새 문자 없어도 하루 1번만 시도
            val since = prefs.toneLastUploadedAtMs
            val newMsgs = runCatching {
                container.smsRepository.querySentMessagesWithTimestamp(limit = 50000)
                    .filter { it.dateMs > since }
                    .map {
                        com.detailline.callfollowcrm.ai.OwnerToneUploadRepository.TimestampedText(
                            text = it.body, timestampMs = it.dateMs
                        )
                    }
            }.getOrDefault(emptyList())
            if (newMsgs.isNotEmpty()) {
                val ok = runCatching {
                    container.ownerToneUploadRepository.batchUpload(prefs.deviceId, newMsgs).getOrNull()
                }.getOrNull()
                if (ok != null) {
                    prefs.toneLastUploadedAtMs = now
                    if (ok.totalInPool > 0) prefs.toneTotalUploadedCount = ok.totalInPool
                }
            }
        }

        // MMS(사진/첨부 문자) 감지 (2026-06-06) — 기본 문자앱이 아니라 브로드캐스트로 못 받아
        //   "오늘 신규"에서 누락됐음(SmsReceiver 는 SMS 만). 시작 시 1회 스캔 + content://mms 변경 감시로
        //   캐시에 머지 → MMS 로 처음 연락온 번호도 신규/목록에 잡힘. READ_SMS 로 읽기 가능(기본앱 전환 불필요).
        appScope.launch { syncMmsContacts() }
        // 2026-06-07 사장님 통점: 새 문자가 "오늘 신규"에 안 잡힘 — SmsReceiver 가 백그라운드/도즈에서
        //   누락되면 캐시가 갱신 안 되고, 풀스캔은 첫 설치 때만 돌아 보충이 없었음.
        //   해결: 앱 켤 때 + 60초마다 최근 SMS 를 캐시에 머지(self-heal) → 놓친 문자도 곧 잡힘.
        appScope.launch { syncSmsContacts() }
        runCatching {
            val mmsObserver = object : android.database.ContentObserver(
                android.os.Handler(android.os.Looper.getMainLooper())
            ) {
                override fun onChange(selfChange: Boolean) {
                    mmsSyncJob?.cancel()
                    // 두 번 스캔: 알림 빨리(450ms) + 늦게 끝나는 다운로드 보강(+5초).
                    //   큰 사진 MMS 는 삼성이 저장을 여러 번에 나눠 알려, 첫 스캔 땐 아직 본문/주소가 안 박힌 케이스가 있음.
                    //   → 챗은 저장 즉시 뜨는데 알림만 1.2초 늦어 "푸시가 한박자 느림" 신고. 우리가 기본앱이면 저장이 완전하니 단축. (2026-07-19 사장님)
                    mmsSyncJob = appScope.launch {
                        delay(450); syncMmsContacts(); notifyNewInboxMms()
                        delay(5000); syncMmsContacts(); notifyNewInboxMms()
                    }
                }
            }
            // 삼성 메시지(기본앱)가 MMS 다운로드→저장 시 '변경'을 알리는 URI 가 기종마다 다름:
            //   content://mms(직접) / content://mms-sms(SMS·MMS 통합) / content://mms/inbox.
            //   하나(content://mms)만 관찰하면 그 알림을 놓쳐 감지가 60초 폴링까지 밀림(사장님 "1분/2분 들쭉날쭉"의 2차 원인).
            //   세 URI 모두 같은 observer·같은 debounce 잡으로 등록 → 어느 경로로 알리든 ~1초 안에 감지. (2026-07-02 사장님)
            for (u in listOf("content://mms-sms", "content://mms", "content://mms/inbox")) {
                runCatching {
                    contentResolver.registerContentObserver(
                        android.net.Uri.parse(u), true, mmsObserver
                    )
                }
            }
        }

        // content://sms 실시간 감지 (2026-06-14 사장님 통점: 기본 문자앱으로 대화하면 RING-GO 에 바로 반영 안 됨).
        //   SmsReceiver 는 "수신"만 잡고 "발신(기본 문자앱에서 보냄)"은 못 잡아 상담함이 60초/콜드스타트 때까지 stale.
        //   SMS provider 변경(수신·발신·읽음 무엇이든)을 감지해 캐시 머지 → ~1초 안에 상담함 최신화.
        runCatching {
            val smsObserver = object : android.database.ContentObserver(
                android.os.Handler(android.os.Looper.getMainLooper())
            ) {
                override fun onChange(selfChange: Boolean) {
                    smsSyncJob?.cancel()
                    smsSyncJob = appScope.launch { delay(1200); syncSmsContacts() }
                }
            }
            contentResolver.registerContentObserver(
                android.net.Uri.parse("content://sms"), true, smsObserver
            )
        }

        // content://call_log 실시간 감지 (2026-06-14 사장님: 통화도 문자처럼 즉시 반영되게).
        //   통화상태 리스너가 끝에 기록을 만들지만 OEM 백그라운드 정책으로 놓칠 때가 있음.
        //   시스템이 통화기록을 쓰면 감지 → syncRecentCallLog 로 누락분 보강(dedup). 앱 떠있어도 즉시 최신화.
        runCatching {
            val callObserver = object : android.database.ContentObserver(
                android.os.Handler(android.os.Looper.getMainLooper())
            ) {
                override fun onChange(selfChange: Boolean) {
                    callLogSyncJob?.cancel()
                    callLogSyncJob = appScope.launch {
                        delay(1500)
                        runCatching {
                            container.callRecordRepository.syncRecentCallLog(
                                this@CallFollowCrmApplication, limit = 20
                            )
                        }
                    }
                }
            }
            contentResolver.registerContentObserver(
                android.provider.CallLog.Calls.CONTENT_URI, true, callObserver
            )
        }

        // 유령 중복 통화기록 정리 (2026-07-08 사장님 "통화 1건인데 카드 2개") — 과거 race 로 샌 중복을 앱 켤 때 self-heal.
        //   신규 중복은 CallRecordRepository.insertDeduped(Mutex) 로 원천 차단. 데이터(요약/녹음) 붙은 row 는 안 건드림.
        appScope.launch { runCatching { container.callRecordRepository.cleanupPhantomDuplicates() } }

        // 계약금 이중곱 오염 보정 (2026-07-09 사장님 "계약금 100,000만원") — 2026-07-04~ intake 계약금 ×10000 이중적용된 row 를 앱 켤 때 1회 보정.
        //   신규 오염은 IntakeSyncManager fixed 재환산 제거로 차단. 조건 엄격(만원배수+1억↑+총액초과)이라 정상값 미영향.
        appScope.launch { runCatching { container.customerRepository.healCorruptedDeposits() } }

        // 자동문자 인코딩 손상 자가복구 (2026-07-22 베타 D-1 문자 �깨짐) — 손상된 자동문자 pref 를 기본값으로 되돌림.
        //   ⚠️ 동기 호출: 홈 D-1 카드가 켜자마자 이 값을 그리므로, UI/워커가 읽기 전에 청소가 끝나야 함(async 경합 방지).
        //   비용 = 짧은 문자열 4개 스캔(마이크로초). 그물 넓힘은 AppPreferences.looksEncodingCorrupted 참고.
        runCatching { container.preferences.healCorruptedAutoTexts() }

        // 저장된 연락처 이름 반영 (2026-07-21 사장님) — 이름 비어있는 고객을 기기 연락처(삼성)에서 채움.
        //   READ_CONTACTS 없으면 no-op. 자체 저장 이름은 안 건드림. name 쓰는 모든 표시 자리가 자동 반영.
        appScope.launch { runCatching { container.customerRepository.fillBlankNamesFromContacts(this@CallFollowCrmApplication) } }

        // 오늘의 현장 상시 알림 (2026-07-10 사장님) — 앱 시작 시 갱신(오늘 현장 있으면 상단 고정, 없으면 내림). 주기 갱신은 ReminderWorker.
        appScope.launch { runCatching { com.detailline.callfollowcrm.service.ReminderWorker.refreshTodaySites(this@CallFollowCrmApplication, container) } }

        // 상담함/문자함 분류 백필 (2026-07-11 사장님) — 기존 문자(광고·대표번호·서비스알림)를 로컬 규칙으로 문자함에 분류.
        //   Haiku 대량호출 없이 로컬만(통화요약 신규설치 burst 교훈). classifyLocal 은 idempotent(변화 없으면 noop).
        //   저장 고객이 생기면 자동 상담함 복귀. adAllowlist("광고 아님" 예외)는 상담함으로 영구 보호 이관.
        appScope.launch {
            delay(6_000)   // 풀스캔/머지가 sms 캐시를 채운 뒤
            runCatching {
                val contacts = container.smsContactCacheRepository.observeAll(limit = 500).first()
                classifyCachedContacts(contacts)
            }
            runCatching {
                for (suf in container.preferences.adAllowlistSuffixes) {
                    container.threadBucketRepository.protectAsConsult(suf)
                }
            }
        }

        // 2026-05-28 사장님 통점 fix: 정적 BroadcastReceiver (CallStateReceiver) 가
        //   Android 12+ / OneUI 에서 누락되는 케이스 多 → 통화 종료 감지 실패.
        //   Application 에서 TelephonyCallback (Android 12+) / PhoneStateListener (이하) 동적 등록 →
        //   백그라운드 정책 영향 적고, BroadcastReceiver 와 이중 안전망.
        //   권한 없으면 silent skip.
        registerCallStateListener()

        // FCM 토큰 서버 등록 — 즉시 푸시(협업 요청)용. bizPhone 있을 때만. RingGoFcmService.onNewToken 보강.
        //   docs/SERVER_HANDOFF_fcm_push.md. 실패해도 안전(폴링 알림 안전망).
        run {
            val phone = container.preferences.bizPhone.trim()
            if (phone.isNotBlank()) {
                runCatching {
                    com.google.firebase.messaging.FirebaseMessaging.getInstance().token
                        .addOnSuccessListener { token ->
                            appScope.launch { runCatching { container.pushRegisterRepository.register(phone, token) } }
                        }
                }
            }
        }

        // 시공접수서 제출 폴링 — 앱이 '화면에 보이는 동안'만 60초마다 새 제출 동기화 → 고객 카드 반영 + 알림.
        //   ⚡ 백그라운드/화면 꺼짐엔 스킵(배터리·발열): 그때 새 접수/팀/협업 전달은 FCM 즉시푸시 + ReminderWorker(~3h)가 커버.
        //     예전엔 while(true) 가 앱 수명 내내 매분 서버 5번 GET → 종일 낭비였음. (2026-08-11 성능감사 rank1)
        //   첫 동기화는 콜드스타트 즉시 1회.
        appScope.launch {
            syncAllOnce()
            while (true) {
                delay(60_000)
                if (isForeground) syncAllOnce()
            }
        }

        // 시간 기반 알림(시공 D-1 등) — WorkManager 주기 실행(앱 종료 상태에서도).
        scheduleReminders()

        // 🕐 예약 문자 — 알람은 재부팅·업데이트 때 사라지니 켤 때마다 다시 건다. 지나버린 건 즉시 보냄.
        appScope.launch {
            runCatching { com.detailline.callfollowcrm.service.ScheduledSmsScheduler.rearmAll(this@CallFollowCrmApplication) }
            runCatching { container.scheduledSmsRepository.pruneOld() }
        }

        // 본폰 미러 링크 (2026-07-13) — 일정/직접현금 변경을 30초 디바운스로 서버 스냅샷 전송(옵트인일 때만).
        //   ReminderWorker(~3h) 가 앱 종료 상태 백업. 꺼져 있으면 조용히 skip.
        container.mirrorSyncManager.start(appScope)

        // 시공막내 웹 사진 캘린더 뷰어 (2026-08-13) — 웹 로그인 상태면 일정 변경을 30초 디바운스로 서버 피드 전송.
        //   웹 안 쓰면(webViewerActive=false) 조용히 skip. 미러와 독립.
        container.webFeedSyncManager.start(appScope)

        // 웹 로그인 상태면 폰에 쌓인 현장사진을 서버로 백필 업로드(전부 웹서 보이게). 안 켜졌으면 즉시 skip.
        container.ownerPhotoUploadManager.kick(appScope)

        // 📮 우체통 비우기 — 오프라인에서 보내다 만 협업 명령을 길 뚫렸으면 마저 보낸다.
        //   (넣은 직후·화면복귀·60초·네트워크복구·ReminderWorker 가 전부 outbox.kick() 하나를 부른다. §4-B)
        container.outbox.kick()

        // 구글 캘린더 연동 (2026-08-31, 본폰 미러링 대체) — 연결돼 있으면 앱 켤 때 시공/AS 일정을
        //   구글 "시공막내" 캘린더에 1회 반영(이전 세션에 잡은 일정도 최신 유지). 미연결이면 조용히 skip.
        if (container.preferences.googleCalendarConnected) {
            appScope.launch { runCatching { container.calendarSyncManager.syncAll() } }
        }
        // 그 뒤로는 **자동**으로 — 일정·메모·금액·주소가 바뀌면 알아서 올라간다. (2026-09-16 사장님)
        //   "새 일정이 등록되거나 하면 알아서 동기화되어야하는거 아닌가… 내가 눌러주는게 맞나"
        //   연결 안 돼 있으면 아무것도 안 함. 연결 직후부터는 별도 조작 없이 계속 따라간다.
        com.detailline.callfollowcrm.data.calendar.CalendarAutoSync(
            connected = { container.preferences.googleCalendarConnected },
            customers = container.customerRepository.observeAll(),
            syncAll = { container.calendarSyncManager.syncAll() },
            simpleEvents = container.simpleEventRepository.observeAll(),
            jobs = container.jobRepository.observeAll(),
        ).start(appScope)

        // 현장 도착 지오펜스 — 다가오는 시공 현장 5km 등록(권한·토글 있을 때만).
        appScope.launch {
            runCatching { com.detailline.callfollowcrm.service.GeofenceManager.refresh(this@CallFollowCrmApplication) }
        }

        // 사용자 여정 이벤트 — 30초마다 버퍼를 모아 서버로 배치 전송(admin 타임라인). (2026-06-23 사장님)
        //   ⚡ 포그라운드일 때만 flush — 여정 이벤트는 UI 사용 중에만 쌓이므로 백그라운드 POST 는 낭비. (2026-08-11 성능감사)
        appScope.launch {
            while (true) {
                delay(30_000)
                if (isForeground) runCatching { container.journeyEventRepository.flush(container.preferences.bizPhone) }
            }
        }
    }

    /**
     * 마우스 휠/hover 크래시 안전망 (2026-06-23 사장님 — 안드로이드 스튜디오 미러링에서 휠 굴리면 앱이 바로 꺼짐).
     *   "java.lang.IllegalStateException: The ACTION_HOVER_EXIT event was not cleared" 는 마우스/미러링/DeX 의
     *   hover 이벤트를 Compose 가 내부 Handler 로 '예약 실행'한 뒤 화면이 바뀌면 터지는 프레임워크 버그
     *   (Compose 1.6.x). MainActivity.dispatchGenericMotionEvent 에서 hover 를 막지만, 다이얼로그·바텀시트는
     *   '별도 윈도우'라 그 막이 안 닿고, 이미 예약된 runnable 은 막아도 늦게 터진다.
     *   → 메인 스레드 루프를 감싸 *이 특정 hover 예외만* 삼키고(다른 예외는 그대로 던져 정상 크래시 유지) 앱을
     *   계속 살린다. 터치 사용자(실제 고객)는 hover 자체가 없어 절대 안 걸린다.
     */
    private fun installMainThreadHoverCrashGuard() {
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            while (true) {
                try {
                    android.os.Looper.loop()
                } catch (t: Throwable) {
                    // 삼킬 대상인지 + 그물이 폭주 중은 아닌지 — 판단은 ComposeCrashNet (폰 없이 시험 가능한 자리).
                    if (!com.detailline.callfollowcrm.util.ComposeCrashNet.isKnownHarmless(t)) throw t
                    if (!swallowThrottle.allow(android.os.SystemClock.elapsedRealtime())) {
                        android.util.Log.e("HoverCrashGuard", "10초에 30번 넘게 삼켰다 — 진짜 고장으로 보고 그대로 터뜨림")
                        throw t
                    }
                    android.util.Log.w("HoverCrashGuard", "Compose 프레임워크 무해 예외 삼킴(hover/prefetch) — 앱 유지", t)
                    // 루프 재진입 → 앱 계속 살아있음.
                }
            }
        }
    }

    /** 그물이 폭주하지 않게 하는 한도 — 판단은 [ComposeCrashNet.Throttle]. */
    private val swallowThrottle = com.detailline.callfollowcrm.util.ComposeCrashNet.Throttle()

    /** content://mms 변경 감시 debounce 용 잡. */
    private var mmsSyncJob: kotlinx.coroutines.Job? = null
    private var smsSyncJob: kotlinx.coroutines.Job? = null
    private var callLogSyncJob: kotlinx.coroutines.Job? = null

    /**
     * 폴링 1회분(접수서·팀·협업·SMS/MMS self-heal)을 즉시 한 번 실행.
     *   60초 루프 + 앱 복귀(ON_RESUME) 양쪽이 호출 → 백그라운드 동안 멈춰 있던 동기화를 화면 돌아오는 즉시
     *   1회 돌려서, 놓친 새 문자/접수/협업을 바로 반영(앱 껐다 켠 것과 같은 효과).
     *   (2026-06-28 사장님: "알림은 오는데 앱엔 반영 안 되고, 껐다 켜야 반영됨")
     */
    private val syncMutex = kotlinx.coroutines.sync.Mutex()

    suspend fun syncAllOnce() {
        // 60초 폴링 + 화면복귀(ON_RESUME) + FCM 이 같은 sync 를 동시에 돌리면 하위 레이스(중복·유실·이중차감).
        //   single-flight: 이미 도는 중이면 이번 호출 skip(진행 중 실행이 곧 전부 커버). (2026-07-30 버그감사)
        if (!syncMutex.tryLock()) return
        try {
        runCatching { container.intakeSyncManager.sync(this) }
        runCatching { container.intakeSyncManager.backfillInflowOnce() }   // 🔎 유입경로 저장 전 옛 접수서 1회 채움(멱등·네트워크 되면)
        runCatching { container.teamEventCenter.poll(this) }
        runCatching { container.collabEventCenter.poll(this) }
        runCatching { container.collabEventCenter.pollInvites(this) }
        runCatching { container.mirrorSyncManager.pollShareRequests(this) }
        runCatching { container.outbox.kick() }   // 📮 못 보낸 협업 명령 비우기(화면 보이는 동안 60초마다)
        runCatching { syncSmsContacts() }
        runCatching { syncMmsContacts() }
        } finally { syncMutex.unlock() }
    }

    /** 앱 복귀(ON_RESUME) 시 호출 — 위 동기화를 백그라운드로 1회 실행(논블로킹). */
    fun requestSyncNow() {
        appScope.launch { syncAllOnce() }
    }

    /** 최근 SMS 연락처를 캐시에 머지 — SmsReceiver 가 놓친 문자도 "오늘 신규"·목록에 잡히게. */
    private suspend fun syncSmsContacts() {
        val contacts = runCatching {
            container.smsRepository.queryRecentContacts(scanLimit = 2000, contactLimit = 200)
        }.getOrDefault(emptyList())
        for (c in contacts) runCatching { container.smsContactCacheRepository.upsertOne(c) }
    }

    /** 캐시 연락처 로컬 분류. MMS 스캔은 lastBody 가 placeholder(MMS_PLACEHOLDER_BODY)라 [Web발신] 등 광고
     *  표식이 가려짐 → 진짜 본문을 읽어 분류(안 그러면 사진 없는 웹발신 광고 MMS 가 '답장 기다려요'에 샘). (2026-09-01 사장님) */
    private suspend fun classifyCachedContacts(
        contacts: List<com.detailline.callfollowcrm.data.repository.SmsRepository.SmsContact>
    ) {
        for (c in contacts) {
            val saved = runCatching { container.customerRepository.findByPhone(c.address) != null }.getOrDefault(false)
            val body = if (c.lastBody == com.detailline.callfollowcrm.data.repository.SmsRepository.MMS_PLACEHOLDER_BODY) {
                runCatching { container.smsRepository.latestMmsBody(c.address) }.getOrNull() ?: c.lastBody
            } else c.lastBody
            runCatching { container.threadBucketRepository.classifyLocal(c.address, body, saved, c.hasOwnerReply) }
        }
    }

    /** 최근 MMS 연락처를 캐시에 머지 — MMS 로 처음 연락온 번호도 "오늘 신규"·목록에 잡히게. */
    private suspend fun syncMmsContacts() {
        val contacts = runCatching {
            container.smsRepository.queryRecentMmsContacts(mmsScanLimit = 120, contactLimit = 120)
        }.getOrDefault(emptyList())
        for (c in contacts) runCatching { container.smsContactCacheRepository.upsertOne(c) }
    }

    /**
     * 새 '수신 MMS'(사진 포함) 알림 — 사진만 온 MMS 는 SmsReceiver(SMS 전용)·WAP_PUSH(기본앱 전용)로 못 잡아
     *   지금껏 알림이 안 떠 고객을 놓쳤음. ContentObserver 가 감지한 김에 여기서 알림을 띄운다. (2026-07-03 사장님)
     *   lastNotifiedMmsMs 이후 도착한 inbox MMS 만, 스팸·알림OFF 는 건너뜀. 중복은 마커로 방지.
     */
    private suspend fun notifyNewInboxMms() {
        val prefs = container.preferences
        if (!prefs.incomingSmsNotifyEnabled) return
        val since = prefs.lastNotifiedMmsMs
        if (since <= 0L) { prefs.lastNotifiedMmsMs = System.currentTimeMillis(); return }
        val newMms = runCatching { container.smsRepository.queryInboxMmsSince(since, limit = 10) }
            .getOrDefault(emptyList())
        if (newMms.isEmpty()) return
        // 같은 MMS 두 번 알림 방지(버그감사 2026-07-30): 삼성이 '받음표시(내용無)→다운로드완료(내용有, date 갱신)' 2단계로
        //   저장해서 date 마커만으론 같은 문자를 새 문자로 재알림함. → ② 내용 없는 단계 skip + ① _id 로 1회 보장.
        val notifiedIds = prefs.notifiedMmsIds
        val freshIds = ArrayList<String>()
        var maxMs = since
        // 오래된→최신 순으로 띄워 최신이 위로.
        for (m in newMms.sortedBy { it.dateMs }) {
            if (m.dateMs <= since) continue
            maxMs = maxOf(maxMs, m.dateMs)
            if (com.detailline.callfollowcrm.util.SpamPrefix.isSpam(m.sender, prefs.spamPrefixes)) continue
            // ② 아직 내용이 안 내려온 '받음표시' 단계 → 알림 skip(내용 오면 그때 1회). 그 사이 삼성 기본앱 알림이 공백 커버.
            if (m.preview == "새 문자를 보냈어요") continue
            // ① 이미 알린 MMS(_id) → skip. date 가 단계마다 바뀌어도 같은 문자는 한 번만.
            val key = m.mmsId.toString()
            if (key in notifiedIds || key in freshIds) continue
            // ③ 이미 읽은 MMS(사장님이 삼성 기본앱 등에서 먼저 읽음)면 뒤늦은 알림 skip.
            //   MMS 는 2단계(신호→다운로드 몇 초)라, 다운로드 감지 시점엔 이미 읽었을 수 있음 → "읽었는데 몇 초 뒤 딩동" 방지. (2026-08-01 사장님)
            if (m.read) { freshIds.add(key); continue }
            val customer = runCatching { container.customerRepository.findByPhone(m.sender) }.getOrNull()
            // 🔕 「광고·스팸은 알림 안 울리기」(기본 OFF) — 확실한 광고(DefiniteAd 한 곳)면 알림만 건너뛰고 '알린 것'으로 친다.
            //   인증번호·입금·택배·저장 고객은 DefiniteAd 가 절대 안 잡는다. (2026-10-16 사장님 A안)
            if (prefs.adSilentPush) {
                val silentReason = com.detailline.callfollowcrm.domain.inbox.DefiniteAd.reason(
                    body = m.preview, address = m.sender, isSavedCustomer = customer != null,
                    spamPrefixes = prefs.spamPrefixes, spamKeywords = prefs.spamKeywords
                )
                if (silentReason != null) {
                    android.util.Log.i("MmsNotify", "알림 안 울림(광고·$silentReason) — ${com.detailline.callfollowcrm.util.LogRedact.phone(m.sender)}")
                    freshIds.add(key); continue
                }
            }
            val categoryLabel = customer?.categoryId?.let { cid ->
                runCatching { container.categoryRepository.findById(cid)?.name }.getOrNull()
            }
            runCatching {
                NotificationHelper.showIncomingSms(
                    context = this,
                    phone = m.sender,
                    displayName = customer?.name,
                    body = m.preview,
                    receivedAtMs = m.dateMs,
                    categoryLabel = categoryLabel,
                    // 신규 문의음·제목 — SMS·MMS훅과 **같은 판정**(NewInquiry, §12). 전엔 `customer == null` 만 봐서
                    //   대화 중(미저장) 번호가 사진 보낼 때마다 신규로 떴다. (2026-11-06 사장님) firstDate 로 봐 순서에 안전.
                    isNewCustomer = runCatching {
                        container.smsContactCacheRepository.isNewInquiry(
                            com.detailline.callfollowcrm.util.PhoneKey.of(m.sender), customer != null, m.dateMs
                        )
                    }.getOrDefault(customer == null),
                    customerId = customer?.id   // 탭 시 그 고객으로 정확히 열기. (2026-08-11 알림 감사)
                )
            }
            freshIds.add(key)
        }
        prefs.lastNotifiedMmsMs = maxMs
        // 80 → 500: 삼성 2단계(날짜 갱신)로 옛 MMS 가 다시 '새 것'처럼 보여도, _id 가 이 창에 남아 있으면 재알림 안 됨.
        //   80 은 너무 작아 아이디가 밀려나 밤에 재알림되던 것. (2026-10-05 사장님 "읽은 문자가 밤에 또 뜸")
        if (freshIds.isNotEmpty()) prefs.notifiedMmsIds = (notifiedIds + freshIds).toList().takeLast(500).toSet()
    }

    /** 시공 D-1 등 리마인더 — 주기 워커(~3시간) + 앱 켤 때 1회 즉시 점검. */
    private fun scheduleReminders() {
        runCatching {
            val wm = androidx.work.WorkManager.getInstance(this)
            val periodic = androidx.work.PeriodicWorkRequestBuilder<com.detailline.callfollowcrm.service.ReminderWorker>(
                3, java.util.concurrent.TimeUnit.HOURS
            ).build()
            wm.enqueueUniquePeriodicWork(
                "reminders", androidx.work.ExistingPeriodicWorkPolicy.UPDATE, periodic
            )
            wm.enqueue(
                androidx.work.OneTimeWorkRequestBuilder<com.detailline.callfollowcrm.service.ReminderWorker>().build()
            )
            // 마감 브리핑은 밤 9시 정조준 전용 워커로 예약(주기워커 위상함정·랜덤시각 회피). (2026-07-30 버그감사)
            com.detailline.callfollowcrm.service.ReminderWorker.scheduleDailyBrief(this)
        }
    }

    /**
     * OFFHOOK/RINGING → IDLE 전이 = 통화 종료 시그널.
     *   CallStateReceiver 와 동일 로직 (1.5초 대기 → CallLog 폴링 → Room INSERT).
     *   중복 INSERT 위험은 dao.countByPhoneAndStarted 가 차단.
     *
     * 권한: READ_PHONE_STATE (Manifest 박혀있음, 일반적으로 onboarding 시 grant).
     *   미부여 시 listen() 호출 자체는 안전하지만 idle 만 받음 → 의미 X. 그래서 권한 체크 후 등록.
     */
    private fun registerCallStateListener() {
        val granted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) return

        val tm = getSystemService(TELEPHONY_SERVICE) as? TelephonyManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // Android 12+ — TelephonyCallback (PhoneStateListener 는 deprecated).
            // ⚠️ TelephonyCallback 참조/생성은 반드시 SDK_INT >= S 인 별도 함수 안에서만.
            //   Application 클래스의 멤버 필드로 두면 Android 11 이하 ART verifier 가
            //   Application 인스턴스화 시점에 그 클래스를 미리 resolve 하다가
            //   NoClassDefFoundError 로 앱이 시작도 못 한다 (2026-05-28 S9/Android10 crash).
            registerTelephonyCallbackS(tm)
        } else {
            @Suppress("DEPRECATION")
            tm.listen(phoneStateListener, PhoneStateListener.LISTEN_CALL_STATE)
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun registerTelephonyCallbackS(tm: TelephonyManager) {
        val cb = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
            override fun onCallStateChanged(state: Int) {
                handleCallState(state)
            }
        }
        try {
            tm.registerTelephonyCallback(mainExecutor, cb)
        } catch (_: SecurityException) {
            // 일부 OEM 정책 — silent skip
        }
    }

    // 직전 상태 — 전이 판정용. Volatile 안 써도 되지만 안전망.
    @Volatile private var lastCallState: Int = TelephonyManager.CALL_STATE_IDLE

    /** 통화 종료 시 호출 — CallStateReceiver 와 본질 동일. 중복 INSERT 는 dedup 이 차단. */
    private fun onCallEnded() {
        appScope.launch {
            // CallLog 가 비동기 작성 — 짧게 대기.
            delay(1500)
            val ctx = this@CallFollowCrmApplication
            val recent = CallLogHelper.queryLatest(ctx) ?: return@launch
            val phone = recent.phoneNumber.ifBlank { return@launch }
            // dedup — 이미 BroadcastReceiver 가 박았으면 syncFromCallLog 가 0 반환 (skip).
            // 그 외엔 새 row INSERT → Room observe 가 자동 emit → HomeScreen 갱신.
            runCatching { container.callRecordRepository.syncFromCallLog(ctx, phone) }
        }
    }

    @Suppress("DEPRECATION")
    private val phoneStateListener = object : PhoneStateListener() {
        override fun onCallStateChanged(state: Int, phoneNumber: String?) {
            handleCallState(state)
        }
    }

    private fun handleCallState(state: Int) {
        val prev = lastCallState
        lastCallState = state
        val ended = state == TelephonyManager.CALL_STATE_IDLE &&
            (prev == TelephonyManager.CALL_STATE_OFFHOOK || prev == TelephonyManager.CALL_STATE_RINGING)
        if (ended) onCallEnded()
    }
}
