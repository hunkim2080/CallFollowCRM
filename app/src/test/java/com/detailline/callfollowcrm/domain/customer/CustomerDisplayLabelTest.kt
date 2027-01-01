package com.detailline.callfollowcrm.domain.customer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** ⑩ 표시 이름 토글 — 이름→현장명→번호, 겹치면 뒷자리. (2026-12-30 사장님) */
class CustomerDisplayLabelTest {

    private fun row(
        id: Long,
        name: String? = null,
        addr: String? = null,
        summary: String? = null,
        phone: String = "010-1234-5678",
        digits: String = "01012345678"
    ) = CustomerDisplayLabel.Row(id, name, addr, summary, phone, digits)

    @Test fun `토글 꺼도 이름은 그대로, 이름 없으면 번호(주소 무시)`() {
        val rows = listOf(
            row(1, name = "김철수"),
            row(2, addr = "서울 강남구 역삼동 래미안 101동 1503호", phone = "010-9999-0000")
        )
        val m = CustomerDisplayLabel.labelsFor(rows, showSite = false)
        assertEquals("김철수", m[1])               // 이름은 토글과 무관하게 유지
        assertEquals("010-9999-0000", m[2])        // 이름 없음 + 토글 꺼짐 → 번호(현장명 안 씀)
    }

    @Test fun `토글 꺼도 같은 이름 둘이면 뒷자리로 가른다`() {
        val a = row(1, name = "사장님", digits = "01000003333")
        val b = row(2, name = "사장님", digits = "01000004444")
        val m = CustomerDisplayLabel.labelsFor(listOf(a, b), showSite = false)
        assertTrue(m[1]!!.endsWith("…3333"))
        assertTrue(m[2]!!.endsWith("…4444"))
    }

    @Test fun `이름이 있으면 이름`() {
        val m = CustomerDisplayLabel.labelsFor(listOf(row(1, name = "김철수")), showSite = true)
        assertEquals("김철수", m[1])
    }

    @Test fun `이름 없고 주소 있으면 현장명(동·호수 포함)`() {
        val m = CustomerDisplayLabel.labelsFor(
            listOf(row(1, addr = "수원 하늘채 더퍼스트2단지 224동 101호")), showSite = true
        )
        val label = m[1]!!
        // 파서 출력 전체를 박지 않고, 현장명이 번호가 아니고 동·호수를 담는지만 본다.
        assertTrue("현장명에 동·호수가 와야 한다: $label", label.contains("224동") && label.contains("101호"))
        assertFalse("겹치지 않으면 뒷자리는 안 붙는다", label.contains("…"))
    }

    @Test fun `이름·주소 없으면 ✨요약으로 알아본다`() {
        val m = CustomerDisplayLabel.labelsFor(
            listOf(row(1, summary = "구축 33평·거실·주방", phone = "010-7777-8888")), showSite = true
        )
        assertEquals("구축 33평·거실·주방", m[1])
    }

    @Test fun `이름·주소·요약 모두 없으면 번호로 내려간다`() {
        val m = CustomerDisplayLabel.labelsFor(
            listOf(row(1, phone = "010-7777-8888")), showSite = true
        )
        assertEquals("010-7777-8888", m[1])
    }

    @Test fun `같은 ✨요약 둘이면 뒷자리로 가른다`() {
        val a = row(1, summary = "구축 33평·거실·주방", digits = "01011110001")
        val b = row(2, summary = "구축 33평·거실·주방", digits = "01022220002")
        val m = CustomerDisplayLabel.labelsFor(listOf(a, b), showSite = true)
        assertTrue(m[1]!!.endsWith("…0001"))
        assertTrue(m[2]!!.endsWith("…0002"))
        assertNotEquals(m[1], m[2])
    }

    @Test fun `이름이 요약보다 우선`() {
        val m = CustomerDisplayLabel.labelsFor(
            listOf(row(1, name = "김철수", summary = "구축 33평")), showSite = true
        )
        assertEquals("김철수", m[1])
    }

    @Test fun `같은 조건(같은 현장명) 둘이면 각자 번호 뒷자리로 가른다`() {
        val a = row(1, addr = "서울 강남구 역삼동 래미안 101동 1503호", digits = "01011111234")
        val b = row(2, addr = "서울 강남구 역삼동 래미안 101동 1503호", digits = "01022225678")
        val m = CustomerDisplayLabel.labelsFor(listOf(a, b), showSite = true)
        assertTrue(m[1]!!.endsWith("…1234"))
        assertTrue(m[2]!!.endsWith("…5678"))
        assertNotEquals("둘이 달라 보여야 한다", m[1], m[2])
    }

    @Test fun `같은 이름 둘도 뒷자리로 가른다`() {
        val a = row(1, name = "사장님", digits = "01000001111")
        val b = row(2, name = "사장님", digits = "01000002222")
        val m = CustomerDisplayLabel.labelsFor(listOf(a, b), showSite = true)
        assertTrue(m[1]!!.endsWith("…1111"))
        assertTrue(m[2]!!.endsWith("…2222"))
    }

    @Test fun `서로 다른 이름표는 뒷자리 없이 그대로`() {
        val a = row(1, name = "김철수")
        val b = row(2, name = "이영희")
        val m = CustomerDisplayLabel.labelsFor(listOf(a, b), showSite = true)
        assertEquals("김철수", m[1])
        assertEquals("이영희", m[2])
    }

    // ── summaryForSubtitle: 제목이 ✨요약이면 부제에 같은 글 두 번 안 찍기 (2027-01-01 사장님 신고) ──

    @Test fun `제목이 요약과 같으면 부제 요약은 숨긴다`() {
        assertEquals(null, CustomerDisplayLabel.summaryForSubtitle("34평 화장실·현관 견적 상담", "34평 화장실·현관 견적 상담"))
    }

    @Test fun `제목이 요약+뒷자리여도(겹침) 부제 요약은 숨긴다`() {
        assertEquals(null, CustomerDisplayLabel.summaryForSubtitle("구축 33평·거실·주방", "구축 33평·거실·주방 …0001"))
    }

    @Test fun `제목이 이름이면 요약은 부제로 그대로 보인다`() {
        assertEquals("구축 33평·거실·주방", CustomerDisplayLabel.summaryForSubtitle("구축 33평·거실·주방", "김철수"))
    }

    @Test fun `요약이 비면 null`() {
        assertEquals(null, CustomerDisplayLabel.summaryForSubtitle(null, "김철수"))
        assertEquals(null, CustomerDisplayLabel.summaryForSubtitle("  ", "김철수"))
    }
}
