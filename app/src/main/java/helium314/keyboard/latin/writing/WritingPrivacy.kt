// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.view.WindowManager
import helium314.keyboard.latin.utils.prefs

/**
 * Protects all editors of the writing tools (the activities of this package) when there is a PIN: coming back to one
 * after the lock time or panic asks for the PIN, and it is not shown in the recent apps and screenshots.
 */
object WritingPrivacy : Application.ActivityLifecycleCallbacks {
    private fun isEditor(activity: Activity) =
        activity.javaClass.name.startsWith(WritingPrivacy::class.java.name.substringBeforeLast('.') + ".") && activity !is WritingLockActivity

    /** hides the window of [activity] from the recent apps and screenshots, only when there is a PIN */
    fun hideContent(activity: Activity) {
        if (WritingLock.hasPin(activity.prefs())) activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else showContent(activity)
    }

    fun showContent(activity: Activity) = activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
        if (isEditor(activity)) hideContent(activity)
    }

    override fun onActivityResumed(activity: Activity) {
        if (!isEditor(activity) || activity.isFinishing) return
        hideContent(activity)
        // what was typed was saved when it was left, and it opens again after the PIN
        WritingLockActivity.guard(activity)
    }

    override fun onActivityPaused(activity: Activity) {
        if (isEditor(activity) && !activity.isFinishing) WritingLock.usedUntilNow(activity.prefs())
    }

    override fun onActivityStarted(activity: Activity) {}
    override fun onActivityStopped(activity: Activity) {}
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
    override fun onActivityDestroyed(activity: Activity) {}
}
