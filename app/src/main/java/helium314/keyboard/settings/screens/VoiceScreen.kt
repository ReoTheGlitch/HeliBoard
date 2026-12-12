// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.screens

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.compose.LifecycleResumeEffect
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.latin.R
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.NextScreenIcon
import helium314.keyboard.latin.utils.Theme
import helium314.keyboard.latin.utils.getActivity
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.latin.utils.previewDark
import helium314.keyboard.latin.voice.VoiceDownloads
import helium314.keyboard.latin.voice.VoiceModel
import helium314.keyboard.latin.voice.VoiceModelStore
import helium314.keyboard.latin.voice.VoiceSettings
import helium314.keyboard.settings.SearchSettingsScreen
import helium314.keyboard.settings.Setting
import helium314.keyboard.settings.SettingsActivity
import helium314.keyboard.settings.SettingsDestination
import helium314.keyboard.settings.SettingsWithoutKey
import helium314.keyboard.settings.dialogs.ConfirmationDialog
import helium314.keyboard.settings.initPreview
import helium314.keyboard.settings.preferences.ListPreference
import helium314.keyboard.settings.preferences.Preference
import helium314.keyboard.settings.preferences.PreferenceCategory
import helium314.keyboard.settings.preferences.SwitchPreference

/** built-in voice typing with whisper: mode, language, chat words, and the models to download and delete */
@Composable
fun VoiceScreen(
    onClickBack: () -> Unit,
) {
    val ctx = LocalContext.current
    val prefs = ctx.prefs()
    val b = (ctx.getActivity() as? SettingsActivity)?.prefChanged?.collectAsState()
    if ((b?.value ?: 0) < 0)
        Log.v("irrelevant", "stupid way to trigger recomposition on preference change")
    val store = remember { VoiceModelStore.forContext(ctx) }
    var version by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        version++
        onPauseOrDispose { }
    }
    val downloads by VoiceDownloads.states.collectAsState()
    val installed = remember(version, downloads) { store.installed().toSet() }
    val chosen = remember(version, downloads, b?.value) { VoiceSettings.model(prefs) }
    var askDownload by remember { mutableStateOf<VoiceModel?>(null) }
    var askDelete by remember { mutableStateOf<VoiceModel?>(null) }
    val settings = createVoiceSettings(ctx).associateBy { it.key }

    SearchSettingsScreen(
        onClickBack = onClickBack,
        title = stringResource(R.string.voice_typing),
        settings = emptyList(),
    ) {
        Scaffold(contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)) { innerPadding ->
            Column(Modifier.verticalScroll(rememberScrollState()).then(Modifier.padding(innerPadding))) {
                Text(
                    stringResource(R.string.voice_info),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
                settings[Settings.PREF_VOICE_MODE]?.Preference()
                settings[Settings.PREF_VOICE_LANGUAGE]?.Preference()
                settings[Settings.PREF_VOICE_CHAT_WORDS]?.Preference()

                PreferenceCategory(stringResource(R.string.voice_models))
                Text(
                    stringResource(R.string.voice_models_info),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
                VoiceModel.entries.forEach { model ->
                    val name = modelName(ctx, model)
                    val state = downloads[model]
                    val size = VoiceModel.formatSize(model.size)
                    val partial = if (state == null) store.partialSize(model) else state.done
                    val description = when {
                        state?.running == true -> stringResource(R.string.voice_model_downloading, state.percent, size)
                        model in installed && model == chosen -> stringResource(R.string.voice_model_in_use, size)
                        model in installed -> stringResource(R.string.voice_model_downloaded, size)
                        partial > 0 -> stringResource(R.string.voice_model_paused, size, (partial * 100 / model.size).toInt())
                        else -> stringResource(R.string.voice_model_not_downloaded, size)
                    } + (state?.error?.let { "\n" + stringResource(R.string.voice_model_download_failed, it) } ?: "")
                    Preference(
                        name = (if (model == chosen && model in installed) "✓ " else "") + name,
                        description = description,
                        onClick = {
                            when {
                                state?.running == true -> VoiceDownloads.stop(model)
                                model in installed -> {
                                    prefs.edit { putString(Settings.PREF_VOICE_MODEL, model.name) }
                                    version++
                                }
                                else -> askDownload = model
                            }
                        },
                    ) {
                        if (model in installed || partial > 0 && state?.running != true)
                            TextButton(onClick = { askDelete = model }) { Text(stringResource(R.string.voice_model_delete)) }
                    }
                }
            }
        }
    }
    askDownload?.let { model ->
        ConfirmationDialog(
            onDismissRequest = { askDownload = null },
            onConfirmed = {
                VoiceDownloads.start(store, model) { done ->
                    // used at once when the chosen one is not there
                    if (!store.isInstalled(VoiceSettings.model(prefs)))
                        prefs.edit { putString(Settings.PREF_VOICE_MODEL, done.name) }
                }
            },
            content = { Text(stringResource(R.string.voice_model_download_question, modelName(ctx, model), VoiceModel.formatSize(model.size))) },
            confirmButtonText = stringResource(R.string.voice_model_download),
        )
    }
    askDelete?.let { model ->
        ConfirmationDialog(
            onDismissRequest = { askDelete = null },
            onConfirmed = {
                VoiceDownloads.stop(model)
                store.delete(model)
                VoiceDownloads.forget(model)
                version++
            },
            content = { Text(stringResource(R.string.voice_model_delete_question, modelName(ctx, model), VoiceModel.formatSize(model.size))) },
            confirmButtonText = stringResource(R.string.voice_model_delete),
        )
    }
}

