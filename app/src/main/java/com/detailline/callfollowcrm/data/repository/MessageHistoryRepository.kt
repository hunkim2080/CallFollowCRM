package com.detailline.callfollowcrm.data.repository

import com.detailline.callfollowcrm.data.local.dao.MessageHistoryDao
import com.detailline.callfollowcrm.data.local.entity.MessageHistoryEntity
import com.detailline.callfollowcrm.domain.model.MessageStatus
import kotlinx.coroutines.flow.Flow

class MessageHistoryRepository(private val dao: MessageHistoryDao) {

    fun observeByCustomer(customerId: Long): Flow<List<MessageHistoryEntity>> =
        dao.observeByCustomer(customerId)

    fun observeByPhone(phone: String): Flow<List<MessageHistoryEntity>> =
        dao.observeByPhone(phone)

    /** 이 번호에 의미 있는 발송/오픈 기록이 있는가. CallStateReceiver 의 unhandled 알림 분기에 사용. */
    suspend fun hasHandledRecord(phone: String): Boolean = dao.countHandledForPhone(phone) > 0

    /** 이 번호로 실제 문자가 나간 마지막 시각(ms). 없으면 null. 부재중 자동발송 쿨다운 판정용(ⓑ). */
    suspend fun lastSentAtForPhone(phone: String): Long? = dao.lastSentAtForPhone(phone)

    /** ⑥ 이 번호에 자동 안내(명함)가 한 번이라도 나갔나 — 평생 1회. 두 번째 통화부턴 자동 안 보내고 알림만. (2026-12-31 사장님) */
    suspend fun hasAutoGreeted(phone: String): Boolean = dao.countAutoSentForPhone(phone) > 0

    /**
     * 📮 **「보냈다」를 「못 보냈다」로 되돌린다.** (2026-09-28)
     *   통신사가 뒤늦게 실패를 알려왔을 때 [SmsSentReceiver] 가 부른다. 두 가지가 같이 풀린다:
     *     ① 홈 자동답장 카드가 **빨갛게 「실패」**로 바뀐다 (AUTO_FAILED 를 카드가 이미 읽는다)
     *     ② 24시간 쿨다운이 풀린다 — 쿨다운 쿼리는 실패 기록을 안 세니까 **다음 통화에 다시 보낸다**
     *   @return 되돌린 기록이 있으면 true.
     */
    suspend fun markLastSendFailed(phone: String, sinceMs: Long, body: String): Boolean {
        val row = dao.lastSentRowForPhone(phone, sinceMs, body) ?: return false
        // 자동답장은 AUTO_FAILED, 내가 직접 보낸 건 INLINE_FAILED — 홈 카드는 자동 것만 본다.
        val failed = if (row.status == MessageStatus.AUTO_SENT.name) {
            MessageStatus.AUTO_FAILED
        } else {
            MessageStatus.INLINE_FAILED
        }
        dao.updateStatus(row.id, failed.name)
        return true
    }

    /** 최근 자동답장 기록 (홈 카드). AUTO_SENT/AUTO_FAILED, sinceMs 이후 최신순 limit 개. */
    fun observeRecentAutoReplies(sinceMs: Long, limit: Int = 5): Flow<List<MessageHistoryEntity>> =
        dao.observeRecentAutoReplies(sinceMs, limit)

    /** 견적 보낸 기록 observe (견적 회신 리마인드). status='ESTIMATE_SENT'. */
    fun observeEstimateSends(): Flow<List<MessageHistoryEntity>> = dao.observeEstimateSends()

    /** 견적 기록 버그(상담/통화정리가 견적으로 잘못 기록) 수정 전 데이터 1회 정리. */
    suspend fun deleteEstimateSentBefore(cutoff: Long) = dao.deleteEstimateSentBefore(cutoff)

    /** 통계 "보낸 답장" — 실제 발송 기록 수 (기간 [from, to)). */
    fun observeSentCountBetween(from: Long, to: Long): Flow<Int> = dao.observeSentCountBetween(from, to)

    /** 신규 재연락 목록 "답장함" 판정 — 사장님이 응대한 고객 id 집합. */
    fun observeRepliedCustomerIds(): Flow<List<Long>> = dao.observeRepliedCustomerIds()

    /**
     * 견적 보냄 기록 — 채팅 견적 작성/공유 시 호출. status='ESTIMATE_SENT' 마커.
     *   견적 회신 리마인드(N일째 답 없으면 한 번 더)의 기준 시각.
     */
    suspend fun recordEstimateSent(phoneNumber: String, customerId: Long?, body: String): Long {
        val entity = MessageHistoryEntity(
            phoneNumber = phoneNumber,
            customerId = customerId,
            templateId = null,
            messageBody = body.take(200),
            status = STATUS_ESTIMATE_SENT,
            createdAt = System.currentTimeMillis()
        )
        return dao.insert(entity)
    }

    companion object {
        const val STATUS_ESTIMATE_SENT = "ESTIMATE_SENT"
    }

    suspend fun recordDraftOpened(
        phoneNumber: String,
        customerId: Long?,
        templateId: Long?,
        body: String
    ): Long {
        val entity = MessageHistoryEntity(
            phoneNumber = phoneNumber,
            customerId = customerId,
            templateId = templateId,
            messageBody = body,
            status = MessageStatus.DRAFT_OPENED.name,
            createdAt = System.currentTimeMillis()
        )
        return dao.insert(entity)
    }

    suspend fun markStatus(id: Long, status: MessageStatus) {
        val h = dao.findById(id) ?: return
        dao.update(h.copy(status = status.name))
    }

    /**
     * 자동 응답 발송 결과 기록. status 는 AUTO_SENT/AUTO_CANCELLED/AUTO_FAILED 중 하나.
     */
    suspend fun recordAutoSend(
        phoneNumber: String,
        customerId: Long?,
        templateId: Long?,
        body: String,
        status: MessageStatus
    ): Long {
        val entity = MessageHistoryEntity(
            phoneNumber = phoneNumber,
            customerId = customerId,
            templateId = templateId,
            messageBody = body,
            status = status.name,
            createdAt = System.currentTimeMillis()
        )
        return dao.insert(entity)
    }
}
