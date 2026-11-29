package com.detailline.callfollowcrm.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "customers",
    indices = [
        Index(value = ["phoneNumber"], unique = true),
        Index("scheduledWorkDate"),
        Index("categoryId")
    ]
)
data class CustomerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val phoneNumber: String,
    val name: String? = null,
    /** 사장님 정의 카테고리 (1:1). null = 미분류. AI 자동 분류 + 사장님 수동. */
    val categoryId: Long? = null,
    /**
     * 사장님이 **직접** 분류를 고른 시각(ms). null = 손 안 댐(자동 분류 가능).
     * 「미분류」로 직접 바꾼 것도 '직접 고름'이라 이 값이 찍힌다 →
     * 자동 분류(ChatViewModel 키워드 매칭)가 그 뒤로 **덮지 않는다.** (DB v79, 2026-11-29)
     * 이게 없으면 categoryId==null(미분류)을 '아직 분류 안 됨'으로 오해해 '택배'로 자꾸 되돌아갔다.
     */
    val categoryManualAt: Long? = null,
    val memo: String = "",
    /**
     * 현장 주소 — 사장님이 직접 등록 (2026-05-28). DB v15.
     *   메시지 자동 추출 (AddressExtractor) 보다 우선. null = 미등록 (자동 추출이 fallback).
     *   카드 펼침 [📍 길찾기] 가 1순위로 활용. §13 끝나면 좌표(lat/lng) 까지 같이 저장 예정.
     */
    val address: String? = null,
    /** 시공 예약 날짜. 그 날 00:00 시점의 epoch ms. 미정이면 null. */
    val scheduledWorkDate: Long? = null,
    /**
     * 리드 온도 (LeadHeat enum name). 통화 직후 사장님이 빠르게 분류.
     * categoryId 와 직교 (categoryId = 카테고리, leadHeat = 전환 가능성). null = 미분류.
     */
    val leadHeat: String? = null,
    /**
     * 입금 정보. amount 단위 = 원. paidAt = 받은 시각(ms).
     * null = 아직 안 받음. amount 만 있고 paidAt null 도 가능 (= 금액 정해졌지만 미수금).
     */
    val depositAmount: Long? = null,
    val depositPaidAt: Long? = null,
    val balanceAmount: Long? = null,
    val balancePaidAt: Long? = null,
    /**
     * 2026-05-30 사장님 #4 통점 — 총금액 (시공비 총액).
     * 입금 카드의 잔금 자동 계산 기준: balance = totalAmount - depositAmount.
     * null = 사장님 미입력. balanceAmount 가 직접 박혀있으면 그게 우선 (수동 우선).
     */
    val totalAmount: Long? = null,
    /**
     * 시공 시작 시각 — 자정부터의 분(0~1439). null = 시간 미정/종일. DB v24 (2026-06-01).
     * scheduledWorkDate(날짜, startOfDay 정규화) 와 분리 — 날짜 로직은 그대로 두고 시간만 별도 저장.
     */
    val scheduledWorkMinutes: Int? = null,
    /** 시공 기간(며칠). 기본 1 = 당일. 여러 날 현장이면 2+. DB v24 (2026-06-01). */
    val scheduledWorkDays: Int = 1,
    /** A/S 예약일 — 시공 예약(scheduledWorkDate)과 **별개**. null = A/S 없음. 무료(정산 무관). DB v43 (2026-08-01 사장님). */
    val asScheduledDate: Long? = null,
    /** A/S 기간(며칠). 기본 1. 여러 날 A/S면 2+. DB v43. */
    val asScheduledDays: Int = 1,
    /**
     * 🔧 **A/S 방문 완료** 처리 시각(ms). null = 미완료. DB v72 (2026-11-11 사장님 "A/S도 완료처리").
     *   홈 '오늘 일정' A/S 띠 [완료] → set → 오늘 갈 데 목록(홈 띠·위젯)에서 빠진다(시공 완료와 같은 결).
     *   시공 완료(workCompletedAt)와 **별개** — A/S 는 무료·시공과 무관한 방문이라 자기 완료 칸을 둔다.
     */
    val asCompletedAt: Long? = null,
    /**
     * 🔧 **A/S 해줘야 하는 손님**으로 찍은 시각. null = 아님. DB v61 (2026-09-27 사장님)
     *
     * 사장님: "고객이 연락와서 as 해달라고 하면 as 태그를 붙이고. 그 태그는 칩으로 넘어가는 걸로"
     *
     * ⚠️ 칩은 원래 **앱이 계산해서** 거르는 것인데, 이것만 **사장님이 손으로 찍는** 예외다.
     *   「AS 해줘야 한다」는 사실은 전화로만 오고 **앱이 알 방법이 없다.**
     *   찍힌 손님은 다른 일 칩(오늘 신규·시공 대기·잔금 대기·종료 고객)에서 **모두 빠진다**
     *   — "as는 시공이 이미 끝나서 잔금까지 다 받은 사람인 경우가 많아" (2026-09-27)
     */
    val asPendingAt: Long? = null,
    /**
     * ⏸️ **보류 손님**으로 찍은 시각. null = 아님. DB v68 (2026-10-16 사장님)
     *
     * 사장님: "시공 계약금까지 다 받았는데, 고객이 와이프가 아프다고 일정을 추후에 본인이 다시 연락하겠다고 함.
     *          그럼 이 사람을 어디다 둬야 하지?"
     *   「시공 대기」는 날짜가 있어야, 「잔금 대기」는 시공이 끝나야 들어간다 → 계약금 받고 날짜 없는 손님이
     *   **어느 칸에도 없어 잊힌다.** 그래서 A/S 명단(asPendingAt)처럼 **사장님이 손으로 찍는** 칸을 하나 더 뒀다.
     *   판정·풀림(날짜 잡히면 자동 null)·안부 넛지 규칙은 `domain/customer/OnHold.kt` **한 곳**.
     *   찍힌 손님은 다른 일 칩(오늘 신규·시공 대기·잔금 대기)에서 **빠진다**(A/S 와 같은 규칙).
     *   돈은 새 칸을 안 만든다 — 계약금은 기존 depositAmount/정산(SettlementCalc) 그대로(§13④).
     */
    val onHoldAt: Long? = null,
    /** 보류 이유 메모 — "와이프 아파서 미룸 — 고객이 다시 연락하기로". 안 적어도 된다(null). DB v68. */
    val onHoldReason: String? = null,
    /**
     * 시공 완료 처리 시각(ms). null = 미완료. DB v31 (2026-06-08 사장님 #2).
     *   오늘 시공 히어로 [완료]→완료처리 시 set → 그 현장이 히어로에서 빠진다(완료 반영).
     */
    val workCompletedAt: Long? = null,
    /**
     * 구글 캘린더 동기화 — 시공/AS 일정의 구글 이벤트 id. null = 아직 안 올림.
     * 본폰 미러링 대체(구글 캘린더 연동). DB v47 (2026-08-31 사장님).
     */
    val workCalendarEventId: String? = null,
    val asCalendarEventId: String? = null,
    val createdAt: Long,
    val updatedAt: Long
) {
    /**
     * '시공 완료' 판정 — 완료처리([workCompletedAt])가 됐거나 **잔금([balancePaidAt])을 받았으면** 완료.
     * 사장님 지시(2026-08-18): "잔금 받으면 = 완료" 통일. 앱 고객목록(CustomersScreen)이 이미 쓰는 기준과 동일.
     * Room 은 생성자 밖 계산 프로퍼티를 컬럼으로 안 만든다 → DB 마이그레이션 불필요(안전).
     * 🔒 규칙은 **`domain/job/Completion` 한 곳** — 건 카드·검색·목록 딱지와 같은 자. (2026-10-18)
     *   (돈이 하나도 없는 카드의 잔금 도장은 완료로 안 친다 — 0원 완납은 없다. 거기 적힘)
     */
    val isWorkDone: Boolean get() = com.detailline.callfollowcrm.domain.job.Completion.isDone(this)

    /** 완료로 볼 시각 — 완료처리 시각 우선, 없으면 잔금 받은 시각. 정렬·날짜 귀속용. */
    val doneAtMs: Long? get() = workCompletedAt ?: balancePaidAt

    /** ⏸️ 보류 손님인가 — 찍혀 있고 아직 안 끝난 손님. 규칙은 OnHold 한 곳(계산 프로퍼티 → 컬럼 아님). */
    val isOnHold: Boolean get() = com.detailline.callfollowcrm.domain.customer.OnHold.isOnHold(onHoldAt, isWorkDone)
}
