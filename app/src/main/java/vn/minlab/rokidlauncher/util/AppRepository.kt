package vn.minlab.rokidlauncher.util

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import vn.minlab.rokidlauncher.data.AliasPresets
import vn.minlab.rokidlauncher.data.AppEntry
import vn.minlab.rokidlauncher.data.LauncherPrefs
import java.util.Locale

class AppRepository(
    private val context: Context,
    private val prefs: LauncherPrefs
) {
    private val iconCache = mutableMapOf<String, Drawable?>()

    fun loadAllApps(includeHidden: Boolean = true): List<AppEntry> {
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolved = try {
            pm.queryIntentActivities(mainIntent, 0)
        } catch (_: Exception) {
            emptyList()
        }

        val aliases = prefs.getAliases()
        val pinnedSet = prefs.getPinnedPackages().toSet()
        val hiddenSet = prefs.getHiddenPackages()

        val rawItems = resolved
            .filter { it.activityInfo.packageName != context.packageName }
            .distinctBy { it.activityInfo.packageName }
            .map { info ->
                val pkg = info.activityInfo.packageName
                val act = info.activityInfo.name
                val orig = try {
                    info.loadLabel(pm).toString().trim().ifBlank { pkg }
                } catch (_: Exception) {
                    pkg
                }
                val icon = iconCache.getOrPut(pkg) {
                    try {
                        info.loadIcon(pm)
                    } catch (_: Exception) {
                        null
                    }
                }
                Triple(pkg, act, orig) to icon
            }

        // Đánh dấu tên gốc bị trùng (ví dụ 2 app đều tên "Rokid AI")
        val origCounts = rawItems.groupingBy { it.first.third.lowercase(Locale.ROOT) }.eachCount()

        val entries = rawItems.map { (triple, icon) ->
            val (pkg, act, orig) = triple
            val customAlias = aliases[pkg]
            val presetAlias = AliasPresets.defaultPackageAliases[pkg]
            val display = customAlias ?: presetAlias ?: AliasPresets.autoShorten(orig)
            val dup = (origCounts[orig.lowercase(Locale.ROOT)] ?: 0) > 1
            AppEntry(
                packageName = pkg,
                activityName = act,
                originalLabel = orig,
                displayLabel = display,
                icon = icon,
                isPinned = pkg in pinnedSet,
                isHidden = pkg in hiddenSet,
                hasDuplicateName = dup
            )
        }.sortedBy { it.displayLabel.lowercase(Locale.ROOT) }

        if (!prefs.hasSeededDefaults && entries.isNotEmpty()) {
            seedDefaults(entries)
        }

        return if (includeHidden) entries else entries.filterNot { it.isHidden }
    }

    private fun seedDefaults(entries: List<AppEntry>) {
        prefs.hasSeededDefaults = true
        val preferredKeywords = listOf(
            "rokidtube",
            "rokidimmich",
            "rokidai",
            "smarttube",
            "glasstube",
            "haven",
            "navidrome",
            "musichub",
            "rokid.ai"
        )
        val selected = mutableListOf<String>()
        for (kw in preferredKeywords) {
            if (selected.size >= LauncherPrefs.MAX_PINNED) break
            val match = entries.firstOrNull {
                !selected.contains(it.packageName) &&
                    (it.packageName.lowercase(Locale.ROOT).contains(kw) ||
                        it.originalLabel.lowercase(Locale.ROOT).contains(kw))
            }
            if (match != null) selected.add(match.packageName)
        }
        if (selected.isEmpty()) {
            selected.addAll(entries.take(LauncherPrefs.MAX_PINNED).map { it.packageName })
        }
        prefs.savePinnedPackages(selected)
    }

    fun getPinnedApps(allApps: List<AppEntry>): List<AppEntry> {
        val byPkg = allApps.associateBy { it.packageName }
        return prefs.getPinnedPackages().mapNotNull { byPkg[it] }.filterNot { it.isHidden }
    }

    fun getRecentApps(allApps: List<AppEntry>, limit: Int = 3): List<AppEntry> {
        val byPkg = allApps.associateBy { it.packageName }
        return prefs.getRecentPackages()
            .mapNotNull { byPkg[it] }
            .filterNot { it.isHidden }
            .take(limit)
    }

    fun launchApp(entry: AppEntry): Boolean {
        return try {
            val intent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
                component = ComponentName(entry.packageName, entry.activityName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            }
            context.startActivity(intent)
            prefs.recordRecent(entry.packageName)
            true
        } catch (_: Exception) {
            val fallback = context.packageManager.getLaunchIntentForPackage(entry.packageName)
            if (fallback != null) {
                try {
                    fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(fallback)
                    prefs.recordRecent(entry.packageName)
                    true
                } catch (_: Exception) {
                    false
                }
            } else {
                false
            }
        }
    }

    fun clearIconCache() {
        iconCache.clear()
    }
}
