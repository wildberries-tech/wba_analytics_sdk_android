package ru.wildberries.pub.analytics.sdk.demo.splitter

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.wildberries.pub.analytics.sdk.demo.R
import ru.wildberries.pub.analytics.sdk.demo.core.ui.DemoScaffold
import ru.wildberries.pub.analytics.sdk.demo.core.ui.DemoTextField
import ru.wildberries.pub.analytics.sdk.demo.core.ui.MonoText
import ru.wildberries.pub.splitter.api.SplitterFetchError
import ru.wildberries.pub.splitter.api.SplitterFetchResult
import ru.wildberries.pub.splitter.api.SplitterFetchState

@Composable
fun SplitterScreen(viewModel: SplitterViewModel, onBack: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    DemoScaffold(title = stringResource(R.string.title_splitter), onBack = onBack) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { ConfigForm(state, viewModel) }
            item { Status(state) }
            item { KeyCheck(state, viewModel) }
            item { Text(stringResource(R.string.splitter_result), style = MaterialTheme.typography.titleSmall) }
            item {
                SelectionContainer {
                    MonoText(text = state.propertiesJson, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun ConfigForm(state: SplitterUiState, viewModel: SplitterViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        DemoTextField(state.fetchUrl, viewModel::onFetchUrl, stringResource(R.string.splitter_fetch_url))
        DemoTextField(state.apiKey, viewModel::onApiKey, stringResource(R.string.splitter_api_key))
        DemoTextField(state.userId, viewModel::onUserId, stringResource(R.string.splitter_user_id))
        Text(
            text = stringResource(R.string.splitter_user_id_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (state.deviceId.isNotEmpty()) {
            Text(
                text = stringResource(R.string.splitter_device_id, state.deviceId),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        DemoTextField(state.wbUserId, viewModel::onWbUserId, stringResource(R.string.splitter_wb_user_id))
        DemoTextField(state.appVersion, viewModel::onAppVersion, stringResource(R.string.splitter_app_version))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = viewModel::onRecreateInstance, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.splitter_update_config))
            }
            Button(
                onClick = viewModel::onRequestFetch,
                enabled = state.isCreated,
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(R.string.splitter_fetch))
            }
        }
        Text(
            text = stringResource(R.string.splitter_fetch_throttle_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun KeyCheck(state: SplitterUiState, viewModel: SplitterViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.splitter_check_title), style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DemoTextField(
                value = state.checkType,
                onValueChange = viewModel::onCheckType,
                label = stringResource(R.string.splitter_check_type),
                modifier = Modifier.weight(1f),
            )
            DemoTextField(
                value = state.checkKey,
                onValueChange = viewModel::onCheckKey,
                label = stringResource(R.string.splitter_check_key_label),
                modifier = Modifier.weight(1f),
            )
        }
        Button(
            onClick = viewModel::onCheckProperty,
            enabled = state.isCreated,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.splitter_check_button))
        }
        SelectionContainer {
            MonoText(text = state.keyCheckResult ?: KEY_CHECK_EMPTY, modifier = Modifier.fillMaxWidth())
        }
    }
}

/** Single mapping from the SDK fetch state to the demo status label; null hides the label. */
@StringRes
internal fun SplitterUiState.statusRes(): Int? = when (val fetch = fetchState) {
    SplitterFetchState.Idle -> if (isCreated) R.string.splitter_status_ready else null
    is SplitterFetchState.Loading -> R.string.splitter_status_loading
    is SplitterFetchState.Done -> when (fetch.result) {
        is SplitterFetchResult.Success -> R.string.splitter_status_refreshed
        SplitterFetchResult.SkippedFreshCache -> R.string.splitter_status_fresh_cache
        is SplitterFetchResult.Failure -> R.string.splitter_status_ready
    }
}

@Composable
private fun Status(state: SplitterUiState) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        state.statusRes()?.let { label ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (state.fetchState is SplitterFetchState.Loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                }
                Text(
                    text = stringResource(label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        val failure = (state.fetchState as? SplitterFetchState.Done)?.result as? SplitterFetchResult.Failure
        failure?.let {
            Text(
                text = it.error.toText(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        state.error?.let {
            Text(
                text = stringResource(R.string.splitter_error, it),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun SplitterFetchError.toText(): String = when (this) {
    SplitterFetchError.Unauthorized -> stringResource(R.string.splitter_fetch_error_unauthorized)
    is SplitterFetchError.Http -> stringResource(R.string.splitter_fetch_error_http, code)
    SplitterFetchError.InvalidResponse -> stringResource(R.string.splitter_fetch_error_invalid_response)
    SplitterFetchError.Network -> stringResource(R.string.splitter_fetch_error_network)
}
