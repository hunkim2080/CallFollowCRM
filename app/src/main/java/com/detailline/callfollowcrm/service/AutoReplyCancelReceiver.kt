package com.detailline.callfollowcrm.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat

/**
 * 자동 응답 알림의 버튼 receiver (명시적 인텐트라 매니페스트 intent-filter 불필요).
 *  - ACTION_CANCEL  : 10초 카운트다운 중 "취소" → AutoReplyScheduler 발송 취소.
 *  - ACTION_DISMISS : ⑥ "안 보냄" → 그 알림만 닫는다(앱 안 열고). (2026-12-31 사장님)
 */
class AutoReplyCancelReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            ACTION_CANCEL -> {
                val callRecordId = intent.getLongExtra(EXTRA_CALL_RECORD_ID, -1L)
                if (callRecordId <= 0) return
                AutoReplyScheduler.cancel(callRecordId)
            }
            ACTION_DISMISS -> {
                val notifId = intent.getIntExtra(EXTRA_NOTIF_ID, -1)
                if (notifId == -1) return
                runCatching { NotificationManagerCompat.from(context).cancel(notifId) }
            }
        }
    }

    companion object {
        const val ACTION_CANCEL = "com.detailline.callfollowcrm.AUTO_REPLY_CANCEL"
        const val ACTION_DISMISS = "com.detailline.callfollowcrm.NOTI_DISMISS"
        const val EXTRA_CALL_RECORD_ID = "callRecordId"
        const val EXTRA_NOTIF_ID = "notifId"
    }
}
