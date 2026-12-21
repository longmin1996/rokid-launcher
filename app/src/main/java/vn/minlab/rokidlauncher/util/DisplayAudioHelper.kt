package vn.minlab.rokidlauncher.util

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.provider.Settings
import android.view.WindowManager
import vn.minlab.rokidlauncher.data.ScreenTimeoutOption

class DisplayAudioHelper(private val context: Context) {

    private val audioManager =
        context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    fun getVolumePercent(): Int {
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val cur = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        return (cur * 100 / max).coerceIn(0, 100)
    }

    fun stepVolume(deltaSteps: Int): Int {
        val dir = if (deltaSteps >= 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
        audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, 0)
        return getVolumePercent()
    }

    fun canWriteSystemSettings(): Boolean = Settings.System.canWrite(context)

    fun openWriteSettingsPermission(activity: Activity) {
        try {
            val intent = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
                data = Uri.parse("package:${activity.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            activity.startActivity(intent)
        } catch (_: Exception) {
            SystemStatusHelper.openAndroidSettings(activity)
        }
    }

    fun applyBrightness(activity: Activity, percent: Int): Boolean {
        val clamped = percent.coerceIn(10, 100)
        // Luôn chỉnh độ sáng cửa sổ Launcher ngay lập tức (không văng về Sprite)
        val lp = activity.window.attributes
        lp.screenBrightness = clamped / 100f
        activity.window.attributes = lp

        // Nếu đã được cấp quyền WRITE_SETTINGS thì đồng bộ độ sáng hệ thống
        return if (canWriteSystemSettings()) {
            try {
                Settings.System.putInt(
                    context.contentResolver,
                    Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
                )
                val sysVal = (clamped * 255 / 100).coerceIn(12, 255)
                Settings.System.putInt(
                    context.contentResolver,
                    Settings.System.SCREEN_BRIGHTNESS,
                    sysVal
                )
                true
            } catch (_: Exception) {
                false
            }
        } else {
            false
        }
    }

    fun applyScreenTimeout(activity: Activity, option: ScreenTimeoutOption): Boolean {
        if (option == ScreenTimeoutOption.ALWAYS) {
            activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            return true
        }
        activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        return if (canWriteSystemSettings()) {
            try {
                Settings.System.putInt(
                    context.contentResolver,
                    Settings.System.SCREEN_OFF_TIMEOUT,
                    option.ms.toInt()
                )
                true
            } catch (_: Exception) {
                false
            }
        } else {
            false
        }
    }
}
