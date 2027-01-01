package com.detailline.callfollowcrm.domain.care

import com.detailline.callfollowcrm.util.DateTimeUtils
import java.util.Calendar

/**
 * ⑦ 통화요약·문자 글에서 **손님이 또렷이 말한 날짜**만 뽑는다. (2026-12-31 사장님)
 *
 * 원칙 — **지어내기 0**:
 *  - 「M월 D일」(달+날) = 강한 신호 → 그대로 뽑는다.
 *  - 「D일」(날만) = 약해서 **일정 의도 낱말**(하려·예약·입주·시공…)이 글에 있을 때만 뽑고,
 *    **기간 꼴**(「3일 전」·「5일 걸려」·「이틀/3일 정도」)이면 버린다.
 *  - 상대 표현(「다음 주」·「설 전」·「모레」)은 날짜가 또렷하지 않아 **v1에서는 안 뽑는다**(안 띄우는 게 지어내는 것보다 낫다).
 *  - 과거로 계산되면 버린다 — 기준 시점으로 봐서 지났으면 내년(달만이면 다음 달)으로, 그래도 과거면 null.
 *
 * ⚠️ **기준 시점(refMs) = 그 글을 말한/받은 때**다 — '지금'이 아니다. (2027-01-01 사장님 신고)
 *   「20일」을 **오늘** 기준으로 풀면 **석 달 전 끝난 통화의 날짜가 다가오는 20일로 굴러와** 챙길거리에 낀다.
 *   말한 시점 기준으로 풀면 그날은 과거로 남아, 보이는 창(오늘~며칠)에서 자연히 걸러진다.
 *
 * 반환은 기준 시점 0시 이상에서 **가장 가까운 하루 1건**. 없으면 null. 순수 함수 — 단위 시험은 [MentionedDateTest].
 */
object MentionedDate {

    data class Found(val dueMs: Long, val start: Int, val end: Int)

    private val MONTH_DAY = Regex("""(\d{1,2})\s*월\s*(\d{1,2})\s*일""")
    private val BARE_DAY = Regex("""(\d{1,2})\s*일""")

    // 「D일」 바로 뒤가 기간 꼴이면 날짜가 아니다.
    private val DURATION_AFTER = Regex("""^\s*(전|후|간|째|동안|차|정도|가량|쯤\s*걸|걸|소요|만에|만\s)""")
    // 「D일」을 날짜로 인정하려면 글 어딘가에 일정 의도 낱말이 있어야 한다.
    private val INTENT_WORDS = listOf(
        "하려", "하고 싶", "하고싶", "할게", "할래", "할까", "하면", "하기로", "해주", "해 주", "부탁",
        "예약", "입주", "이사", "시공", "공사", "방문", "가능", "날짜", "그날", "그때", "예정", "쯤", "경"
    )

    /** 기준 시점(refMs = 말한/받은 때) 이후 가장 가까운 날짜 1건(없으면 null). */
    fun extract(text: String?, refMs: Long): Found? {
        if (text.isNullOrBlank()) return null
        val todayStart = DateTimeUtils.startOfDay(refMs)
        val found = ArrayList<Found>()

        // ① 「M월 D일」 — 강한 신호
        val monthDayRanges = ArrayList<IntRange>()
        for (m in MONTH_DAY.findAll(text)) {
            monthDayRanges += m.range
            val month = m.groupValues[1].toIntOrNull() ?: continue
            val day = m.groupValues[2].toIntOrNull() ?: continue
            val due = resolveMonthDay(month, day, refMs, todayStart) ?: continue
            found += Found(due, m.range.first, m.range.last + 1)
        }

        // ② 「D일」(날만) — 의도 낱말 있을 때만, 기간 꼴 제외, 「M월 D일」의 일부면 제외
        val hasIntent = INTENT_WORDS.any { text.contains(it) }
        if (hasIntent) {
            for (m in BARE_DAY.findAll(text)) {
                if (monthDayRanges.any { m.range.first in it }) continue  // 「M월 D일」의 '일' 부분
                // 앞 글자가 숫자면 긴 수의 일부(예 "2026년" 다음) — 건너뜀
                val before = if (m.range.first > 0) text[m.range.first - 1] else ' '
                if (before.isDigit()) continue
                val after = text.substring((m.range.last + 1).coerceAtMost(text.length))
                if (DURATION_AFTER.containsMatchIn(after)) continue  // 「3일 전」·「5일 걸려」 등 기간
                val day = m.groupValues[1].toIntOrNull() ?: continue
                val due = resolveDayOfMonth(day, refMs, todayStart) ?: continue
                found += Found(due, m.range.first, m.range.last + 1)
            }
        }

        return found.minByOrNull { it.dueMs }
    }

    /** 편의 — 날짜 ms 만. */
    fun extractDue(text: String?, refMs: Long): Long? = extract(text, refMs)?.dueMs

    /** 글에서 그 날짜가 들린 대목을 짧게(인용용). */
    fun snippet(text: String, found: Found): String {
        val from = found.start
        val to = (found.end + 16).coerceAtMost(text.length)
        return text.substring(from, to).replace(Regex("""\s+"""), " ").trim()
    }

    /** M월 D일 → 기준 연도/다음 해 중 가장 가까운 날. 유효하지 않은 날(2월 30일 등)·끝내 과거면 null. */
    private fun resolveMonthDay(month: Int, day: Int, refMs: Long, todayStart: Long): Long? {
        if (month !in 1..12 || day !in 1..31) return null
        val base = Calendar.getInstance().apply { timeInMillis = refMs }
        for (yearOffset in 0..1) {
            val c = Calendar.getInstance().apply {
                clear()
                set(base.get(Calendar.YEAR) + yearOffset, month - 1, day, 0, 0, 0)
            }
            if (c.get(Calendar.MONTH) != month - 1 || c.get(Calendar.DAY_OF_MONTH) != day) continue // 2월 30일 등
            if (c.timeInMillis >= todayStart) return c.timeInMillis
        }
        return null
    }

    /** 「D일」(날만) → 기준 달/다음 달 중 가장 가까운 날(기준 시점 이후). */
    private fun resolveDayOfMonth(day: Int, refMs: Long, todayStart: Long): Long? {
        if (day !in 1..31) return null
        val base = Calendar.getInstance().apply { timeInMillis = refMs }
        for (monthOffset in 0..1) {
            val c = Calendar.getInstance().apply {
                clear()
                set(base.get(Calendar.YEAR), base.get(Calendar.MONTH), 1, 0, 0, 0)
                add(Calendar.MONTH, monthOffset)
            }
            val maxDay = c.getActualMaximum(Calendar.DAY_OF_MONTH)
            if (day > maxDay) continue
            c.set(Calendar.DAY_OF_MONTH, day)
            if (c.timeInMillis >= todayStart) return c.timeInMillis
        }
        return null
    }
}
