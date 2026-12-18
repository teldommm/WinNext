package com.winlite.ui.settings

import com.winlite.ui.uiStr
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.winlite.R
import com.winlite.storage.network.RemoteSources

@Composable
internal fun ArtworkSourcesEditor(model: SettingsModel, callbacks: SettingsCallbacks) {
    var apiKey by remember(model.steamGridApiKey) { mutableStateOf(model.steamGridApiKey) }
    var steamGridUrl by remember(model.steamGridUrl) { mutableStateOf(model.steamGridUrl) }
    var gamesSearch by remember(model.gamesDbSearchUrl) { mutableStateOf(model.gamesDbSearchUrl) }
    var gamesCdn by remember(model.gamesDbCdnUrl) { mutableStateOf(model.gamesDbCdnUrl) }
    val searchInvalid = !gamesSearch.contains(RemoteSources.QUERY_PLACEHOLDER)

    fun commit() {
        // An emptied field means "the default": show it as such, and store nothing for it.
        if (apiKey.isBlank()) apiKey = RemoteSources.DEFAULT_STEAMGRID_API_KEY
        if (steamGridUrl.isBlank()) steamGridUrl = RemoteSources.DEFAULT_STEAMGRID
        if (gamesSearch.isBlank()) gamesSearch = RemoteSources.DEFAULT_GAMESDB_SEARCH
        if (gamesCdn.isBlank()) gamesCdn = RemoteSources.DEFAULT_GAMESDB_CDN
        // A search address without the placeholder is not stored; the field keeps showing the error.
        val search = if (gamesSearch.contains(RemoteSources.QUERY_PLACEHOLDER)) gamesSearch else model.gamesDbSearchUrl
        if (apiKey.trim() == model.steamGridApiKey && steamGridUrl.trim() == model.steamGridUrl &&
            search.trim() == model.gamesDbSearchUrl && gamesCdn.trim() == model.gamesDbCdnUrl) return
        callbacks.onArtworkSourcesSaved(apiKey, steamGridUrl, search, gamesCdn)
    }
    val commitLatest = rememberUpdatedState { commit() }
    // Leaving the screen with a field still focused (back, another tab) must not drop the edit.
    DisposableEffect(Unit) { onDispose { commitLatest.value() } }

    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ArtworkField(uiStr(R.string.ui_steamgriddb_api_key), apiKey, { apiKey = it }, ImeAction.Next, ::commit)
        ArtworkField(uiStr(R.string.ui_steamgriddb_api_url), steamGridUrl, { steamGridUrl = it }, ImeAction.Next, ::commit)
        ArtworkField(
            uiStr(R.string.ui_thegamesdb_search_url), gamesSearch, { gamesSearch = it }, ImeAction.Next, ::commit,
            error = if (searchInvalid) uiStr(R.string.ui_must_contain, RemoteSources.QUERY_PLACEHOLDER) else null
        )
        ArtworkField(uiStr(R.string.ui_thegamesdb_images_url), gamesCdn, { gamesCdn = it }, ImeAction.Done, ::commit)
        Text(
            uiStr(R.string.ui_turn_the_switch_off_to_go_back_to_the_def),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

// One address / key field: [onCommit] runs when it loses focus after having had it (so not on the
// first composition). Done clears the focus, which is what commits.
@Composable
private fun ArtworkField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    imeAction: ImeAction,
    onCommit: () -> Unit,
    error: String? = null
) {
    var hadFocus by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        isError = error != null,
        label = { Text(label) },
        supportingText = if (error != null) ({ Text(error) }) else null,
        keyboardOptions = KeyboardOptions(imeAction = imeAction),
        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { state ->
                if (state.isFocused) {
                    hadFocus = true
                } else if (hadFocus) {
                    hadFocus = false
                    onCommit()
                }
            }
    )
}
