// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.obadh

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import java.lang.ref.WeakReference

/**
 * What the strip shows for voice typing. The app owns the session and publishes its
 * state here; the toolbar only draws it. Main thread only.
 */
object ObadhVoiceUi {
    /**
     * [active]: a dictation is running, so the bar offers Cancel and the microphone key
     * stops. Otherwise the bar is only a message that goes away by itself.
     */
    data class Status(val label: String, val active: Boolean, val listening: Boolean = false, val problem: Boolean = false)

    var status: Status? = null
        private set
    private val observers = ArrayList<WeakReference<Observer>>()

    interface Observer {
        fun voiceStatusChanged(status: Status?)
        /** 0 to 1, about fifteen times a second while listening. */
        fun voiceLevel(level: Float)
    }

    fun observe(observer: Observer) {
        observers.removeAll { it.get() == null || it.get() === observer }
        observers += WeakReference(observer)
    }

    fun publish(next: Status?) {
        if (next == status) return
        status = next
        observers.forEach { it.get()?.voiceStatusChanged(next) }
    }

    fun level(value: Float) { observers.forEach { it.get()?.voiceLevel(value) } }
}

/**
 * The level meter: recent loudness as a row of rounded bars, newest at the right, in
 * the keyboard's own text color. Decorative; TalkBack reads the label beside it.
 */
class ObadhVoiceMeter @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val levels = FloatArray(BARS)
    private var head = 0
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val density = resources.displayMetrics.density

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    fun setColor(color: Int) { paint.color = color; invalidate() }

    fun push(level: Float) {
        levels[head] = level.coerceIn(0f, 1f)
        head = (head + 1) % BARS
        invalidate()
    }

    fun clear() { levels.fill(0f); invalidate() }

    override fun onDraw(canvas: Canvas) {
        val barWidth = 3 * density
        val gap = 3 * density
        val count = minOf(BARS, ((width - paddingLeft - paddingRight + gap) / (barWidth + gap)).toInt())
        if (count <= 0) return
        val middle = height / 2f
        val tallest = (height - 16 * density).coerceAtLeast(barWidth)
        var x = width - paddingRight - barWidth
        // Right to left: the newest level sits next to the microphone key.
        for (i in 0 until count) {
            val level = levels[((head - 1 - i) % BARS + BARS) % BARS]
            val half = maxOf(barWidth, barWidth + (tallest - barWidth) * level) / 2
            canvas.drawRoundRect(x, middle - half, x + barWidth, middle + half, barWidth / 2, barWidth / 2, paint)
            x -= barWidth + gap
        }
    }

    private companion object { const val BARS = 48 }
}
