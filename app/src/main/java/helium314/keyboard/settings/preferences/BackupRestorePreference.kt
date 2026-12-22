// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.preferences

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.result.ActivityResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import helium314.keyboard.dictionarypack.DictionaryPackConstants
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.emoji.SupportedEmojis
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.FileUtils
import helium314.keyboard.latin.database.Database
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.DeviceProtectedUtils
import helium314.keyboard.latin.utils.ExecutorUtils
import helium314.keyboard.latin.utils.LayoutUtilsCustom
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.SubtypeSettings
import helium314.keyboard.latin.utils.getActivity
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.latin.utils.protectedPrefs
import helium314.keyboard.latin.writing.WritingLock
import helium314.keyboard.settings.Setting
import helium314.keyboard.settings.SettingsActivity
import helium314.keyboard.settings.dialogs.ConfirmationDialog
import helium314.keyboard.settings.dialogs.InfoDialog
import helium314.keyboard.settings.filePicker
import helium314.keyboard.settings.screens.WritingPinDialog
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import androidx.core.content.edit
import androidx.core.database.sqlite.transaction
import helium314.keyboard.latin.checkVersionUpgrade
import helium314.keyboard.latin.transferOldPinnedClips
import helium314.keyboard.latin.utils.IntentUtils

@Composable
fun BackupRestorePreference(setting: Setting) {
    var showDialog by rememberSaveable { mutableStateOf(false) }
    val ctx = LocalContext.current
    var error: String? by rememberSaveable { mutableStateOf(null) }
    val backupLauncher = backupLauncher { error = it }
    val restoreLauncher = restoreLauncher { error = it }
    // the backup has the private data of the writing tools as it is
    var askPin by rememberSaveable { mutableStateOf(false) }
    Preference(name = setting.title, onClick = { if (WritingLock.isLocked(ctx.prefs())) askPin = true else showDialog = true })
    if (askPin)
        WritingPinDialog(onDismissRequest = { askPin = false }, onRight = { showDialog = true })
    if (showDialog) {
        ConfirmationDialog(
            onDismissRequest = { showDialog = false },
            title = { Text(stringResource(R.string.backup_restore_title)) },
            content = { Text(stringResource(R.string.backup_restore_message)) },
            confirmButtonText = stringResource(R.string.button_backup),
            neutralButtonText = stringResource(R.string.button_restore),
            onNeutral = {
                showDialog = false
                val intent = IntentUtils.getResolvableTypeIntent(ctx, "application/zip")
                    .setAction(Intent.ACTION_OPEN_DOCUMENT)
                restoreLauncher.launch(intent)
            },
            onConfirmed = {
                val currentDate = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Calendar.getInstance().time)
                val intent = IntentUtils.getResolvableTypeIntent(ctx, "application/zip")
                    .setAction(Intent.ACTION_CREATE_DOCUMENT)
                    .putExtra(
                        Intent.EXTRA_TITLE,
                        ctx.getString(R.string.english_ime_name)
                            .replace(" ", "_") + "_backup_$currentDate.zip"
                    )
                backupLauncher.launch(intent)
            }
        )
    }
    if (error != null) {
        InfoDialog(
            if (error!!.startsWith("b"))
                stringResource(R.string.backup_error, error!!.drop(1))
            else stringResource(R.string.restore_error, error!!.drop(1))
        ) { error = null }
    }
}

@Composable
private fun backupLauncher(onError: (String) -> Unit): ManagedActivityResultLauncher<Intent, ActivityResult> {
    val ctx = LocalContext.current
    return filePicker { uri ->
        // writing can take long, and the main thread must not wait for it
        val progress = AlertDialog.Builder(ctx).setMessage(R.string.backup_in_progress).setCancelable(false).show()
        ExecutorUtils.getBackgroundExecutor(ExecutorUtils.KEYBOARD).execute {
            val error = try {
                synchronized(restoreLock) { writeBackup(ctx, uri) }
                null
            } catch (t: Throwable) {
                Log.w("AdvancedScreen", "error during backup", t)
                t
            }
            Handler(Looper.getMainLooper()).post {
                runCatching { progress.dismiss() } // the settings may be closed already
                if (error != null) onError("b" + (error.message ?: error.javaClass.simpleName))
            }
        }
    }
}

