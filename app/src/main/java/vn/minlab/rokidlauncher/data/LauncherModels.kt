package vn.minlab.rokidlauncher.data

import android.graphics.drawable.Drawable

enum class LayoutMode(val id: String, val label: String) {
    MINIMAL("minimal", "Tối giản"),
    BALANCED("balanced", "Cân đối"),
    ANALOG("analog", "Đồng hồ kim");

    companion object {
        fun fromId(id: String?): LayoutMode =
            entries.firstOrNull { it.id == id } ?: MINIMAL
    }
}

enum class ScreenTimeoutOption(val id: String, val label: String, val shortLabel: String, val ms: Long) {
    SYSTEM("system", "Theo kính (Gốc)", "Gốc", 0L),
    SEC_10("10s", "10 giây", "10s", 10_000L),
    SEC_20("20s", "20 giây", "20s", 20_000L),
    SEC_30("30s", "30 giây", "30s", 30_000L),
    ALWAYS("always", "Luôn sáng", "Sáng", -1L);

    companion object {
        fun fromId(id: String?): ScreenTimeoutOption =
            entries.firstOrNull { it.id == id } ?: SYSTEM
    }
}

enum class TextDimOption(val id: String, val label: String, val alpha: Float) {
    FULL("100", "100% (Sáng rõ)", 1.0f),
    MEDIUM("75", "75% (Dịu mắt)", 0.76f),
    SOFT("50", "50% (Ban đêm)", 0.52f);

    companion object {
        fun fromId(id: String?): TextDimOption =
            entries.firstOrNull { it.id == id } ?: FULL
    }
}

data class AppEntry(
    val packageName: String,
    val activityName: String,
    val originalLabel: String,
    val displayLabel: String,
    val icon: Drawable?,
    val isPinned: Boolean,
    val isHidden: Boolean,
    val hasDuplicateName: Boolean
) {
    val shortPkgHint: String
        get() {
            val parts = packageName.split('.')
            return if (parts.size >= 2) parts.takeLast(2).joinToString(".") else packageName
        }
}

data class SimpleMenuItem(
    val id: String,
    val title: String,
    val subtitle: String = "",
    val icon: Drawable? = null,
    val isHeader: Boolean = false,
    val isHighlighted: Boolean = false,
    val onSelect: (() -> Unit)? = null
)

object AliasPresets {
    val defaultPackageAliases: Map<String, String> = mapOf(
        "com.minlab.rokidtube" to "YouTube",
        "vn.minlab.rokidtube" to "YouTube",
        "vn.minlab.rokidimmich.glasses" to "Immich",
        "vn.minlab.rokidai" to "Rokid AI",
        "com.rokid.ai" to "AI gốc",
        "org.videolan.vlc" to "VLC",
        "com.liskovsoft.smarttubetv.beta" to "SmartTube",
        "com.teamsmart.videomanager.tv" to "SmartTube"
    )

    val quickAliasChoices: List<String> = listOf(
        "YouTube",
        "Immich",
        "AI",
        "AI gốc",
        "Nhạc",
        "SmartTube",
        "GlassTube",
        "Haven",
        "Navidrome",
        "Dịch",
        "Dẫn đường",
        "Ghi âm",
        "Máy ảnh",
        "Quản lý",
        "Ảnh",
        "Trình duyệt",
        "Cài đặt",
        "Đồng hồ"
    )

    fun autoShorten(label: String): String {
        val clean = label.trim()
        if (clean.length <= 13) return clean
        val lower = clean.lowercase()
        return when {
            lower.contains("rokidimmich") || lower.contains("immich") -> "Immich"
            lower.contains("rokidtube") -> "RokidTube"
            lower.contains("smarttube") -> "SmartTube"
            lower.contains("glasstube") -> "GlassTube"
            lower.contains("navidrome") || lower.contains("musichub") -> "Nhạc"
            lower.contains("dragonball") -> "DragonBall"
            lower.contains("ghi âm") || lower.contains("recorder") -> "Ghi âm"
            lower.contains("quản lý") || lower.contains("manager") -> "Quản lý"
            lower.contains("cài đặt") || lower.contains("settings") -> "Cài đặt"
            else -> clean.take(12).trimEnd()
        }
    }
}
