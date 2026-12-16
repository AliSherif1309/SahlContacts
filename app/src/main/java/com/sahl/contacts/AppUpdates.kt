package com.sahl.contacts

import android.app.Dialog
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.view.Window
import android.widget.FrameLayout
import android.widget.LinearLayout

/** Keeps update prompts and permission-return handling bound to the current activity. */
class AppUpdates(private val activity: SahlActivity) {
    private var resumed = false
    private var busy = false
    private var waitingForPermission = false
    private var offer: Updater.Release? = null
    var onStatus: ((String) -> Unit)? = null

    fun onResume() {
        resumed = true
        if (waitingForPermission) {
            waitingForPermission = false
            if (activity.packageManager.canRequestPackageInstalls()) {
                if (!Updater.install(activity)) offer?.let { Updater.openPage(activity, it) }
            } else {
                offer?.let { Updater.openPage(activity, it) }
            }
        }
    }

    fun onPause() {
        resumed = false
    }

    fun check(manual: Boolean) {
        if (busy) return
        if (manual) {
            busy = true
            onStatus?.invoke(activity.getString(R.string.update_checking))
        }
        Updater.check(activity, manual) { result ->
            busy = false
            result.fold({ release ->
                offer = release
                onStatus?.invoke(
                    if (release == null) activity.getString(R.string.update_current)
                    else activity.getString(R.string.update_available, release.tag)
                )
                if (release != null && resumed) showOffer(release)
            }, {
                if (manual) onStatus?.invoke(activity.getString(R.string.update_error))
            })
        }
    }

    private fun showOffer(release: Updater.Release) {
        activity.sahlAlertDialog(
            title = activity.getString(R.string.update_available, release.tag),
            message = release.notes.ifBlank { activity.getString(R.string.install_update) },
            positiveText = activity.getString(R.string.update_now),
            onPositive = { download(release) },
            negativeText = activity.getString(R.string.update_later)
        )
    }

    private fun download(release: Updater.Release) {
        val dialog = Dialog(activity)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val progress = activity.text(activity.getString(R.string.update_downloading), 15f, activity.col(R.color.sub))
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = activity.round(activity.col(R.color.card), 26f, activity.col(R.color.gold))
            setPadding(activity.px(22), activity.px(20), activity.px(22), activity.px(20))
            elevation = 8f * activity.dp
            addView(activity.text(activity.getString(R.string.update_now), 18.5f, activity.col(R.color.text), true).apply {
                setPadding(0, 0, 0, activity.px(10))
            })
            addView(progress)
        }
        val wrap = FrameLayout(activity).apply {
            setPadding(activity.px(20), activity.px(20), activity.px(20), activity.px(20))
            addView(box, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        }
        dialog.setContentView(wrap)
        dialog.setCancelable(false)
        dialog.window?.let { w ->
            w.setBackgroundDrawable(ColorDrawable(0))
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            w.setGravity(Gravity.CENTER)
        }
        dialog.show()

        Updater.download(activity, release, { percent ->
            progress.text = activity.getString(R.string.update_progress, percent)
        }, { success ->
            if (dialog.isShowing) dialog.dismiss()
            if (!success) {
                activity.sahlAlertDialog(
                    title = activity.getString(R.string.update_error),
                    message = activity.getString(R.string.update_open_browser),
                    positiveText = activity.getString(R.string.update_browser),
                    onPositive = { Updater.openPage(activity, release) },
                    negativeText = activity.getString(R.string.update_later)
                )
            } else {
                waitingForPermission = !activity.packageManager.canRequestPackageInstalls()
                if (!Updater.install(activity)) {
                    waitingForPermission = false
                    Updater.openPage(activity, release)
                }
            }
        })
    }
}
