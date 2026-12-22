// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.screens

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.getActivity
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.latin.writing.WritingLock
import helium314.keyboard.latin.writing.WritingPrivacy
import helium314.keyboard.settings.SearchSettingsScreen
import helium314.keyboard.settings.dialogs.ConfirmationDialog
import helium314.keyboard.settings.dialogs.TextInputDialog
import helium314.keyboard.settings.preferences.Preference
import helium314.keyboard.settings.preferences.PreferenceCategory
import helium314.keyboard.settings.preferences.SliderPreference
import helium314.keyboard.settings.preferences.SwitchPreference
import kotlinx.coroutines.delay

/** the writing settings while the writing tools are locked: only the PIN, nothing of the cards or lists */
@Composable
fun WritingPinScreen(onClickBack: () -> Unit, onUnlocked: () -> Unit) {
    val ctx = LocalContext.current
    var pin by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    val wrong = stringResource(R.string.writing_lock_wrong_pin)
    val focus = remember { FocusRequester() }
    var wait by remember { mutableIntStateOf(WritingLock.waitSeconds(ctx.prefs())) }
    var forgot by remember { mutableStateOf(false) }
    LaunchedEffect(wait) {
        if (wait > 0) {
            delay(1000)
            wait = WritingLock.waitSeconds(ctx.prefs())
        }
    }
    fun check() {
        if (!WritingLock.validPin(pin)) return // not finished, no try
        val result = WritingLock.unlock(ctx.prefs(), pin)
        pin = ""
        when (result) {
            WritingLock.Result.Ok -> onUnlocked()
            WritingLock.Result.Wrong -> message = wrong
            is WritingLock.Result.Wait -> { message = null; wait = result.seconds }
        }
    }
    SearchSettingsScreen(onClickBack = onClickBack, title = stringResource(R.string.writing_tools), settings = emptyList()) {
        Column(Modifier.padding(16.dp)) {
            Text("🔒 " + (if (wait > 0) stringResource(R.string.writing_lock_wait, wait)
                else message ?: stringResource(R.string.writing_lock_enter_pin)), style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = pin,
                onValueChange = { new -> pin = new.filter { it.isDigit() }.take(WritingLock.MAX_DIGITS) },
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp).focusRequester(focus),
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { check() }),
            )
            Button(onClick = { check() }, enabled = wait == 0 && WritingLock.validPin(pin)) { Text(stringResource(android.R.string.ok)) }
            TextButton(onClick = { forgot = true }) { Text(stringResource(R.string.writing_lock_forgot)) }
        }
    }
    if (forgot)
        ConfirmationDialog(
            onDismissRequest = { forgot = false },
            onConfirmed = { WritingLock.reset(ctx); onUnlocked() },
            title = { Text(stringResource(R.string.writing_lock_forgot)) },
            content = { Text(stringResource(R.string.writing_lock_forgot_info)) },
            confirmButtonText = stringResource(R.string.writing_lock_forgot_delete),
        )
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

/** asks for the PIN before something it protects, [onRight] is only called with the right one */
@Composable
fun WritingPinDialog(onDismissRequest: () -> Unit, onRight: () -> Unit) {
    val ctx = LocalContext.current
    TextInputDialog(
        onDismissRequest = onDismissRequest,
        onConfirmed = {
            when (val result = WritingLock.unlock(ctx.prefs(), it.trim())) {
                WritingLock.Result.Ok -> onRight()
                WritingLock.Result.Wrong -> Toast.makeText(ctx, R.string.writing_lock_wrong_pin, Toast.LENGTH_SHORT).show()
                is WritingLock.Result.Wait ->
                    Toast.makeText(ctx, ctx.getString(R.string.writing_lock_wait, result.seconds), Toast.LENGTH_SHORT).show()
            }
        },
        title = { Text("🔒 " + stringResource(R.string.writing_lock_enter_pin)) },
        keyboardType = KeyboardType.NumberPassword,
        checkTextValid = { WritingLock.validPin(it.trim()) },
    )
}