/** writes everything to the zip file [uri], throws if it could not be written */
internal fun writeBackup(ctx: Context, uri: Uri) {
    // zip all files matching the backup patterns
    // essentially this is the typed words information, and user-added dictionaries
    // "t": an older, larger file is replaced completely, "w" alone leaves its end behind the new one since Android 10
    val outputStream = ctx.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("can't write to the file")
    ZipOutputStream(outputStream).use { zipStream ->
        fun addFiles(dir: File, prefix: String) = dir.walk().forEach { file ->
            val path = file.relativeTo(dir).path
            if (!file.isFile || backupFilePatterns.none { path.matches(it) }) return@forEach
            val stream = try {
                file.inputStream()
            } catch (e: FileNotFoundException) {
                if (file.exists()) throw e
                return@forEach // the keyboard is in use, it was removed just now
            }
            stream.buffered().use {
                zipStream.putNextEntry(ZipEntry(prefix + path))
                it.copyTo(zipStream)
            }
            zipStream.closeEntry()
        }
        ctx.filesDir?.let { addFiles(it, "") }
        addFiles(DeviceProtectedUtils.getFilesDir(ctx), "unprotected${File.separator}")
        val dbFile = ctx.getDatabasePath(Database.NAME)
        if (dbFile.exists()) {
            zipStream.putNextEntry(ZipEntry(Database.NAME))
            // some phones keep the newest changes in a file next to it, they are moved into the database first
            Database.getInstance(ctx).writableDatabase.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }
            // in a transaction, so nothing is written to the file while it's copied
            val copy = File(ctx.cacheDir, "backup.db")
            try {
                Database.getInstance(ctx).writableDatabase.transaction { dbFile.copyTo(copy, overwrite = true) }
                copy.inputStream().use { it.copyTo(zipStream) }
            } finally {
                copy.delete()
            }
            zipStream.closeEntry()
        }
        zipStream.putNextEntry(ZipEntry(PREFS_FILE_NAME))
        settingsToJsonStream(ctx.prefs().all, zipStream)
        zipStream.closeEntry()
        zipStream.putNextEntry(ZipEntry(PROTECTED_PREFS_FILE_NAME))
        settingsToJsonStream(ctx.protectedPrefs().all, zipStream)
        zipStream.closeEntry()
    }
}

@Composable
private fun restoreLauncher(onError: (String) -> Unit): ManagedActivityResultLauncher<Intent, ActivityResult> {
    val ctx = LocalContext.current
    return filePicker { uri ->
        // unpacking can take long, and the main thread must not wait for it
        val progress = AlertDialog.Builder(ctx).setMessage(R.string.restore_in_progress).setCancelable(false).show()
        ExecutorUtils.getBackgroundExecutor(ExecutorUtils.KEYBOARD).execute {
            try {
                synchronized(restoreLock) { restoreBackup(ctx, uri) }
                Handler(Looper.getMainLooper()).post { Toast.makeText(ctx, R.string.backup_restored, Toast.LENGTH_LONG).show() }
            } catch (t: Throwable) {
                Log.w("AdvancedScreen", "error during restore", t)
                Handler(Looper.getMainLooper()).post { onError("r" + (t.message ?: t.javaClass.simpleName)) }
            } finally {
                Handler(Looper.getMainLooper()).post {
                    runCatching { progress.dismiss() } // the settings may be closed already
                    checkVersionUpgrade(ctx)
                    transferOldPinnedClips(ctx)
                    Settings.getInstance().startListener()
                    SubtypeSettings.reloadEnabledSubtypes(ctx)
                    val newDictBroadcast = Intent(DictionaryPackConstants.NEW_DICTIONARY_INTENT_ACTION)
                    ctx.getActivity()?.sendBroadcast(newDictBroadcast)
                    LayoutUtilsCustom.onLayoutFileChanged()
                    LayoutUtilsCustom.removeMissingLayouts(ctx)
                    (ctx.getActivity() as? SettingsActivity)?.prefChanged()
                    SupportedEmojis.load(ctx)
                    KeyboardSwitcher.getInstance().setThemeNeedsReload()
                }
            }
        }
    }
}

