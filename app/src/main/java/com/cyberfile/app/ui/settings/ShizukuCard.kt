package com.cyberfile.app.ui.settings

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.cyberfile.app.R
import com.cyberfile.app.shizuku.ShizukuAccess
import com.cyberfile.app.shizuku.ShizukuStatus
import com.cyberfile.app.ui.components.SurfaceCard

@Composable
fun ShizukuCard(modifier: Modifier = Modifier) {
    var status by remember { mutableStateOf(ShizukuStatus.NOT_RUNNING) }
    DisposableEffect(Unit) {
        val stopObserving = ShizukuAccess.observe { status = it }
        onDispose { stopObserving() }
    }

    SurfaceCard(modifier = modifier) {
        Text(
            text = stringResource(R.string.settings_shizuku_title),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = stringResource(
                when (status) {
                    ShizukuStatus.NOT_RUNNING -> R.string.shizuku_not_running
                    ShizukuStatus.UNSUPPORTED_VERSION -> R.string.shizuku_unsupported
                    ShizukuStatus.PERMISSION_REQUIRED -> R.string.shizuku_permission_required
                    ShizukuStatus.PERMISSION_DENIED -> R.string.shizuku_permission_denied
                    ShizukuStatus.READY -> R.string.shizuku_ready
                }
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(12.dp))
        if (status == ShizukuStatus.PERMISSION_REQUIRED) {
            OutlinedButton(onClick = { ShizukuAccess.requestPermission() }) {
                Text(stringResource(R.string.shizuku_request_button))
            }
        } else {
            OutlinedButton(onClick = { status = ShizukuAccess.status() }) {
                Text(stringResource(R.string.shizuku_refresh_button))
            }
        }
    }
}
