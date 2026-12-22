// SPDX-License-Identifier: GPL-3.0-only

package helium314.keyboard.latin

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.database.sqlite.SQLiteException
import android.net.Uri
import android.os.SystemClock
import android.provider.OpenableColumns
import android.text.InputType
import android.text.TextUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Toast
import androidx.annotation.VisibleForTesting
import androidx.core.view.inputmethod.InputContentInfoCompat
import androidx.core.view.isGone
import androidx.core.view.isVisible
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.KeyboardTypeface
import helium314.keyboard.compat.ClipboardManagerCompat
import helium314.keyboard.event.Event
import helium314.keyboard.event.HapticEvent
import helium314.keyboard.keyboard.internal.KeyboardIconsSet
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.common.Constants
import helium314.keyboard.latin.common.isValidNumber
import helium314.keyboard.latin.database.ClipboardDao
import helium314.keyboard.latin.database.ClipboardFolder
import helium314.keyboard.latin.databinding.ClipboardSuggestionBinding
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.InputTypeUtils
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.ToolbarKey
import helium314.keyboard.latin.utils.prefs
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class ClipboardHistoryManager(
        private val latinIME: LatinIME
) : ClipboardManager.OnPrimaryClipChangedListener {

    private lateinit var clipboardManager: ClipboardManager
    private var clipboardSuggestionView: View? = null
    private var clipboardDao: ClipboardDao? = null
    private var tempPrimaryClip = false
    private val screenshotWatcher by lazy { ScreenshotWatcher(latinIME) }

    /** watches for screenshots if that's on and allowed; checked when the keyboard is shown, the permission is given in the settings */
    fun updateScreenshotWatcher() = screenshotWatcher.update()

    fun onCreate() {
        clipboardManager = latinIME.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboardManager.addPrimaryClipChangedListener(this)
        clipboardDao = ClipboardDao.getInstance(latinIME)
        if (latinIME.mSettings.current.mClipboardHistoryEnabled)
            fetchPrimaryClip()
    }

    fun onDestroy() {
        clipboardManager.removePrimaryClipChangedListener(this)
        screenshotWatcher.stop()
    }

    override fun onPrimaryClipChanged() {
        // Make sure we read clipboard content only if history settings is set
        if (latinIME.mSettings.current.mClipboardHistoryEnabled) {
            fetchPrimaryClip()
            dontShowCurrentSuggestion = false
        }
    }

    // todo for later
    //  setting whether to store sensitive clip data?
    private fun fetchPrimaryClip() {
        if (tempPrimaryClip) return // avoid updating history
        val clipData = clipboardManager.primaryClip ?: return
        clipboardDao?.let { addItems(it, clipData, ClipboardManagerCompat.getClipTimestamp(clipData), latinIME) }
    }

    fun getPrimaryClipIfText(): String? {
        if (tempPrimaryClip) return null // avoid updating history
        val clipData = clipboardManager.primaryClip ?: return null
        if (clipData.itemCount == 0) return null
        val clipItem = clipData.getItemAt(0) ?: return null
        return if (clipData.description?.hasMimeType("text/*") == true)
            clipItem.coerceToText(latinIME).toString().takeIf { it.isNotEmpty() }
        else null
    }

    // fallback method because in some apps there is no supported mime type and commitContend does nothing,
    // but KeyEvent.KEYCODE_PASTE for pasting from primary clip works fine
    // (actually we do change the primary clip, but (try to) revert immediately)
    fun pasteWithoutChangingClips(content: InputContentInfoCompat) {
        Log.d(TAG, "trying fallback pasting with system clipboard")
        val primaryClip = clipboardManager.primaryClip
        val tempClip = ClipData(content.description, ClipData.Item(content.contentUri))
        tempPrimaryClip = true
        clipboardManager.setPrimaryClip(tempClip)
        latinIME.onEvent(Event.createSoftwareKeypressEvent(KeyCode.CLIPBOARD_PASTE, 0,
            Constants.NOT_A_COORDINATE, Constants.NOT_A_COORDINATE, false))
        tempPrimaryClip = false
        if (primaryClip == null)
            return
        // we need to wait a little before switching back to the original primary clip
        // a. it can happen that we switch back before the pasting has started, in that case we only past the primary clip
        // b. if we switch while the clip is pasted, it might crash the app (tested with joplin and logseq)
        // todo: replacing the current primary clip is far from ideal, try finding a different way
        GlobalScope.launch {
            delay(500)
            try {
                clipboardManager.setPrimaryClip(primaryClip)
            } catch (e: Exception) {
                Log.i(TAG, "could not go back to old primary clip", e)
                // happens wen the clip was a file
                // try to find it in out clipboard entries
                val clip = clipboardDao?.getAll()?.firstOrNull { it.timeStamp == ClipboardManagerCompat.getClipTimestamp(primaryClip) }
                if (clip?.filename != null)
                    clipboardManager.setPrimaryClip(ClipData(
                        ClipDescription(clip.text, clip.mimeTypes?.toTypedArray()),
                        ClipData.Item(clip.getContentUri(latinIME))
                    ))
                else if (clip != null)
                    clipboardManager.setPrimaryClip(ClipData(
                        ClipDescription("", arrayOf("text/*")),
                        ClipData.Item(clip.text)
                    ))
            }
        }
    }

    /** false when it could not be saved */
    fun toggleClipPinned(id: Long) = saving(latinIME) { clipboardDao?.togglePinned(id) }

    fun setClipsPinned(ids: Collection<Long>, pinned: Boolean) {
        clipboardDao?.setPinned(ids, pinned)
    }

    /** puts the text on the system clipboard, like a copy from any app */
    fun copyTextToClipboard(text: String): Boolean = try {
        clipboardManager.setPrimaryClip(ClipData.newPlainText("", text))
        true
    } catch (e: Exception) { // the system refuses very long texts
        Log.w(TAG, "could not copy text of length ${text.length}", e)
        false
    }

    fun deleteFolder(id: Long): Boolean = clipboardDao?.deleteFolder(id) == true

    /** asks before the history is cleared, set while the clipboard panel is shown */
    var onAskClear: (() -> Unit)? = null
    private var askedClearAt = 0L

    /** the number of clips that [clearHistory] would remove */
    fun clearableCount() = clipboardDao?.clearableCount() ?: 0

    /** clears the history after a question, there is no undo: in the clipboard panel if it's shown, else the key must be pressed twice */
    fun requestClearHistory() {
        val count = clearableCount()
        if (count == 0) return clearHistory()
        onAskClear?.let { return it() }
        val now = SystemClock.elapsedRealtime()
        if (askedClearAt != 0L && now - askedClearAt < CONFIRM_CLEAR_MILLIS) {
            askedClearAt = 0L
            return clearHistory()
        }
        askedClearAt = now
        KeyboardSwitcher.getInstance().showToast(latinIME.getString(R.string.clipboard_clear_again, count), false)
    }

    /** removes the clips that are not pinned and in no folder, and the current clip of the system */
    fun clearHistory() {
        saving(latinIME) { clipboardDao?.clearNonPinned() }
        ClipboardManagerCompat.clearPrimaryClip(clipboardManager)
        removeClipboardSuggestion()
    }

    // pinned clips are not removed; false when it could not be saved
    fun removeEntry(id: Long) = saving(latinIME) { clipboardDao?.deleteClipById(id) }

    fun getAllEntries(): List<ClipboardHistoryEntry> = clipboardDao?.snapshot() ?: emptyList()

    fun getFolders(): List<ClipboardFolder> = clipboardDao?.getFolders() ?: emptyList()

    fun createFolder(name: String): ClipboardFolder? = clipboardDao?.createFolder(name)

    fun getOrCreateFolder(name: String): ClipboardFolder? = clipboardDao?.getOrCreateFolder(name)

    fun renameFolder(id: Long, name: String): Boolean = clipboardDao?.renameFolder(id, name) == true

    fun moveClipsToFolder(ids: Collection<Long>, folderId: Long?) {
        clipboardDao?.moveClipsToFolder(ids, folderId)
    }

    fun sortHistoryEntries() {
        clipboardDao?.sort()
    }

    // We do not want to update history while user is visualizing it, so we check retention only
    // when history is about to be shown
    fun prepareClipboardHistory() = saving(latinIME) { clipboardDao?.clearOldClips(true) }

    fun getHistorySize() = clipboardDao?.count() ?: 0

    fun getHistoryEntry(position: Int) = clipboardDao?.getAt(position)

    fun getHistoryEntryContent(id: Long) = clipboardDao?.get(id)

    fun setHistoryChangeListener(listener: ClipboardDao.Listener?) {
        clipboardDao?.listener = listener
    }

    private fun isClipSensitive(inputType: Int): Boolean {
        ClipboardManagerCompat.getClipSensitivity(clipboardManager.primaryClip?.description)?.let { return it }
        return InputTypeUtils.isPasswordInputType(inputType)
    }

    fun getClipboardSuggestionView(editorInfo: EditorInfo?, parent: ViewGroup?): View? {
        // maybe no need to create a new view
        // but a cache has to consider a few possible changes, so better don't implement without need
        clipboardSuggestionView = null

        // get the content, or return null
        if (!latinIME.mSettings.current.mSuggestClipboardContent) return null
        if (dontShowCurrentSuggestion) return null
        if (parent == null) return null
        val clipData = clipboardManager.primaryClip ?: return null
        if (clipData.itemCount == 0) return null
        val clipItem = clipData.getItemAt(0) ?: return null
        val hasText = clipData.description?.hasMimeType("text/*") == true
        val hasImage = clipData.description?.hasMimeType("image/*") == true && clipItem.uri != null
        if (!hasText && !hasImage) return null
        val timeStamp = ClipboardManagerCompat.getClipTimestamp(clipData)
        if (System.currentTimeMillis() - timeStamp > RECENT_TIME_MILLIS) return null
        val content = clipItem.coerceToText(latinIME)

        // create the view
        val binding = ClipboardSuggestionBinding.inflate(LayoutInflater.from(latinIME), parent, false)
        val textView = binding.clipboardSuggestionText
        val clipIcon = KeyboardIconsSet.instance.getIconDrawable(ToolbarKey.PASTE.name.lowercase())
        clipIcon?.setBounds(0, 0, textView.lineHeight, textView.lineHeight) // scale the icon to the text
        textView.setCompoundDrawablesRelative(clipIcon, null, null, null)
        val inputType = editorInfo?.inputType ?: InputType.TYPE_NULL
        if (hasText) {
            if (TextUtils.isEmpty(content)) return null
            if (InputTypeUtils.isNumberInputType(inputType) && !content.isValidNumber()) return null
            val shortenedContent = content.take(200) // for display only
            KeyboardTypeface.applyToTextView(textView)
            textView.text = (if (isClipSensitive(inputType)) "*".repeat(shortenedContent.length) else shortenedContent)
        }
        val onClickListener = View.OnClickListener {
            dontShowCurrentSuggestion = true
            if (hasText) latinIME.onTextInput(content.toString())
            else latinIME.onEvent(Event.createSoftwareKeypressEvent(KeyCode.CLIPBOARD_PASTE, 0,
                Constants.NOT_A_COORDINATE, Constants.NOT_A_COORDINATE, false))
            AudioAndHapticFeedbackManager.getInstance().performHapticAndAudioFeedback(KeyCode.NOT_SPECIFIED, it, HapticEvent.KEY_PRESS)
            binding.root.isGone = true
        }
        textView.setOnClickListener(onClickListener)

        if (hasImage) {
            if (InputTypeUtils.isNumberInputType(inputType)) return null
            val imageView = binding.clipboardSuggestionImage
            imageView.isVisible = true
            try {
                imageView.setImageURI(clipItem.uri)
            } catch (e: Exception) {
                Log.w(TAG, "error setting clipboard image", e) // happens with SecurityException: Permission Denial
                return null
            }
            imageView.setOnClickListener(onClickListener)
        }

        val closeButton = binding.clipboardSuggestionClose
        closeButton.setImageDrawable(KeyboardIconsSet.instance.getIconDrawable(ToolbarKey.CLOSE_HISTORY.name.lowercase()))
        // don't, because this makes the button harder to hit (but the size is nice)
        // closeButton.layoutParams.width = textView.lineHeight // scale the icon to the text
        // closeButton.layoutParams.height = textView.lineHeight
        // just shrink the image a little, but don't change button size
        closeButton.scaleX = 0.8f
        closeButton.scaleY = 0.8f
        closeButton.setOnClickListener { removeClipboardSuggestion() }

        val colors = latinIME.mSettings.current.mColors
        textView.setTextColor(colors.get(ColorType.KEY_TEXT))
        clipIcon?.let { colors.setColor(it, ColorType.CLIPBOARD_SUGGESTION_ICON) }
        colors.setColor(closeButton, ColorType.REMOVE_SUGGESTION_ICON)
        colors.setBackground(binding.root, ColorType.CLIPBOARD_SUGGESTION_BACKGROUND)

        clipboardSuggestionView = binding.root
        return clipboardSuggestionView
    }

    private fun removeClipboardSuggestion() {
        dontShowCurrentSuggestion = true
        val csv = clipboardSuggestionView ?: return
        if (csv.parent != null && !csv.isGone) {
            // clipboard view is shown ->
            latinIME.setNeutralSuggestionStrip()
            latinIME.mHandler.postResumeSuggestions(false)
        }
        csv.isGone = true
    }

    companion object {
        private val TAG = "ClipboardHistoryManager"

        // avoid showing the current suggestion because it has been dismissed or pasted
        private var dontShowCurrentSuggestion: Boolean = false

        private const val CONFIRM_CLEAR_MILLIS = 5000L

        const val RECENT_TIME_MILLIS = 3 * 60 * 1000L // 3 minutes (for clipboard suggestions)

        /** a full storage must not close the keyboard: it says that nothing was saved, and gives false */
        private inline fun saving(context: Context, action: () -> Unit): Boolean = try {
            action()
            true
        } catch (e: SQLiteException) {
            Log.w(TAG, "could not change the clipboard history", e)
            Toast.makeText(context, R.string.writing_not_saved, Toast.LENGTH_LONG).show()
            false
        }

        /** adds all items of [clipData] as clips, the first one on top; gives the jobs that copy the files */
        @VisibleForTesting
        internal fun addItems(dao: ClipboardDao, clipData: ClipData, timestamp: Long, context: Context): List<Job> {
            val description = clipData.description ?: return emptyList()
            val hasText = description.hasMimeType("text/*")
            return (0 until clipData.itemCount).mapNotNull { i ->
                val item = clipData.getItemAt(i)
                val uri = item.uri
                // the description is about all items: with only one file it is that of the file
                val type = if (uri == null || !hasText && clipData.itemCount == 1) null
                    else runCatching { context.contentResolver.getType(uri) }.getOrNull()
                val isFile = uri != null && if (hasText) type?.startsWith("text/") == false else type?.startsWith("text/") != true
                val time = timestamp - i // so the order stays, and the first one has the time of the clip
                val content = if (isFile) item.text else item.coerceToText(context)
                if (!TextUtils.isEmpty(content)) saving(context) { dao.addClip(time, false, content.toString()) }
                val maxSize = maxFileSize(context)
                if (!isFile || !maySaveFromUri(uri, maxSize, context)) return@mapNotNull null
                dao.addClipUri(time, false, uri, if (type == null) description else ClipDescription(description.label, arrayOf(type)), context, maxSize)
            }
        }

        /** in bytes; the setting is megabytes per file, above 1000 means no limit. Files are never removed later. */
        private fun maxFileSize(context: Context): Long {
            val maxSize = context.prefs().getInt(Settings.PREF_CLIPBOARD_FILES_SIZE_LIMIT, Defaults.PREF_CLIPBOARD_FILES_SIZE_LIMIT)
            return if (maxSize > 1000) Long.MAX_VALUE else maxSize * 1_000_000L
        }

        /** false when the file is known to be too large; many apps don't tell the size, then it's looked at while copying */
        private fun maySaveFromUri(uri: Uri, maxSize: Long, context: Context): Boolean {
            val saveUriData = context.prefs().getBoolean(Settings.PREF_CLIPBOARD_USE_FILES, Defaults.PREF_CLIPBOARD_USE_FILES)
            if (!saveUriData) return false
            try {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null).use {
                    if (it?.moveToFirst() != true) return true
                    val column = it.getColumnIndex(OpenableColumns.SIZE)
                    return column < 0 || it.getLong(column) <= maxSize
                }
            } catch (e: Exception) {
                Log.w(TAG, "error checking clip size", e) // happens with SecurityException: Permission Denial, copying fails too then
                return true
            }
        }
    }
}
