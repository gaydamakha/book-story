/*
 * Reader Dict, based on Book's Story.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.ui.settings.reader.dictionary.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import ua.acclorite.book_story.R
import ua.acclorite.book_story.data.settings.model.Setting
import ua.acclorite.book_story.ui.common.helpers.LocalSettings

@Composable
fun AiApiKeyOption() {
    val settings = LocalSettings.current
    var visible by remember { mutableStateOf(false) }

    TextSettingField(
        setting = settings.aiApiKey,
        title = stringResource(R.string.ai_api_key_option),
        description = stringResource(R.string.ai_api_key_option_desc),
        secret = !visible,
        keyboardType = KeyboardType.Password,
        trailing = {
            IconButton(onClick = { visible = !visible }) {
                Icon(
                    if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                    contentDescription = null
                )
            }
        }
    )
}

@Composable
fun AiLanguageOption() {
    val settings = LocalSettings.current

    TextSettingField(
        setting = settings.aiTranslationLanguage,
        title = stringResource(R.string.ai_language_option),
        description = stringResource(R.string.ai_language_option_desc),
        secret = false,
        keyboardType = KeyboardType.Text
    )
}

@Composable
internal fun TextSettingField(
    setting: Setting<String, String>,
    title: String,
    description: String,
    secret: Boolean,
    keyboardType: KeyboardType,
    trailing: (@Composable () -> Unit)? = null
) {
    // Saved as the reader types; the value is read once so typing isn't interrupted.
    var text by remember { mutableStateOf(setting.lastValue) }

    Column(Modifier.padding(horizontal = 18.dp, vertical = 8.dp)) {
        OutlinedTextField(
            value = text,
            onValueChange = {
                text = it
                setting.update(it.trim())
            },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(title) },
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
            trailingIcon = trailing
        )
        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp)
        )
    }
}
