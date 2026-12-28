package com.liskovsoft.smartyoutubetv2.common.stillwater

import android.content.Context
import com.liskovsoft.sharedutils.helpers.MessageHelpers
import com.liskovsoft.sharedutils.mylogger.Log
import com.liskovsoft.smartyoutubetv2.common.R
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter
import com.liskovsoft.smartyoutubetv2.common.utils.SimpleEditDialog
import io.github.y0dev.socialfirewall.pin.ParentPin
import io.github.y0dev.socialfirewall.storage.PolicyStorageException
import java.util.concurrent.TimeUnit

/**
 * Asks for the parent's PIN. The first time lets to create it.
 */
internal object PinDialog {
    private const val TAG = "PinDialog"

    fun ask(context: Context, onSuccess: () -> Unit) {
        Stillwater.retry()
        val pin = Stillwater.pin

        when (pin?.getStatus()) {
            ParentPin.Status.NOT_SET -> create(context, onSuccess)
            ParentPin.Status.READY -> runSafe(context) { if (!showLock(context, pin)) enter(context, pin, onSuccess) }
            else -> MessageHelpers.showLongMessage(context, R.string.stillwater_pin_damaged)
        }
    }

    /**
     * The old PIN isn't asked here
     */
    fun create(context: Context, onSuccess: () -> Unit) {
        val pin = Stillwater.pin ?: return

        show(context, R.string.stillwater_pin_create) { first ->
            if (!ParentPin.isValid(first)) {
                MessageHelpers.showLongMessage(context, R.string.stillwater_pin_rules)
                return@show false
            }

            show(context, R.string.stillwater_pin_repeat) { second ->
                if (first != second) {
                    MessageHelpers.showLongMessage(context, R.string.stillwater_pin_mismatch)
                    return@show false
                }

                runSafe(context) {
                    pin.set(first)
                    MessageHelpers.showMessage(context, R.string.stillwater_pin_saved)
                    onSuccess()
                }
                true
            }
            true
        }
    }

    private fun enter(context: Context, pin: ParentPin, onSuccess: () -> Unit) {
        show(context, R.string.stillwater_pin_enter) { value ->
            var isAccepted = false
            var isLocked = false

            runSafe(context) {
                isAccepted = pin.check(value)
                isLocked = !isAccepted && showLock(context, pin)
            }

            if (isAccepted) {
                onSuccess()
            } else if (!isLocked) {
                MessageHelpers.showMessage(context, R.string.stillwater_pin_wrong)
            }

            isAccepted || isLocked
        }
    }

    private fun showLock(context: Context, pin: ParentPin): Boolean {
        val lockedMs = pin.getLockedForMs()

        if (lockedMs > 0) {
            val minutes = TimeUnit.MILLISECONDS.toMinutes(lockedMs + 59_999).toInt()
            MessageHelpers.showLongMessage(context, context.resources.getQuantityString(R.plurals.stillwater_pin_locked, minutes, minutes))
        }

        return lockedMs > 0
    }

    /** Otherwise the dialog appears behind the settings panel */
    fun topContext(context: Context): Context {
        val presenter = AppDialogPresenter.instance(context)
        return if (presenter.isDialogShown) presenter.context else context
    }

    private fun show(context: Context, titleResId: Int, onValue: (String) -> Boolean) {
        SimpleEditDialog.showPin(topContext(context), context.getString(titleResId), context.getString(R.string.stillwater_pin_hint)) { onValue(it) }
    }

    private fun runSafe(context: Context, action: () -> Unit) {
        try {
            action()
        } catch (e: PolicyStorageException) {
            Log.e(TAG, "PIN error: %s", e)
            MessageHelpers.showLongMessage(context, R.string.stillwater_pin_damaged)
        }
    }
}
