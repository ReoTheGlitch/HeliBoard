// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.screens

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.NextScreenIcon
import helium314.keyboard.latin.utils.Theme
import helium314.keyboard.latin.utils.getActivity
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.latin.utils.previewDark
import helium314.keyboard.latin.writing.BibleMaker
import helium314.keyboard.latin.writing.CardEditActivity
import helium314.keyboard.latin.writing.CardKind
import helium314.keyboard.latin.writing.Cards
import helium314.keyboard.latin.writing.CardsText
import helium314.keyboard.latin.writing.CharacterMaker
import helium314.keyboard.latin.writing.Names
import helium314.keyboard.latin.writing.WritingFileProvider
import helium314.keyboard.latin.writing.WritingFiles
import helium314.keyboard.latin.writing.BeatSuggestions
import helium314.keyboard.latin.writing.Drafts
import helium314.keyboard.latin.writing.Ledger
import helium314.keyboard.latin.writing.LimitWarning
import helium314.keyboard.latin.writing.LlmDownloader
import helium314.keyboard.latin.writing.LlmDownloads
import helium314.keyboard.latin.writing.LlmModel
import helium314.keyboard.latin.writing.LlmModels
import helium314.keyboard.latin.writing.LocalLlm
import helium314.keyboard.latin.writing.KinkAnswer
import helium314.keyboard.latin.writing.PartnerEditActivity
import helium314.keyboard.latin.writing.Partners
import helium314.keyboard.latin.writing.SceneEditActivity
import helium314.keyboard.latin.writing.Scenes
import helium314.keyboard.latin.writing.SpicyApps
import helium314.keyboard.latin.writing.StoryApps
import helium314.keyboard.latin.writing.WhereWereWe
import helium314.keyboard.latin.writing.SceneOfDay
import helium314.keyboard.latin.writing.WritingAi
import helium314.keyboard.latin.writing.WritingListEditActivity
import helium314.keyboard.latin.writing.WritingLock
import helium314.keyboard.latin.writing.WritingPrivacy
import helium314.keyboard.settings.SearchSettingsScreen
import helium314.keyboard.settings.SettingsDestination
import helium314.keyboard.settings.dialogs.ConfirmationDialog
import helium314.keyboard.settings.dialogs.InfoDialog
import helium314.keyboard.settings.dialogs.TextInputDialog
import helium314.keyboard.settings.filePicker
import helium314.keyboard.settings.layoutIntent
import helium314.keyboard.settings.initPreview
import helium314.keyboard.settings.preferences.Preference
import helium314.keyboard.settings.preferences.PreferenceCategory
import helium314.keyboard.settings.preferences.SliderPreference
import helium314.keyboard.settings.preferences.SwitchPreference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** everything of the writing tools in one place: cards, sound lists, scenes, spicy per app, drafts and the AI model */
@Composable
fun WritingScreen(
    onClickBack: () -> Unit,
) {
    val ctx = LocalContext.current
    val prefs = ctx.prefs()
    // locked writing tools: only the PIN is asked, see WritingLock
    var unlocked by remember { mutableStateOf(!WritingLock.isLocked(prefs)) }
    var version by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        // the lock time may be over, or it was locked from the keyboard
        if (WritingLock.isLocked(prefs)) unlocked = false else WritingLock.touch(prefs)
        ctx.getActivity()?.let { WritingPrivacy.hideContent(it) }
        // the editors are activities, so reload when coming back
        version++
        onPauseOrDispose { if (unlocked) WritingLock.usedUntilNow(prefs) }
    }
    DisposableEffect(Unit) {
        onDispose { ctx.getActivity()?.let { WritingPrivacy.showContent(it) } }
    }
    // panic on the keyboard while this is open: locked, or without a PIN this page closes
    val panics by WritingPrivacy.panics.collectAsState()
    val panicsBefore = remember { panics }
    LaunchedEffect(panics) {
        if (panics == panicsBefore) return@LaunchedEffect
        if (WritingLock.isLocked(prefs)) unlocked = false else if (WritingLock.isPanic(prefs)) onClickBack()
    }
    if (!unlocked) return WritingPinScreen(onClickBack) { unlocked = true; version++ }
    val cards = remember(version) { Cards.load(ctx).sortedWith(compareBy({ it.kind }, { !it.pinned }, { it.title.lowercase() })) }
    val scene = remember(version) { Scenes.load(ctx).scene }
    val spicyOff = remember(version) { prefs.getStringSet(SpicyApps.PREF, emptySet()).orEmpty().sortedBy { appLabel(ctx, it).lowercase() } }
    val draftCount = remember(version) { Drafts.load(ctx).size }
    var confirmDrafts by remember { mutableStateOf(false) }
    var editCurrency by remember { mutableStateOf(false) }
    var modelToDelete by remember { mutableStateOf<LlmModel?>(null) }
    var modelToDownload by remember { mutableStateOf<LlmModel?>(null) }
    val downloads by LlmDownloads.states.collectAsState()
    var allCards by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // cards from a text file, e.g. the AI template filled by an AI; always new cards
    val importCards = filePicker { uri ->
        scope.launch {
            // a long file takes a while to read
            val result = withContext(Dispatchers.IO) {
                val text = runCatching { ctx.contentResolver.openInputStream(uri)?.use { it.reader().readText() } }.getOrNull().orEmpty()
                CardsText.parse(text, CharacterMaker.fields(ctx), Cards.load(ctx), BibleMaker.fields(ctx))
            }
            if (!WritingFiles.saved { Cards.addAll(ctx, result.cards) }) return@launch
            Names.learn(ctx, result.cards.filter { it.kind == CardKind.CHARACTER }.map { it.title })
            Toast.makeText(ctx, if (result.cards.isEmpty() && result.skipped == 0) ctx.getString(R.string.writing_cards_import_nothing)
                else ctx.getString(R.string.writing_cards_imported, result.cards.size, result.skipped), Toast.LENGTH_LONG).show()
            version++
        }
    }

    SearchSettingsScreen(
        onClickBack = onClickBack,
        title = stringResource(R.string.writing_tools),
        settings = emptyList(),
    ) {
        Scaffold(contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)) { innerPadding ->
            Column(Modifier.verticalScroll(rememberScrollState()).then(Modifier.padding(innerPadding))) {
                Text(
                    stringResource(R.string.writing_settings_intro),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
                Preference(
                    name = stringResource(R.string.settings_screen_toolbar),
                    description = stringResource(R.string.writing_settings_toolbar),
                    onClick = { SettingsDestination.navigateTo(SettingsDestination.Toolbar) },
                ) { NextScreenIcon() }

                WritingPrivacySection(onLock = { unlocked = false })

                PreferenceCategory(stringResource(R.string.writing_tab_cards))
                listOf(CardKind.CHARACTER to R.string.writing_card_character, CardKind.BIBLE to R.string.writing_card_bible,
                    CardKind.SNIPPET to R.string.writing_card_snippet).forEach { (kind, label) ->
                    Preference(
                        name = "+ ${kind.icon} " + stringResource(label),
                        onClick = { ctx.startActivity(Intent(ctx, CardEditActivity::class.java).putExtra(CardEditActivity.EXTRA_KIND, kind.name)) },
                    )
                }
                Preference(
                    name = stringResource(R.string.writing_cards_ai_template),
                    description = stringResource(R.string.writing_cards_ai_template_info),
                    onClick = { WritingFileProvider.share(ctx, ctx.getString(R.string.writing_cards_ai_template_title), "cards-template.txt",
                        CardsText.template(ctx)) },
                )
                Preference(
                    name = stringResource(R.string.writing_cards_import),
                    description = stringResource(R.string.writing_cards_import_info),
                    onClick = { importCards.launch(layoutIntent) },
                )
                if (cards.isNotEmpty()) Preference(
                    name = stringResource(R.string.writing_cards_export_all),
                    description = stringResource(R.string.writing_cards_export_info),
                    onClick = { WritingFileProvider.share(ctx, ctx.getString(R.string.writing_cards_export_title, cards.size), "cards.txt",
                        CardsText.export(cards, cards, CharacterMaker.fields(ctx), BibleMaker.fields(ctx))) },
                )
                (if (allCards || cards.size <= CARDS_SHOWN + 2) cards else cards.take(CARDS_SHOWN)).forEach { card ->
                    Preference(
                        name = (if (card.pinned) "★ " else "") + "${card.kind.icon} ${card.title}",
                        description = listOfNotNull(card.tags.takeIf { it.isNotEmpty() }?.joinToString(", ") { "🏷 $it" },
                            card.trigger.takeIf { it.isNotBlank() },
                            card.text.lineSequence().firstOrNull()?.take(80)).joinToString(" · "),
                        onClick = { ctx.startActivity(Intent(ctx, CardEditActivity::class.java).putExtra(CardEditActivity.EXTRA_ID, card.id)) },
                    ) { NextScreenIcon() }
                }

                if (cards.size > CARDS_SHOWN + 2) Preference(
                    name = if (allCards) stringResource(R.string.writing_settings_cards_less) else stringResource(R.string.writing_settings_cards_all, cards.size),
                    onClick = { allCards = !allCards },
                )

                PartnersSection(version)

                PreferenceCategory(stringResource(R.string.writing_tab_sounds))
                Preference(
                    name = stringResource(R.string.writing_edit_lists),
                    description = stringResource(R.string.writing_settings_lists),
                    onClick = { ctx.startActivity(Intent(ctx, WritingListEditActivity::class.java)) },
                ) { NextScreenIcon() }
                Preference(
                    name = stringResource(R.string.writing_scenes),
                    description = scene?.let { s -> (listOf(s.name) + listOf(s.me).filter { it.isNotBlank() } + s.partners).joinToString(" · ") }
                        ?: stringResource(R.string.writing_settings_scenes),
                    onClick = { ctx.startActivity(Intent(ctx, SceneEditActivity::class.java)) },
                ) { NextScreenIcon() }

                PreferenceCategory(stringResource(R.string.writing_tab_story))
                Preference(
                    name = stringResource(R.string.writing_settings_currency),
                    description = remember(version) { Ledger.currency(ctx) } + " · " + stringResource(R.string.writing_settings_currency_info),
                    onClick = { editCurrency = true },
                )
                SwitchPreference(
                    name = stringResource(R.string.writing_settings_story_per_app),
                    description = stringResource(R.string.writing_settings_story_per_app_info),
                    key = StoryApps.PREF,
                    default = true,
                )
                SwitchPreference(
                    name = stringResource(R.string.writing_where),
                    description = stringResource(R.string.writing_where_info),
                    key = WhereWereWe.PREF,
                    default = true,
                )
                SwitchPreference(
                    name = stringResource(R.string.writing_day_scene),
                    description = stringResource(R.string.writing_day_scene_info),
                    key = SceneOfDay.PREF,
                    default = true,
                )

                PreferenceCategory(stringResource(R.string.writing_settings_spicy))
                Text(
                    stringResource(R.string.writing_settings_spicy_info),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
                if (spicyOff.isEmpty())
                    Text(
                        stringResource(R.string.writing_settings_spicy_everywhere),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                    )
                spicyOff.forEach { pkg ->
                    Preference(
                        name = appLabel(ctx, pkg),
                        description = stringResource(R.string.writing_settings_spicy_turn_on),
                        onClick = { SpicyApps.set(prefs, pkg, true); version++ },
                    )
                }

                SwitchPreference(
                    name = stringResource(R.string.writing_settings_beat_suggestions),
                    description = stringResource(R.string.writing_settings_beat_suggestions_info),
                    key = BeatSuggestions.PREF,
                    default = true,
                )

                SwitchPreference(
                    name = stringResource(R.string.writing_settings_limit_warning),
                    description = stringResource(R.string.writing_settings_limit_warning_info),
                    key = LimitWarning.PREF,
                    default = true,
                )

                PreferenceCategory(stringResource(R.string.writing_settings_drafts))
                SwitchPreference(
                    name = stringResource(R.string.writing_settings_keep_drafts),
                    description = stringResource(R.string.writing_settings_keep_drafts_info),
                    key = Drafts.PREF,
                    default = true,
                )
                if (draftCount > 0)
                    Preference(
                        name = stringResource(R.string.writing_settings_delete_drafts, draftCount),
                        onClick = { confirmDrafts = true },
                    )

                PreferenceCategory(stringResource(R.string.writing_settings_ai))
                Text(
                    stringResource(R.string.writing_settings_ai_info),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
                SwitchPreference(
                    name = stringResource(R.string.writing_settings_ai_on),
                    description = stringResource(R.string.writing_settings_ai_on_info),
                    key = LlmModels.PREF_ENABLED,
                    default = false,
                )
                val unsupported = remember { LocalLlm.isUnsupported }
                if (unsupported) Text(
                    stringResource(R.string.writing_ai_unsupported),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
                val dir = remember { LlmModels.dir(ctx) }
                val selected = remember(version, downloads) { LlmModels.selected(ctx, dir) }
                LlmModels.ALL.forEach { model ->
                    val downloaded = remember(version, downloads) { LlmModels.isDownloaded(dir, model) }
                    // still shown when it is there, to delete it
                    if (unsupported && !downloaded) return@forEach
                    val state = downloads[model.id]
                    val running = state != null && state.result == null
                    val info = stringResource(R.string.writing_settings_ai_model_info, fileSize(ctx, model.size),
                        fileSize(ctx, model.ramMb * 1_000_000L), model.licence)
                    val status = when {
                        running && state != null -> stringResource(R.string.writing_settings_ai_downloading,
                            (state.done * 100 / state.total.coerceAtLeast(1)).toInt(), fileSize(ctx, state.done))
                        downloaded && model == selected -> stringResource(R.string.writing_settings_ai_in_use)
                        downloaded -> stringResource(R.string.writing_settings_ai_tap_use)
                        state?.result == LlmDownloader.Result.FAILED -> stringResource(R.string.writing_settings_ai_failed)
                        state?.result == LlmDownloader.Result.BAD_FILE -> stringResource(R.string.writing_settings_ai_bad_file)
                        else -> stringResource(R.string.writing_settings_ai_tap_download)
                    }
                    Preference(
                        name = (if (downloaded && model == selected) "✓ " else "") + model.name,
                        description = "$info\n$status",
                        onClick = {
                            when {
                                running -> LlmDownloads.cancel(model)
                                downloaded -> { LlmModels.select(ctx, model); WritingAi.free() }
                                else -> modelToDownload = model
                            }
                            version++
                        },
                    ) {
                        if (downloaded) IconButton(onClick = { modelToDelete = model }) {
                            Icon(painterResource(R.drawable.ic_bin), stringResource(R.string.writing_card_delete))
                        }
                        else if (running) IconButton(onClick = { LlmDownloads.cancel(model) }) {
                            Icon(painterResource(R.drawable.ic_close), stringResource(R.string.writing_settings_ai_stop))
                        }
                    }
                }
                SliderPreference(
                    name = stringResource(R.string.writing_settings_ai_max),
                    key = LlmModels.PREF_MAX_TOKENS,
                    default = LlmModels.DEFAULT_MAX_TOKENS,
                    description = { stringResource(R.string.writing_settings_ai_max_value, it * 3 / 4) },
                    range = 32f..512f,
                    stepSize = 16,
                )
            }
        }
    }
    if (confirmDrafts)
        ConfirmationDialog(
            onDismissRequest = { confirmDrafts = false },
            onConfirmed = { Drafts.clear(ctx); version++ },
            content = { Text(stringResource(R.string.writing_settings_delete_drafts_confirm, draftCount)) },
            confirmButtonText = stringResource(R.string.writing_card_delete),
        )
    if (editCurrency)
        TextInputDialog(
            onDismissRequest = { editCurrency = false },
            onConfirmed = { prefs.edit().putString(Ledger.PREF_CURRENCY, it.trim()).apply(); version++ },
            title = { Text(stringResource(R.string.writing_settings_currency)) },
            initialText = Ledger.currency(ctx),
            checkTextValid = { it.isNotBlank() && it.trim().length <= 4 },
        )
    modelToDownload?.let { model ->
        val missing = remember(model) { LlmModels.missingSpace(LlmModels.dir(ctx), model) }
        val metered = remember(model) {
            (ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager)?.isActiveNetworkMetered == true
        }
        val text = if (missing > 0) stringResource(R.string.writing_settings_ai_no_space, fileSize(ctx, missing))
            else listOfNotNull(
                stringResource(R.string.writing_settings_ai_download_confirm, model.name, fileSize(ctx, model.size)),
                if (metered) stringResource(R.string.writing_settings_ai_metered) else null,
                if (LlmModels.needsMuchMemory(ctx, model)) stringResource(R.string.writing_settings_ai_much_memory,
                    fileSize(ctx, model.ramMb * 1_000_000L)) else null,
            ).joinToString("\n\n")
        if (missing > 0) InfoDialog(text) { modelToDownload = null }
        else ConfirmationDialog(
            onDismissRequest = { modelToDownload = null },
            onConfirmed = { LlmDownloads.start(ctx, model); version++ },
            content = { Text(text) },
            confirmButtonText = stringResource(R.string.writing_settings_ai_download),
        )
    }
    modelToDelete?.let { model ->
        ConfirmationDialog(
            onDismissRequest = { modelToDelete = null },
            onConfirmed = {
                WritingAi.free()
                LlmDownloads.forget(model)
                LlmModels.delete(LlmModels.dir(ctx), model)
                version++
            },
            content = { Text(stringResource(R.string.writing_settings_ai_delete_confirm, model.name, fileSize(ctx, model.size))) },
            confirmButtonText = stringResource(R.string.writing_card_delete),
        )
    }
}

/** the cards shown before "show all" */
private const val CARDS_SHOWN = 6

/** the partners, each opens her editor, and + Add */
@Composable
private fun PartnersSection(version: Int) {
    val ctx = LocalContext.current
    val partners = remember(version) { Partners.ordered(Partners.load(ctx), null) }
    PreferenceCategory(stringResource(R.string.writing_partners))
    Preference(
        name = stringResource(R.string.writing_partner_add),
        description = stringResource(R.string.writing_partner_settings_info),
        onClick = { ctx.startActivity(Intent(ctx, PartnerEditActivity::class.java)) },
    )
    partners.forEach { p ->
        Preference(
            name = p.name,
            description = listOfNotNull(
                stringResource(R.string.writing_partner_counts, p.count(KinkAnswer.YES), p.count(KinkAnswer.MAYBE), p.count(KinkAnswer.NO)),
                p.apps.takeIf { it.isNotEmpty() }?.joinToString(", ") { appLabel(ctx, it) },
            ).joinToString(" · "),
            onClick = { ctx.startActivity(Intent(ctx, PartnerEditActivity::class.java).putExtra(PartnerEditActivity.EXTRA_ID, p.id)) },
        ) { NextScreenIcon() }
    }
}

private fun fileSize(context: Context, bytes: Long): String = android.text.format.Formatter.formatShortFileSize(context, bytes)

private fun appLabel(context: Context, packageName: String): String = runCatching {
    val pm = context.packageManager
    pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
}.getOrDefault(packageName)

@Preview
@Composable
private fun Preview() {
    initPreview(LocalContext.current)
    Theme(previewDark) {
        Surface {
            WritingScreen { }
        }
    }
}
