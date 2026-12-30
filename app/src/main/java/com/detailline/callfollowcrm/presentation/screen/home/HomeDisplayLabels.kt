package com.detailline.callfollowcrm.presentation.screen.home

import com.detailline.callfollowcrm.domain.customer.CustomerDisplayLabel
import com.detailline.callfollowcrm.util.PhoneNumberFormatter

/**
 * ⑩ 상담함 목록 → **번호뒷자리(suffix) → 표시 제목** 맵. (2026-12-30 사장님)
 *   이름 → 현장명 → ✨요약 → 번호, **같은 이름표가 겹치면** 번호 뒷자리로 가른다.
 *   겹침은 **목록 전체**에서 판정해야 하므로(카드 하나만 보면 못 가른다) 여기서 한 번에 만든다.
 *   셈은 `domain/customer/CustomerDisplayLabel` 한 곳(§12) — 이 함수는 HomeItem → Row 변환만 한다.
 *   HomeViewModel 이 더 커지지 않게 계산을 이 파일로 뺐다(size_guard §12-F).
 */
internal fun buildHomeDisplayLabels(
    items: List<HomeItem>,
    summariesByPhoneSuffix: Map<String, String>,
    showSite: Boolean,
    suffixOf: (String) -> String
): Map<String, String> {
    val uniq = items.distinctBy { suffixOf(it.record.phoneNumber) }
    val rows = uniq.mapIndexed { i, it ->
        val phone = it.record.phoneNumber
        CustomerDisplayLabel.Row(
            id = i.toLong(),
            name = it.customer?.name ?: it.contactName,
            address = it.customer?.address,
            summary = summariesByPhoneSuffix[suffixOf(phone)],
            phoneFormatted = PhoneNumberFormatter.format(phone),
            phoneDigits = phone
        )
    }
    val labels = CustomerDisplayLabel.labelsFor(rows, showSite)
    return uniq.mapIndexed { i, it ->
        suffixOf(it.record.phoneNumber) to (labels[i.toLong()] ?: PhoneNumberFormatter.format(it.record.phoneNumber))
    }.toMap()
}
