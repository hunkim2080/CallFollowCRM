package com.detailline.callfollowcrm.service

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.detailline.callfollowcrm.MainActivity
import com.detailline.callfollowcrm.R
import com.detailline.callfollowcrm.util.PhoneNumberFormatter

/**
 * ⑥ 이미 자동 안내(명함)가 나간 번호가 **또 부재중** — 자동발송은 안 하고 "직접 보낼래요?" 알림만. (2026-12-31 사장님)
 *   첫 통화엔 지금처럼 자동 안내가 나가고(쿨다운·신규 경로), 같은 번호가 또 전화하면 같은 명함을 또 보내지 않는다.
 *   NotificationHelper 가 2,000줄을 넘어(size_guard) 새 알림은 여기로 뗀다 — 공용 채널·색·id 는 NotificationHelper 그대로 씀.
 */
object GreetedRepeatNotifier {

    /**
     * @param prefillBody [문자 보내기] 탭 시 입력창에 미리 채울 단골 문구(비면 빈 채팅). 자동발송 아님 — ▶ 확인 발송.
     */
    fun show(
        context: Context,
        callRecordId: Long?,
        phoneNumber: String,
        customerId: Long? = null,
        displayName: String? = null,
        prefillBody: String = ""
    ) {
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        val notifId = NotificationHelper.famId(NotificationHelper.FAM_QUIET, callRecordId?.toInt() ?: 0)
        val who = displayName?.takeIf { it.isNotBlank() } ?: PhoneNumberFormatter.format(phoneNumber)

        // [문자 보내기] / 본체 탭 — 그 번호 채팅 열고 단골 문구 미리 채움(자동발송 아님).
        val sendIntent = Intent(context, MainActivity::class.java).apply {
            action = MainActivity.ACTION_CHAT
            putExtra(MainActivity.EXTRA_PHONE_NUMBER, phoneNumber)
            customerId?.takeIf { it > 0 }?.let { putExtra(MainActivity.EXTRA_CUSTOMER_ID, it) }
            if (prefillBody.isNotBlank()) putExtra(MainActivity.EXTRA_PREFILL_BODY, prefillBody)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val sendPending = PendingIntent.getActivity(
            context, notifId, sendIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // [안 보냄] — 알림만 닫기(앱 안 열림).
        val dismissIntent = Intent(context, AutoReplyCancelReceiver::class.java).apply {
            action = AutoReplyCancelReceiver.ACTION_DISMISS
            putExtra(AutoReplyCancelReceiver.EXTRA_NOTIF_ID, notifId)
        }
        val dismissPending = PendingIntent.getBroadcast(
            context, notifId + 1, dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(
            context, NotificationHelper.resolveChannel(context, NotificationHelper.CHANNEL_POSTCALL)
        )
            .setSmallIcon(R.drawable.ic_noti_call)
            .setColor(NotificationHelper.NOTIFICATION_BG_COLOR)
            .setContentTitle("${who}님 전화 놓쳤어요")
            .setContentText("안내 이미 보낸 번호예요 · 직접 보내시겠어요?")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MISSED_CALL)
            .setAutoCancel(true)
            .setContentIntent(sendPending)
            .addAction(R.drawable.ic_noti_call, "문자 보내기", sendPending)
            .addAction(R.drawable.ic_notification, "안 보냄", dismissPending)
        runCatching { NotificationManagerCompat.from(context).notify(notifId, builder.build()) }
    }
}
