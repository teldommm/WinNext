package ui.hud

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.ceil
import ui.hud.HudView.Companion as Options

/** Shared text content and sizing for the two Modern HUD orientations. */
internal class HudPanel(density: Float) {
    val textSize = 12f * density
    private val pad = 6f * density
    private val corner = 5f * density
    private val rowHeight = textSize + pad * 2
    private val graphWidth = 84f * density
    private val mono = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    private val background = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(180, 0, 0, 0) }
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(128, 0xA0, 0xA0, 0xA0)
        style = Paint.Style.STROKE
        strokeWidth = density
    }
    private val pressedBorder = Paint(border).apply {
        color = Color.argb(240, 0xFF, 0xFF, 0xFF)
        strokeWidth = 1.5f * density
    }
    private val value = textPaint(Color.WHITE)
    private val gpuNamePaint = textPaint(Color.rgb(0xA9, 0xD6, 0xFF))
    private val gpuPaint = textPaint(Color.rgb(0xE0, 0x40, 0xFB))
    private val cpuPaint = textPaint(Color.rgb(0, 0xE5, 0xFF))
    private val powerPaint = textPaint(Color.rgb(0xFF, 0x80, 0))
    private val chargePaint = textPaint(Color.rgb(0x40, 0xC4, 0x40))
    private val tempPaint = textPaint(Color.rgb(0xEF, 0x53, 0x50))
    private val fpsPaint = textPaint(Color.rgb(0x76, 0xFF, 3))
    private val rendererPaint = textPaint(Color.rgb(0xFF, 0xEA, 0), 11f * density)
    private val ramPaint = textPaint(Color.rgb(0xB0, 0xFF, 0xB0))
    private val separator = textPaint(Color.rgb(0x60, 0x60, 0x60))

    private val bounds = RectF()
    private val glyph = Rect()
    private val textBaseline = baseline(value, "0")
    private val rendererBaseline = baseline(rendererPaint, "0")
    private val separatorBaseline = baseline(separator, "|")
    private val separatorOffset = -glyph.left
    private val separatorWidth = glyph.width().toFloat()
    private val pairGap = value.measureText(" ") + 2f * density

    private val gpuLabel = Text("GPU ", gpuPaint)
    private val cpuLabel = Text("CPU ", cpuPaint)
    private val powerLabel = Text("PWR ", powerPaint)
    private val batteryLabel = Text("BAT ", tempPaint)
    private val fpsLabel = Text("FPS ", fpsPaint)
    private val ramLabel = Text("RAM ", ramPaint)
    private val charge = Text(" CHG", chargePaint)
    private val standaloneCharge = Text("CHG", chargePaint)
    private val percent = value.measureText("99%")
    private val widePercent = value.measureText("100%")
    private val temp = value.measureText("99°C")
    private val wideTemp = value.measureText("150°C")
    private val power = maxOf(value.measureText("+9.9W"), value.measureText("−9.9W"))
    private val widePower = maxOf(value.measureText("+99.9W"), value.measureText("−99.9W"))
    private val fps = value.measureText("99")
    private val wideFps = value.measureText("999")
    private val average = value.measureText("99.9ms")
    private val wideAverage = value.measureText("999.9ms")

    private data class Text(
        val text: String,
        val paint: Paint,
        val compactWidth: Float = paint.measureText(text),
        val leadingGap: Float = 0f,
    ) {
        val measuredWidth = paint.measureText(text)
    }

    private data class Row(
        val title: Text?,
        val values: List<Text> = emptyList(),
        val verticalWidth: Float = title?.measuredWidth ?: 0f,
    ) {
        val horizontalTexts = (listOfNotNull(title) + values).filter { it.text.isNotEmpty() }
    }

    private var rows = emptyList<Row>()
    private var showGraph = false

    fun setOpacity(alpha: Float, detail: Float) {
        background.alpha = (180 * alpha).toInt()
        border.alpha = Math.round(128 * detail)
        pressedBorder.alpha = Math.round(240 * detail)
        separator.alpha = Math.round(255 * detail)
    }

    fun update(mask: Int, numbers: HudSensors.Reading, renderer: String, gpuName: String, currentFps: String, avg: String, p99Ns: Long) {
        showGraph = mask and Options.SHOW_FRAME_GRAPH != 0
        rows = buildList {
            if (mask and Options.SHOW_RENDERER != 0) add(Row(Text(renderer, rendererPaint)))
            if (mask and Options.SHOW_GPU_NAME != 0 && gpuName.isNotEmpty()) add(Row(Text(gpuName, gpuNamePaint)))
            if (mask and Options.SHOW_GPU_USAGE != 0) {
                add(Row(gpuLabel, listOf(Text(numbers.gpu, value, percent)), gpuLabel.measuredWidth + widePercent))
            }
            val cpu = mask and Options.SHOW_CPU_USAGE != 0 && numbers.cpu.isNotEmpty()
            val thermal = mask and Options.SHOW_CPU_TEMP != 0 && numbers.cpuTemp.isNotEmpty()
            if (cpu || thermal) {
                val parts = buildList {
                    if (cpu) add(Text(numbers.cpu, value, maxOf(percent, value.measureText(numbers.cpu))))
                    if (thermal) add(Text(numbers.cpuTemp, value, temp, if (cpu) pairGap else 0f))
                }
                val budget = (if (cpu) value.measureText("~100%") else 0f) + (if (thermal) wideTemp else 0f) +
                    (if (cpu && thermal) pairGap else 0f)
                add(Row(cpuLabel, parts, cpuLabel.measuredWidth + budget))
            }
            if (mask and Options.SHOW_RAM != 0) {
                add(Row(ramLabel, listOf(Text(numbers.ram, value, percent)), ramLabel.measuredWidth + widePercent))
            }

            val charging = mask and Options.SHOW_CHARGE_STATE != 0 && numbers.charging
            if (mask and Options.SHOW_POWER != 0) {
                val parts = listOfNotNull(Text(numbers.power, value, power), charge.takeIf { charging })
                val budget = powerLabel.measuredWidth + widePower + if (charging) charge.measuredWidth else 0f
                add(Row(powerLabel, parts, budget))
            } else if (charging) {
                add(Row(standaloneCharge))
            }
            if (mask and Options.SHOW_BATTERY_TEMP != 0) {
                add(Row(batteryLabel, listOf(Text(numbers.batteryTemp, value, temp)), batteryLabel.measuredWidth + wideTemp))
            }

            val showFps = mask and Options.SHOW_FPS != 0
            val showAverage = mask and Options.SHOW_AVG_MS != 0
            if (showFps || showAverage) {
                val parts = buildList {
                    if (showFps) add(Text(currentFps, value, fps))
                    if (showAverage) add(Text(avg, value, average, if (showFps) pairGap else 0f))
                }
                val budget = when {
                    showFps && showAverage -> fpsLabel.measuredWidth + pairGap + maxOf(wideFps + average, fps + wideAverage)
                    showFps -> fpsLabel.measuredWidth + wideFps
                    else -> wideAverage
                }
                add(Row(fpsLabel.takeIf { showFps }, parts, budget))
                if (showAverage && p99Ns > 0) {
                    val label = Text("P99 ", fpsPaint)
                    val interval = String.format(java.util.Locale.US, "%.1fms", p99Ns / 1_000_000.0)
                    add(Row(label, listOf(Text(interval, value, wideAverage)), label.measuredWidth + wideAverage))
                }
            }
        }
    }

    fun width(vertical: Boolean): Int {
        val content = if (vertical) {
            rows.maxOfOrNull { it.verticalWidth } ?: if (showGraph) graphWidth else 0f
        } else {
            val separators = (rows.size + if (showGraph) 1 else 0).coerceAtLeast(1) - 1
            var total = separators * (separatorWidth + pad * 2 - pad / 3f)
            if (showGraph) total += graphWidth
            for (row in rows) {
                for (text in row.horizontalTexts) total += text.compactWidth + text.leadingGap
            }
            total
        }
        return ceil(content + pad * 2).toInt()
    }

    fun height(vertical: Boolean): Int = ceil(panelHeight(vertical)).toInt()

    private fun panelHeight(vertical: Boolean): Float {
        if (!vertical) return rowHeight
        val count = rows.size + if (showGraph) 1 else 0
        return count.coerceAtLeast(1) * rowHeight + pad
    }

    fun draw(
        canvas: Canvas,
        width: Float,
        vertical: Boolean,
        pressed: Boolean,
        outline: Boolean,
        graph: HudFrameGraph,
        nowNs: Long,
    ): Boolean {
        bounds.set(0f, 0f, width, panelHeight(vertical))
        canvas.drawRoundRect(bounds, corner, corner, background)
        if (outline) {
            val paint = if (pressed) pressedBorder else border
            val inset = paint.strokeWidth * 0.5f
            bounds.inset(inset, inset)
            canvas.drawRoundRect(bounds, corner - inset, corner - inset, paint)
        }
        return if (vertical) drawVertical(canvas, width, graph, nowNs) else drawHorizontal(canvas, width, graph, nowNs)
    }

    private fun drawVertical(canvas: Canvas, width: Float, graph: HudFrameGraph, nowNs: Long): Boolean {
        var centerY = (rowHeight + pad) * 0.5f
        for (row in rows) {
            val title = row.title
            if (title != null) canvas.drawText(title.text, pad, centerY + offset(title), title.paint)
            val x = pad + (title?.measuredWidth ?: 0f)
            val available = width - pad - x
            var natural = 0f
            for (text in row.values) if (text.text.isNotEmpty()) natural += text.measuredWidth + text.leadingGap
            if (natural > 0f && available > 0f) {
                val save = canvas.save()
                try {
                    val baseline = centerY + textBaseline
                    if (natural > available) canvas.scale(available / natural, 1f, x, baseline)
                    var left = x
                    for (text in row.values) {
                        if (text.text.isEmpty()) continue
                        left += text.leadingGap
                        canvas.drawText(text.text, left, baseline, text.paint)
                        left += text.measuredWidth
                    }
                } finally {
                    canvas.restoreToCount(save)
                }
            }
            centerY += rowHeight
        }
        return showGraph && graph.draw(canvas, pad, centerY, width - pad * 2, nowNs)
    }

    private fun drawHorizontal(canvas: Canvas, width: Float, graph: HudFrameGraph, nowNs: Long): Boolean {
        val groups = rows.size + if (showGraph) 1 else 0
        val separators = (groups - 1).coerceAtLeast(0)
        val graphSpace = if (showGraph) graphWidth else 0f
        val centerY = rowHeight * 0.5f
        var natural = 0f
        for (row in rows) {
            for (text in row.horizontalTexts) natural += text.measuredWidth + text.leadingGap
        }
        val remaining = width - graphSpace - separators * separatorWidth
        val minPad = pad * 0.5f
        val edgePad = if (separators == 0) maxOf(minPad, (remaining - natural) * 0.5f) else pad
        val sepPad = if (separators > 0) maxOf(minPad, (remaining - natural - edgePad * 2) / (separators * 2)) else pad
        val step = separatorWidth + sepPad * 2
        val textBudget = remaining - 2 * edgePad - separators * sepPad * 2
        val scale = if (natural > 0f) (textBudget.coerceAtLeast(0f) / natural).coerceAtMost(1f) else 1f
        var left = edgePad
        var drawnSeparators = 0
        for ((index, row) in rows.withIndex()) {
            if (index > 0) {
                if (row.horizontalTexts.isNotEmpty()) {
                    drawSeparator(canvas, left, centerY, sepPad)
                    drawnSeparators = index
                }
                left += step
            }
            for (text in row.horizontalTexts) {
                left += text.leadingGap * scale
                val baseline = centerY + offset(text)
                if (scale < 1f) {
                    val save = canvas.save()
                    try {
                        canvas.scale(scale, 1f, left, baseline)
                        canvas.drawText(text.text, left, baseline, text.paint)
                    } finally {
                        canvas.restoreToCount(save)
                    }
                } else {
                    canvas.drawText(text.text, left, baseline, text.paint)
                }
                left += text.measuredWidth * scale
            }
        }
        if (!showGraph) return false
        val graphLeft = width - edgePad - graphWidth
        if (separators > drawnSeparators) drawSeparator(canvas, graphLeft - step, centerY, sepPad)
        return graph.draw(canvas, graphLeft, centerY, graphWidth, nowNs)
    }

    private fun drawSeparator(canvas: Canvas, x: Float, centerY: Float, padding: Float) {
        canvas.drawText("|", x + padding + separatorOffset, centerY + separatorBaseline, separator)
    }

    private fun offset(text: Text): Float = if (text.paint === rendererPaint) rendererBaseline else textBaseline

    private fun baseline(paint: Paint, text: String): Float {
        paint.getTextBounds(text, 0, text.length, glyph)
        return -glyph.exactCenterY()
    }

    private fun textPaint(textColor: Int, size: Float = textSize): Paint =
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply {
            typeface = mono
            textSize = size
            color = textColor
        }
}
