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
        private const val KEY_TIMEOUT = "screen_timeout"
        private const val KEY_BRIGHTNESS_LEVEL = "brightness_level_15"
        private const val KEY_INVERT_SWIPE = "invert_swipe"
        private const val KEY_TEXT_DIM = "text_dim"
        private const val KEY_UPDATE_REPO = "update_repo_slug"
        private const val KEY_AUTO_WARMUP_SPRITE = "auto_warmup_sprite_on_boot"
        private const val KEY_LAST_ELAPSED_REALTIME = "last_elapsed_realtime_ms"
        const val MAX_PINNED = 6
        const val MIN_BRIGHTNESS_LEVEL = 1
        const val MAX_BRIGHTNESS_LEVEL = 15
        const val DEFAULT_BRIGHTNESS_LEVEL = 7
        private const val MAX_RECENT = 5
    }

    var hasSeededDefaults: Boolean
        get() = prefs.getBoolean(KEY_SEEDED, false)
        set(value) = prefs.edit().putBoolean(KEY_SEEDED, value).apply()

    var layoutMode: LayoutMode
        get() = LayoutMode.fromId(prefs.getString(KEY_LAYOUT, LayoutMode.MINIMAL.id))
        set(value) = prefs.edit().putString(KEY_LAYOUT, value.id).apply()

    var screenTimeout: ScreenTimeoutOption
        get() = ScreenTimeoutOption.fromId(prefs.getString(KEY_TIMEOUT, ScreenTimeoutOption.SEC_20.id))
        set(value) = prefs.edit().putString(KEY_TIMEOUT, value.id).apply()

    /**
     * Độ sáng theo đúng thang 15 vạch của kính Rokid (1..15).
     * Mặc định mức 7/15 — dịu mắt khi đi đường nhận thông báo.
     */
    var brightnessLevel: Int
        get() = prefs.getInt(KEY_BRIGHTNESS_LEVEL, DEFAULT_BRIGHTNESS_LEVEL)
            .coerceIn(MIN_BRIGHTNESS_LEVEL, MAX_BRIGHTNESS_LEVEL)
        set(value) = prefs.edit()
            .putInt(KEY_BRIGHTNESS_LEVEL, value.coerceIn(MIN_BRIGHTNESS_LEVEL, MAX_BRIGHTNESS_LEVEL))
            .apply()

    var invertSwipe: Boolean
        get() = prefs.getBoolean(KEY_INVERT_SWIPE, false)
        set(value) = prefs.edit().putBoolean(KEY_INVERT_SWIPE, value).apply()

    var textDim: TextDimOption
        get() = TextDimOption.fromId(prefs.getString(KEY_TEXT_DIM, TextDimOption.FULL.id))
        set(value) = prefs.edit().putString(KEY_TEXT_DIM, value.id).apply()

    var autoWarmupSpriteOnBoot: Boolean
        get() = prefs.getBoolean(KEY_AUTO_WARMUP_SPRITE, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_WARMUP_SPRITE, value).apply()

    var lastElapsedRealtime: Long
        get() = prefs.getLong(KEY_LAST_ELAPSED_REALTIME, -1L)
        set(value) = prefs.edit().putLong(KEY_LAST_ELAPSED_REALTIME, value).apply()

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
