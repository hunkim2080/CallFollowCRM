package com.detailline.callfollowcrm.domain.customer

import com.detailline.callfollowcrm.util.AddressExtractor

/**
 * ⑩ 손님을 **번호 대신 알아볼 이름**으로 보여주는 토글용 셈. (2026-12-30 사장님)
 *
 *   **이름은 언제나 1순위다** — 저장된 이름이 있으면 토글과 무관하게 그걸 보여준다(이름을 숨기면 퇴행).
 *   토글(showSite)은 **이름 없는 손님**에게만 효과가 있다:
 *     · 끔  → 이름 없으면 **번호**(지금까지 하던 그대로).
 *     · 켬  → 이름 없으면 **현장명(주소의 아파트+동·호수) → ✨요약(카드에 뜬 것) → 번호** 순으로 채운다.
 *   (상담만 한 손님은 이름·주소가 없어 ✨요약으로 알아본다 — 사장님 2026-12-30. 요약은 실제 저장된 것만, 지어내지 않음.)
 *
 *   이 함수가 4개 화면(상담함·통화카드·검색·일정)의 제목을 **한 곳에서** 만든다 — `name ?: 번호` 를 화면마다 적지 않는다(§12).
 *
 *   ⚠️ 번호가 **진짜 신원**이다 — 매칭·중복 판정은 전부 번호로(여긴 **표시만** 바꾼다, §12-K).
 *   그래서 "구축 33평·거실·주방" 같은 **이름표가 둘 이상 겹쳐도** 손님이 섞이지 않는다.
 *   겹칠 때는 각자 **번호 뒷자리**(…1234)를 붙여 눈으로도 가른다 (사장님 2026-12-30 "겹치면 뒷자리를 붙이자").
 *
 *   현장명은 [AddressExtractor.buildingUnit] 한 곳에서 뽑는다(견적서 '받는 분'과 같은 조각).
 */
object CustomerDisplayLabel {

    /** 한 줄 입력 — 표시에 필요한 최소한만(순수 함수라 CustomerEntity 안 물고 테스트 쉽게). */
    data class Row(
        val id: Long,
        val name: String?,
        val address: String?,
        /** 카드에 이미 뜨는 ✨요약(예: "구축 33평·거실·주방"). 이름·주소 없을 때 이걸로 알아본다. 지어내지 않고 실제 저장분만. */
        val summary: String? = null,
        /** 번호를 보기 좋게(010-1234-5678). 이름표 없을 때·토글 끌 때 그대로 보여준다. */
        val phoneFormatted: String,
        /** 숫자만(0101234...). 겹칠 때 뒷자리 가르기용. */
        val phoneDigits: String
    )

    /**
     * 이름표 후보 — **이름이 1순위**(토글 무관). 이름 없을 때:
     *   showSite=false → null(번호로 내려간다),  showSite=true → 현장명 → ✨요약.
     * 모두 없으면 null.
     */
    fun baseLabel(name: String?, address: String?, summary: String? = null, showSite: Boolean = true): String? {
        name?.trim()?.takeIf { it.isNotBlank() }?.let { return it }
        if (!showSite) return null
        return AddressExtractor.buildingUnit(address)
            ?: summary?.trim()?.takeIf { it.isNotBlank() }
    }

    /** 겹칠 때 붙이는 번호 뒷자리 — 숫자 4자리(짧으면 있는 만큼). */
    fun tail(phoneDigits: String): String = "…" + phoneDigits.filter { it.isDigit() }.takeLast(4)

    /**
     * 목록 → id별 표시 이름. **이름은 늘 1순위**, 토글은 이름 없는 손님의 폴백만 바꾼다.
     *   · showSite=false → 이름, 없으면 번호(기존 그대로).
     *   · showSite=true  → 이름, 없으면 현장명 → ✨요약, 그것도 없으면 번호.
     *   두 경우 모두, **같은 이름표가 둘 이상 겹치면** 각자 번호 뒷자리(…1234)를 붙여 가른다.
     */
    fun labelsFor(rows: List<Row>, showSite: Boolean): Map<Long, String> {
        val bases = rows.associate { it.id to baseLabel(it.name, it.address, it.summary, showSite) }
        val counts = bases.values.filterNotNull().groupingBy { it }.eachCount()
        return rows.associate { r ->
            val base = bases[r.id]
            val label = when {
                base == null -> r.phoneFormatted
                (counts[base] ?: 0) > 1 -> "$base ${tail(r.phoneDigits)}"
                else -> base
            }
            r.id to label
        }
    }

    // 겹칠 때 붙는 뒷자리( [tail] = "…1234")만 떼어내는 꼬리표.
    private val TAIL_SUFFIX = Regex("""\s*…\d+$""")

    /**
     * ⑩ 제목이 이미 ✨요약으로 채워졌으면(이름·현장명이 없어 요약이 제목이 된 손님), **같은 요약을
     *   미리보기 줄에 또 그리지 않도록** null 을 돌려준다. (상담함 줄·미수금 줄이 제목=부제로 같은 글을
     *   두 번 찍던 것 — 2027-01-01 사장님 신고.)
     *   겹칠 때 붙는 뒷자리( [tail] = "…1234")는 떼고 비교한다. 제목이 요약이 아니면 요약 그대로.
     */
    fun summaryForSubtitle(summary: String?, title: String): String? {
        val s = summary?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val core = title.replace(TAIL_SUFFIX, "").trim()
        return if (s == core) null else summary
    }
}
