package com.detailline.callfollowcrm.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.detailline.callfollowcrm.data.local.entity.MessageHistoryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MessageHistoryDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(history: MessageHistoryEntity): Long

    @Update
    suspend fun update(history: MessageHistoryEntity)

    @Query("SELECT * FROM message_histories WHERE id = :id")
    suspend fun findById(id: Long): MessageHistoryEntity?

    @Query("SELECT * FROM message_histories WHERE customerId = :customerId ORDER BY createdAt DESC")
    fun observeByCustomer(customerId: Long): Flow<List<MessageHistoryEntity>>

    @Query("SELECT * FROM message_histories WHERE phoneNumber = :phone ORDER BY createdAt DESC")
    fun observeByPhone(phone: String): Flow<List<MessageHistoryEntity>>

    /**
     * "사장님이 이 번호에 후속 처리를 한 적이 있는가" 의 빠른 체크.
     * 실패/취소/SKIPPED 는 제외. 실제로 의미 있는 처리(자동/인라인 발송, 수동 마크, 드래프트 오픈)만 count.
     */
    @Query("""
        SELECT COUNT(*) FROM message_histories
        WHERE phoneNumber = :phone
          AND status IN ('AUTO_SENT','INLINE_SENT','MANUAL_MARK_SENT','DRAFT_OPENED')
    """)
    suspend fun countHandledForPhone(phone: String): Int

    /**
     * 2026-06-03 ⓑ — 부재중 자동발송 쿨다운용.
     * 이 번호로 "실제로 문자가 나간" 마지막 시각. (자동/인라인/수동마크/견적 발송)
     * DRAFT_OPENED 는 초안만 연 것이라 제외 — 실제 발송 아님.
     * 결과가 now-24h 보다 최근이면 자동발송 skip (이미 응대 중 / 직전 자동발송).
     */
    @Query("""
        SELECT MAX(createdAt) FROM message_histories
        WHERE phoneNumber = :phone
          AND status IN ('AUTO_SENT','INLINE_SENT','MANUAL_MARK_SENT','ESTIMATE_SENT')
    """)
    suspend fun lastSentAtForPhone(phone: String): Long?

    /**
     * ⑥ 이 번호에 **자동 안내(명함)가 한 번이라도 나간 적 있나** (2026-12-31 사장님).
     *   AUTO_SENT 만 — 실제로 안내가 고객에게 간 것. 실패(AUTO_FAILED)·취소(AUTO_CANCELLED)는 안 셈
     *   (고객이 못 받았으니 다음 통화에 자동 안내를 다시 보낸다 — 쿨다운 리셋과 같은 철학).
     *   매칭은 lastSentAtForPhone 과 같은 방식(phoneNumber 열 그대로) — 둘이 같이 움직여야 한다.
     */
    @Query("SELECT COUNT(*) FROM message_histories WHERE phoneNumber = :phone AND status = 'AUTO_SENT'")
    suspend fun countAutoSentForPhone(phone: String): Int

    /**
     * 📮 **바로 그 문자**의 「보냄」 기록 — 통신사가 실패를 알려왔을 때 되돌리려고 찾는다. (2026-09-28)
     *   번호만으로 찾으면 **몇 분 전에 보낸 다른 문자**를 잡는다(테스트폰에서 실제로 그랬다).
     *   그래서 ① 본문이 같고 ② 그 발송 시각 뒤에 적힌 것만 본다.
     */
    @Query("""
        SELECT * FROM message_histories
        WHERE phoneNumber = :phone AND createdAt >= :sinceMs AND messageBody = :body
          AND status IN ('AUTO_SENT','INLINE_SENT','MANUAL_MARK_SENT','ESTIMATE_SENT')
        ORDER BY createdAt DESC
        LIMIT 1
    """)
    suspend fun lastSentRowForPhone(phone: String, sinceMs: Long, body: String): MessageHistoryEntity?

    /** 📮 그 기록 하나의 상태만 바꾼다(보냄 → 실패). 본문·시각은 그대로. */
    @Query("UPDATE message_histories SET status = :status WHERE id = :id")
    suspend fun updateStatus(id: Long, status: String)

    /**
     * 최근 자동답장(부재중 첫 응답) 기록 — 홈 "자동답장" 카드용 (2026-06-01).
     *   AUTO_SENT/AUTO_FAILED 만 (AUTO_CANCELLED = 사장님 본인이 취소 → 카드로 안 보여줌).
     *   sinceMs 이후, 최신순 limit 개.
     */
    @Query("""
        SELECT * FROM message_histories
        WHERE status IN ('AUTO_SENT','AUTO_FAILED')
          AND createdAt >= :sinceMs
        ORDER BY createdAt DESC
        LIMIT :limit
    """)
    fun observeRecentAutoReplies(sinceMs: Long, limit: Int): Flow<List<MessageHistoryEntity>>

    /**
     * 견적 보낸 기록 — 견적 회신 리마인드용 (2026-06-01). status='ESTIMATE_SENT'.
     *   customerId 별 최신 1건을 VM 에서 추려 "N일째 답 없음" 판정.
     */
    @Query("SELECT * FROM message_histories WHERE status = 'ESTIMATE_SENT' ORDER BY createdAt DESC")
    fun observeEstimateSends(): Flow<List<MessageHistoryEntity>>

    /** 2026-06-07 — 견적 기록 버그 수정 전(cutoff 이전)에 잘못 쌓인 ESTIMATE_SENT 1회 정리용. */
    @Query("DELETE FROM message_histories WHERE status = 'ESTIMATE_SENT' AND createdAt < :cutoff")
    suspend fun deleteEstimateSentBefore(cutoff: Long)

    /**
     * 통계 "보낸 답장" — 실제 발송한 기록만 count (DRAFT_OPENED·취소·실패 제외). 기간 [from, to).
     */
    @Query("""
        SELECT COUNT(*) FROM message_histories
        WHERE status IN ('AUTO_SENT','INLINE_SENT','MANUAL_MARK_SENT','ESTIMATE_SENT')
          AND createdAt >= :from AND createdAt < :to
    """)
    fun observeSentCountBetween(from: Long, to: Long): Flow<Int>

    /**
     * 신규 재연락 목록 "답장함" 판정 — 사장님이 한 번이라도 보낸(또는 작성한) 고객 id 집합.
     *   AUTO_SENT(막내 자동인사) 포함 — 고객 입장에선 답이 간 상태. DRAFT_OPENED 도 "응대 시작"으로 봄.
     */
    @Query("""
        SELECT DISTINCT customerId FROM message_histories
        WHERE customerId IS NOT NULL
          AND status IN ('AUTO_SENT','INLINE_SENT','MANUAL_MARK_SENT','ESTIMATE_SENT','DRAFT_OPENED')
    """)
    fun observeRepliedCustomerIds(): Flow<List<Long>>
}