/** the PIN, the lock time and panic, in the writing settings; [onLock] when it was locked now */
@Composable
fun WritingPrivacySection(onLock: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = ctx.prefs()
    var changed by remember { mutableIntStateOf(0) }
    val hasPin = remember(changed) { WritingLock.hasPin(prefs) }
    var setPin by remember { mutableStateOf(false) }
    var removePin by remember { mutableStateOf(false) }
    // the new PIN, typed once
    var repeatPin by remember { mutableStateOf<String?>(null) }
    // what to do after the current PIN was entered
    var afterPin by remember { mutableStateOf<(() -> Unit)?>(null) }
    // the settings are in use, so the lock time starts again
    remember(changed) { WritingLock.touch(prefs) }
    // with the first PIN the page is hidden from the recent apps at once
    LaunchedEffect(changed) { ctx.getActivity()?.let { WritingPrivacy.hideContent(it) } }

    PreferenceCategory(stringResource(R.string.writing_settings_privacy))
    Text(
        stringResource(R.string.writing_settings_privacy_info),
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
    )
    Preference(
        name = stringResource(if (hasPin) R.string.writing_settings_pin_change else R.string.writing_settings_pin_set),
        description = if (hasPin) stringResource(R.string.writing_settings_pin_on) else stringResource(R.string.writing_settings_pin_off),
        onClick = { if (hasPin) afterPin = { setPin = true } else setPin = true },
    )
    if (hasPin) {
        SliderPreference(
            name = stringResource(R.string.writing_settings_lock_after),
            key = WritingLock.PREF_LOCK_MINUTES,
            default = WritingLock.DEFAULT_LOCK_MINUTES,
            description = { stringResource(R.string.writing_settings_lock_after_value, it) },
            range = 1f..60f,
        )
        Preference(
            name = stringResource(R.string.writing_settings_lock_now),
            onClick = { WritingLock.lock(prefs); onLock() },
        )
        Preference(
            name = stringResource(R.string.writing_settings_pin_remove),
            onClick = { afterPin = { removePin = true } },
        )
    }
    SwitchPreference(
        name = stringResource(R.string.writing_settings_panic),
        description = stringResource(R.string.writing_settings_panic_info),
        key = WritingLock.PREF_PANIC,
        default = false,
        onCheckedChange = { on ->
            if (on) {
                // the user is in the settings to change this, without a PIN they stay open
                WritingLock.panic(prefs, hide = WritingLock.hasPin(prefs))
                if (WritingLock.isLocked(prefs)) onLock()
            } else WritingLock.endPanic(prefs)
        },
    )
    afterPin?.let { action ->
        WritingPinDialog(onDismissRequest = { afterPin = null }, onRight = action)
    }
    if (setPin)
        TextInputDialog(
            onDismissRequest = { setPin = false },
            onConfirmed = { repeatPin = it.trim() },
            title = { Text(stringResource(R.string.writing_settings_pin_new, WritingLock.MIN_DIGITS, WritingLock.MAX_DIGITS)) },
            description = { Text(stringResource(R.string.writing_settings_pin_warning)) },
            keyboardType = KeyboardType.NumberPassword,
            checkTextValid = { WritingLock.validPin(it.trim()) },
        )
    repeatPin?.let { first ->
        TextInputDialog(
            onDismissRequest = { repeatPin = null },
            onConfirmed = {
                if (it.trim() == first) { WritingLock.setPin(prefs, first); changed++ }
                else Toast.makeText(ctx, R.string.writing_settings_pin_different, Toast.LENGTH_LONG).show()
            },
            title = { Text(stringResource(R.string.writing_settings_pin_repeat)) },
            keyboardType = KeyboardType.NumberPassword,
            checkTextValid = { WritingLock.validPin(it.trim()) },
        )
    }
    if (removePin)
        ConfirmationDialog(
            onDismissRequest = { removePin = false },
            onConfirmed = { WritingLock.removePin(prefs); changed++ },
            content = { Text(stringResource(R.string.writing_settings_pin_remove_confirm)) },
        )
}