fun modelName(context: Context, model: VoiceModel) = context.getString(when (model) {
    VoiceModel.TINY -> R.string.voice_model_tiny
    VoiceModel.BASE_Q5 -> R.string.voice_model_base_q5
    VoiceModel.BASE -> R.string.voice_model_base
    VoiceModel.SMALL_Q5 -> R.string.voice_model_small_q5
    VoiceModel.SMALL -> R.string.voice_model_small
    VoiceModel.TURBO_Q5 -> R.string.voice_model_turbo_q5
})

private fun reloadKeyboard() = KeyboardSwitcher.getInstance().setThemeNeedsReload()

fun createVoiceSettings(context: Context) = listOf(
    Setting(context, Settings.PREF_VOICE_MODE, R.string.voice_mode) { setting ->
        val ctx = LocalContext.current
        ListPreference(
            setting,
            listOf(ctx.getString(R.string.voice_mode_built_in) to VoiceSettings.Mode.BUILT_IN.name,
                ctx.getString(R.string.voice_mode_other) to VoiceSettings.Mode.OTHER.name),
            Defaults.PREF_VOICE_MODE
        ) { reloadKeyboard() }
    },
    Setting(context, Settings.PREF_VOICE_LANGUAGE, R.string.voice_language) { setting ->
        val ctx = LocalContext.current
        ListPreference(
            setting,
            listOf(ctx.getString(R.string.voice_language_auto) to VoiceSettings.Language.AUTO.name,
                ctx.getString(R.string.voice_language_english) to VoiceSettings.Language.ENGLISH.name,
                ctx.getString(R.string.voice_language_arabic) to VoiceSettings.Language.ARABIC.name),
            Defaults.PREF_VOICE_LANGUAGE
        )
    },
    Setting(context, Settings.PREF_VOICE_CHAT_WORDS, R.string.voice_chat_words, R.string.voice_chat_words_summary) {
        SwitchPreference(it, Defaults.PREF_VOICE_CHAT_WORDS)
    },
)

/** the entry on the toolbar page, next to the toolbar keys with the voice key */
fun voiceTypingEntry(context: Context) = Setting(context, SettingsWithoutKey.VOICE_TYPING, R.string.voice_typing) { setting ->
    val ctx = LocalContext.current
    Preference(
        name = setting.title,
        description = if (VoiceSettings.isBuiltIn(ctx.prefs())) stringResource(R.string.voice_mode_summary_built_in)
            else stringResource(R.string.voice_mode_other),
        onClick = { SettingsDestination.navigateTo(SettingsDestination.Voice) },
    ) { NextScreenIcon() }
}

@Preview
@Composable
private fun Preview() {
    initPreview(LocalContext.current)
    Theme(previewDark) {
        Surface {
            VoiceScreen { }
        }
    }
}
