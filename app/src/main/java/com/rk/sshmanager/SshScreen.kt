package com.rk.sshmanager

import android.content.pm.ActivityInfo
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import com.rk.extension.api.ExtensionScreen

abstract class SshScreen : ExtensionScreen() {
    override fun onCreate(savedInstanceState: Bundle?) {
        host.enableEdgeToEdge()
        host.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED
    }
}
