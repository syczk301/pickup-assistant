package com.local.pickup

import android.app.*
import android.content.*
import android.os.Build
import android.os.Bundle
import android.os.SystemClock

class PickupLiveReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            "next" -> PickupLive.next(context)
            "stop" -> PickupLive.stop(context)
        }
    }
}

object PickupLive {
    private const val CHANNEL = "pickup_live"
    private const val ID = 30531
    private const val SELECTED = "pickup.selected"
    private const val UNTIL = "pickup.until"
    private const val DURATION = 30 * 60 * 1000L

    private fun manager(c: Context) = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    fun start(c: Context, id: String): Boolean = synchronized(Store) {
        runCatching {
            val nm = manager(c)
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "取件中", NotificationManager.IMPORTANCE_DEFAULT).apply {
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            })
            if (!nm.areNotificationsEnabled() || nm.getNotificationChannel(CHANNEL).importance == NotificationManager.IMPORTANCE_NONE)
                return false
            post(c, Store.load(c), id, SystemClock.elapsedRealtime() + DURATION, false)
        }.getOrDefault(false)
    }

    fun isActive(c: Context): Boolean =
        runCatching { manager(c).activeNotifications.any { it.id == ID } }.getOrDefault(false)

    fun stop(c: Context) = synchronized(Store) { manager(c).cancel(ID) }

    fun next(c: Context) = synchronized(Store) { refresh(c, Store.load(c), true) }

    // Only the active notification carries the session. Dismissal or reboot ends it.
    fun refresh(c: Context, parcels: List<Store.Parcel>, advance: Boolean = false) {
        try {
            val (id, until) = session(c) ?: return
            post(c, parcels, id, until, advance)
        } catch (_: RuntimeException) {
            // A notification failure must never interrupt parcel storage.
            runCatching { stop(c) }
        }
    }

    internal fun session(c: Context): Pair<String, Long>? {
        val extras = manager(c).activeNotifications.firstOrNull { it.id == ID }?.notification?.extras ?: return null
        val until = extras.getLong(UNTIL)
        if (until <= SystemClock.elapsedRealtime()) return null
        return extras.getString(SELECTED).orEmpty() to until
    }

    internal fun pending(parcels: List<Store.Parcel>) =
        parcels.filter { it.completed == 0L && it.code.isNotBlank() }.sortedByDescending { it.created }

    internal fun select(parcels: List<Store.Parcel>, selected: String, advance: Boolean): Pair<Store.Parcel, Int>? {
        val pending = pending(parcels)
        if (pending.isEmpty()) return null
        val previous = pending.indexOfFirst { it.id == selected }
        val index = when {
            previous < 0 -> 0
            advance -> (previous + 1) % pending.size
            else -> previous
        }
        return pending[index] to pending.size
    }

    private fun post(c: Context, parcels: List<Store.Parcel>, selected: String, until: Long, advance: Boolean): Boolean {
        val left = until - SystemClock.elapsedRealtime()
        val choice = select(parcels, selected, advance)
        if (left <= 0 || choice == null) {
            stop(c)
            return false
        }
        val (parcel, count) = choice
        fun action(name: String, label: String): Notification.Action {
            val intent = Intent(c, PickupLiveReceiver::class.java).setAction(name)
            val pending = PendingIntent.getBroadcast(c, ID, intent, PendingIntent.FLAG_IMMUTABLE)
            return Notification.Action.Builder(null, label, pending).build()
        }
        val summary = "${parcel.carrier} · 待取 $count 件"
        val card = PendingIntent.getActivity(
            c, ID, Intent(c, PickupCardActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE
        )
        val builder = Notification.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(parcel.code)
            .setContentText(summary)
            .setContentIntent(card)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setShowWhen(false)
            .setTimeoutAfter(left)
            .addExtras(Bundle().apply {
                putString(SELECTED, parcel.id)
                putLong(UNTIL, until)
            })
        builder.addAction(Notification.Action.Builder(null, "取件卡", card).build())
        if (count > 1) builder.addAction(action("next", "下一件"))
        builder.addAction(action("stop", "结束取件"))
        val nm = manager(c)
        if (Build.VERSION.SDK_INT >= 36 && nm.canPostPromotedNotifications()) {
            builder.setRequestPromotedOngoing(true).setShortCriticalText(parcel.code)
        }
        nm.notify(ID, builder.build())
        nm.cancel(ReminderReceiver.NOTIFICATION_ID)
        return true
    }
}
