package com.activebook.autoclick.app.ui

import android.content.Context
import androidx.annotation.StringRes
import com.activebook.autoclick.app.R
import com.activebook.autoclick.app.domain.model.FailureReason

/** One place for every failure explanation, so the bubble, the notification and the app agree. */
@StringRes
fun failureMessageRes(reason: FailureReason): Int = when (reason) {
    FailureReason.NO_ACCESSIBILITY -> R.string.failure_no_accessibility
    FailureReason.NO_OVERLAY_PERMISSION -> R.string.failure_no_overlay_permission
    FailureReason.DISPLAY_UNAVAILABLE -> R.string.failure_display_unavailable
    FailureReason.SERVICE_DISCONNECTED -> R.string.failure_service_disconnected
    FailureReason.TARGET_COVERED_BY_BUBBLE -> R.string.failure_target_covered_by_bubble
}

fun failureMessage(context: Context, reason: FailureReason): String =
    context.getString(failureMessageRes(reason))
