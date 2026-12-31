package com.detailline.callfollowcrm.domain.care

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Calendar

class MentionedDateTest {

    private fun atStart(y: Int, m1to12: Int, d: Int): Long =
        Calendar.getInstance().apply {
            clear(); set(y, m1to12 - 1, d, 0, 0, 0)
        }.timeInMillis

    private val now = atStart(2027, 1, 1)  // 2027-01-01 로 고정

    @Test fun `달+날 또렷하면 뽑는다`() {
        assertEquals(atStart(2027, 1, 10), MentionedDate.extractDue("1월 10일쯤 하려고요", now))
    }

    @Test fun `날만이라도 일정 의도 낱말 있으면 뽑는다`() {
        // "15일에 입주라 그 전에 끝내고 싶어요" → 다음 15일(1/15)
        assertEquals(atStart(2027, 1, 15), MentionedDate.extractDue("15일에 입주라 그 전에 끝내고 싶어요", now))
    }

    @Test fun `날만 + 가능 의도`() {
        assertEquals(atStart(2027, 1, 10), MentionedDate.extractDue("10일에 가능하세요?", now))
    }

    @Test fun `기간 꼴은 날짜가 아니다 - 정도 걸려`() {
        assertNull(MentionedDate.extractDue("시공은 3일 정도 걸려요", now))
    }

    @Test fun `기간 꼴은 날짜가 아니다 - 5일 전`() {
        assertNull(MentionedDate.extractDue("5일 전에 미리 연락주세요", now))
    }

    @Test fun `의도 낱말 없는 날만은 안 뽑는다`() {
        assertNull(MentionedDate.extractDue("25일 남았습니다", now))
    }

    @Test fun `시각은 날짜가 아니다`() {
        assertNull(MentionedDate.extractDue("오후 3시에 통화했어요", now))
    }

    @Test fun `빈 글은 null`() {
        assertNull(MentionedDate.extractDue(null, now))
        assertNull(MentionedDate.extractDue("", now))
    }

    @Test fun `여러 날짜면 가장 가까운 미래`() {
        // 1월 20일, 2월 3일 → 1월 20일
        assertEquals(atStart(2027, 1, 20), MentionedDate.extractDue("1월 20일 아니면 2월 3일에 할게요", now))
    }

    @Test fun `올해로 지난 달+날은 내년으로 넘어간다`() {
        // 지금 1/1. "1월 1일에 하려고요"는 오늘(>= 오늘0시)이라 오늘로 잡힌다.
        assertEquals(atStart(2027, 1, 1), MentionedDate.extractDue("1월 1일에 하려고요", now))
        // "12월 31일" → 올해 12/31 (미래)
        assertEquals(atStart(2027, 12, 31), MentionedDate.extractDue("12월 31일 시공 가능해요?", now))
    }

    @Test fun `2월 30일 같은 없는 날은 버린다`() {
        assertNull(MentionedDate.extractDue("2월 30일에 하려고요", now))
    }

    @Test fun `달만 있고 날 없으면 안 뽑는다`() {
        assertNull(MentionedDate.extractDue("12월에 했어요", now))
    }

    @Test fun `인용 대목을 짧게 집어낸다`() {
        val f = MentionedDate.extract("다름이 아니라 1월 10일쯤 시공 하려고요 연락주세요", now)!!
        val s = MentionedDate.snippet("다름이 아니라 1월 10일쯤 시공 하려고요 연락주세요", f)
        assert(s.startsWith("1월 10일")) { "snippet=$s" }
    }
}
