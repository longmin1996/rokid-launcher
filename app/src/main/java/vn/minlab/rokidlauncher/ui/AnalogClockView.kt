package vn.minlab.rokidlauncher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import java.util.Calendar
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Mặt đồng hồ kim tối giản đơn sắc xanh lục (#00FF66) trên nền #000000,
 * tối ưu cho màn hình Micro-LED Rokid RV101 (không cần chuột kéo thả).
 */
class AnalogClockView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00FF66")
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }

    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2E8B57")
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    private val hourPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00FF66")
        style = Paint.Style.STROKE
        strokeWidth = 5f
        strokeCap = Paint.Cap.ROUND
    }

    private val minutePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00FF66")
        style = Paint.Style.STROKE
        strokeWidth = 3.2f
        strokeCap = Paint.Cap.ROUND
    }

    private val centerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00FF66")
        style = Paint.Style.FILL
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val radius = (min(width, height) / 2f) - 6f
        if (radius <= 0f) return

        // Viền ngoài mảnh
        canvas.drawCircle(cx, cy, radius, ringPaint)

        // 12 vạch giờ
        for (i in 0 until 12) {
            val angle = Math.toRadians((i * 30.0) - 90.0)
            val isMajor = (i % 3 == 0)
            val inner = radius - if (isMajor) 12f else 6f
            tickPaint.strokeWidth = if (isMajor) 3.2f else 1.8f
            tickPaint.color = if (isMajor) Color.parseColor("#00FF66") else Color.parseColor("#2E8B57")
            val x1 = cx + (inner * cos(angle)).toFloat()
            val y1 = cy + (inner * sin(angle)).toFloat()
            val x2 = cx + ((radius - 2f) * cos(angle)).toFloat()
            val y2 = cy + ((radius - 2f) * sin(angle)).toFloat()
            canvas.drawLine(x1, y1, x2, y2, tickPaint)
        }

        val cal = Calendar.getInstance()
        val hour = cal.get(Calendar.HOUR)
        val minute = cal.get(Calendar.MINUTE)

        val hourAngle = Math.toRadians(((hour + minute / 60.0) * 30.0) - 90.0)
        val minAngle = Math.toRadians((minute * 6.0) - 90.0)

        // Kim giờ
        canvas.drawLine(
            cx,
            cy,
            cx + (radius * 0.50f * cos(hourAngle)).toFloat(),
            cy + (radius * 0.50f * sin(hourAngle)).toFloat(),
            hourPaint
        )

        // Kim phút
        canvas.drawLine(
            cx,
            cy,
            cx + (radius * 0.72f * cos(minAngle)).toFloat(),
            cy + (radius * 0.72f * sin(minAngle)).toFloat(),
            minutePaint
        )

        // Tâm đồng hồ
        canvas.drawCircle(cx, cy, 4.5f, centerPaint)
    }
}
