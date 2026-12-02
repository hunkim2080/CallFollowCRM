package com.detailline.callfollowcrm.domain.sms

/**
 * 📸 **사진 첨부 발송의 기록용 본문 한 곳** (§12 두 벌 금지).
 *
 * 글이 있으면 그 글, 없으면 「사진 N장」. 발송 기록(messageHistory)·발송 실패 되돌리기가 **같은 글자**를
 * 써야 되돌리기 쿼리(phone+시각+본문)가 맞는다 — 세 곳이 각자 `"사진 ${n}장"` 을 손으로 적던 걸 합쳤다.
 *   쓰는 곳: 채팅 발송(ChatViewModel) · 예약 발송(ScheduledSmsSender) · MMS 발송 extra(SmsSender).
 */
fun photoSendBody(body: String, photoCount: Int): String =
    if (body.isBlank()) "사진 ${photoCount}장" else body
