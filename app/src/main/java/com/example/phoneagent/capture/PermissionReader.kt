package com.example.phoneagent.capture

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import com.example.phoneagent.core.capture.PermissionSnapshot
import com.example.phoneagent.core.capture.ProjectionState

class PermissionReader(private val context: Context) {

    fun read(accessibilityConnected: Boolean, projection: ProjectionState): PermissionSnapshot =
        PermissionSnapshot(
            accessibilityConnected = accessibilityConnected,
            overlayGranted = Settings.canDrawOverlays(context),
            notificationsGranted = notificationsGranted(),
            projection = projection,
        )

    private fun notificationsGranted(): Boolean =
        if (Build.VERSION.SDK_INT >= 33) {
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
}
