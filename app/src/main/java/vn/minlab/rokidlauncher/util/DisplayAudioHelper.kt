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
     * Đường cong độ sáng dịu mắt cho Micro-LED 1.500 nits (mũ 2.0):
     * - Mức 1/15 ≈ 2% (tối hẳn)
     * - Mức 7/15 ≈ 22% (đi đường xem thông báo không chói, không hở khung nền)
     * - Mức 8/15 ≈ 28% (trong nhà / chiều tối)
     * - Mức 15/15 = 100% (ngoài trời nắng gắt)
     */
    fun levelToNormalized(level: Int): Float {
        val clamped = level.coerceIn(1, LauncherPrefs.MAX_BRIGHTNESS_LEVEL)
        return (clamped.toDouble() / LauncherPrefs.MAX_BRIGHTNESS_LEVEL.toDouble())
            .pow(2.0)
            .toFloat()
            .coerceIn(0.02f, 1.0f)
    }

    fun applyBrightnessLevel(activity: Activity, level: Int): Boolean {
        val lp = activity.window.attributes
        if (level <= LauncherPrefs.BRIGHTNESS_NATIVE) {
            // Chế độ Gốc: không ghi đè độ sáng cửa sổ, giữ đúng độ sáng gốc của kính
            lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            activity.window.attributes = lp
            return true
        }

        val norm = levelToNormalized(level)
        return if (canWriteSystemSettings()) {
            // Đã cấp quyền hệ thống: ghi thẳng độ sáng hệ thống và giữ cửa sổ ở OVERRIDE_NONE
            // để driver phần cứng kính điều khiển đồng nhất cả Launcher lẫn thông báo đi đường.
            try {
                Settings.System.putInt(
                    context.contentResolver,
                    Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
                )
                val sysVal = (norm * 255f).roundToInt().coerceIn(5, 255)
                Settings.System.putInt(
                    context.contentResolver,
                    Settings.System.SCREEN_BRIGHTNESS,
                    sysVal
                )
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                activity.window.attributes = lp
                true
            } catch (_: Exception) {
                lp.screenBrightness = norm
                activity.window.attributes = lp
                false
            }
        } else {
            lp.screenBrightness = norm
            activity.window.attributes = lp
            false
        }
    }

    fun applyScreenTimeout(activity: Activity, option: ScreenTimeoutOption): Boolean {
        if (option == ScreenTimeoutOption.ALWAYS) {
            activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            return true
        }
        activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (option == ScreenTimeoutOption.SYSTEM) {
            return true
        }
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
