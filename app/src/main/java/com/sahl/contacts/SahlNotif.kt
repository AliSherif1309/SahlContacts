package com.sahl.contacts

import android.app.Notification
import android.content.Context
import android.view.View
import android.widget.RemoteViews

internal object SahlNotif {
    const val EMERALD = 0xFF0B5D4B.toInt()

    fun apply(@Suppress("UNUSED_PARAMETER") ctx: Context, b: Notification.Builder): Notification.Builder =
        b.setSmallIcon(R.drawable.ic_sahl_notif)
            .setColor(EMERALD)

    fun applyCard(
        ctx: Context,
        b: Notification.Builder,
        pill: CharSequence,
        title: CharSequence,
        message: CharSequence? = null,
        meta: CharSequence? = null
    ): Notification.Builder {
        val collapsed = buildCardViews(ctx, R.layout.sahl_notif_card_collapsed, pill, title, message, meta, includeMessage = false)
        val expanded = buildCardViews(ctx, R.layout.sahl_notif_card_expanded, pill, title, message, meta, includeMessage = true)
        return apply(ctx, b)
            .setStyle(Notification.DecoratedCustomViewStyle())
            .setCustomContentView(collapsed)
            .setCustomBigContentView(expanded)
    }

    private fun buildCardViews(
        ctx: Context,
        layoutId: Int,
        pill: CharSequence,
        title: CharSequence,
        message: CharSequence?,
        meta: CharSequence?,
        includeMessage: Boolean
    ): RemoteViews = RemoteViews(ctx.packageName, layoutId).apply {
        setTextViewText(R.id.sahl_notif_pill, pill)
        if (!meta.isNullOrBlank()) {
            setTextViewText(R.id.sahl_notif_meta, meta)
            setViewVisibility(R.id.sahl_notif_meta, View.VISIBLE)
        } else {
            setViewVisibility(R.id.sahl_notif_meta, View.GONE)
        }
        setTextViewText(R.id.sahl_notif_title, title)
        if (includeMessage) {
            if (!message.isNullOrBlank()) {
                setTextViewText(R.id.sahl_notif_message, message)
                setViewVisibility(R.id.sahl_notif_message, View.VISIBLE)
            } else {
                setViewVisibility(R.id.sahl_notif_message, View.GONE)
            }
        }
    }
}
