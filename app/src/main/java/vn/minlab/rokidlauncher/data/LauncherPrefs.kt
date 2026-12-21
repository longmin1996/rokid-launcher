package vn.minlab.rokidlauncher.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import vn.minlab.rokidlauncher.BuildConfig

class LauncherPrefs(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    companion object {
        private const val PREFS_NAME = "rokid_launcher_prefs"
        private const val KEY_SEEDED = "seeded_defaults_v1"
        private const val KEY_PINNED = "pinned_packages"
        private const val KEY_HIDDEN = "hidden_packages"
        private const val KEY_ALIASES = "custom_aliases"
        private const val KEY_RECENT = "recent_packages"
        private const val KEY_LAYOUT = "layout_mode"
        private const val KEY_TIMEOUT = "screen_timeout_v2"
        private const val KEY_BRIGHTNESS_LEVEL = "brightness_level_v2"
        private const val KEY_INVERT_SWIPE = "invert_swipe"
        private const val KEY_TEXT_DIM = "text_dim"
        private const val KEY_SHOW_APP_ICONS = "show_app_icons"
        private const val KEY_SHOW_FOCUS_BORDER = "show_focus_border"
        private const val KEY_UPDATE_REPO = "update_repo_slug"
        const val MAX_PINNED = 6
        const val BRIGHTNESS_NATIVE = 0
        const val MAX_BRIGHTNESS_LEVEL = 15
        private const val MAX_RECENT = 5
    }

    var hasSeededDefaults: Boolean
        get() = prefs.getBoolean(KEY_SEEDED, false)
        set(value) = prefs.edit().putBoolean(KEY_SEEDED, value).apply()

    var layoutMode: LayoutMode
        get() = LayoutMode.fromId(prefs.getString(KEY_LAYOUT, LayoutMode.MINIMAL.id))
        set(value) = prefs.edit().putString(KEY_LAYOUT, value.id).apply()

    var screenTimeout: ScreenTimeoutOption
        get() = ScreenTimeoutOption.fromId(prefs.getString(KEY_TIMEOUT, ScreenTimeoutOption.SYSTEM.id))
        set(value) = prefs.edit().putString(KEY_TIMEOUT, value.id).apply()

    /**
     * Độ sáng theo thang 0..15:
     * - 0: Theo kính (Gốc) — không ép sáng cửa sổ, giữ nền đen trong suốt 100%
     * - 1..15: 15 vạch dịu mắt (mức 7/15 ≈ 22%, 8/15 ≈ 28%)
     */
    var brightnessLevel: Int
        get() = prefs.getInt(KEY_BRIGHTNESS_LEVEL, BRIGHTNESS_NATIVE)
            .coerceIn(BRIGHTNESS_NATIVE, MAX_BRIGHTNESS_LEVEL)
        set(value) = prefs.edit()
            .putInt(KEY_BRIGHTNESS_LEVEL, value.coerceIn(BRIGHTNESS_NATIVE, MAX_BRIGHTNESS_LEVEL))
            .apply()

    var invertSwipe: Boolean
        get() = prefs.getBoolean(KEY_INVERT_SWIPE, false)
        set(value) = prefs.edit().putBoolean(KEY_INVERT_SWIPE, value).apply()

    var textDim: TextDimOption
        get() = TextDimOption.fromId(prefs.getString(KEY_TEXT_DIM, TextDimOption.FULL.id))
        set(value) = prefs.edit().putString(KEY_TEXT_DIM, value.id).apply()

    /**
     * Tắt icon mặc định (thuần chữ) để tránh nền vuông màu sáng của icon app gây lóa mờ
     * trên màn hình ống dẫn sóng Micro-LED.
     */
    var showAppIcons: Boolean
        get() = prefs.getBoolean(KEY_SHOW_APP_ICONS, false)
        set(value) = prefs.edit().putBoolean(KEY_SHOW_APP_ICONS, value).apply()

    /**
     * Mặc định tắt khung viền (chỉ dùng dấu ▸ + chữ đậm) để giảm tối đa ánh sáng thừa.
     */
    var showFocusBorder: Boolean
        get() = prefs.getBoolean(KEY_SHOW_FOCUS_BORDER, false)
        set(value) = prefs.edit().putBoolean(KEY_SHOW_FOCUS_BORDER, value).apply()

    var updateRepoSlug: String
        get() = prefs.getString(KEY_UPDATE_REPO, BuildConfig.DEFAULT_GITHUB_REPO)
            ?.trim()
            ?.ifBlank { BuildConfig.DEFAULT_GITHUB_REPO }
            ?: BuildConfig.DEFAULT_GITHUB_REPO
        set(value) = prefs.edit().putString(KEY_UPDATE_REPO, value.trim()).apply()

    fun getPinnedPackages(): List<String> = readStringList(KEY_PINNED).take(MAX_PINNED)

    fun savePinnedPackages(list: List<String>) {
        writeStringList(KEY_PINNED, list.distinct().take(MAX_PINNED))
    }

    fun togglePin(packageName: String): Boolean {
        val current = getPinnedPackages().toMutableList()
        return if (current.contains(packageName)) {
            current.remove(packageName)
            savePinnedPackages(current)
            false
        } else {
            if (current.size >= MAX_PINNED) {
                throw IllegalStateException("Tối đa $MAX_PINNED ứng dụng ghim trên màn hình chính.")
            }
            current.add(packageName)
            savePinnedPackages(current)
            true
        }
    }

    fun movePinned(packageName: String, delta: Int): Boolean {
        val current = getPinnedPackages().toMutableList()
        val idx = current.indexOf(packageName)
        if (idx < 0) return false
        val target = (idx + delta).coerceIn(0, current.lastIndex)
        if (target == idx) return false
        val item = current.removeAt(idx)
        current.add(target, item)
        savePinnedPackages(current)
        return true
    }

    fun getHiddenPackages(): Set<String> = readStringList(KEY_HIDDEN).toSet()

    fun setHidden(packageName: String, hidden: Boolean) {
        val current = getHiddenPackages().toMutableSet()
        if (hidden) {
            current.add(packageName)
            val pinned = getPinnedPackages().toMutableList()
            if (pinned.remove(packageName)) {
                savePinnedPackages(pinned)
            }
        } else {
            current.remove(packageName)
        }
        writeStringList(KEY_HIDDEN, current.toList())
    }

    fun clearAllHidden() {
        writeStringList(KEY_HIDDEN, emptyList())
    }

    fun getAliases(): Map<String, String> {
        val raw = prefs.getString(KEY_ALIASES, "{}") ?: "{}"
        val map = mutableMapOf<String, String>()
        try {
            val obj = JSONObject(raw)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = obj.optString(k, "").trim()
                if (v.isNotEmpty()) map[k] = v
            }
        } catch (_: Exception) {
        }
        return map
    }

    fun setAlias(packageName: String, alias: String?) {
        val map = getAliases().toMutableMap()
        val clean = alias?.trim().orEmpty()
        if (clean.isEmpty()) map.remove(packageName) else map[packageName] = clean
        val obj = JSONObject()
        for ((k, v) in map) obj.put(k, v)
        prefs.edit().putString(KEY_ALIASES, obj.toString()).apply()
    }

    fun getRecentPackages(): List<String> = readStringList(KEY_RECENT).take(MAX_RECENT)

    fun recordRecent(packageName: String) {
        val list = getRecentPackages().toMutableList()
        list.remove(packageName)
        list.add(0, packageName)
        writeStringList(KEY_RECENT, list.take(MAX_RECENT))
    }

    private fun readStringList(key: String): List<String> {
        val raw = prefs.getString(key, "[]") ?: "[]"
        val out = mutableListOf<String>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val v = arr.optString(i, "").trim()
                if (v.isNotEmpty()) out.add(v)
            }
        } catch (_: Exception) {
        }
        return out
    }

    private fun writeStringList(key: String, list: List<String>) {
        val arr = JSONArray()
        list.forEach { arr.put(it) }
        prefs.edit().putString(key, arr.toString()).apply()
    }
}
