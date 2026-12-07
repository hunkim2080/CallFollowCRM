package com.detailline.callfollowcrm.ai

import com.detailline.callfollowcrm.data.AppContainer
import com.detailline.callfollowcrm.data.local.entity.CallSummaryEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 요약 텍스트 → 서버로 후속문자 정리 → DB(recommendedMessage) 저장, 성공하면 그 문자 반환.
 *
 *   '요약 수정'(ChatViewModel.updateCallSummary)과 '초안 없는 통화 문자 만들기'
 *   (ChatViewModel.draftFollowupFromSummary)가 **같이 쓰는 한 길** — 두 벌 X(§12 · §12-I 같이 바뀜).
 *   실패/빈 요약이면 null (화면이 말함 §13①).
 */
object CallFollowupDrafter {
    suspend fun regenerate(container: AppContainer, summary: CallSummaryEntity, rawText: String): String? {
        val phone = summary.phoneNumber
        if (phone.isNullOrBlank() || rawText.isBlank()) return null
        return withContext(Dispatchers.IO) {
            val fresh = runCatching {
                val customer = container.customerRepository.findByPhone(phone)
                container.callSummaryServerRepository.summarize(
                    phone = phone, rawText = rawText,
                    startedAtMs = summary.recordedAt ?: System.currentTimeMillis(),
                    customerName = customer?.name, customerMemo = customer?.memo
                ).getOrNull()?.followupSms?.takeIf { it.isNotBlank() }
            }.getOrNull()
            if (fresh != null) runCatching {
                container.callSummaryRepository.update(
                    summary.copy(recommendedMessage = fresh, updatedAt = System.currentTimeMillis())
                )
            }
            fresh
        }
    }
}
