package com.detailline.callfollowcrm.service

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.detailline.callfollowcrm.CallFollowCrmApplication
import com.detailline.callfollowcrm.util.LogRedact
import com.klinker.android.send_message.Transaction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * MMS·LMS 직접 발송 결과 콜백. (비동기 요청이라 실제 성공/실패는 여기서 확인)
 *
 * 두 종류가 온다 — EXTRA_IMAGE_COUNT 로 가른다:
 *   · **사진 MMS**(imageCount ≥ 1): 실패면 사장님께 알림(거짓 성공 방지).
 *   · **텍스트 LMS**(imageCount == 0, 장문 문자): SMS 와 **같은 안전망** — 실패면 기록 되돌리고([TextSendFailure]) 알림.
 */
class MmsSentReceiver : BroadcastReceiver() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_MMS_SENT) return

        val phone = intent.getStringExtra(EXTRA_PHONE).orEmpty()
        val imageCount = intent.getIntExtra(EXTRA_IMAGE_COUNT, 0)

        val app = context.applicationContext as? CallFollowCrmApplication
        val sentMmsUri = intent.getStringExtra(EXTRA_SENT_MMS_URI)

        // 공식 API 경로가 넘긴 임시 PDU 파일 정리(성공/실패·종류 무관).
        val cleanup = {
            intent.getStringExtra(EXTRA_SEND_FILE)?.let { name ->
                runCatching { java.io.File(context.cacheDir, java.io.File(name).name).delete() }
            }
            Unit
        }

        // 📧 텍스트 LMS(장문 문자) — SMS 와 같은 안전망. (SmsSentReceiver 와 같은 [TextSendFailure] 한 곳 씀)
        if (imageCount == 0) {
            if (resultCode == Activity.RESULT_OK) {
                Log.i(TAG, "LMS sent OK: to=${LogRedact.phone(phone)}")
                cleanup(); return
            }
            Log.e(TAG, "LMS sent FAILED: resultCode=$resultCode to=${LogRedact.phone(phone)}")
            val body = intent.getStringExtra(EXTRA_BODY).orEmpty()
            val sentAt = intent.getLongExtra(EXTRA_SENT_AT, 0L)
            val pending = goAsync()
            scope.launch {
                try {
                    flipSentBoxToFailed(context, sentMmsUri)   // 발신함의 가짜 '보냄' 행을 '실패'로 → 대화창에서 사라짐
                    if (phone.isNotBlank()) {
                        val flipped = TextSendFailure.rollbackLastSend(app, phone, sentAt, body)
                        Log.i(TAG, "기록 되돌림=$flipped to=${LogRedact.phone(phone)}")
                        runCatching { NotificationHelper.showSmsSendFailed(context, phone, "") }
                    }
                } finally { cleanup(); pending.finish() }
            }
            return
        }

        // 🖼 사진 MMS — 실패면 거짓 성공을 걷어낸다(2026-08-11 오프라인 감사 + 2026-12-02 사장님 신고:
        //   푸시엔 '실패'인데 대화창엔 '보냄'으로 남던 것). 성공/실패를 열린 대화창에 알려 빨간 '다시 보내기' 로 바꾼다.
        val error = intent.getStringExtra(Transaction.MMS_ERROR)
            ?: intent.extras?.keySet()?.joinToString { key -> "$key=${intent.extras?.get(key)}" }.orEmpty()
        val token = intent.getLongExtra(EXTRA_RESULT_TOKEN, 0L)
        if (resultCode == Activity.RESULT_OK) {
            Log.i(TAG, "MMS sent OK: to=${LogRedact.phone(phone)} images=$imageCount")
            app?.container?.mmsSendResult?.tryEmit(token to true)   // 열린 대화창 → 임시 '보냄'을 확정으로 둠
            cleanup(); return
        }

        Log.e(TAG, "MMS sent FAILED: resultCode=$resultCode to=${LogRedact.phone(phone)} images=$imageCount error=$error")
        val body = intent.getStringExtra(EXTRA_BODY).orEmpty()
        val sentAt = intent.getLongExtra(EXTRA_SENT_AT, 0L)
        app?.container?.mmsSendResult?.tryEmit(token to false)      // 열린 대화창 → 빨간 '다시 보내기' 말풍선으로
        val pending = goAsync()
        scope.launch {
            try {
                flipSentBoxToFailed(context, sentMmsUri)   // 발신함의 가짜 '보냄' 행을 '실패'로 → 닫혀 있다 다시 열어도 '보냄' 안 뜸
                if (phone.isNotBlank()) {
                    runCatching { TextSendFailure.rollbackLastSend(app, phone, sentAt, body) }
                    runCatching { NotificationHelper.showMmsSendFailed(context, phone) }
                }
            } finally { cleanup(); pending.finish() }
        }
    }

    /**
     * 발신함(Telephony.Mms.Sent)에 **미리** 저장해 둔 행을 '실패함'(msg_box=5)으로 돌린다.
     *   대화창은 발신함(2)·받은함(1)만 읽으므로(SmsRepository) 이 행은 목록에서 사라진다 — 거짓 '보냄' 제거.
     *   기본 문자앱이라 쓰기 권한이 있다. 실패해도 발송 결과엔 영향 없음.
     */
    private fun flipSentBoxToFailed(context: Context, uriStr: String?) {
        if (uriStr.isNullOrBlank()) return
        runCatching {
            val values = android.content.ContentValues().apply {
                put("msg_box", MMS_BOX_FAILED)
            }
            context.contentResolver.update(android.net.Uri.parse(uriStr), values, null, null)
        }.onFailure { Log.w(TAG, "sent→failed flip failed", it) }
    }

    companion object {
        const val ACTION_MMS_SENT = "com.detailline.callfollowcrm.ACTION_MMS_SENT"
        const val EXTRA_PHONE = "extra_phone"
        const val EXTRA_BODY_PREVIEW = "extra_body_preview"
        const val EXTRA_BODY = "extra_body"               // 텍스트 LMS 본문(실패 시 기록 되돌림용)
        const val EXTRA_SENT_AT = "extra_sent_at"         // 텍스트 LMS 발송 시각(실패 시 기록 되돌림용)
        const val EXTRA_IMAGE_COUNT = "extra_image_count"
        const val EXTRA_SEND_FILE = "extra_send_file"
        const val EXTRA_SENT_MMS_URI = "extra_sent_mms_uri"   // 발신함에 미리 저장한 행 — 실패 시 '실패함'으로 되돌림
        const val EXTRA_RESULT_TOKEN = "extra_result_token"   // 보낸 쪽 고유 번호 — 열린 대화창이 자기 말풍선만 되짚게
        private const val MMS_BOX_FAILED = 5                    // Telephony MESSAGE_BOX_FAILED (대화창은 1·2 만 읽음)
        private const val TAG = "MmsSentReceiver"
    }
}
