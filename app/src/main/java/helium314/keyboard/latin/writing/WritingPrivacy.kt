// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.view.WindowManager
import helium314.keyboard.latin.utils.prefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Protects all editors of the writing tools (the activities of this package) when there is a PIN: coming back to one
 * after the lock time or panic asks for the PIN, and it is not shown in the recent apps and screenshots. Panic closes them.
 */
object WritingPrivacy : Application.ActivityLifecycleCallbacks {
    /** the open editors, and whether they are on the screen */
    private val editors = HashMap<Activity, Boolean>()
    /** those that were in the background when panic was used */
    private val closeLater = HashSet<Activity>()

    private val panicCount = MutableStateFlow(0)
    /** changes with each panic, for the settings that show something private */
    val panics: StateFlow<Int> = panicCount

    /** closes the editors, on the main thread; each saves what was typed when it pauses, as when the user leaves it */
    fun onPanic() {
        panicCount.value++
        editors.toMap().forEach { (activity, resumed) ->
            // one in the background would not pause again, so not save: it closes when it comes back
            if (resumed) activity.finish() else closeLater.add(activity)
        }
    }

    private fun isEditor(activity: Activity) =
        activity.javaClass.name.startsWith(WritingPrivacy::class.java.name.substringBeforeLast('.') + ".") && activity !is WritingLockActivity

    /** hides the window of [activity] from the recent apps and screenshots, only when there is a PIN */
    fun hideContent(activity: Activity) {
        if (WritingLock.hasPin(activity.prefs())) activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else showContent(activity)
    }

    fun showContent(activity: Activity) = activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
        if (!isEditor(activity)) return
        editors[activity] = false
        hideContent(activity)
    }

    override fun onActivityResumed(activity: Activity) {
        if (!isEditor(activity) || activity.isFinishing) return
        hideContent(activity)
        editors[activity] = true
        // what was typed was saved when it was left, and it opens again after the PIN
        if (!WritingLockActivity.guard(activity) && activity in closeLater) activity.finish()
    }

    override fun onActivityPaused(activity: Activity) {
        if (!isEditor(activity)) return
        editors[activity] = false
        if (!activity.isFinishing) WritingLock.usedUntilNow(activity.prefs())
    }

    override fun onActivityStarted(activity: Activity) {}
    override fun onActivityStopped(activity: Activity) {}
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
    override fun onActivityDestroyed(activity: Activity) {
        editors.remove(activity)
        closeLater.remove(activity)
    }
}
