package com.shofyan173.tdse.security

import android.app.Activity
import android.view.WindowManager

/** Applies Android's secure-window flag to prevent screenshots and recent-task previews. */
object PrivacyGuard {
    fun enable(activity: Activity) {
        activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
}
