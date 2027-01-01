package com.detailline.callfollowcrm.domain.care

import com.detailline.callfollowcrm.util.DateTimeUtils
import com.detailline.callfollowcrm.util.PhoneKey
import com.detailline.callfollowcrm.util.isLikelyAd
import com.detailline.callfollowcrm.util.isProtectedNotice

/** ⑦ 챙길거리의 재료(통화요약 한 건 / 문자 한 통). */
data class CareSource(
    val customerId: Long?,
    val phone: String,
    val name: String?,
    val text: String,
    val sourceMs: Long,
    val kind: CareKind
)

enum class CareKind { CALL, SMS }

/** ⑦ 홈 「오늘 챙길거리」 한 줄. */
data class CareItem(
    val key: String,
    val customerId: Long?,
    val phone: String,
    val name: String?,
    val dueDateMs: Long,
    val quote: String,
    val kind: CareKind,
    val sourceMs: Long
)

/**
 * ⑦ 통화요약·문자에서 **손님이 말한 날짜**를 뽑아, 그 며칠 전부터 홈에 올릴 「챙길거리」로 묶는다. (2026-12-31 사장님)
 *   - 날짜 뽑기는 [MentionedDate] (지어내기 0). 안 뽑히면 안 올린다.
 *   - 보이는 창 = 오늘 ~ (오늘 + daysBefore일). 즉 "손님이 말한 날 daysBefore일 전부터 그날까지".
 *   - 같은 손님+같은 날은 한 줄(통화 우선). 「나중에」로 접은 건(dismissed) 제외.
 * 순수 함수 — 단위 시험 [CareRemindersTest].
 */
object CareReminders {

    private const val DAY_MS = 24L * 60 * 60 * 1000

    fun build(
        sources: List<CareSource>,
        dismissed: Set<String>,
        daysBefore: Int,
        nowMs: Long
    ): List<CareItem> {
        val todayStart = DateTimeUtils.startOfDay(nowMs)
        val windowEnd = todayStart + daysBefore.coerceAtLeast(0) * DAY_MS
        val byKey = LinkedHashMap<String, CareItem>()

        for (src in sources) {
            // 날짜는 **말한 시점(sourceMs)** 기준으로 푼다 — 옛 글의 「20일」이 다가오는 20일로 굴러오지 않게. (§MentionedDate)
            val found = MentionedDate.extract(src.text, src.sourceMs) ?: continue
            val due = found.dueMs
            if (due < todayStart || due > windowEnd) continue      // 창 밖(지났거나 아직 먼 날)
            val who = if (src.phone.isNotBlank()) PhoneKey.of(src.phone) else "c${src.customerId}"
            val key = "care:$who:$due"
            if (key in dismissed) continue
            val item = CareItem(
                key = key,
                customerId = src.customerId,
                phone = src.phone,
                name = src.name,
                dueDateMs = due,
                quote = MentionedDate.snippet(src.text, found),
                kind = src.kind,
                sourceMs = src.sourceMs
            )
            val prev = byKey[key]
            // 같은 날 같은 손님이 통화·문자 둘 다면 통화 우선, 같은 종류면 최신(sourceMs 큰 것).
            if (prev == null ||
                (prev.kind == CareKind.SMS && item.kind == CareKind.CALL) ||
                (prev.kind == item.kind && item.sourceMs > prev.sourceMs)
            ) {
                byKey[key] = item
            }
        }

        return byKey.values.sortedWith(compareBy({ it.dueDateMs }, { it.name ?: it.phone }))
    }

    /**
     * ⓐ 받은 문자가 **손님이 보낸 것**일 수 있나 — 광고·인증번호·은행·짧은 서비스번호는 뺀다. (2027-01-01 사장님 신고)
     *   통화요약과 달리 받은 문자엔 「[Web발신] 인증번호」·「[HANPASS] Auto debit」·당근 로그인 같은 **노이즈**가 섞여,
     *   그 안의 「N일」까지 챙길거리로 끌어오던 것(14개 버그)을 막는다.
     *   - **저장 고객이면 무조건 포함** — 손님 문자는 거르지 않는다(광고 판정 오탐 방지, DefiniteAd 와 같은 1순위).
     *   - 광고([isLikelyAd])·인증/입금/택배([isProtectedNotice])는 제외.
     *   - 휴대폰 번호(010… 10~11자리)만 손님 후보 — 15xx·080·국제발신(00x)·114 같은 서비스번호는 제외.
     *   광고 판정은 기존 공용 그대로(§12) — 여긴 '챙길거리 후보인가'만 조합한다.
     */
    fun isCareworthySms(body: String, address: String, isSavedCustomer: Boolean): Boolean {
        if (isSavedCustomer) return true
        if (isLikelyAd(body, address)) return false
        if (isProtectedNotice(body)) return false
        val digits = address.filter { it.isDigit() }
        return digits.length in 10..11 && digits.startsWith("01")
    }
}
