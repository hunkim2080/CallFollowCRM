package com.detailline.callfollowcrm.domain.care

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class CareRemindersTest {

    private fun atStart(y: Int, m1to12: Int, d: Int): Long =
        Calendar.getInstance().apply { clear(); set(y, m1to12 - 1, d, 0, 0, 0) }.timeInMillis

    private val now = atStart(2027, 1, 1)

    private fun call(text: String, phone: String = "010-1234-5678", name: String? = "김손님", ms: Long = now) =
        CareSource(customerId = 1, phone = phone, name = name, text = text, sourceMs = ms, kind = CareKind.CALL)

    private fun sms(text: String, phone: String = "010-1234-5678", name: String? = "김손님", ms: Long = now) =
        CareSource(customerId = 1, phone = phone, name = name, text = text, sourceMs = ms, kind = CareKind.SMS)

    @Test fun `창 안의 날짜만 올린다`() {
        val items = CareReminders.build(
            sources = listOf(
                call("1월 3일에 하려고요"),          // 창 안(D+2)
                call("1월 20일에 하려고요", phone = "010-2222-3333", name = "박손님")  // 창 밖
            ),
            dismissed = emptySet(), daysBefore = 5, nowMs = now
        )
        assertEquals(1, items.size)
        assertEquals(atStart(2027, 1, 3), items[0].dueDateMs)
        assertEquals("김손님", items[0].name)
    }

    @Test fun `같은 손님 같은 날은 통화 우선 한 줄`() {
        val items = CareReminders.build(
            sources = listOf(
                sms("1월 3일에 하려고요"),
                call("1월 3일에 하려고요")
            ),
            dismissed = emptySet(), daysBefore = 5, nowMs = now
        )
        assertEquals(1, items.size)
        assertEquals(CareKind.CALL, items[0].kind)
    }

    @Test fun `나중에 접은 건 제외`() {
        val first = CareReminders.build(listOf(call("1월 4일에 하려고요")), emptySet(), 5, now)
        assertEquals(1, first.size)
        val dismissedKey = first[0].key
        val after = CareReminders.build(listOf(call("1월 4일에 하려고요")), setOf(dismissedKey), 5, now)
        assertTrue(after.isEmpty())
    }

    @Test fun `날짜 없으면 안 올린다`() {
        val items = CareReminders.build(listOf(call("그냥 상담만 했어요")), emptySet(), 5, now)
        assertTrue(items.isEmpty())
    }

    @Test fun `며칠전 0이면 오늘 날짜만`() {
        val items = CareReminders.build(
            sources = listOf(call("1월 1일에 하려고요"), call("1월 3일에 하려고요", phone = "010-9", name = "이손님")),
            dismissed = emptySet(), daysBefore = 0, nowMs = now
        )
        assertEquals(1, items.size)
        assertEquals(atStart(2027, 1, 1), items[0].dueDateMs)
    }

    @Test fun `가까운 날 먼저 정렬`() {
        val items = CareReminders.build(
            sources = listOf(
                call("1월 5일에 하려고요", phone = "010-5", name = "다"),
                call("1월 2일에 하려고요", phone = "010-2", name = "가")
            ),
            dismissed = emptySet(), daysBefore = 7, nowMs = now
        )
        assertEquals(2, items.size)
        assertEquals(atStart(2027, 1, 2), items[0].dueDateMs)
        assertEquals(atStart(2027, 1, 5), items[1].dueDateMs)
    }

    // ── 날짜 앵커링: 옛 글의 「N일」이 오늘 기준으로 굴러오지 않는다 (2027-01-01 사장님 신고) ──

    @Test fun `옛 통화(11월)의 '3일'은 올해 1월로 굴러오지 않는다`() {
        val nov5 = atStart(2026, 11, 5)
        // 옛 로직이면 오늘(1/1) 기준 1/3 로 풀려 창(1/1~1/6)에 떴다. 말한 시점(11/5) 기준이면 12/3(과거) → 안 뜬다.
        val items = CareReminders.build(
            sources = listOf(call("3일에 시공하려고요", ms = nov5)),
            dismissed = emptySet(), daysBefore = 5, nowMs = now
        )
        assertTrue("끝난 옛 날짜가 미래로 굴러오면 안 된다", items.isEmpty())
    }

    @Test fun `최근(12월 말) 통화의 '3일'은 1월 3일로 올라온다`() {
        val dec28 = atStart(2026, 12, 28)
        val items = CareReminders.build(
            sources = listOf(call("3일에 시공하려고요", ms = dec28)),
            dismissed = emptySet(), daysBefore = 5, nowMs = now
        )
        assertEquals(1, items.size)
        assertEquals(atStart(2027, 1, 3), items[0].dueDateMs)
    }

    // ── ⓐ 문자 노이즈 필터 ──

    @Test fun `손님 휴대폰 문자는 후보, 광고·인증·서비스번호는 제외`() {
        assertTrue(CareReminders.isCareworthySms("화장실 시공 3일에 가능할까요?", "010-2240-5567", false))
        assertTrue("서비스번호 은행 알림 제외", !CareReminders.isCareworthySms("[HANPASS] No.123 Auto debit", "15220767", false))
        assertTrue("인증번호 제외", !CareReminders.isCareworthySms("[Web발신] [시공막내] 인증번호 [123] 입력해주세요", "01080056674", false))
        assertTrue("저장 고객이면 무조건 포함", CareReminders.isCareworthySms("인증번호 [123]", "01080056674", true))
    }
}
