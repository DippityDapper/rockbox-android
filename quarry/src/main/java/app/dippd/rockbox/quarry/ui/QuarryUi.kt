package app.dippd.rockbox.quarry.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dippd.rockbox.quarry.api.apiCall
import app.dippd.rockbox.sdk.ui.LoadState
import app.dippd.rockbox.sdk.ui.LoadViewModel
import app.dippd.rockbox.sdk.ui.LoadingBox
import app.dippd.rockbox.sdk.ui.rememberLoader

const val SIGN_IN_HINT = "Sign in to Quarry in Settings › Servers."
const val SIGN_IN_EXPIRED = "Quarry sign-in expired"
const val EXPIRED_HINT = "Quarry sign-in expired. Sign in again in Settings › Servers."
const val DOWNLOADS_OFF = "Downloads are off on the server."

@Composable
fun ErrorText(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodySmall,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

@Composable
fun QuarryErrorBox(message: String, modifier: Modifier = Modifier, onRetry: (() -> Unit)? = null) {
    Column(
        modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(message, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (onRetry != null) TextButton(onClick = onRetry) { Text("Try again") }
    }
}

@Composable
fun <T> rememberApiLoader(key: String, block: suspend () -> T): LoadViewModel<T> = rememberLoader(key) { apiCall { block() }.getOrThrow() }

@Composable
fun <T> ApiLoaded(loader: LoadViewModel<T>, content: @Composable (T) -> Unit) {
    val state by loader.state.collectAsStateWithLifecycle()
    when (val s = state) {
        LoadState.Loading -> LoadingBox()
        is LoadState.Error -> QuarryErrorBox(s.message, onRetry = { loader.reload() })
        is LoadState.Ready -> content(s.data)
    }
}

@Composable
fun SignInExpiredRow(onSignIn: () -> Unit) {
    ListItem(trailingContent = { TextButton(onClick = onSignIn) { Text("Sign in again", maxLines = 1) } }) {
        Text(SIGN_IN_EXPIRED, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun LoadNote(failed: Boolean, failedText: String = "Couldn't load your server's settings.", onRetry: () -> Unit) {
    if (!failed) {
        Note("Loading…")
        return
    }
    ListItem(trailingContent = { TextButton(onClick = onRetry) { Text("Try again", maxLines = 1) } }) {
        Text(failedText, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun Note(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}
