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
}
