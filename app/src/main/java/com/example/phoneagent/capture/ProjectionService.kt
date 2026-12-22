package com.example.phoneagent.capture

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log

/**
 * 录屏后端的前台服务（SPEC 二.1）：先 startForeground，再取 MediaProjection，
 * 并注册 Callback，onStop 时通知上层重新授权。
 */
class ProjectionService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
            ?: Activity.RESULT_CANCELED
        val data = readData(intent)

        try {
            startForegroundWithType()
        } catch (e: Exception) {
            Log.e(TAG, "startForeground 失败", e)
            stopSelf()
            return START_NOT_STICKY
        }

        if (resultCode != Activity.RESULT_OK || data == null) {
            Log.e(TAG, "缺少录屏授权结果，resultCode=$resultCode")
            stopSelf()
            return START_NOT_STICKY
        }

        try {
            val manager = getSystemService(MediaProjectionManager::class.java)
            val projection = manager.getMediaProjection(resultCode, data)
            projection.registerCallback(
                object : MediaProjection.Callback() {
                    override fun onStop() {
                        ProjectionHolder.onStopped()
                        stopSelf()
                    }
                },
                Handler(Looper.getMainLooper()),
            )
            ProjectionHolder.onStarted(projection)
        } catch (e: Exception) {
            Log.e(TAG, "获取 MediaProjection 失败", e)
            ProjectionHolder.onStopped()
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        ProjectionHolder.requestStop()
        super.onDestroy()
    }

    private fun startForegroundWithType() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "录屏采集", NotificationManager.IMPORTANCE_LOW),
        )
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle("金铲铲 AI 测试台")
            .setContentText("正在使用录屏采集画面")
            .setOngoing(true)
            .build()
        startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
    }

    @Suppress("DEPRECATION")
    private fun readData(intent: Intent?): Intent? =
        if (Build.VERSION.SDK_INT >= 33) {
            intent?.getParcelableExtra(EXTRA_DATA, Intent::class.java)
        } else {
            intent?.getParcelableExtra(EXTRA_DATA)
        }

    companion object {
        private const val TAG = "ProjectionService"
        private const val CHANNEL_ID = "capture"
        private const val NOTIFICATION_ID = 1001
        private const val EXTRA_RESULT_CODE = "result_code"
        private const val EXTRA_DATA = "data"

        /** 用户在授权弹窗里点了「立即开始」之后调用。 */
        fun start(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, ProjectionService::class.java)
                .putExtra(EXTRA_RESULT_CODE, resultCode)
                .putExtra(EXTRA_DATA, data)
            context.startForegroundService(intent)
        }
    }
}
