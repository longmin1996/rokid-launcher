package vn.minlab.rokidlauncher.util

import android.os.SystemClock
import android.view.KeyEvent

/**
 * Bộ bắt phím chuyên dụng cho kính Rokid RV101:
 * - Mã 183: Vuốt tiến (hỗ trợ đảo chiều tùy chọn)
 * - Mã 184: Vuốt lùi
 * - Mã 202: Chạm chọn — CHỈ nhận chạm ngắn (< 420ms) ở ACTION_UP để giữ nguyên
 *   thao tác nhấn giữ gọng kính cho AI gốc ("Hi Rokid").
 * - Mọi mã phím hệ thống khác (camera, nguồn, trợ lý, voice...): trả về PASS_THROUGH
 *   để Activity chuyển thẳng về super.dispatchKeyEvent(event).
 */
class RokidKeyHelper(
    private val swipeDebounceMs: Long = 240L,
    private val shortTapMaxMs: Long = 420L,
    private val doubleTapWindowMs: Long = 380L
) {
    enum class Action {
        NEXT,
        PREV,
        SELECT,
        DOUBLE_TAP,
        BACK,
        CONSUMED,
        PASS_THROUGH
    }

    private var lastSwipeAt = 0L
    private var lastTapUpAt = 0L
    private var pendingSelectDown = false

    fun mapEvent(event: KeyEvent, invertSwipe: Boolean = false): Action {
        val code = event.keyCode
        return when (code) {
            183, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (event.action == KeyEvent.ACTION_DOWN) {
                    if (event.repeatCount > 0) return Action.CONSUMED
                    val now = SystemClock.uptimeMillis()
                    if (now - lastSwipeAt < swipeDebounceMs) return Action.CONSUMED
                    lastSwipeAt = now
                    if (invertSwipe && code == 183) Action.PREV else Action.NEXT
                } else {
                    Action.CONSUMED
                }
            }

            184, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_UP -> {
                if (event.action == KeyEvent.ACTION_DOWN) {
                    if (event.repeatCount > 0) return Action.CONSUMED
                    val now = SystemClock.uptimeMillis()
                    if (now - lastSwipeAt < swipeDebounceMs) return Action.CONSUMED
                    lastSwipeAt = now
                    if (invertSwipe && code == 184) Action.NEXT else Action.PREV
                } else {
                    Action.CONSUMED
                }
            }

            202, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                when (event.action) {
                    KeyEvent.ACTION_DOWN -> {
                        if (event.repeatCount == 0) {
                            pendingSelectDown = true
                        }
                        // Trả PASS_THROUGH ở ACTION_DOWN để không chặn sự kiện nhấn giữ gọi AI gốc
                        Action.PASS_THROUGH
                    }
                    KeyEvent.ACTION_UP -> {
                        val wasDown = pendingSelectDown
                        pendingSelectDown = false
                        val heldMs = event.eventTime - event.downTime
                        if (!wasDown || event.isCanceled || event.isLongPress || heldMs >= shortTapMaxMs) {
                            return Action.PASS_THROUGH
                        }
                        val now = SystemClock.uptimeMillis()
                        val isDouble = (now - lastTapUpAt) in 60L..doubleTapWindowMs
                        lastTapUpAt = if (isDouble) 0L else now
                        if (isDouble) Action.DOUBLE_TAP else Action.SELECT
                    }
                    else -> Action.PASS_THROUGH
                }
            }

            KeyEvent.KEYCODE_BACK -> {
                if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) {
                    Action.BACK
                } else {
                    Action.CONSUMED
                }
            }

            else -> Action.PASS_THROUGH
        }
    }
}
