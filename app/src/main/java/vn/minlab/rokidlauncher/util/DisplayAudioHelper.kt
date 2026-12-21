package vn.minlab.rokidlauncher.util

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.provider.Settings
import android.view.WindowManager
import vn.minlab.rokidlauncher.data.LauncherPrefs
import vn.minlab.rokidlauncher.data.ScreenTimeoutOption
import kotlin.math.pow
import kotlin.math.roundToInt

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

    /**
     * Ánh xạ thang 15 vạch (1..15) sang độ sáng dịu mắt theo đường cong cảm nhận mắt người:
     * - Mức 1/15 ≈ 3.4% (ban đêm tối hẳn)
     * - Mức 7/15 ≈ 38.6% (đi đường xem thông báo không chói)
     * - Mức 8/15 ≈ 45.6% (chiều tối / trong nhà thoáng)
     * - Mức 15/15 = 100% (ngoài trời nắng gắt)
     */
    fun levelToNormalized(level: Int): Float {
        val clamped = level.coerceIn(
            LauncherPrefs.MIN_BRIGHTNESS_LEVEL,
            LauncherPrefs.MAX_BRIGHTNESS_LEVEL
        )
        return (clamped.toDouble() / LauncherPrefs.MAX_BRIGHTNESS_LEVEL.toDouble())
            .pow(1.25)
            .toFloat()
            .coerceIn(0.03f, 1.0f)
    }

    fun applyBrightnessLevel(activity: Activity, level: Int): Boolean {
        val norm = levelToNormalized(level)
        // Luôn áp dụng ngay cho cửa sổ Launcher (không văng về Sprite)
        val lp = activity.window.attributes
        lp.screenBrightness = norm
        activity.window.attributes = lp

        // Nếu đã cấp quyền WRITE_SETTINGS thì đồng bộ xuống toàn hệ thống
        // để thông báo đến khi đi đường cũng giữ đúng mức sáng dịu 7-8/15.
        return if (canWriteSystemSettings()) {
            try {
                Settings.System.putInt(
                    context.contentResolver,
                    Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
                )
                val sysVal = (norm * 255f).roundToInt().coerceIn(8, 255)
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
