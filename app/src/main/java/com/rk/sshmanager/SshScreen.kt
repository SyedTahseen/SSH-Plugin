package com.rk.sshmanager

import android.content.pm.ActivityInfo
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import com.rk.extension.api.ExtensionScreen

/**
 * Base for every screen of this plugin. Xed's ExtensionActivity forgets its screen when it is recreated, so a rotation
 * would close the screen and lose whatever was typed. Locking the orientation avoids that.
 */
abstract class SshScreen : ExtensionScreen() {
    override fun onCreate(savedInstanceState: Bundle?) {
        host.enableEdgeToEdge()
        host.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED
    }
}
