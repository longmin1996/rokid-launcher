package vn.minlab.rokidlauncher.ui

import android.app.AlertDialog
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Typeface
import android.net.wifi.WifiManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import vn.minlab.rokidlauncher.BuildConfig
import vn.minlab.rokidlauncher.R
import vn.minlab.rokidlauncher.data.AliasPresets
import vn.minlab.rokidlauncher.data.AppEntry
import vn.minlab.rokidlauncher.data.LauncherPrefs
import vn.minlab.rokidlauncher.data.LayoutMode
import vn.minlab.rokidlauncher.data.ScreenTimeoutOption
import vn.minlab.rokidlauncher.data.SimpleMenuItem
import vn.minlab.rokidlauncher.data.TextDimOption
import vn.minlab.rokidlauncher.util.AppRepository
import vn.minlab.rokidlauncher.util.AppUpdateManager
import vn.minlab.rokidlauncher.util.DisplayAudioHelper
import vn.minlab.rokidlauncher.util.RokidKeyHelper
import vn.minlab.rokidlauncher.util.SystemStatusHelper
import vn.minlab.rokidlauncher.util.SystemStatusSnapshot
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    companion object {
        @Volatile
        private var warmedUpThisBoot = false
        private const val SPRITE_WARMUP_RETURN_DELAY_MS = 4500L
    }

    private enum class ScreenMode {
        HOME,
        LIST_OVERLAY,
        ADJUST_BRIGHTNESS,
        ADJUST_VOLUME,
        SLEEP_BLACK
    }

    private enum class ListKind {
        NONE,
        ALL_APPS,
        SETTINGS,
        MANAGE_APPS,
        APP_ACTIONS,
        ALIAS_PICKER,
        TIMEOUT_PICKER,
        LAYOUT_PICKER,
        TEXT_DIM_PICKER,
        INFO
    }

    private data class HomeFocusSlot(
        val container: View,
        val normalBg: Int,
        val focusedBg: Int,
        val titleView: TextView? = null,
        val iconView: ImageView? = null,
        val onActivate: () -> Unit
    )

    private lateinit var prefs: LauncherPrefs
    private lateinit var appRepo: AppRepository
    private lateinit var displayAudio: DisplayAudioHelper
    private val keyHelper = RokidKeyHelper()
    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    // Views
    private lateinit var homeContent: LinearLayout
    private lateinit var tvStatusLeft: TextView
    private lateinit var tvStatusRight: TextView
    private lateinit var tvNetworkWarning: TextView
    private lateinit var heroMinimal: View
    private lateinit var tvMinimalClock: TextView
    private lateinit var tvMinimalDate: TextView
    private lateinit var heroBalanced: View
    private lateinit var tvBalancedClock: TextView
    private lateinit var tvBalancedDate: TextView
    private lateinit var tvRecentPreview: TextView
    private lateinit var heroAnalog: View
    private lateinit var tvAnalogDigital: TextView
    private lateinit var tvAnalogDate: TextView
    private lateinit var tvAnalogSub: TextView
    private lateinit var analogClockView: AnalogClockView
    private lateinit var pinnedGridContainer: LinearLayout
    private lateinit var quickBarContainer: LinearLayout
    private lateinit var tvHomeHint: TextView

    private lateinit var listOverlay: LinearLayout
    private lateinit var tvListTitle: TextView
    private lateinit var tvListSubtitle: TextView
    private lateinit var listScrollView: ScrollView
    private lateinit var listItemsContainer: LinearLayout

    private lateinit var adjustOverlay: FrameLayout
    private lateinit var tvAdjustTitle: TextView
    private lateinit var tvAdjustValue: TextView
    private lateinit var brightnessSegmentsContainer: LinearLayout
    private lateinit var pbAdjustBar: ProgressBar
    private lateinit var tvAdjustNote: TextView

    private lateinit var tvHudToast: TextView
    private lateinit var stealthSleepOverlay: FrameLayout

    // State
    private var screenMode = ScreenMode.HOME
    private var currentListKind = ListKind.NONE
    private var lastStatus = SystemStatusSnapshot(100, false, true, false, true, false)
    private var allApps: List<AppEntry> = emptyList()
    private var selectedManageApp: AppEntry? = null

    private val homeSlots = mutableListOf<HomeFocusSlot>()
    private var homeFocusIndex = 0

    private val activeListItems = mutableListOf<SimpleMenuItem>()
    private val activeListRowViews = mutableListOf<View>()
    private var listFocusIndex = 0

    private val brightnessSegmentViews = mutableListOf<View>()

    private var quickVolTextView: TextView? = null
    private var quickBrightTextView: TextView? = null
    private var quickTimeoutTextView: TextView? = null

    private var isCheckingUpdate = false
    private var receiverRegistered = false
    private var warmupInProgress = false

    // Runnables
    private val autoCloseAdjustRunnable = Runnable {
        if (screenMode == ScreenMode.ADJUST_BRIGHTNESS || screenMode == ScreenMode.ADJUST_VOLUME) {
            closeAdjustOverlay()
        }
    }

    private val hideToastRunnable = Runnable {
        tvHudToast.visibility = View.GONE
    }

    private val idleSleepRunnable = Runnable {
        if (screenMode == ScreenMode.HOME &&
            prefs.screenTimeout != ScreenTimeoutOption.ALWAYS &&
            !displayAudio.canWriteSystemSettings()
        ) {
            enterStealthSleep()
        }
    }

    private val clockTickRunnable = object : Runnable {
        override fun run() {
            refreshClockAndStatus()
            val delayMs = 60_000L - (System.currentTimeMillis() % 60_000L)
            handler.postDelayed(this, delayMs.coerceIn(1_000L, 60_000L))
        }
    }

    private val systemReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refreshClockAndStatus()
            updateQuickButtonDynamicLabels()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        prefs = LauncherPrefs(this)
        appRepo = AppRepository(this, prefs)
        displayAudio = DisplayAudioHelper(this)

        bindViews()
        buildBrightnessSegments()
        applyTextDimAlpha()
        displayAudio.applyBrightnessLevel(this, prefs.brightnessLevel)
        displayAudio.applyScreenTimeout(this, prefs.screenTimeout)

        stealthSleepOverlay.setOnClickListener { wakeFromStealthSleep() }
        tvNetworkWarning.setOnClickListener { handleNetworkWarningAction() }

        reloadDataAndRebuildHome(keepFocusIndex = false)
        registerSystemReceivers()
        maybeWarmupSpriteAfterBoot()
    }

    override fun onResume() {
        super.onResume()
        appRepo.clearIconCache()
        applyTextDimAlpha()
        displayAudio.applyBrightnessLevel(this, prefs.brightnessLevel)
        displayAudio.applyScreenTimeout(this, prefs.screenTimeout)
        refreshClockAndStatus()
        if (screenMode == ScreenMode.HOME) {
            reloadDataAndRebuildHome(keepFocusIndex = true)
            scheduleIdleSleepTimer()
        }
        handler.removeCallbacks(clockTickRunnable)
        handler.post(clockTickRunnable)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(clockTickRunnable)
        handler.removeCallbacks(idleSleepRunnable)
        handler.removeCallbacks(autoCloseAdjustRunnable)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        scope.cancel()
        if (receiverRegistered) {
            try {
                unregisterReceiver(systemReceiver)
            } catch (_: Exception) {
            }
            receiverRegistered = false
        }
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (screenMode == ScreenMode.SLEEP_BLACK) wakeFromStealthSleep()
        if (screenMode != ScreenMode.HOME) {
            returnToHome()
        } else {
            refreshClockAndStatus()
            resetIdleSleepTimer()
        }
    }

    /**
     * Trên YodaOS-Sprite (Rokid RV101), khi đặt Launcher khác làm Home mặc định và khởi động lại kính,
     * Màn hình Sprite gốc không tự chạy lúc boot nên Wi-Fi & dịch vụ Hi Rokid bị tắt/chưa khởi tạo.
     * Hàm này tự phát hiện kính vừa khởi động lại, mở thoáng Màn hình Sprite 1 lần (4.5 giây) để
     * hệ thống bật lại Wi-Fi & kết nối điện thoại, rồi tự kéo Rokid Home trở lại.
     */
    private fun maybeWarmupSpriteAfterBoot() {
        val nowElapsed = SystemClock.elapsedRealtime()
        val prevElapsed = prefs.lastElapsedRealtime
        val rebootDetected = prevElapsed < 0L || nowElapsed < prevElapsed || nowElapsed < 120_000L
        prefs.lastElapsedRealtime = nowElapsed

        if (!prefs.autoWarmupSpriteOnBoot || warmedUpThisBoot) return
        val statusNow = SystemStatusHelper.readStatus(this)
        val needsWarmup = rebootDetected || !statusNow.isWifiEnabled
        if (!needsWarmup) {
            warmedUpThisBoot = true
            return
        }

        warmedUpThisBoot = true
        handler.postDelayed({
            if (!isFinishing && !isDestroyed) {
                runSpriteConnectionWarmup(isAutoBoot = true)
            }
        }, 1500L)
    }

    private fun runSpriteConnectionWarmup(isAutoBoot: Boolean) {
        if (warmupInProgress) return
        val spriteComp = SystemStatusHelper.findOriginalSpriteComponent(this)
        if (spriteComp == null) {
            if (!isAutoBoot) {
                showHudToast("Không tìm thấy Màn hình Sprite gốc.")
            }
            return
        }

        warmupInProgress = true
        val hasOverlay = SystemStatusHelper.canDrawOverlays(this)
        val msg = if (hasOverlay) {
            "Đang bật Wi-Fi & Hi Rokid qua Sprite (tự về sau 4s)..."
        } else {
            "Đang bật Wi-Fi & Hi Rokid qua Sprite (chờ 4s rồi về Home)"
        }
        showHudToast(msg, 3200L)

        val appCtx = applicationContext
        handler.postDelayed({
            val launched = SystemStatusHelper.launchOriginalSpriteOnly(appCtx)
            if (!launched) {
                warmupInProgress = false
                return@postDelayed
            }
            // Dùng Handler gắn với Looper chính để tự kéo Rokid Home quay lại sau khi Sprite đã khởi tạo Wi-Fi/Hi Rokid
            Handler(Looper.getMainLooper()).postDelayed({
                SystemStatusHelper.bringSelfToFront(appCtx)
                warmupInProgress = false
            }, SPRITE_WARMUP_RETURN_DELAY_MS)
        }, 500L)
    }

    private fun bindViews() {
        homeContent = findViewById(R.id.homeContent)
        tvStatusLeft = findViewById(R.id.tvStatusLeft)
        tvStatusRight = findViewById(R.id.tvStatusRight)
        tvNetworkWarning = findViewById(R.id.tvNetworkWarning)

        heroMinimal = findViewById(R.id.heroMinimal)
        tvMinimalClock = findViewById(R.id.tvMinimalClock)
        tvMinimalDate = findViewById(R.id.tvMinimalDate)

        heroBalanced = findViewById(R.id.heroBalanced)
        tvBalancedClock = findViewById(R.id.tvBalancedClock)
        tvBalancedDate = findViewById(R.id.tvBalancedDate)
        tvRecentPreview = findViewById(R.id.tvRecentPreview)

        heroAnalog = findViewById(R.id.heroAnalog)
        tvAnalogDigital = findViewById(R.id.tvAnalogDigital)
        tvAnalogDate = findViewById(R.id.tvAnalogDate)
        tvAnalogSub = findViewById(R.id.tvAnalogSub)
        analogClockView = findViewById(R.id.analogClockView)

        pinnedGridContainer = findViewById(R.id.pinnedGridContainer)
        quickBarContainer = findViewById(R.id.quickBarContainer)
        tvHomeHint = findViewById(R.id.tvHomeHint)

        listOverlay = findViewById(R.id.listOverlay)
        tvListTitle = findViewById(R.id.tvListTitle)
        tvListSubtitle = findViewById(R.id.tvListSubtitle)
        listScrollView = findViewById(R.id.listScrollView)
        listItemsContainer = findViewById(R.id.listItemsContainer)

        adjustOverlay = findViewById(R.id.adjustOverlay)
        tvAdjustTitle = findViewById(R.id.tvAdjustTitle)
        tvAdjustValue = findViewById(R.id.tvAdjustValue)
        brightnessSegmentsContainer = findViewById(R.id.brightnessSegmentsContainer)
        pbAdjustBar = findViewById(R.id.pbAdjustBar)
        tvAdjustNote = findViewById(R.id.tvAdjustNote)

        tvHudToast = findViewById(R.id.tvHudToast)
        stealthSleepOverlay = findViewById(R.id.stealthSleepOverlay)
    }

    private fun buildBrightnessSegments() {
        brightnessSegmentsContainer.removeAllViews()
        brightnessSegmentViews.clear()
        for (i in 1..LauncherPrefs.MAX_BRIGHTNESS_LEVEL) {
            val seg = View(this).apply {
                isFocusable = false
                setBackgroundResource(R.drawable.bg_segment_off)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                    marginStart = dp(2)
                    marginEnd = dp(2)
                }
            }
            brightnessSegmentViews.add(seg)
            brightnessSegmentsContainer.addView(seg)
        }
    }

    private fun registerSystemReceivers() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction("android.media.VOLUME_CHANGED_ACTION")
        }
        try {
            registerReceiver(systemReceiver, filter)
            receiverRegistered = true
        } catch (_: Exception) {
        }
    }

    private fun applyTextDimAlpha() {
        homeContent.alpha = prefs.textDim.alpha
    }

    private fun applyLayoutModeVisibility() {
        val mode = prefs.layoutMode
        heroMinimal.visibility = if (mode == LayoutMode.MINIMAL) View.VISIBLE else View.GONE
        heroBalanced.visibility = if (mode == LayoutMode.BALANCED) View.VISIBLE else View.GONE
        heroAnalog.visibility = if (mode == LayoutMode.ANALOG) View.VISIBLE else View.GONE
    }

    private fun refreshClockAndStatus() {
        val now = Date()
        val timeText = SimpleDateFormat("HH:mm", Locale.getDefault()).format(now)
        val cal = Calendar.getInstance()
        val dow = when (cal.get(Calendar.DAY_OF_WEEK)) {
            Calendar.MONDAY -> "Thứ Hai"
            Calendar.TUESDAY -> "Thứ Ba"
            Calendar.WEDNESDAY -> "Thứ Tư"
            Calendar.THURSDAY -> "Thứ Năm"
            Calendar.FRIDAY -> "Thứ Sáu"
            Calendar.SATURDAY -> "Thứ Bảy"
            else -> "Chủ Nhật"
        }
        val dowShort = when (cal.get(Calendar.DAY_OF_WEEK)) {
            Calendar.MONDAY -> "T2"
            Calendar.TUESDAY -> "T3"
            Calendar.WEDNESDAY -> "T4"
            Calendar.THURSDAY -> "T5"
            Calendar.FRIDAY -> "T6"
            Calendar.SATURDAY -> "T7"
            else -> "CN"
        }
        val dateShort = SimpleDateFormat("dd/MM", Locale.getDefault()).format(now)
        val dateFull = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(now)

        tvMinimalClock.text = timeText
        tvMinimalDate.text = "$dow, $dateFull"
        tvBalancedClock.text = timeText
        tvBalancedDate.text = "$dowShort, $dateShort"
        tvAnalogDigital.text = timeText
        tvAnalogDate.text = "$dow, $dateShort"
        analogClockView.invalidate()

        lastStatus = SystemStatusHelper.readStatus(this)
        val wifiLabel = when {
            !lastStatus.isWifiEnabled -> getString(R.string.status_wifi_off)
            lastStatus.isWifiConnected -> getString(R.string.status_wifi_on)
            else -> getString(R.string.status_wifi_idle)
        }
        val btLabel = when {
            !lastStatus.isBtEnabled -> getString(R.string.status_bt_off)
            lastStatus.isBtConnected -> getString(R.string.status_bt_conn)
            else -> getString(R.string.status_bt_on)
        }
        tvStatusLeft.text = "$wifiLabel  •  $btLabel"
        tvStatusLeft.setTextColor(
            if (!lastStatus.isWifiEnabled || !lastStatus.isBtEnabled) {
                ContextCompat.getColor(this, R.color.amber_warn)
            } else {
                ContextCompat.getColor(this, R.color.green_mid)
            }
        )

        val volPct = displayAudio.getVolumePercent()
        val chargeMark = if (lastStatus.isCharging) "⚡" else ""
        tvStatusRight.text = "Loa $volPct%  •  Pin ${lastStatus.batteryPercent}%$chargeMark"
        tvAnalogSub.text = "Pin ${lastStatus.batteryPercent}%$chargeMark  •  $wifiLabel / $btLabel"

        val warnNeeded = !lastStatus.isWifiEnabled || !lastStatus.isBtEnabled
        val prevWarnVisible = tvNetworkWarning.visibility == View.VISIBLE
        if (warnNeeded) {
            tvNetworkWarning.text = when {
                !lastStatus.isWifiEnabled && !lastStatus.isBtEnabled -> getString(R.string.warn_both_off)
                !lastStatus.isWifiEnabled -> getString(R.string.warn_wifi_off)
                else -> getString(R.string.warn_bt_off)
            }
            tvNetworkWarning.visibility = View.VISIBLE
        } else {
            tvNetworkWarning.visibility = View.GONE
        }

        if (prevWarnVisible != warnNeeded && screenMode == ScreenMode.HOME && homeSlots.isNotEmpty()) {
            reloadDataAndRebuildHome(keepFocusIndex = true)
        }
    }

    private fun handleNetworkWarningAction() {
        // Ưu tiên kích hoạt lại Sprite để khôi phục đồng thời Wi-Fi & kết nối Hi Rokid
        if (SystemStatusHelper.findOriginalSpriteComponent(this) != null) {
            runSpriteConnectionWarmup(isAutoBoot = false)
            return
        }
        when {
            !lastStatus.isWifiEnabled -> SystemStatusHelper.openWifiEnableHelper(this)
            !lastStatus.isBtEnabled -> SystemStatusHelper.openBluetoothEnableHelper(this)
            else -> showHudToast("Wi-Fi và Bluetooth đều đang bật.")
        }
    }

    private fun reloadDataAndRebuildHome(keepFocusIndex: Boolean) {
        allApps = appRepo.loadAllApps(includeHidden = true)
        applyLayoutModeVisibility()

        val recents = appRepo.getRecentApps(allApps, limit = 2)
        tvRecentPreview.text = if (recents.isEmpty()) {
            "Chưa có lịch sử"
        } else {
            recents.joinToString("\n") { "• ${it.displayLabel}" }
        }

        homeSlots.clear()
        if (tvNetworkWarning.visibility == View.VISIBLE) {
            homeSlots.add(
                HomeFocusSlot(
                    container = tvNetworkWarning,
                    normalBg = R.drawable.bg_warning_banner_normal,
                    focusedBg = R.drawable.bg_warning_banner_focused,
                    onActivate = { handleNetworkWarningAction() }
                )
            )
        }

        buildPinnedGrid(appRepo.getPinnedApps(allApps))
        buildQuickBar()

        homeFocusIndex = if (keepFocusIndex && homeSlots.isNotEmpty()) {
            homeFocusIndex.coerceIn(0, homeSlots.lastIndex)
        } else {
            0
        }
        renderHomeFocus()
    }

    private fun buildPinnedGrid(pinned: List<AppEntry>) {
        pinnedGridContainer.removeAllViews()
        if (pinned.isEmpty()) {
            val emptyTv = TextView(this).apply {
                text = getString(R.string.empty_pinned)
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.green_mid))
                textSize = 12.5f
                gravity = Gravity.CENTER
                isFocusable = false
                setPadding(dp(10), dp(18), dp(10), dp(18))
            }
            pinnedGridContainer.addView(emptyTv)
            return
        }

        val rows = pinned.chunked(2)
        for ((rowIdx, rowApps) in rows.withIndex()) {
            val rowLayout = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                isFocusable = false
                setBackgroundColor(Color.TRANSPARENT)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (rowIdx > 0) topMargin = dp(8)
                }
            }

            for (colIdx in 0 until 2) {
                if (colIdx < rowApps.size) {
                    val app = rowApps[colIdx]
                    val card = createPinnedCardView(app)
                    val lp = LinearLayout.LayoutParams(0, dp(48), 1f).apply {
                        if (colIdx == 0) marginEnd = dp(4) else marginStart = dp(4)
                    }
                    card.layoutParams = lp
                    val titleView = card.findViewWithTag<TextView>("label")
                    val slotIdx = homeSlots.size
                    card.setOnClickListener {
                        homeFocusIndex = slotIdx
                        renderHomeFocus()
                        launchAppEntry(app)
                    }
                    homeSlots.add(
                        HomeFocusSlot(
                            container = card,
                            normalBg = R.drawable.bg_dock_item_normal,
                            focusedBg = R.drawable.bg_dock_item_focused,
                            titleView = titleView,
                            onActivate = { launchAppEntry(app) }
                        )
                    )
                    rowLayout.addView(card)
                } else {
                    val spacer = View(this).apply {
                        layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f).apply {
                            marginStart = dp(4)
                        }
                        visibility = View.INVISIBLE
                    }
                    rowLayout.addView(spacer)
                }
            }
            pinnedGridContainer.addView(rowLayout)
        }
    }

    private fun createPinnedCardView(app: AppEntry): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = false
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_dock_item_normal)
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        val iconView = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(26), dp(26)).apply {
                marginEnd = dp(8)
            }
            scaleType = ImageView.ScaleType.FIT_CENTER
            isFocusable = false
            if (app.icon != null) setImageDrawable(app.icon)
            else setImageResource(R.drawable.ic_apps)
        }
        val label = TextView(this).apply {
            tag = "label"
            text = app.displayLabel
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.green_mid))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            isFocusable = false
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        card.addView(iconView)
        card.addView(label)
        return card
    }

    private fun buildQuickBar() {
        quickBarContainer.removeAllViews()
        quickVolTextView = null
        quickBrightTextView = null
        quickTimeoutTextView = null

        val items = listOf(
            Triple(R.drawable.ic_apps, getString(R.string.quick_all_apps)) { openAllAppsList() },
            Triple(R.drawable.ic_brightness, getString(R.string.quick_brightness)) { openAdjustOverlay(ScreenMode.ADJUST_BRIGHTNESS) },
            Triple(R.drawable.ic_volume, getString(R.string.quick_volume)) { openAdjustOverlay(ScreenMode.ADJUST_VOLUME) },
            Triple(R.drawable.ic_timeout, getString(R.string.quick_timeout)) { openTimeoutPicker() },
            Triple(R.drawable.ic_settings, getString(R.string.quick_settings)) { openSettingsMenu() }
        )

        items.forEachIndexed { idx, (iconRes, _, action) ->
            val btn = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                isFocusable = false
                background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_quick_btn_normal)
                setPadding(dp(2), dp(6), dp(2), dp(6))
                layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f).apply {
                    if (idx > 0) marginStart = dp(3)
                    if (idx < items.lastIndex) marginEnd = dp(3)
                }
            }
            val iv = ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(16), dp(16))
                setImageResource(iconRes)
                isFocusable = false
            }
            val tv = TextView(this).apply {
                textSize = 9.2f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER
                isFocusable = false
                setTypeface(null, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.green_mid))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(2) }
            }
            when (idx) {
                0 -> tv.text = getString(R.string.quick_all_apps)
                1 -> quickBrightTextView = tv
                2 -> quickVolTextView = tv
                3 -> quickTimeoutTextView = tv
                4 -> tv.text = getString(R.string.quick_settings)
            }
            btn.addView(iv)
            btn.addView(tv)

            val slotIdx = homeSlots.size
            btn.setOnClickListener {
                homeFocusIndex = slotIdx
                renderHomeFocus()
                action()
            }
            homeSlots.add(
                HomeFocusSlot(
                    container = btn,
                    normalBg = R.drawable.bg_quick_btn_normal,
                    focusedBg = R.drawable.bg_quick_btn_focused,
                    titleView = tv,
                    iconView = iv,
                    onActivate = action
                )
            )
            quickBarContainer.addView(btn)
        }
        updateQuickButtonDynamicLabels()
    }

    private fun updateQuickButtonDynamicLabels() {
        quickBrightTextView?.text = "${prefs.brightnessLevel}/${LauncherPrefs.MAX_BRIGHTNESS_LEVEL}"
        quickVolTextView?.text = "${displayAudio.getVolumePercent()}%"
        quickTimeoutTextView?.text = prefs.screenTimeout.shortLabel
    }

    private fun renderHomeFocus() {
        val bright = ContextCompat.getColor(this, R.color.green_bright)
        val mid = ContextCompat.getColor(this, R.color.green_mid)
        homeSlots.forEachIndexed { idx, slot ->
            val focused = idx == homeFocusIndex
            slot.container.setBackgroundResource(if (focused) slot.focusedBg else slot.normalBg)
            slot.titleView?.setTextColor(if (focused) bright else mid)
            slot.iconView?.setColorFilter(if (focused) bright else mid)
        }
    }

    private fun launchAppEntry(app: AppEntry) {
        val ok = appRepo.launchApp(app)
        if (!ok) {
            showHudToast("Không mở được ${app.displayLabel}")
        }
    }

    // ==================== HỘP CHỈNH ĐỘ SÁNG (15 VẠCH) & ÂM LƯỢNG ====================
    private fun openAdjustOverlay(mode: ScreenMode) {
        screenMode = mode
        listOverlay.visibility = View.GONE
        adjustOverlay.visibility = View.VISIBLE
        adjustOverlay.bringToFront()
        renderAdjustOverlay()
        resetAutoCloseAdjust()
        handler.removeCallbacks(idleSleepRunnable)
    }

    private fun renderAdjustOverlay() {
        if (screenMode == ScreenMode.ADJUST_BRIGHTNESS) {
            val lvl = prefs.brightnessLevel
            tvAdjustTitle.text = getString(R.string.title_brightness)
            tvAdjustValue.text = "$lvl / ${LauncherPrefs.MAX_BRIGHTNESS_LEVEL}"
            brightnessSegmentsContainer.visibility = View.VISIBLE
            pbAdjustBar.visibility = View.GONE
            brightnessSegmentViews.forEachIndexed { idx, v ->
                v.setBackgroundResource(
                    if (idx < lvl) R.drawable.bg_segment_on else R.drawable.bg_segment_off
                )
            }
            val modeText = if (displayAudio.canWriteSystemSettings()) {
                getString(R.string.mode_system_brightness)
            } else {
                getString(R.string.mode_window_brightness)
            }
            tvAdjustNote.text = "$modeText\n${getString(R.string.hint_adjust)}"
        } else if (screenMode == ScreenMode.ADJUST_VOLUME) {
            val pct = displayAudio.getVolumePercent()
            tvAdjustTitle.text = getString(R.string.title_volume)
            tvAdjustValue.text = "$pct%"
            brightnessSegmentsContainer.visibility = View.GONE
            pbAdjustBar.visibility = View.VISIBLE
            pbAdjustBar.progress = pct
            tvAdjustNote.text = getString(R.string.hint_adjust)
        }
    }

    private fun stepAdjustValue(delta: Int) {
        if (screenMode == ScreenMode.ADJUST_BRIGHTNESS) {
            val next = (prefs.brightnessLevel + delta).coerceIn(
                LauncherPrefs.MIN_BRIGHTNESS_LEVEL,
                LauncherPrefs.MAX_BRIGHTNESS_LEVEL
            )
            prefs.brightnessLevel = next
            displayAudio.applyBrightnessLevel(this, next)
            renderAdjustOverlay()
            updateQuickButtonDynamicLabels()
        } else if (screenMode == ScreenMode.ADJUST_VOLUME) {
            displayAudio.stepVolume(delta)
            renderAdjustOverlay()
            updateQuickButtonDynamicLabels()
            refreshClockAndStatus()
        }
        resetAutoCloseAdjust()
    }

    private fun resetAutoCloseAdjust() {
        handler.removeCallbacks(autoCloseAdjustRunnable)
        handler.postDelayed(autoCloseAdjustRunnable, 3000L)
    }

    private fun closeAdjustOverlay() {
        handler.removeCallbacks(autoCloseAdjustRunnable)
        adjustOverlay.visibility = View.GONE
        screenMode = ScreenMode.HOME
        resetIdleSleepTimer()
    }

    // ==================== DANH SÁCH OVERLAY (APP / CÀI ĐẶT / QUẢN LÝ) ====================
    private fun showListMenu(
        kind: ListKind,
        title: String,
        subtitle: String,
        items: List<SimpleMenuItem>,
        initialFocus: Int = 0
    ) {
        screenMode = ScreenMode.LIST_OVERLAY
        currentListKind = kind
        adjustOverlay.visibility = View.GONE
        handler.removeCallbacks(autoCloseAdjustRunnable)
        handler.removeCallbacks(idleSleepRunnable)

        tvListTitle.text = title
        tvListSubtitle.text = subtitle
        listOverlay.visibility = View.VISIBLE
        listOverlay.bringToFront()

        activeListItems.clear()
        activeListItems.addAll(items)
        activeListRowViews.clear()
        listItemsContainer.removeAllViews()

        items.forEachIndexed { idx, item ->
            if (item.isHeader) {
                val hdr = TextView(this).apply {
                    text = item.title
                    textSize = 10.5f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(this@MainActivity, R.color.green_muted))
                    setPadding(dp(4), dp(10), dp(4), dp(4))
                    isFocusable = false
                }
                listItemsContainer.addView(hdr)
                activeListRowViews.add(hdr)
            } else {
                val row = createListRowView(item)
                row.setOnClickListener {
                    listFocusIndex = idx
                    renderListFocus()
                    item.onSelect?.invoke()
                }
                listItemsContainer.addView(row)
                activeListRowViews.add(row)
            }
        }

        listFocusIndex = findNearestSelectableIndex(initialFocus, +1)
        renderListFocus()
        listScrollView.scrollTo(0, 0)
    }

    private fun createListRowView(item: SimpleMenuItem): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = false
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_list_item_normal)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(5) }
        }
        if (item.icon != null) {
            val iv = ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(10) }
                setImageDrawable(item.icon)
                scaleType = ImageView.ScaleType.FIT_CENTER
                isFocusable = false
            }
            row.addView(iv)
        }
        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isFocusable = false
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val titleTv = TextView(this).apply {
            tag = "title"
            text = item.title
            textSize = 13.5f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTypeface(null, if (item.isHighlighted) Typeface.BOLD else Typeface.NORMAL)
            setTextColor(
                ContextCompat.getColor(
                    this@MainActivity,
                    if (item.isHighlighted) R.color.green_bright else R.color.green_mid
                )
            )
            isFocusable = false
        }
        textCol.addView(titleTv)
        if (item.subtitle.isNotBlank()) {
            val subTv = TextView(this).apply {
                tag = "sub"
                text = item.subtitle
                textSize = 10.5f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.green_muted))
                isFocusable = false
            }
            textCol.addView(subTv)
        }
        row.addView(textCol)
        return row
    }

    private fun findNearestSelectableIndex(start: Int, dir: Int): Int {
        if (activeListItems.isEmpty()) return 0
        var i = ((start % activeListItems.size) + activeListItems.size) % activeListItems.size
        repeat(activeListItems.size) {
            if (!activeListItems[i].isHeader) return i
            i = ((i + dir) % activeListItems.size + activeListItems.size) % activeListItems.size
        }
        return 0
    }

    private fun renderListFocus() {
        val bright = ContextCompat.getColor(this, R.color.green_bright)
        val mid = ContextCompat.getColor(this, R.color.green_mid)
        activeListRowViews.forEachIndexed { idx, view ->
            val item = activeListItems.getOrNull(idx) ?: return@forEachIndexed
            if (item.isHeader) return@forEachIndexed
            val focused = idx == listFocusIndex
            view.setBackgroundResource(
                if (focused) R.drawable.bg_list_item_focused else R.drawable.bg_list_item_normal
            )
            val titleTv = view.findViewWithTag<TextView>("title")
            titleTv?.setTextColor(if (focused || item.isHighlighted) bright else mid)
            titleTv?.setTypeface(null, if (focused || item.isHighlighted) Typeface.BOLD else Typeface.NORMAL)
        }

        val focusedView = activeListRowViews.getOrNull(listFocusIndex) ?: return
        focusedView.post {
            val targetY = (focusedView.top - listScrollView.height / 3).coerceAtLeast(0)
            listScrollView.smoothScrollTo(0, targetY)
        }
    }

    private fun openAllAppsList() {
        allApps = appRepo.loadAllApps(includeHidden = true)
        val visible = allApps.filterNot { it.isHidden }
        val recents = appRepo.getRecentApps(allApps, limit = 3)

        val items = mutableListOf<SimpleMenuItem>()
        items.add(SimpleMenuItem("back", getString(R.string.back_home)) { returnToHome() })

        if (recents.isNotEmpty()) {
            items.add(SimpleMenuItem("hdr_recent", getString(R.string.section_recent), isHeader = true))
            recents.forEach { app ->
                items.add(
                    SimpleMenuItem(
                        id = "rec_${app.packageName}",
                        title = app.displayLabel,
                        subtitle = if (app.isPinned) "Đã ghim" else "",
                        icon = app.icon,
                        isHighlighted = true,
                        onSelect = {
                            launchAppEntry(app)
                            returnToHome()
                        }
                    )
                )
            }
        }

        items.add(
            SimpleMenuItem(
                "hdr_all",
                "${getString(R.string.section_all_apps)} (${visible.size})",
                isHeader = true
            )
        )
        visible.forEach { app ->
            val sub = buildString {
                if (app.isPinned) append("★ Đã ghim")
                if (app.hasDuplicateName) {
                    if (isNotEmpty()) append(" • ")
                    append(app.shortPkgHint)
                }
            }
            items.add(
                SimpleMenuItem(
                    id = "app_${app.packageName}",
                    title = app.displayLabel,
                    subtitle = sub,
                    icon = app.icon,
                    onSelect = {
                        launchAppEntry(app)
                        returnToHome()
                    }
                )
            )
        }

        showListMenu(
            kind = ListKind.ALL_APPS,
            title = getString(R.string.section_all_apps),
            subtitle = getString(R.string.hint_list),
            items = items,
            initialFocus = 1
        )
    }

    private fun openTimeoutPicker() {
        val current = prefs.screenTimeout
        val items = mutableListOf<SimpleMenuItem>()
        ScreenTimeoutOption.entries.forEach { opt ->
            items.add(
                SimpleMenuItem(
                    id = opt.id,
                    title = (if (opt == current) "● " else "○ ") + opt.label,
                    subtitle = if (opt == ScreenTimeoutOption.ALWAYS) "Giữ màn hình luôn bật" else "Tự tắt khi không thao tác",
                    isHighlighted = opt == current,
                    onSelect = {
                        prefs.screenTimeout = opt
                        displayAudio.applyScreenTimeout(this, opt)
                        updateQuickButtonDynamicLabels()
                        showHudToast("Hẹn tắt màn hình: ${opt.label}")
                        returnToHome()
                    }
                )
            )
        }
        items.add(SimpleMenuItem("back", getString(R.string.back_home)) { returnToHome() })
        val curIdx = ScreenTimeoutOption.entries.indexOf(current).coerceAtLeast(0)
        showListMenu(
            kind = ListKind.TIMEOUT_PICKER,
            title = getString(R.string.title_timeout),
            subtitle = "Chọn thời gian chờ rồi chạm xác nhận",
            items = items,
            initialFocus = curIdx
        )
    }

    private fun openSettingsMenu() {
        val hiddenCount = prefs.getHiddenPackages().size
        val pinnedCount = prefs.getPinnedPackages().size
        val canWrite = displayAudio.canWriteSystemSettings()
        val canOverlay = SystemStatusHelper.canDrawOverlays(this)
        val items = listOf(
            SimpleMenuItem(
                "warmup_now",
                "Kích hoạt Wi-Fi & Hi Rokid ngay",
                "Mở thoáng Màn hình Sprite 4s để nối điện thoại rồi tự về Home",
                isHighlighted = !lastStatus.isWifiEnabled || !lastStatus.isBtEnabled
            ) {
                returnToHome()
                runSpriteConnectionWarmup(isAutoBoot = false)
            },
            SimpleMenuItem(
                "auto_warmup",
                "Tự kích hoạt Hi Rokid khi bật máy: ${if (prefs.autoWarmupSpriteOnBoot) "Bật" else "Tắt"}",
                "Khắc phục lỗi mất Wi-Fi/Hi Rokid sau khi khởi động lại kính"
            ) {
                prefs.autoWarmupSpriteOnBoot = !prefs.autoWarmupSpriteOnBoot
                showHudToast("Tự kích hoạt khi bật máy: ${if (prefs.autoWarmupSpriteOnBoot) "Bật" else "Tắt"}")
                openSettingsMenu()
            },
            SimpleMenuItem(
                "overlay_perm",
                "Quyền tự quay về Home sau khởi động",
                if (canOverlay) "Đã cấp (tự kéo về Rokid Home sau 4s)" else "Chưa cấp (bấm mở Cài đặt cấp quyền)"
            ) {
                SystemStatusHelper.openOverlayPermission(this)
            },
            SimpleMenuItem(
                "bright_perm",
                "Quyền đồng bộ độ sáng 15 mức & tắt màn",
                if (canWrite) "Đã cấp (áp cho cả thông báo đi đường)" else "Chưa cấp (bấm mở Cài đặt cấp quyền)"
            ) {
                displayAudio.openWriteSettingsPermission(this)
            },
            SimpleMenuItem(
                "manage",
                "Quản lý ứng dụng",
                "Ghim $pinnedCount/${LauncherPrefs.MAX_PINNED} • Đã ẩn $hiddenCount • Đổi tên ngắn"
            ) { openManageAppsList() },
            SimpleMenuItem(
                "unhide_all",
                "Hiện lại tất cả app đã ẩn",
                if (hiddenCount == 0) "Hiện không có app nào bị ẩn" else "Khôi phục $hiddenCount ứng dụng"
            ) {
                prefs.clearAllHidden()
                showHudToast("Đã hiện lại toàn bộ ứng dụng.")
                openSettingsMenu()
            },
            SimpleMenuItem(
                "layout",
                "Kiểu bố cục: ${prefs.layoutMode.label}",
                "Đổi 1 chạm giữa Tối giản / Cân đối / Đồng hồ kim"
            ) { openLayoutPicker() },
            SimpleMenuItem(
                "invert_swipe",
                "Đảo chiều vuốt gọng kính: ${if (prefs.invertSwipe) "Bật" else "Tắt"}",
                "Dùng nếu hướng vuốt tiến/lùi bị ngược tay"
            ) {
                prefs.invertSwipe = !prefs.invertSwipe
                showHudToast("Đảo chiều vuốt: ${if (prefs.invertSwipe) "Bật" else "Tắt"}")
                openSettingsMenu()
            },
            SimpleMenuItem(
                "text_dim",
                "Độ sáng chữ: ${prefs.textDim.label}",
                "Chỉnh dịu mắt khi đeo buổi tối"
            ) { openTextDimPicker() },
            SimpleMenuItem(
                "update",
                if (isCheckingUpdate) "Đang kiểm tra cập nhật..." else "Kiểm tra cập nhật (GitHub)",
                "Kho: ${prefs.updateRepoSlug}"
            ) { triggerUpdateCheck() },
            SimpleMenuItem(
                "home_settings",
                "Đổi màn hình chính mặc định",
                "Mở chọn giữa Rokid Home và Màn hình Sprite"
            ) {
                SystemStatusHelper.openHomeSettings(this)
            },
            SimpleMenuItem(
                "open_sprite",
                "Mở Màn hình Sprite gốc",
                "Tạm mở giao diện gốc của kính Rokid"
            ) {
                if (!SystemStatusHelper.openOriginalSpriteHome(this)) {
                    showHudToast("Không tìm thấy Màn hình Sprite gốc.")
                }
            },
            SimpleMenuItem(
                "android_settings",
                "Cài đặt Android",
                "Đổi mạng Wi-Fi mới, bộ nhớ, thiết bị..."
            ) {
                SystemStatusHelper.openAndroidSettings(this)
            },
            SimpleMenuItem(
                "info",
                "Thông tin & phiên bản",
                "Rokid Home v${BuildConfig.VERSION_NAME} (không cần ADB)"
            ) { openInfoScreen() },
            SimpleMenuItem("back", getString(R.string.back_home)) { returnToHome() }
        )

        showListMenu(
            kind = ListKind.SETTINGS,
            title = getString(R.string.title_settings),
            subtitle = "Nền trong suốt Micro-LED • Thang độ sáng 15 vạch",
            items = items,
            initialFocus = 0
        )
    }

    private fun openLayoutPicker() {
        val current = prefs.layoutMode
        val items = mutableListOf<SimpleMenuItem>()
        LayoutMode.entries.forEach { mode ->
            val desc = when (mode) {
                LayoutMode.MINIMAL -> getString(R.string.layout_minimal)
                LayoutMode.BALANCED -> getString(R.string.layout_balanced)
                LayoutMode.ANALOG -> getString(R.string.layout_analog)
            }
            items.add(
                SimpleMenuItem(
                    id = mode.id,
                    title = (if (mode == current) "● " else "○ ") + mode.label,
                    subtitle = desc,
                    isHighlighted = mode == current,
                    onSelect = {
                        prefs.layoutMode = mode
                        showHudToast("Đã chuyển sang bố cục: ${mode.label}")
                        returnToHome()
                    }
                )
            )
        }
        items.add(SimpleMenuItem("back", getString(R.string.back_prev)) { openSettingsMenu() })
        showListMenu(
            kind = ListKind.LAYOUT_PICKER,
            title = getString(R.string.title_layout),
            subtitle = "Không cần chuột — chọn 1 chạm là áp dụng",
            items = items,
            initialFocus = LayoutMode.entries.indexOf(current).coerceAtLeast(0)
        )
    }

    private fun openTextDimPicker() {
        val current = prefs.textDim
        val items = mutableListOf<SimpleMenuItem>()
        TextDimOption.entries.forEach { opt ->
            items.add(
                SimpleMenuItem(
                    id = opt.id,
                    title = (if (opt == current) "● " else "○ ") + opt.label,
                    isHighlighted = opt == current,
                    onSelect = {
                        prefs.textDim = opt
                        applyTextDimAlpha()
                        showHudToast("Độ sáng chữ: ${opt.label}")
                        openSettingsMenu()
                    }
                )
            )
        }
        items.add(SimpleMenuItem("back", getString(R.string.back_prev)) { openSettingsMenu() })
        showListMenu(
            kind = ListKind.TEXT_DIM_PICKER,
            title = getString(R.string.title_text_dim),
            subtitle = "Giảm chói Micro-LED ban đêm",
            items = items,
            initialFocus = TextDimOption.entries.indexOf(current).coerceAtLeast(0)
        )
    }

    private fun openManageAppsList() {
        allApps = appRepo.loadAllApps(includeHidden = true)
        val sorted = allApps.sortedWith(
            compareByDescending<AppEntry> { it.isPinned }
                .thenBy { it.isHidden }
                .thenBy { it.displayLabel.lowercase(Locale.ROOT) }
        )

        val items = mutableListOf<SimpleMenuItem>()
        items.add(SimpleMenuItem("back", getString(R.string.back_prev)) { openSettingsMenu() })
        sorted.forEach { app ->
            val badge = when {
                app.isPinned -> "★ "
                app.isHidden -> "[Ẩn] "
                else -> ""
            }
            val sub = buildString {
                if (app.displayLabel != app.originalLabel) {
                    append("Gốc: ${app.originalLabel}")
                }
                if (app.hasDuplicateName || isEmpty()) {
                    if (isNotEmpty()) append(" • ")
                    append(app.shortPkgHint)
                }
            }
            items.add(
                SimpleMenuItem(
                    id = "m_${app.packageName}",
                    title = "$badge${app.displayLabel}",
                    subtitle = sub,
                    icon = app.icon,
                    isHighlighted = app.isPinned,
                    onSelect = { openSingleAppActions(app) }
                )
            )
        }

        showListMenu(
            kind = ListKind.MANAGE_APPS,
            title = getString(R.string.title_manage_apps),
            subtitle = "Chạm 1 ứng dụng để Ghim / Đổi thứ tự / Đổi tên / Ẩn",
            items = items,
            initialFocus = if (items.size > 1) 1 else 0
        )
    }

    private fun openSingleAppActions(app: AppEntry) {
        selectedManageApp = app
        val items = mutableListOf<SimpleMenuItem>()

        items.add(
            SimpleMenuItem(
                "pin",
                if (app.isPinned) "Bỏ ghim khỏi màn hình chính" else "Ghim lên màn hình chính",
                "Hiện đang ghim ${prefs.getPinnedPackages().size}/${LauncherPrefs.MAX_PINNED}"
            ) {
                try {
                    val pinnedNow = prefs.togglePin(app.packageName)
                    showHudToast(if (pinnedNow) "Đã ghim ${app.displayLabel}" else "Đã bỏ ghim ${app.displayLabel}")
                    openManageAppsList()
                } catch (e: Exception) {
                    showHudToast(e.message ?: "Đã đầy số app ghim.")
                }
            }
        )

        if (app.isPinned) {
            items.add(
                SimpleMenuItem("up", "Đưa lên trước") {
                    prefs.movePinned(app.packageName, -1)
                    showHudToast("Đã chuyển vị trí lên trước.")
                    openManageAppsList()
                }
            )
            items.add(
                SimpleMenuItem("down", "Đẩy xuống sau") {
                    prefs.movePinned(app.packageName, +1)
                    showHudToast("Đã chuyển vị trí xuống sau.")
                    openManageAppsList()
                }
            )
        }

        items.add(
            SimpleMenuItem(
                "alias",
                "Đổi tên ngắn hiển thị",
                "Hiện tại: ${app.displayLabel}"
            ) { openAliasPicker(app) }
        )

        items.add(
            SimpleMenuItem(
                "hide",
                if (app.isHidden) "Hiện lại ứng dụng này" else "Ẩn ứng dụng rác / trùng",
                if (app.isHidden) "Đưa trở lại danh sách Tất cả app" else "Không hiện trên Home & danh sách app"
            ) {
                prefs.setHidden(app.packageName, !app.isHidden)
                showHudToast(if (!app.isHidden) "Đã ẩn ${app.displayLabel}" else "Đã hiện lại ${app.displayLabel}")
                openManageAppsList()
            }
        )

        items.add(
            SimpleMenuItem("open_now", "Mở thử ứng dụng này") {
                launchAppEntry(app)
                returnToHome()
            }
        )

        items.add(SimpleMenuItem("back", getString(R.string.back_prev)) { openManageAppsList() })

        showListMenu(
            kind = ListKind.APP_ACTIONS,
            title = app.displayLabel,
            subtitle = app.packageName,
            items = items,
            initialFocus = 0
        )
    }

    private fun openAliasPicker(app: AppEntry) {
        val items = mutableListOf<SimpleMenuItem>()
        items.add(
            SimpleMenuItem(
                "reset_orig",
                "Dùng lại tên gốc (${app.originalLabel})",
                "Xóa tên ngắn tùy chỉnh"
            ) {
                prefs.setAlias(app.packageName, null)
                showHudToast("Đã khôi phục tên gốc.")
                openManageAppsList()
            }
        )
        items.add(
            SimpleMenuItem(
                "custom_input",
                "Nhập tên tùy ý (bàn phím / chuột)...",
                "Gõ bất kỳ tên nào bạn muốn"
            ) { showCustomAliasDialog(app) }
        )
        items.add(SimpleMenuItem("hdr_presets", "GỢI Ý TÊN NGẮN", isHeader = true))
        AliasPresets.quickAliasChoices.forEach { alias ->
            items.add(
                SimpleMenuItem(
                    id = "al_$alias",
                    title = alias,
                    isHighlighted = app.displayLabel == alias,
                    onSelect = {
                        prefs.setAlias(app.packageName, alias)
                        showHudToast("Đã đổi tên thành: $alias")
                        openManageAppsList()
                    }
                )
            )
        }
        items.add(SimpleMenuItem("back", getString(R.string.back_prev)) { openSingleAppActions(app) })

        showListMenu(
            kind = ListKind.ALIAS_PICKER,
            title = getString(R.string.title_alias_picker),
            subtitle = app.originalLabel,
            items = items,
            initialFocus = 0
        )
    }

    private fun showCustomAliasDialog(app: AppEntry) {
        val input = EditText(this).apply {
            setText(app.displayLabel)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            hint = "Ví dụ: YouTube, Nhạc..."
            setSingleLine(true)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        AlertDialog.Builder(this)
            .setTitle("Đổi tên ngắn cho ${app.originalLabel}")
            .setView(input)
            .setPositiveButton("Lưu") { _, _ ->
                val txt = input.text.toString().trim()
                if (txt.isNotEmpty()) {
                    prefs.setAlias(app.packageName, txt)
                    showHudToast("Đã đổi tên thành: $txt")
                    openManageAppsList()
                }
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun openInfoScreen() {
        val items = listOf(
            SimpleMenuItem("v", "Rokid Home v${BuildConfig.VERSION_NAME}", "Mã gói: ${BuildConfig.APPLICATION_ID}"),
            SimpleMenuItem("ai", "AI gốc & Micro", "Không xin quyền mic, không chiếm phím nhấn giữ"),
            SimpleMenuItem("net", "Wi-Fi & Hi Rokid", "Tự mở thoáng Sprite khi bật máy để khởi động kết nối"),
            SimpleMenuItem("br", "Độ sáng 15 vạch", "Mặc định 7/15 • Nền đen #000000 trong suốt hoàn toàn"),
            SimpleMenuItem("back", getString(R.string.back_prev)) { openSettingsMenu() }
        )
        showListMenu(
            kind = ListKind.INFO,
            title = getString(R.string.title_info),
            subtitle = "Thiết kế tối ưu cho Rokid RV101 (480×640)",
            items = items,
            initialFocus = 4
        )
    }

    private fun triggerUpdateCheck() {
        if (isCheckingUpdate) return
        isCheckingUpdate = true
        showHudToast("Đang kiểm tra bản mới...")
        scope.launch {
            val res = AppUpdateManager.checkLatestRelease(prefs.updateRepoSlug, BuildConfig.VERSION_NAME)
            isCheckingUpdate = false
            res.onSuccess { info ->
                if (!info.isNewer) {
                    showHudToast("Đang dùng bản mới nhất (v${BuildConfig.VERSION_NAME})")
                    return@onSuccess
                }
                showHudToast("Đang tải ${info.tagName}...")
                val dl = AppUpdateManager.downloadAndInstall(this@MainActivity, info)
                dl.onSuccess { apk ->
                    try {
                        AppUpdateManager.launchInstaller(this@MainActivity, apk)
                    } catch (e: Exception) {
                        showHudToast("Lỗi mở cài đặt: ${e.message}")
                    }
                }.onFailure { err ->
                    showHudToast(err.message ?: "Tải bản cập nhật lỗi.")
                }
            }.onFailure { err ->
                showHudToast(err.message ?: "Không kiểm tra được bản cập nhật.")
            }
        }
    }

    private fun handleListBack() {
        when (currentListKind) {
            ListKind.APP_ACTIONS -> openManageAppsList()
            ListKind.ALIAS_PICKER -> {
                val app = selectedManageApp
                if (app != null) openSingleAppActions(app) else openManageAppsList()
            }
            ListKind.MANAGE_APPS,
            ListKind.LAYOUT_PICKER,
            ListKind.TEXT_DIM_PICKER,
            ListKind.INFO -> openSettingsMenu()
            else -> returnToHome()
        }
    }

    private fun returnToHome() {
        screenMode = ScreenMode.HOME
        currentListKind = ListKind.NONE
        listOverlay.visibility = View.GONE
        adjustOverlay.visibility = View.GONE
        stealthSleepOverlay.visibility = View.GONE
        handler.removeCallbacks(autoCloseAdjustRunnable)
        reloadDataAndRebuildHome(keepFocusIndex = true)
        refreshClockAndStatus()
        resetIdleSleepTimer()
    }

    private fun enterStealthSleep() {
        screenMode = ScreenMode.SLEEP_BLACK
        stealthSleepOverlay.visibility = View.VISIBLE
        stealthSleepOverlay.bringToFront()
    }

    private fun wakeFromStealthSleep() {
        stealthSleepOverlay.visibility = View.GONE
        screenMode = ScreenMode.HOME
        refreshClockAndStatus()
        resetIdleSleepTimer()
    }

    private fun resetIdleSleepTimer() {
        handler.removeCallbacks(idleSleepRunnable)
        scheduleIdleSleepTimer()
    }

    private fun scheduleIdleSleepTimer() {
        if (screenMode == ScreenMode.HOME &&
            prefs.screenTimeout != ScreenTimeoutOption.ALWAYS &&
            !displayAudio.canWriteSystemSettings()
        ) {
            handler.postDelayed(idleSleepRunnable, prefs.screenTimeout.ms)
        }
    }

    private fun showHudToast(msg: String, durationMs: Long = 2400L) {
        tvHudToast.text = msg
        tvHudToast.visibility = View.VISIBLE
        tvHudToast.bringToFront()
        handler.removeCallbacks(hideToastRunnable)
        handler.postDelayed(hideToastRunnable, durationMs)
    }

    // ==================== BỘ BẮT PHÍM TRUNG TÂM CHO GỌNG KÍNH RV101 ====================
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val action = keyHelper.mapEvent(event, invertSwipe = prefs.invertSwipe)
        if (action == RokidKeyHelper.Action.PASS_THROUGH) {
            return super.dispatchKeyEvent(event)
        }

        if (screenMode == ScreenMode.SLEEP_BLACK) {
            if (action == RokidKeyHelper.Action.SELECT ||
                action == RokidKeyHelper.Action.NEXT ||
                action == RokidKeyHelper.Action.PREV ||
                action == RokidKeyHelper.Action.BACK
            ) {
                wakeFromStealthSleep()
            }
            return true
        }

        when (screenMode) {
            ScreenMode.HOME -> {
                resetIdleSleepTimer()
                when (action) {
                    RokidKeyHelper.Action.NEXT -> {
                        if (homeSlots.isNotEmpty()) {
                            homeFocusIndex = (homeFocusIndex + 1) % homeSlots.size
                            renderHomeFocus()
                        }
                    }
                    RokidKeyHelper.Action.PREV -> {
                        if (homeSlots.isNotEmpty()) {
                            homeFocusIndex = (homeFocusIndex - 1 + homeSlots.size) % homeSlots.size
                            renderHomeFocus()
                        }
                    }
                    RokidKeyHelper.Action.SELECT -> {
                        homeSlots.getOrNull(homeFocusIndex)?.onActivate?.invoke()
                    }
                    RokidKeyHelper.Action.DOUBLE_TAP -> Unit
                    RokidKeyHelper.Action.BACK -> {
                        if (homeFocusIndex != 0 && homeSlots.isNotEmpty()) {
                            homeFocusIndex = 0
                            renderHomeFocus()
                        }
                    }
                    else -> Unit
                }
            }

            ScreenMode.ADJUST_BRIGHTNESS, ScreenMode.ADJUST_VOLUME -> {
                when (action) {
                    RokidKeyHelper.Action.NEXT -> stepAdjustValue(+1)
                    RokidKeyHelper.Action.PREV -> stepAdjustValue(-1)
                    RokidKeyHelper.Action.SELECT,
                    RokidKeyHelper.Action.DOUBLE_TAP,
                    RokidKeyHelper.Action.BACK -> closeAdjustOverlay()
                    else -> Unit
                }
            }

            ScreenMode.LIST_OVERLAY -> {
                when (action) {
                    RokidKeyHelper.Action.NEXT -> {
                        if (activeListItems.isNotEmpty()) {
                            listFocusIndex = findNearestSelectableIndex(listFocusIndex + 1, +1)
                            renderListFocus()
                        }
                    }
                    RokidKeyHelper.Action.PREV -> {
                        if (activeListItems.isNotEmpty()) {
                            listFocusIndex = findNearestSelectableIndex(listFocusIndex - 1, -1)
                            renderListFocus()
                        }
                    }
                    RokidKeyHelper.Action.SELECT -> {
                        activeListItems.getOrNull(listFocusIndex)?.onSelect?.invoke()
                    }
                    RokidKeyHelper.Action.DOUBLE_TAP,
                    RokidKeyHelper.Action.BACK -> handleListBack()
                    else -> Unit
                }
            }

            ScreenMode.SLEEP_BLACK -> Unit
        }
        return true
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
