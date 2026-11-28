package com.cyberfile.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.cyberfile.app.permission.PermissionManager
import com.cyberfile.app.ui.CyberFileRoot
import com.cyberfile.app.ui.permission.PermissionScreen
import com.cyberfile.app.ui.theme.CyberFileTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private var hasAllFilesAccess by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        hasAllFilesAccess = PermissionManager.hasAllFilesAccess()
        setContent {
            CyberFileTheme {
                if (hasAllFilesAccess) {
                    CyberFileRoot()
                } else {
                    PermissionScreen(
                        onGrant = { PermissionManager.requestAllFilesAccess(this) }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // The user may have flipped the switch in system settings and come back.
        hasAllFilesAccess = PermissionManager.hasAllFilesAccess()
    }
}