/** on a background thread; throws if it did not work, then everything is as before */
internal fun restoreBackup(ctx: Context, uri: Uri) {
    recoverInterruptedRestore(ctx) // when it did not work at the start of the app
    val filesDir = ctx.filesDir!!
    val protectedFilesDir = DeviceProtectedUtils.getFilesDir(ctx)
    // it still did not work, what is there must not be replaced
    if (asideDir(filesDir).exists() || asideDir(protectedFilesDir).exists()) throw IOException("files of an interrupted restore")
    val unpacked = unpackedDir(filesDir)
    val protectedUnpacked = unpackedDir(protectedFilesDir)
    val restoredDb = ctx.getDatabasePath(Database.NAME + "_restored")
    val writingChanges = WritingChanges(ctx)
    try {
        // everything is unpacked first, the current files and settings stay in use
        var prefLines: List<String>? = null
        var protectedPrefLines: List<String>? = null
        var anyMatch = false
        ctx.contentResolver.openInputStream(uri)?.use { inputStream ->
            ZipInputStream(inputStream).use { zip ->
                var entry: ZipEntry? = zip.nextEntry
                while (entry != null) {
                    if (entry.name.startsWith("unprotected${File.separator}")) {
                        val adjustedName = entry.name.substringAfter("unprotected${File.separator}")
                        if (backupFilePatterns.any { adjustedName.matches(it) }) {
                            if (!restoreEntryToDir(zip, protectedUnpacked, adjustedName)) {
                                Log.w("AdvancedScreen", "skipping unsafe backup entry $adjustedName")
                            }
                        }
                        anyMatch = true
                    } else if (backupFilePatterns.any { entry.name.matches(it) }) {
                        if (!restoreEntryToDir(zip, unpacked, entry.name)) {
                            Log.w("AdvancedScreen", "skipping unsafe backup entry ${entry.name}")
                        }
                        anyMatch = true
                    } else if (entry.name == Database.NAME) {
                        anyMatch = true
                        FileUtils.copyStreamToNewFile(zip, restoredDb)
                    } else if (entry.name == PREFS_FILE_NAME) {
                        prefLines = String(zip.readBytes()).split("\n")
                        anyMatch = true
                    } else if (entry.name == PROTECTED_PREFS_FILE_NAME) {
                        protectedPrefLines = String(zip.readBytes()).split("\n")
                        anyMatch = true
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
        }
        if (!anyMatch)
            throw Exception("nothing to restore in the given file")

        // files that are not in the backup are kept: the files of clips that were here before (the history is merged
        // with the backup), writing tools, sticker packs and saved GIFs, dictionaries added after the backup was made
        val files = RestoredFiles(unpacked, filesDir, asideDir(filesDir))
        val protectedFiles = RestoredFiles(protectedUnpacked, protectedFilesDir, asideDir(protectedFilesDir))
        val prefs = ctx.prefs()
        val protectedPrefs = ctx.protectedPrefs()
        // not earlier, the PIN or panic may have been used while unpacking
        val oldPrefs = prefs.all.toMap()
        val oldProtectedPrefs = protectedPrefs.all.toMap()
        Settings.getInstance().stopListener()
        try {
            files.place { !isWritingFile(it) }
            protectedFiles.place()
            onMainThread { writingChanges.place(files) }
            LayoutUtilsCustom.onLayoutFileChanged()
            prefLines?.let {
                prefs.edit { clear() }
                if (!readJsonLinesToSettings(it, prefs)) throw IOException("can't read the settings")
                WritingLock.keepAfterRestore(oldPrefs, prefs)
            }
            protectedPrefLines?.let {
                protectedPrefs.edit { clear() }
                if (!readJsonLinesToSettings(it, protectedPrefs)) throw IOException("can't read the settings")
            }
            // a retention time from the backup must not remove the restored clips, back to the default (no limit)
            prefs.edit { remove(Settings.PREF_CLIPBOARD_HISTORY_RETENTION_TIME) }
            Database.copyFromDb(restoredDb, ctx) // last, it undoes only its own changes when it fails
        } catch (t: Throwable) {
            files.undo()
            protectedFiles.undo()
            replaceAll(prefs, oldPrefs)
            replaceAll(protectedPrefs, oldProtectedPrefs)
            throw t
        }
        asideDir(filesDir).deleteRecursively()
        asideDir(protectedFilesDir).deleteRecursively()
    } finally {
        unpacked.deleteRecursively()
        protectedUnpacked.deleteRecursively()
        restoredDb.delete()
    }
}

/** runs [action] on the main thread and waits for it */
private fun onMainThread(action: () -> Unit) {
    if (Looper.myLooper() == Looper.getMainLooper()) return action()
    val task = FutureTask(action)
    Handler(Looper.getMainLooper()).post(task)
    try {
        task.get()
    } catch (e: ExecutionException) {
        throw e.cause ?: e
    }
}

private fun replaceAll(prefs: SharedPreferences, values: Map<String, Any?>) = prefs.edit {
    clear()
    values.forEach { (key, value) ->
        when (value) {
            is String -> putString(key, value)
            is Int -> putInt(key, value)
            is Long -> putLong(key, value)
            is Float -> putFloat(key, value)
            is Boolean -> putBoolean(key, value)
            is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet())
        }
    }
}

@Suppress("UNCHECKED_CAST") // it is checked... but whatever (except string set, because can't check for that))
private fun settingsToJsonStream(settings: Map<String?, Any?>, out: OutputStream) {
    val booleans = settings.filter { it.key is String && it.value is Boolean } as Map<String, Boolean>
    val ints = settings.filter { it.key is String && it.value is Int } as Map<String, Int>
    val longs = settings.filter { it.key is String && it.value is Long } as Map<String, Long>
    val floats = settings.filter { it.key is String && it.value is Float } as Map<String, Float>
    val strings = settings.filter { it.key is String && it.value is String } as Map<String, String>
    val stringSets = settings.filter { it.key is String && it.value is Set<*> } as Map<String, Set<String>>
    // now write
    out.write("boolean settings\n".toByteArray())
    out.write(Json.encodeToString(booleans).toByteArray())
    out.write("\nint settings\n".toByteArray())
    out.write(Json.encodeToString(ints).toByteArray())
    out.write("\nlong settings\n".toByteArray())
    out.write(Json.encodeToString(longs).toByteArray())
    out.write("\nfloat settings\n".toByteArray())
    out.write(Json.encodeToString(floats).toByteArray())
    out.write("\nstring settings\n".toByteArray())
    out.write(Json.encodeToString(strings).toByteArray())
    out.write("\nstring set settings\n".toByteArray())
    out.write(Json.encodeToString(stringSets).toByteArray())
}

private fun readJsonLinesToSettings(list: List<String>, prefs: SharedPreferences): Boolean {
    val i = list.iterator()
    val e = prefs.edit()
    try {
        while (i.hasNext()) {
            when (i.next()) {
                "boolean settings" -> Json.decodeFromString<Map<String, Boolean>>(i.next()).forEach { e.putBoolean(it.key, it.value) }
                "int settings" -> Json.decodeFromString<Map<String, Int>>(i.next()).forEach { e.putInt(it.key, it.value) }
                "long settings" -> Json.decodeFromString<Map<String, Long>>(i.next()).forEach { e.putLong(it.key, it.value) }
                "float settings" -> Json.decodeFromString<Map<String, Float>>(i.next()).forEach { e.putFloat(it.key, it.value) }
                "string settings" -> Json.decodeFromString<Map<String, String>>(i.next()).forEach { e.putString(it.key, it.value) }
                "string set settings" -> Json.decodeFromString<Map<String, Set<String>>>(i.next()).forEach { e.putStringSet(it.key, it.value) }
            }
        }
        e.apply()
        return true
    } catch (e: Exception) {
        return false
    }
}

private fun restoreEntryToDir(zip: ZipInputStream, baseDir: File, entryName: String): Boolean {
    val file = File(baseDir, entryName)
    val canonicalBase = baseDir.canonicalFile
    val canonicalTarget = file.canonicalFile
    if (canonicalTarget.path != canonicalBase.path
        && !canonicalTarget.path.startsWith(canonicalBase.path + File.separator)
    ) return false
    FileUtils.copyStreamToNewFile(zip, file)
    return true
}

private const val PREFS_FILE_NAME = "preferences.json"
private const val PROTECTED_PREFS_FILE_NAME = "protected_preferences.json"

/** the files in the backup, paths relative to the files folder */
internal val backupFilePatterns by lazy { listOf(
    "blacklists${File.separator}.*\\.txt".toRegex(),
    "layouts${File.separator}.*${LayoutUtilsCustom.CUSTOM_LAYOUT_PREFIX}+\\..{0,4}".toRegex(), // can't expect a period at the end, as this would break restoring older backups
    "dicts${File.separator}.*${File.separator}.*user\\.dict".toRegex(),
    "UserHistoryDictionary.*${File.separator}UserHistoryDictionary.*\\.(body|header)".toRegex(),
    "custom_background_image.*".toRegex(),
    "custom_font".toRegex(),
    "custom_emoji_font".toRegex(),
    "clipboard/.*".toRegex(),
    "writing${File.separator}[^${File.separator}]+\\.(json|txt)".toRegex(), // cards, scenes, partners, drafts, sound lists
    "stickers${File.separator}[^${File.separator}]+".toRegex(), // saved GIFs and stickers
    "sticker_packs${File.separator}(?!.*\\.(part|old)${File.separator}).+".toRegex(),
) }
