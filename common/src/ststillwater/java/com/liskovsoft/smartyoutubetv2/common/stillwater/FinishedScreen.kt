package com.liskovsoft.smartyoutubetv2.common.stillwater

import android.app.Activity
import android.app.Dialog
import android.view.View
import android.widget.TextView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.liskovsoft.smartyoutubetv2.common.R
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView
import com.liskovsoft.smartyoutubetv2.common.utils.Utils

/**
 * A calm end of a video. Suggests nothing to watch and starts nothing on its own.
 */
internal object FinishedScreen {
    /** @return false if the player isn't in front, e.g. it plays in a small window */
    fun show(activity: Activity, video: Video, player: PlaybackView): Boolean {
        val lifecycle = (activity as? LifecycleOwner)?.lifecycle

        if (lifecycle?.currentState != Lifecycle.State.RESUMED || player.isInPIPMode) {
            return false
        }

        val dialog = Dialog(activity, R.style.Stillwater_FinishedScreen)
        var onClosed: () -> Unit = { player.finishReally() }
        var isLeft = false
        // The home button, the screensaver or another app. The dialog can't outlive the activity.
        val observer = object : LifecycleEventObserver {
            override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
                if (event == Lifecycle.Event.ON_STOP) {
                    isLeft = true
                    dialog.dismiss()
                } else if (event == Lifecycle.Event.ON_RESUME && isLeft) {
                    // Not earlier: closing the player brings the app to the front
                    lifecycle.removeObserver(this)
                    player.finishReally()
                }
            }
        }

        dialog.setContentView(R.layout.stillwater_finished)
        dialog.findViewById<TextView>(R.id.stillwater_finished_video).apply {
            val title = video.title
            visibility = if (title.isNullOrBlank()) View.GONE else View.VISIBLE
            text = context.getString(R.string.stillwater_finished_video, title)
        }

        fun button(id: Int, action: () -> Unit) = dialog.findViewById<View>(id).setOnClickListener {
            onClosed = action
            dialog.dismiss()
        }

        button(R.id.stillwater_finished_back) { player.finishReally() }
        button(R.id.stillwater_finished_again) {
            player.setPositionMs(0)
            player.setPlayWhenReady(true)
        }
        button(R.id.stillwater_finished_exit) { Utils.properlyFinishTheApp(activity) }

        // Back closes the dialog too
        dialog.setOnDismissListener {
            if (!isLeft) {
                lifecycle.removeObserver(observer)
                onClosed()
            }
        }
        lifecycle.addObserver(observer)
        dialog.show()
        // A new window may start in the touch mode where the plain request is ignored
        dialog.findViewById<View>(R.id.stillwater_finished_back).apply { post { requestFocusFromTouch() } }

        return true
    }
}
