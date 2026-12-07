package com.detailline.callfollowcrm.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import com.detailline.callfollowcrm.CallFollowCrmApplication
import com.detailline.callfollowcrm.MainActivity
import com.detailline.callfollowcrm.R
import com.detailline.callfollowcrm.ai.SharedSiteRepository
import com.detailline.callfollowcrm.ai.siteDisplayName
import com.detailline.callfollowcrm.data.local.entity.CustomerEntity
import com.detailline.callfollowcrm.data.local.entity.JobEntity
import com.detailline.callfollowcrm.domain.job.Completion
import com.detailline.callfollowcrm.domain.schedule.AsSchedule
import com.detailline.callfollowcrm.domain.schedule.DayOrder
import com.detailline.callfollowcrm.domain.schedule.TodayVisitOrder
import com.detailline.callfollowcrm.domain.ui.TodayWidgetDensity
import com.detailline.callfollowcrm.util.AddressExtractor
import com.detailline.callfollowcrm.util.DateTimeUtils
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Fixed v2 RemoteViews. Prototype: widget_v2_upgraded.html .wg / render(). API 29 safe. */
class TodayWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        receiveRefresh(context, force = true)
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) {
        receiveRefresh(context, force = false)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_WIDGET_REFRESH -> receiveRefresh(context, force = true)
            ACTION_TICK, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_DATE_CHANGED, Intent.ACTION_BOOT_COMPLETED -> receiveRefresh(context, force = false, tick = true)
        }
    }

    private fun receiveRefresh(context: Context, force: Boolean, tick: Boolean = false) {
        val pending = goAsync()
        val app = context.applicationContext as CallFollowCrmApplication
        app.applicationScope.launch {
            try { update(app, force, tick) }
            catch (e: Exception) { android.util.Log.w("TodayWidget", "Refresh failed", e) }
            finally { pending.finish() }
        }
    }

    override fun onDisabled(context: Context) {
        (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(tickPending(context))
    }

    companion object {
        const val ACTION_WIDGET_REFRESH = "com.detailline.callfollowcrm.WIDGET_REFRESH"
        private const val ACTION_TICK = "com.detailline.callfollowcrm.WIDGET_TICK"
        private val mutex = Mutex()
        private const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

        private data class Site(
            val headline: String, val region: String, val complex: String, val unit: String,
            val memo: String, val items: String, val timeLabel: String, val navAddress: String,
            val minutes: Int?, val day: Long, val completed: Boolean,
            val customerId: Long = 0, val shareId: String = "", val partner: String = "",
            /** A/S 현장(무료·시간 미정) 표시용. 시공·협업과 구분. (2026-11-11) */
            val isAs: Boolean = false,
            /** 🏢 여러 곳 줄 표시용 **현장 메모(JobEntity.memo)만** — 고객 메모(CustomerEntity.memo)는 안 샌다. (2026-11-26 사장님) */
            val jobMemo: String = ""
        )

        fun refresh(context: Context) {
            val app = context.applicationContext as? CallFollowCrmApplication ?: return
            app.applicationScope.launch {
                try { update(app, force = false, tick = false) }
                catch (e: Exception) { android.util.Log.w("TodayWidget", "Refresh failed", e) }
            }
        }

        private fun tickPending(context: Context) = PendingIntent.getBroadcast(context, 9,
            Intent(context, TodayWidgetProvider::class.java).setAction(ACTION_TICK), FLAGS)

        private suspend fun update(app: CallFollowCrmApplication, force: Boolean, tick: Boolean) = mutex.withLock {
            val manager = AppWidgetManager.getInstance(app)
            val ids = manager.getAppWidgetIds(ComponentName(app, TodayWidgetProvider::class.java))
            if (ids.isEmpty()) return@withLock
            val now = System.currentTimeMillis()
            val p = app.container.preferences
            val customers = app.container.customerRepository.allOnce()
            val jobs = app.container.jobRepository.allOnce().groupBy { it.customerId }
            val today = DateTimeUtils.startOfDay(now)
            val all = customers.flatMap { c ->
                val ownJobs = jobs[c.id].orEmpty()
                // Jobs are authoritative; a customer mirror is only a legacy fallback with no jobs.
                if (ownJobs.isEmpty()) listOf(siteOf(c, null))
                else ownJobs.filter { it.cancelledAt == null }.map { siteOf(c, it) }
            }.filter { it.day >= today }.toMutableList()

            // 협업 현장 = 일정 화면과 같은 소스(withMe)를 **매 갱신 직접** 당긴다(옛 위젯과 같은 방식).
            //   이 앱은 org.json 만 쓰고 Gson 의존성이 없어, SharedSite 를 JSON 캐시하지 않는다(§13 환각 패키지 방지).
            //   ⚠️ sinceMs 는 **0L** — 서버 with-me 의 since_ms 는 scheduled_at_ms(가는 날)가 아니라
            //     updated_at_ms(마지막 변경 시각)를 거른다. today 를 넘기면 '며칠 전 수락 → 이번 주 시공' 협업이
            //     updated_at_ms < today 라 서버에서 빠져 위젯에만 협업이 안 떴다(일정 화면은 0L 이라 떴다. 2026-11-23).
            //     가는 날 필터는 아래 로컬(scheduledAtMs >= today · 주간 7일)에서 한다.
            var collab = emptyList<SharedSiteRepository.SharedSite>()
            var networkOk = true
            if (p.bizPhone.isNotBlank()) {
                app.container.sharedSiteRepository.withMe(p.bizPhone, sinceMs = 0L, limit = 200)
                    .onSuccess { collab = it }
                    .onFailure { networkOk = false }
            }
            // 🔌 서버를 못 불렀으면(LTE 깜빡·도즈) **방금 전 받아둔 메모리(acceptedUpcoming)로 유지** — 안 그러면
            //   1분 틱마다 성공↔실패가 갈려 협업 현장이 **생겼다 없어졌다** 깜빡인다. (2026-12-07 사장님 신고)
            //   집 안 홈 카드(HomeViewModel.585)·길찾기(WidgetNavigationActivity.43)는 이미 acceptedUpcoming 을 쓴다 — 위젯만 서버 직빵이었다.
            //   성공이면(빈 목록이라도) 서버가 최종(§13②) — 진짜 끝난 협업은 그대로 사라진다.
            val cachedCollab = app.container.collabEventCenter.acceptedUpcoming.value
            if (!networkOk) collab = cachedCollab
            // Optimistic progress from the existing outbox path wins until the next server poll.
            val local = cachedCollab.associateBy { it.shareId }
            collab = collab.map { s -> local[s.shareId]?.let { s.copy(progress = it.progress) } ?: s }
            all += collab.filter {
                it.status == "accepted" && it.scheduledAtMs >= today &&
                    it.shareId !in p.trashedSharedSiteIds && it.shareId !in p.hiddenCollabShareIds
            }.map { collabSiteOf(it) }
            // 🔧 A/S 도 '오늘 갈 데' — 무료·시간 미정. 덮는 날마다 한 줄(공용 AsSchedule). (2026-11-11 사장님)
            //   **완료 찍은 A/S(asCompletedAt)는 뺀다** — 갔다 온 건 안 띄운다(홈 asToday 와 같은 규칙).
            all += customers.filter { it.asCompletedAt == null }.flatMap { c ->
                AsSchedule.coveredDayStarts(c.asScheduledDate, c.asScheduledDays, today).map { asSiteOf(c, it) }
            }
            val cal = java.util.Calendar.getInstance().apply { timeInMillis = now }
            // 🌙 저녁 6시 이후엔 '내일 갈 현장' 미리보기 — 보통 그 시간이 시공 마지막이라. 자정 지나면 자동으로 다시 '오늘'. (2026-11-05 사장님)
            val tomorrow = cal.get(java.util.Calendar.HOUR_OF_DAY) >= 18
            val anchor = if (tomorrow) today + DateTimeUtils.DAY_MS else today
            val anchorSites = all.filter { it.day == anchor }
            // 내일 모드는 '지금' 개념이 없으니(시각 null) 첫 현장을 대표로. 오늘 모드는 현재시각으로 '지금 현장'.
            val arranged = TodayVisitOrder.arrange(anchorSites.map { TodayVisitOrder.Keyed(it, it.minutes, it.completed) },
                if (tomorrow) null else cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE))
            var current = arranged.ordered.getOrNull(arranged.currentIndex)
            if (current != null && current.customerId > 0) {
                val docs = app.container.issuedDocRepository.observeByCustomer(current.customerId).first()
                val date = current.day
                val quote = docs.filter { it.kind == "quote" && it.workDateMs?.let(DateTimeUtils::startOfDay) == date }
                    .maxByOrNull { it.issuedAtMs }
                current = current.copy(items = quote?.itemsText.orEmpty())
            }
            // 주간 줄은 저녁의 내일 미리보기와 무관하게 항상 오늘부터 7일.
            val week = all.filter { it.day < today + 7 * DateTimeUtils.DAY_MS }.groupBy { it.day }
            if (!tick && networkOk) p.widgetUpdatedAt = now
            val v = buildViews(app, anchorSites.size, current, arranged.ordered, week, today, now, tomorrow)
            ids.forEach { manager.updateAppWidget(it, v) }
            // Non-wakeup/inexact: no exact-alarm permission, no API 31 dependency. Doze can defer it.
            (app.getSystemService(Context.ALARM_SERVICE) as AlarmManager).setInexactRepeating(
                AlarmManager.RTC, now + 60_000L, 60_000L, tickPending(app))
        }

        private fun siteOf(c: CustomerEntity, j: JobEntity?): Site {
            val addr = j?.address?.takeIf { it.isNotBlank() } ?: c.address
            val name = c.name?.takeIf { it.isNotBlank() && it.any(Char::isLetter) }
            val complex = AddressExtractor.complexName(addr).orEmpty()
            val minutes = DayOrder.jobMinutes(if (j != null) j.scheduledWorkMinutes else c.scheduledWorkMinutes).takeIf { it != DayOrder.UNKNOWN }
            return Site(
                headline = name?.let { "$it 고객님" } ?: complex.ifBlank { AddressExtractor.roughSite(addr).ifBlank { "현장" } },
                region = com.detailline.callfollowcrm.util.RegionName.shortRegion(addr).orEmpty(), complex = if (name != null) complex else "",
                unit = unitOf(AddressExtractor.splitDongHo(addr)), memo = (j?.memo ?: c.memo).trim(), items = "",
                timeLabel = minutes?.let(DateTimeUtils::formatWorkMinutes).orEmpty(), navAddress = AddressExtractor.tidyAddress(addr),
                minutes = minutes, day = (if (j != null) j.scheduledWorkDate else c.scheduledWorkDate)?.let(DateTimeUtils::startOfDay) ?: 0,
                completed = j?.let(Completion::isDone) ?: Completion.isDone(c), customerId = c.id,
                jobMemo = j?.memo?.trim().orEmpty())  // 줄 표시 메모는 현장(건) 메모만 — 고객 메모 폴백 X
        }

        /** 🔧 A/S 현장 한 줄 — 무료·시간 미정(minutes null). day = 덮는 그 날. 시공(siteOf)과 별개. */
        private fun asSiteOf(c: CustomerEntity, day: Long): Site {
            val addr = c.address
            val name = c.name?.takeIf { it.isNotBlank() && it.any(Char::isLetter) }
            val complex = AddressExtractor.complexName(addr).orEmpty()
            return Site(
                headline = name?.let { "$it 고객님" } ?: complex.ifBlank { AddressExtractor.roughSite(addr).ifBlank { "현장" } },
                region = com.detailline.callfollowcrm.util.RegionName.shortRegion(addr).orEmpty(), complex = if (name != null) complex else "",
                unit = unitOf(AddressExtractor.splitDongHo(addr)), memo = c.memo.trim(), items = "",
                timeLabel = "", navAddress = AddressExtractor.tidyAddress(addr),
                minutes = null, day = day, completed = false, customerId = c.id, isAs = true)
        }

        private fun collabSiteOf(s: SharedSiteRepository.SharedSite): Site {
            val minutes = DayOrder.collabMinutes(s.timeLabel, s.scheduledAtMs).takeIf { it != DayOrder.UNKNOWN }
            // 협업은 고객 이름을 못 받으니(벽) **아파트명을 제목**으로, 동·호수를 크게 — siteOf 의 '이름 없음' 가지와 같은 규칙.
            //   전엔 siteDisplayName(=도로명 전체주소)을 제목에 써서 아파트명이 묻히고 길게 잘렸다(2026-11-23 사장님).
            val addr = s.addr
            val complex = AddressExtractor.complexName(addr).orEmpty()
            return Site(
                headline = complex.ifBlank { AddressExtractor.roughSite(addr).ifBlank { siteDisplayName(s) } },
                region = com.detailline.callfollowcrm.util.RegionName.shortRegion(addr).orEmpty(), complex = "",
                unit = unitOf(AddressExtractor.splitDongHo(addr)),
                memo = s.memo.orEmpty().trim(), items = s.workSummary.orEmpty(),
                timeLabel = minutes?.let(DateTimeUtils::formatWorkMinutes).orEmpty(),
                navAddress = AddressExtractor.tidyAddress(addr), minutes = minutes,
                day = DateTimeUtils.startOfDay(s.scheduledAtMs),
                completed = s.progress == SharedSiteRepository.Progress.COMPLETED, shareId = s.shareId, partner = s.ownerName,
                jobMemo = s.memo.orEmpty().trim())  // 협업은 공유받은 현장 메모(= 현장 메모)
        }

        private fun buildViews(app: CallFollowCrmApplication, count: Int, current: Site?, sites: List<Site>, week: Map<Long, List<Site>>, today: Long, now: Long, tomorrow: Boolean): RemoteViews {
            val p = app.container.preferences
            val v = RemoteViews(app.packageName, R.layout.widget_today)
            fun show(id: Int, yes: Boolean) = v.setViewVisibility(id, if (yes) View.VISIBLE else View.GONE)
            fun txt(id: Int, value: String) = v.setTextViewText(id, value)
            val reply = p.widgetUnansweredCount > 0
            show(R.id.widget_reply_check, !reply); show(R.id.widget_unanswered_count, reply)
            show(R.id.widget_reply_preview, reply); show(R.id.widget_reply_done, !reply)
            txt(R.id.widget_reply_title, if (reply) "답장 안 함" else "답장할 고객 없음")
            val n = p.widgetUnansweredCount.toString()
            val badge = android.text.SpannableString("${n}건").apply {
                setSpan(android.text.style.AbsoluteSizeSpan(10, true), n.length, length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            v.setTextViewText(R.id.widget_unanswered_count, badge)
            txt(R.id.widget_unanswered_name, p.widgetUnansweredName.takeIf { it.any(Char::isLetter) }?.let { "$it 고객님" } ?: "이름 미등록 고객")
            txt(R.id.widget_unanswered_elapsed, p.widgetUnansweredElapsed)
            // 메시지 미리보기가 없으면(부재중·본문 미확보) 빈 줄로 휑하게 두지 말고 대체 문구로 채운다. (2026-11-26 사장님 "하다만 느낌")
            txt(R.id.widget_unanswered_msg, p.widgetUnansweredMsg.takeIf { it.isNotBlank() }?.let { "문자 · $it" } ?: "답장을 기다리고 있어요")
            txt(R.id.widget_reply_done_sub, if (current == null) "한숨 돌려도 괜찮아요." else "이제 오늘 현장을 확인해보세요.")
            // 답장 안 함 탭 → **그 고객 대화로 바로**(답장하러). 번호 없으면 상담함 폴백. (2026-11-05 사장님 "눌러서 바로 답장")
            v.setOnClickPendingIntent(R.id.widget_reply,
                if (p.widgetUnansweredPhone.isNotBlank()) chatPending(app, p.widgetUnansweredPhone, p.widgetUnansweredCustomerId)
                else routePending(app, "inbox"))
            // 🌙 저녁 6시 이후면 '내일 갈 현장'으로 (자정 지나면 자동으로 '오늘'로). (2026-11-05 사장님)
            txt(R.id.widget_today_label, if (tomorrow) "내일 갈 현장" else "오늘 갈 현장")
            txt(R.id.widget_today_chip, if (tomorrow) "● 내일 시공" else "● 지금 시공")
            txt(R.id.widget_empty_title, if (tomorrow) "내일 갈 현장이 없어요" else "오늘 갈 현장이 없어요")
            txt(R.id.widget_count, if (count == 0) "" else "· ${count}곳")
            txt(R.id.widget_synced, if (p.widgetUpdatedAt == 0L) "" else {
                val mins = ((now - p.widgetUpdatedAt) / 60_000L).coerceAtLeast(0)
                if (mins == 0L) "방금" else "${mins}분 전"
            })
            v.setOnClickPendingIntent(R.id.widget_refresh, PendingIntent.getBroadcast(app, 8,
                Intent(app, TodayWidgetProvider::class.java).setAction(ACTION_WIDGET_REFRESH), FLAGS))
            // 여러 곳(2곳+)이면 큰 카드 대신 **같은 크기 줄**. 1곳은 지금처럼 큰 카드. (2026-11-26 사장님)
            val multi = current != null && sites.size >= 2
            show(R.id.widget_primary, current != null); show(R.id.widget_empty, current == null)
            show(R.id.widget_site_card, current != null && !multi); show(R.id.widget_open, current != null && !multi)
            show(R.id.widget_site_rows, multi)
            if (multi) fillSiteRows(app, v, sites)
            txt(R.id.widget_empty_sub, when {
                tomorrow -> "내일은 아직 현장이 없어요.\n여유로운 하루가 되겠네요."
                reply -> "기다리는 고객에게\n여유 있게 답장해보세요."
                else -> "오늘은 여유 있게,\n다음 일정을 확인해보세요."
            })
            v.setOnClickPendingIntent(R.id.widget_schedule, routePending(app, "schedule"))
            if (current != null && !multi) {
                val density = TodayWidgetDensity.of(current.memo, current.items)
                txt(R.id.widget_name, current.headline); txt(R.id.widget_time, current.timeLabel)
                show(R.id.widget_time, current.timeLabel.isNotBlank())
                txt(R.id.widget_region, current.region)
                show(R.id.widget_region, current.region.isNotBlank())
                // 협업 칩 자리에 A/S 면 「🔧 A/S · 무료」(무료라 돈 얘기 없음). 둘 다 아니면 숨김.
                txt(R.id.widget_collab_chip, if (current.isAs) "🔧 A/S · 무료" else "🤝 협업 · ${current.partner}")
                show(R.id.widget_collab_chip, current.shareId.isNotBlank() || current.isAs)
                show(R.id.widget_featured_address, density.featured && (current.unit.isNotBlank() || current.complex.isNotBlank()))
                show(R.id.widget_compact_address, !density.featured && (current.unit.isNotBlank() || current.complex.isNotBlank()))
                txt(R.id.widget_complex, current.complex); show(R.id.widget_complex, current.complex.isNotBlank())
                txt(R.id.widget_unit, current.unit); show(R.id.widget_unit, current.unit.isNotBlank())
                txt(R.id.widget_compact_complex, current.complex); show(R.id.widget_compact_complex, current.complex.isNotBlank())
                txt(R.id.widget_compact_unit, current.unit); show(R.id.widget_compact_unit, current.unit.isNotBlank())
                show(R.id.widget_memo, !density.featured); txt(R.id.widget_memo_text, current.memo)
                v.setInt(R.id.widget_memo_text, "setMaxLines", density.memoLines)
                txt(R.id.widget_items_text, current.items); show(R.id.widget_items, current.items.isNotBlank())
                show(R.id.widget_motif, density.showMotif)
                v.setInt(R.id.widget_site_card, "setBackgroundResource", if (density.showMotif) R.drawable.widget_site_card_bg else android.R.color.transparent)
                val h = if (density.showMotif) dp(app, 13) else 0
                val pad = if (density.showMotif) dp(app, 11) else 0
                v.setViewPadding(R.id.widget_card_content, h, pad, h, pad)
                v.setViewPadding(R.id.widget_items, 0, 0, if (density.featured) dp(app, 62) else 0, 0)
                v.setOnClickPendingIntent(R.id.widget_site_card, detailPending(app, current))
                txt(R.id.widget_open, if (current.shareId.isBlank()) "길찾기" else "길찾기 — 누르면 출발")
                v.setOnClickPendingIntent(R.id.widget_open, navigationPending(app, current.navAddress, current.shareId))
            }
            fillWeek(app, v, week, today)
            // 🏠 집으로 길찾기 — 주소 있으면 바로 네비, 없으면 **집 주소 입력창으로 바로** 보낸다. (2026-11-05 사장님)
            v.setOnClickPendingIntent(R.id.widget_home, if (p.homeAddress.isBlank()) routePending(app, "home_address") else navigationPending(app, p.homeAddress))
            return v
        }

        /** 🏢 여러 곳(2곳+) — 같은 크기 줄 3개 채우기. 각 줄: 시간 | 단지명+딱지 / 동호수 / 현장메모 | ›. 줄 탭=그 현장 길찾기. */
        private fun fillSiteRows(app: CallFollowCrmApplication, v: RemoteViews, sites: List<Site>) {
            val rows = arrayOf(
                intArrayOf(R.id.widget_row0, R.id.widget_row0_time, R.id.widget_row0_cx, R.id.widget_row0_tag, R.id.widget_row0_unit, R.id.widget_row0_memo),
                intArrayOf(R.id.widget_row1, R.id.widget_row1_time, R.id.widget_row1_cx, R.id.widget_row1_tag, R.id.widget_row1_unit, R.id.widget_row1_memo),
                intArrayOf(R.id.widget_row2, R.id.widget_row2_time, R.id.widget_row2_cx, R.id.widget_row2_tag, R.id.widget_row2_unit, R.id.widget_row2_memo)
            )
            val divs = intArrayOf(R.id.widget_rowdiv0, R.id.widget_rowdiv1)
            val shown = minOf(sites.size, 3)
            rows.forEachIndexed { i, ids ->
                if (i >= shown) { v.setViewVisibility(ids[0], View.GONE); return@forEachIndexed }
                val s = sites[i]
                v.setViewVisibility(ids[0], View.VISIBLE)
                v.setTextViewText(ids[1], pillTime(s))
                val cx = s.complex.ifBlank { s.headline }
                v.setTextViewText(ids[2], cx)
                val tag = when {
                    s.shareId.isNotBlank() -> "🤝 ${s.partner}"
                    s.isAs -> "🔧 A/S"
                    else -> ""
                }
                v.setViewVisibility(ids[3], if (tag.isBlank()) View.GONE else View.VISIBLE)
                if (tag.isNotBlank()) {
                    v.setTextViewText(ids[3], tag)
                    v.setTextColor(ids[3], if (s.isAs) 0xFFB26A00.toInt() else 0xFF6246EA.toInt())
                }
                v.setTextViewText(ids[4], s.unit.ifBlank { cx })   // 동호수 없으면 단지명/이름
                v.setViewVisibility(ids[5], if (s.jobMemo.isBlank()) View.GONE else View.VISIBLE)
                if (s.jobMemo.isNotBlank()) v.setTextViewText(ids[5], "📝 ${s.jobMemo}")  // 현장 메모만(고객 메모 아님)
                v.setOnClickPendingIntent(ids[0], navigationPending(app, s.navAddress, s.shareId))
            }
            divs.forEach { v.setViewVisibility(it, View.GONE) }   // 카드 사이 여백으로 구분 — 줄은 안 쓴다 (프로토 MnzdxVU)
            val more = sites.size - 3
            v.setViewVisibility(R.id.widget_rows_more, if (more > 0) View.VISIBLE else View.GONE)
            if (more > 0) {
                v.setTextViewText(R.id.widget_rows_more, "외 ${more}곳 더  ›")
                v.setOnClickPendingIntent(R.id.widget_rows_more, routePending(app, "schedule", 30))
            }
        }

        /**
         * 시간 알약 글자 — '오전/오후'는 크게(XML 14sp), 뒤 '9시'는 작게(0.75× ≈ 10.5sp) 2줄.
         * A/S·빈값·분까지 없는 꼴은 한 줄 그대로. 크기는 프로토 MnzdxVU 와 같다.
         */
        private fun pillTime(s: Site): CharSequence {
            if (s.isAs) return "A/S"
            val t = s.timeLabel.ifBlank { "–" }
            val sp = t.indexOf(' ')
            if (sp <= 0) return t                       // 공백 없으면(‘–’ 등) 한 줄
            val period = t.substring(0, sp)             // 오전 / 오후
            val rest = t.substring(sp + 1)              // 9시 / 1시 30분
            val out = android.text.SpannableString(period + "\n" + rest)
            out.setSpan(
                android.text.style.RelativeSizeSpan(0.75f),
                period.length + 1, out.length,
                android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            return out
        }

        private fun fillWeek(app: CallFollowCrmApplication, v: RemoteViews, week: Map<Long, List<Site>>, today: Long) {
            // 각 배열: 칸, 요일, 날짜, 지역, 막대, 추가 현장 수. XML에 고정된 7칸만 채운다.
            val cells = arrayOf(
                intArrayOf(R.id.widget_wk0_cell, R.id.widget_wk0_dow, R.id.widget_wk0_date, R.id.widget_wk0_reg, R.id.widget_wk0_bar, R.id.widget_wk0_extra),
                intArrayOf(R.id.widget_wk1_cell, R.id.widget_wk1_dow, R.id.widget_wk1_date, R.id.widget_wk1_reg, R.id.widget_wk1_bar, R.id.widget_wk1_extra),
                intArrayOf(R.id.widget_wk2_cell, R.id.widget_wk2_dow, R.id.widget_wk2_date, R.id.widget_wk2_reg, R.id.widget_wk2_bar, R.id.widget_wk2_extra),
                intArrayOf(R.id.widget_wk3_cell, R.id.widget_wk3_dow, R.id.widget_wk3_date, R.id.widget_wk3_reg, R.id.widget_wk3_bar, R.id.widget_wk3_extra),
                intArrayOf(R.id.widget_wk4_cell, R.id.widget_wk4_dow, R.id.widget_wk4_date, R.id.widget_wk4_reg, R.id.widget_wk4_bar, R.id.widget_wk4_extra),
                intArrayOf(R.id.widget_wk5_cell, R.id.widget_wk5_dow, R.id.widget_wk5_date, R.id.widget_wk5_reg, R.id.widget_wk5_bar, R.id.widget_wk5_extra),
                intArrayOf(R.id.widget_wk6_cell, R.id.widget_wk6_dow, R.id.widget_wk6_date, R.id.widget_wk6_reg, R.id.widget_wk6_bar, R.id.widget_wk6_extra)
            )
            val blue = 0xFF2165C4.toInt()
            v.setTextViewText(R.id.widget_week_count, "앞으로 ${week.values.sumOf { it.size }}곳")
            cells.forEachIndexed { index, ids ->
                val day = today + index * DateTimeUtils.DAY_MS
                val sites = week[day].orEmpty()
                val site = TodayVisitOrder.arrange(sites.map { TodayVisitOrder.Keyed(it, it.minutes, it.completed) }).ordered.firstOrNull()
                val label = DateTimeUtils.formatDateLabel(day)
                val cal = java.util.Calendar.getInstance().apply { timeInMillis = day }
                val isSun = cal.get(java.util.Calendar.DAY_OF_WEEK) == java.util.Calendar.SUNDAY
                val red = 0xFFF2555A.toInt()
                v.setTextViewText(ids[1], label.substringAfter('(').substringBefore(')'))
                v.setTextColor(ids[1], if (index == 0) blue else if (isSun) red else 0xFF69788C.toInt())
                v.setTextViewText(ids[2], DateTimeUtils.formatMonthDay(day).substringAfter('/'))
                // 오늘 = 파란 꽉 찬 원 + 흰 숫자. 일요일 = 빨강. 그 외 = 진회색.
                v.setInt(ids[2], "setBackgroundResource", if (index == 0) R.drawable.widget_today_circle else android.R.color.transparent)
                v.setTextColor(ids[2], if (index == 0) 0xFFFFFFFF.toInt() else if (isSun) red else 0xFF213047.toInt())
                // region은 siteOf/collabSiteOf/asSiteOf가 기존 regionPrefix로 만든 값.
                v.setTextViewText(ids[3], site?.region?.substringBefore(' ')?.take(3)?.ifBlank { "현장" } ?: "–")
                v.setTextColor(ids[3], if (site == null) 0xFF9AA3B0.toInt() else 0xFF213047.toInt())
                v.setInt(ids[4], "setBackgroundResource", if (site?.shareId?.isNotBlank() == true) R.drawable.widget_wkbar_orange else R.drawable.widget_wkbar_blue)
                // A/S는 내 현장과 같은 계열이지만 시공 막대는 생략한다.
                v.setViewVisibility(ids[4], if (site != null && !site.isAs) View.VISIBLE else View.GONE)
                v.setTextViewText(ids[5], if (sites.size > 1) "외${sites.size - 1}" else "")
                val description = site?.let {
                    val kind = if (it.isAs) "A/S" else if (it.shareId.isNotBlank()) "협업" else "내 현장"
                    "${it.region} ${it.headline} · $kind · ${sites.size}곳"
                } ?: "현장 없음 · 일정 보기"
                v.setContentDescription(ids[0], "$label · $description")
                // 고정 view ID는 칸마다 고유하며 기존 8/9/20/21/22 requestCode와도 겹치지 않는다.
                v.setOnClickPendingIntent(ids[0], site?.let { detailPending(app, it, ids[0]) } ?: routePending(app, "schedule", ids[0]))
            }
        }

        private fun detailPending(context: Context, s: Site, requestCode: Int = 20): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                action = if (s.shareId.isNotBlank()) MainActivity.ACTION_COLLAB_SITE else MainActivity.ACTION_CUSTOMER
                putExtra(MainActivity.EXTRA_SHARE_ID, s.shareId); putExtra(MainActivity.EXTRA_CUSTOMER_ID, s.customerId)
                data = android.net.Uri.parse("sgmwidget://detail/${s.customerId}/${android.net.Uri.encode(s.shareId)}")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            return PendingIntent.getActivity(context, requestCode, intent, FLAGS)
        }

        /** 🏠 설정 '홈 화면에 위젯 추가' → 시스템 위젯 추가창을 바로 띄운다(한 탭 설치). 런처가 미지원이면 안내만. (2026-11-05 사장님: "위젯? 하고 설치해보게") */
        fun requestPin(context: Context) {
            val mgr = AppWidgetManager.getInstance(context) ?: return
            val comp = ComponentName(context, TodayWidgetProvider::class.java)
            val supported = android.os.Build.VERSION.SDK_INT >= 26 && runCatching { mgr.isRequestPinAppWidgetSupported }.getOrDefault(false)
            if (supported) runCatching { mgr.requestPinAppWidget(comp, null, null) }
                .onFailure { android.widget.Toast.makeText(context, "홈 화면을 길게 눌러 위젯에서 '시공막내'를 추가해주세요.", android.widget.Toast.LENGTH_LONG).show() }
            else android.widget.Toast.makeText(context, "홈 화면을 길게 눌러 위젯에서 '시공막내'를 추가해주세요.", android.widget.Toast.LENGTH_LONG).show()
        }

        /** 답장 안 함 → 그 고객 대화(ACTION_CHAT). 번호별로 다른 PendingIntent 가 되게 data 로 구분. */
        private fun chatPending(context: Context, phone: String, customerId: Long) = PendingIntent.getActivity(context, 22,
            Intent(context, MainActivity::class.java).apply {
                action = MainActivity.ACTION_CHAT
                putExtra(MainActivity.EXTRA_PHONE_NUMBER, phone)
                if (customerId > 0) putExtra(MainActivity.EXTRA_CUSTOMER_ID, customerId)
                data = android.net.Uri.parse("sgmwidget://chat/${android.net.Uri.encode(phone)}")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }, FLAGS)

        private fun routePending(context: Context, route: String, requestCode: Int = route.hashCode()) = PendingIntent.getActivity(context, requestCode,
            Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_WIDGET_ROUTE).putExtra("widget_route", route)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP), FLAGS)

        private fun navigationPending(context: Context, address: String, shareId: String = "") = PendingIntent.getActivity(context, 21,
            Intent(context, WidgetNavigationActivity::class.java).apply {
                data = android.net.Uri.parse("sgmwidget://nav/${android.net.Uri.encode(address)}/${android.net.Uri.encode(shareId)}")
                putExtra("address", address); putExtra("share_id", shareId)
            }, FLAGS)

        private fun dp(context: Context, value: Int) = (value * context.resources.displayMetrics.density).toInt()
        private fun unitOf(parts: AddressExtractor.Parts): String = when {
            parts.dong != null && parts.ho != null -> "${parts.dong}동 ${parts.ho}호"
            parts.ho != null -> "${parts.ho}호"
            parts.dong != null -> "${parts.dong}동"
            else -> ""
        }

        // 지역명은 일정 달력과 **같은 공용** com.detailline.callfollowcrm.util.RegionName.shortRegion 을 쓴다
        //   (전엔 위젯만 자체 regionPrefix 라 「경기」가 떴다 — 달력은 「하남·기흥·영통」. 2026-11-22 사장님 통일).

    }
}
