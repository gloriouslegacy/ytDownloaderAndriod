package io.github.gloriouslegacy.ytdownloader.system

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/** F10 알림 권한(Android 13+ POST_NOTIFICATIONS) 상태와 요청 여부. 요청은 프로세스당 1회(D8). */
object NotifPermission {
    const val PERMISSION = Manifest.permission.POST_NOTIFICATIONS

    private var asked = false

    /** 알림을 보낼 수 있는지 — false 면 "알림이 꺼져 있어요" 배너(13+ 권한 거부·앱 알림 끔 모두 포함). */
    fun enabled(context: Context): Boolean = context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()

    /** 13+ 이고 권한이 없고 이 프로세스에서 아직 요청하지 않았으면 true 를 돌려주고 요청한 것으로 표시한다. */
    @Synchronized
    fun claimRequest(context: Context): Boolean {
        val need =
            !asked &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                context.checkSelfPermission(PERMISSION) != PackageManager.PERMISSION_GRANTED
        if (need) asked = true
        return need
    }
}
