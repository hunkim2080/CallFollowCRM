package com.detailline.callfollowcrm.presentation.screen.home

import com.detailline.callfollowcrm.data.AppContainer
import com.detailline.callfollowcrm.data.local.entity.CachedMessageEntity
import com.detailline.callfollowcrm.data.local.entity.CallSummaryEntity
import com.detailline.callfollowcrm.data.local.entity.CustomerEntity
import com.detailline.callfollowcrm.domain.care.CareItem
import com.detailline.callfollowcrm.domain.care.CareKind
import com.detailline.callfollowcrm.domain.care.CareReminders
import com.detailline.callfollowcrm.domain.care.CareSource
import com.detailline.callfollowcrm.util.PhoneKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/** ⑦ 챙길거리 — 통화요약·문자를 얼마나 옛것까지 훑나(120일). HomeViewModel 안 키우려고 로직을 여기로. (2026-12-31 사장님) */
private const val CARE_LOOKBACK_MS = 120L * 24 * 60 * 60 * 1000

/**
 * ⑦ 홈 「오늘 챙길거리」 StateFlow — 통화요약(schedule·요약글) + 받은 문자에서 손님이 말한 날짜를 뽑아
 *   그 며칠 전부터 올린다. 날짜 뽑기·창·중복·접기는 전부 [CareReminders]/[com.detailline.callfollowcrm.domain.care.MentionedDate].
 */
fun careItemsFlow(
    container: AppContainer,
    scope: CoroutineScope,
    todayTick: StateFlow<Long>,
    daysBefore: StateFlow<Int>,
    dismissed: StateFlow<Set<String>>
): StateFlow<List<CareItem>> = combine(
    container.callSummaryRepository.observeAll(),
    container.customerRepository.observeAll(),
    todayTick,
    daysBefore,
    dismissed
) { summaries, customers, _, days, dism ->
    val now = System.currentTimeMillis()
    val since = now - CARE_LOOKBACK_MS
    val inbound = runCatching { container.cachedMessageRepository.recentInbound(since) }.getOrDefault(emptyList())
    CareReminders.build(buildCareSources(summaries, inbound, customers, since), dism, days, now)
}.stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())

/** 통화요약 + 받은 문자를 CareSource 로. 이름은 저장 고객에서 찾아 붙인다(없으면 null → 카드가 번호로).
 *   ⓐ 광고·인증·서비스번호 문자는 뺀다([CareReminders.isCareworthySms]).
 *   ⓑ **시공 끝난(isWorkDone)·보류(isOnHold) 손님은 뺀다** — 끝난 현장이 다시 뜨던 것(14개 버그). (2027-01-01 사장님) */
private fun buildCareSources(
    summaries: List<CallSummaryEntity>,
    inbound: List<CachedMessageEntity>,
    customers: List<CustomerEntity>,
    sinceMs: Long
): List<CareSource> {
    val nameById = customers.associate { it.id to it.name }
    val nameBySuffix = HashMap<String, String?>()
    val savedSuffixes = HashSet<String>()
    // ⓑ 끝났거나 보류인 손님 — id·번호뒷자리로 제외 집합.
    val skipIds = HashSet<Long>()
    val skipSuffixes = HashSet<String>()
    for (c in customers) {
        val key = PhoneKey.of(c.phoneNumber)
        if (key.isNotBlank()) {
            savedSuffixes += key
            if (nameBySuffix[key].isNullOrBlank()) nameBySuffix[key] = c.name
        }
        if (c.isWorkDone || c.isOnHold) {
            skipIds += c.id
            if (key.isNotBlank()) skipSuffixes += key
        }
    }

    val callSources = summaries
        .filter { (it.recordedAt ?: it.createdAt) >= sinceMs }
        .mapNotNull { s ->
            val phone = s.phoneNumber ?: ""
            val sfx = PhoneKey.of(phone)
            if (s.customerId in skipIds || (sfx.isNotBlank() && sfx in skipSuffixes)) return@mapNotNull null   // ⓑ 끝난/보류 제외
            CareSource(
                customerId = s.customerId,
                phone = phone,
                name = s.customerId?.let { nameById[it] } ?: nameBySuffix[sfx],
                text = listOfNotNull(s.schedule, s.summaryText).joinToString("  ").ifBlank { s.rawText ?: "" },
                sourceMs = s.recordedAt ?: s.createdAt,
                kind = CareKind.CALL
            )
        }

    val smsSources = inbound.mapNotNull { m ->
        val phone = m.address?.takeIf { it.isNotBlank() } ?: m.phoneSuffix
        val sfx = PhoneKey.of(phone)
        val isSaved = sfx.isNotBlank() && sfx in savedSuffixes
        if (sfx.isNotBlank() && sfx in skipSuffixes) return@mapNotNull null                                   // ⓑ 끝난/보류 제외
        if (!CareReminders.isCareworthySms(m.body, phone, isSaved)) return@mapNotNull null                    // ⓐ 광고·인증·서비스번호 제외
        CareSource(
            customerId = null,
            phone = phone,
            name = nameBySuffix[sfx],
            text = m.body,
            sourceMs = m.dateMs,
            kind = CareKind.SMS
        )
    }

    return callSources + smsSources
}
