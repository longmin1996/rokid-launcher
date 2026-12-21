package vn.minlab.rokidlauncher.util

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import vn.minlab.rokidlauncher.ui.MainActivity

data class SystemStatusSnapshot(
    val batteryPercent: Int,
    val isCharging: Boolean,
    val isWifiEnabled: Boolean,
    val isWifiConnected: Boolean,
    val isBtEnabled: Boolean,
    val isBtConnected: Boolean
)

object SystemStatusHelper {

    fun readStatus(context: Context): SystemStatusSnapshot {
        val appCtx = context.applicationContext

        // Pin & Sạc
        var batPct = 0
        var charging = false
        try {
            val intent = appCtx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            if (intent != null) {
                val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                if (level >= 0 && scale > 0) batPct = (level * 100 / scale).coerceIn(0, 100)
                val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                    status == BatteryManager.BATTERY_STATUS_FULL
            }
        } catch (_: Exception) {
        }

        // Wi-Fi (CHỈ ĐỌC trạng thái, tuyệt đối không gọi bật/tắt)
        val wifiEnabled = try {
            val wm = appCtx.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            wm?.isWifiEnabled ?: true
        } catch (_: Exception) {
            true
        }
        val wifiConnected = try {
            val cm = appCtx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val net = cm?.activeNetwork
            val caps = if (net != null) cm.getNetworkCapabilities(net) else null
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        } catch (_: Exception) {
            false
        }

        // Bluetooth (CHỈ ĐỌC trạng thái)
        val btManager = appCtx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val btAdapter = btManager?.adapter
        val btEnabled = try {
            btAdapter?.isEnabled ?: false
        } catch (_: SecurityException) {
            true
        }
        var btConnected = false
        if (btEnabled && btAdapter != null && hasBluetoothConnectPermission(appCtx)) {
            btConnected = try {
                btAdapter.getProfileConnectionState(BluetoothProfile.A2DP) == BluetoothProfile.STATE_CONNECTED ||
                    btAdapter.getProfileConnectionState(BluetoothProfile.HEADSET) == BluetoothProfile.STATE_CONNECTED
            } catch (_: SecurityException) {
                false
            }
        }

        return SystemStatusSnapshot(
            batteryPercent = batPct,
            isCharging = charging,
            isWifiEnabled = wifiEnabled,
            isWifiConnected = wifiConnected,
            isBtEnabled = btEnabled,
            isBtConnected = btConnected
        )
    }

    fun hasBluetoothConnectPermission(context: Context): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED
    }

    fun canDrawOverlays(context: Context): Boolean = Settings.canDrawOverlays(context)

    fun openOverlayPermission(context: Context): Boolean {
        return tryStart(
            context,
            Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}")
            )
        ) || openAndroidSettings(context)
    }

    fun openHomeSettings(context: Context): Boolean {
        return tryStart(context, Intent(Settings.ACTION_HOME_SETTINGS))
            || tryStart(context, Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
            || tryStart(context, Intent(Settings.ACTION_SETTINGS))
    }

    fun openAndroidSettings(context: Context): Boolean {
        return tryStart(context, Intent(Settings.ACTION_SETTINGS))
    }

    fun openWifiEnableHelper(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tryStart(context, Intent(Settings.Panel.ACTION_WIFI))
                || tryStart(context, Intent(Settings.ACTION_WIFI_SETTINGS))
        } else {
            tryStart(context, Intent(Settings.ACTION_WIFI_SETTINGS))
        }
    }

    fun openBluetoothEnableHelper(context: Context): Boolean {
        if (hasBluetoothConnectPermission(context)) {
            val started = tryStart(context, Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            if (started) return true
        }
        return tryStart(context, Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
    }

    fun findOriginalSpriteComponent(context: Context): ComponentName? {
        val pm = context.packageManager
        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
        }
        val candidates = try {
            pm.queryIntentActivities(homeIntent, 0)
                .filter { it.activityInfo.packageName != context.packageName }
                .filter { !it.activityInfo.packageName.contains("fallback", ignoreCase = true) }
                .filter { it.activityInfo.packageName != "com.android.settings" }
                .filter { !it.activityInfo.packageName.contains("eung", ignoreCase = true) }
                .filter { !it.activityInfo.packageName.contains("ekhome", ignoreCase = true) }
                .filter { !it.activityInfo.packageName.contains("texthome", ignoreCase = true) }
        } catch (_: Exception) {
            emptyList()
        }

        val best = candidates.firstOrNull {
            val pkg = it.activityInfo.packageName.lowercase()
            pkg.contains("rokid") || pkg.contains("sprite") || pkg.contains("yoda")
        } ?: candidates.firstOrNull()

        return best?.let { ComponentName(it.activityInfo.packageName, it.activityInfo.name) }
    }

    /**
     * Chỉ mở đúng Màn hình Sprite gốc (không nhảy nhầm vào Cài đặt) để YodaOS khởi động
     * Wi-Fi & cầu nối Hi Rokid sau khi kính vừa khởi động lại.
     */
    fun launchOriginalSpriteOnly(context: Context): Boolean {
        val comp = findOriginalSpriteComponent(context) ?: return false
        val launch = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            component = comp
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        }
        return tryStart(context, launch)
    }

    fun openOriginalSpriteHome(context: Context): Boolean {
        return launchOriginalSpriteOnly(context) || openHomeSettings(context)
    }

    fun bringSelfToFront(context: Context): Boolean {
        val intent = Intent(context.applicationContext, MainActivity::class.java).apply {
            action = Intent.ACTION_MAIN
            addCategory(Intent.CATEGORY_HOME)
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
        }
        return tryStart(context.applicationContext, intent)
    }

    private fun tryStart(context: Context, intent: Intent): Boolean {
        return try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }
}
