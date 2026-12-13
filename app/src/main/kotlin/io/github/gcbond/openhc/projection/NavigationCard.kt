package io.github.gcbond.openhc.projection

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.gcbond.openhc.R
import io.github.gcbond.openhc.core.session.NavigationGuidance

internal class NavigationCard(context: Context) : LinearLayout(context) {
    private val image = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
    private val arrow = label(54, Color.WHITE, true)
    private val distance = label(36, Color.WHITE, true)
    private val road = label(25, Color.WHITE)
    private val lanes = LinearLayout(context).apply { gravity = Gravity.CENTER }
    private var lastLaneCodes = emptyList<Int>()
    private var lastIcon: ByteArray? = null
    private var decodedIcon: Bitmap? = null

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        setPadding(12, 6, 12, 6)
        background = GradientDrawable().apply {
            setColor(0xEC101820.toInt())
            cornerRadius = 14f
        }
        val direction = FrameLayout(context).apply {
            addView(image, FrameLayout.LayoutParams(72, 72, Gravity.CENTER))
            addView(arrow, FrameLayout.LayoutParams(-1, -1))
        }
        val labels = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            addView(distance, LayoutParams(-1, -2))
            addView(road, LayoutParams(-1, -2))
        }
        val instruction = LinearLayout(context).apply {
            gravity = Gravity.CENTER
            addView(direction, LayoutParams(90, 85))
            addView(labels, LayoutParams(0, -2, 1f))
        }
        addView(instruction, LayoutParams(-1, -2))
        addView(lanes, LayoutParams(-1, -2))
    }

    fun update(data: NavigationGuidance): Boolean {
        if (!(lastIcon contentEquals data.turnImage)) {
            lastIcon = data.turnImage
            decodedIcon = data.turnImage?.let(::readIcon)
            image.setImageBitmap(decodedIcon)
        }
        val bitmap = decodedIcon
        val symbol = if (bitmap == null) data.turnCode?.let(turnArrows::get) else null
        image.visibility = if (bitmap == null) GONE else VISIBLE
        arrow.setLabel(symbol.orEmpty())
        (image.parent as FrameLayout).visibility = if (bitmap == null && symbol == null) GONE else VISIBLE
        distance.setLabel(data.distanceMeters?.let {
            if (it < 1000) context.getString(R.string.wm_cluster_distance_m, it)
            else context.getString(R.string.wm_cluster_distance_km, it / 1000f)
        }.orEmpty())
        road.setLabel(if (data.waitingForInstruction) context.getString(R.string.wm_cluster_waiting) else data.road)
        showLanes(data.laneCodes)
        return bitmap != null || symbol != null || distance.text.isNotEmpty() ||
            road.text.isNotEmpty() || lanes.childCount > 0
    }

    private fun showLanes(codes: List<Int>) {
        if (lastLaneCodes == codes) return
        lastLaneCodes = codes
        lanes.removeAllViews()
        lanes.visibility = GONE
        // Preserve ordering. Hide the row when a lane code is unknown instead of shifting the other lanes.
        val directions = codes.map { laneArrows[(it + 1) / 2] ?: return }
        for ((index, direction) in directions.withIndex()) {
            val selected = codes[index] % 2 != 0
            val color = if (selected) Color.WHITE else 0xFF9AA6B0.toInt()
            lanes.addView(label(28, color, selected).apply { text = direction }, LayoutParams(0, -2, 1f))
        }
        lanes.visibility = if (directions.isEmpty()) GONE else VISIBLE
    }

    private fun label(size: Int, color: Int, bold: Boolean = false) = TextView(context).apply {
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, size.toFloat())
        if (bold) setTypeface(typeface, Typeface.BOLD)
        gravity = Gravity.CENTER
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        includeFontPadding = false
    }

    private fun TextView.setLabel(value: String) {
        if (text != value) text = value
        visibility = if (value.isEmpty()) GONE else VISIBLE
    }

    private fun readIcon(bytes: ByteArray): Bitmap? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        if (options.outWidth !in 1..2048 || options.outHeight !in 1..2048) return null
        options.inJustDecodeBounds = false
        options.inSampleSize = 1
        while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 256) options.inSampleSize *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }

    private companion object {
        val turnArrows = mapOf(
            0x02 to "↰", 0x03 to "↱", 0x04 to "↖", 0x05 to "↗",
            0x06 to "↙", 0x07 to "↘", 0x08 to "↶", 0x09 to "↑", 0x13 to "↷",
        )
        // Paired selected/unselected codes 0007–0010 use the same arrow shape.
        val laneArrows = mapOf(4 to "↶", 5 to "↰", 6 to "↑", 7 to "↱", 8 to "↷")
    }
}
