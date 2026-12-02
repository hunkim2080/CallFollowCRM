package com.detailline.callfollowcrm.domain.sms

import org.junit.Assert.assertEquals
import org.junit.Test

/** 사진 첨부 발송 기록용 본문 — 글이 있으면 글, 없으면 「사진 N장」. 기록·되돌리기가 같은 글자를 써야 한다. */
class PhotoSendBodyTest {

    @Test fun `글이 있으면 그 글 그대로`() {
        assertEquals("안녕하세요 견적 보내드려요", photoSendBody("안녕하세요 견적 보내드려요", 3))
    }

    @Test fun `글이 비면 사진 장수`() {
        assertEquals("사진 2장", photoSendBody("", 2))
        assertEquals("사진 1장", photoSendBody("   ", 1))
    }

    @Test fun `공백만이면 비운 것으로 본다`() {
        // 발송 기록과 되돌리기 쿼리가 같은 글자를 만들어야 하므로 공백도 빈 것으로 취급.
        assertEquals("사진 5장", photoSendBody("\n ", 5))
    }
}
