package com.gengar.deskpet

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class GengarOverlayView(context: Context) : View(context) {

    var skin: String = "gengar_3d"
    var petState: String = "idle" // idle, walk, happy, eat, sleep, drag, shadow_in, shadow_out, skill
    var facing: Int = -1 // -1 left, 1 right
    var tick: Int = 0
    var stateTick: Int = 0
    var megaMode: Boolean = false
    var auraKey: String = "none"
    var badgeText: String? = null
    var partnerVisible: Boolean = false

    private val bitmapCache = HashMap<String, Bitmap?>()
    private val spritePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(95, 18, 10, 32)
        style = Paint.Style.FILL
    }
    private val fxPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(215, 22, 17, 38)
        style = Paint.Style.FILL
    }
    private val badgeBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#A855F7")
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 36f
        textAlign = Paint.Align.CENTER
    }

    private fun loadAssetBitmap(assetPath: String): Bitmap? {
        if (bitmapCache.containsKey(assetPath)) {
            return bitmapCache[assetPath]
        }
        val bmp = try {
            context.assets.open(assetPath).use { stream ->
                BitmapFactory.decodeStream(stream)
            }
        } catch (_: Exception) {
            null
        }
        bitmapCache[assetPath] = bmp
        return bmp
    }

    private fun resolveSprite(): Bitmap? {
        val dir = if (facing >= 0) "R" else "L"
        val folder = if (skin == "gengar_2d") "gengar_2d" else "gengar_3d"

        if (megaMode) {
            val frame = when (petState) {
                "happy", "eat" -> (tick / 4) % 4 + 4
                "skill" -> (tick / 2) % 8
                else -> (tick / 5) % 8
            }
            return loadAssetBitmap("hd/$folder/mega_${dir}_${frame}.png")
                ?: loadAssetBitmap("hd/$folder/idle_${dir}_0.png")
        }

        val prefix = when (petState) {
            "walk" -> "walk"
            "happy" -> "happy"
            "eat" -> "eat"
            "sleep" -> "sleep"
            "drag" -> "drag"
            "skill" -> "happy"
            else -> "idle"
        }
        val stepDiv = when (petState) {
            "walk", "happy", "eat", "skill" -> 4
            "sleep" -> 10
            else -> 7
        }
        val frameIdx = (tick / stepDiv) % 4
        return loadAssetBitmap("hd/$folder/${prefix}_${dir}_${frameIdx}.png")
            ?: loadAssetBitmap("hd/$folder/idle_${dir}_0.png")
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val cx = w * 0.5f
        val cy = h * 0.52f

        // 1. 地面投射影子（右上角光源 → 影子偏左下）
        val shadowScale = when (petState) {
            "shadow_in" -> min(1f, stateTick / 18f)
            "shadow_out" -> max(0f, 1f - stateTick / 18f)
            else -> 1f
        }
        if (shadowScale > 0.05f) {
            val sw = w * 0.30f * shadowScale
            val sh = h * 0.075f * shadowScale
            val sx = cx - w * 0.05f
            val sy = h * 0.84f
            canvas.drawOval(sx - sw, sy - sh, sx + sw, sy + sh, shadowPaint)
        }

        // 2. 潛影紫黑傳送門特效（進出手機瞬間！）
        if (petState == "shadow_in" || petState == "shadow_out") {
            val t = min(1f, stateTick / 20f)
            val portalScale = if (petState == "shadow_in") sin(t * PI).toFloat().coerceAtLeast(0.25f) else sin(t * PI).toFloat().coerceAtLeast(0.2f)
            val rx = w * 0.42f * portalScale
            val ry = h * 0.14f * portalScale
            val py = h * 0.80f
            fxPaint.shader = RadialGradient(
                cx, py, max(10f, rx),
                intArrayOf(
                    Color.argb(245, 16, 6, 30),
                    Color.argb(215, 124, 58, 237),
                    Color.argb(0, 168, 85, 247)
                ),
                floatArrayOf(0.25f, 0.72f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawOval(cx - rx, py - ry, cx + rx, py + ry, fxPaint)
            fxPaint.shader = null
        }

        // 3. 成就光環 / 超級進化紫紅靈氣
        if (megaMode || auraKey != "none") {
            val pulse = 0.88f + 0.12f * sin(tick * 0.22f)
            val auraColor = when {
                megaMode -> Color.argb(110, 236, 72, 153)
                auraKey == "starlight" -> Color.argb(95, 253, 224, 71)
                auraKey == "rainbow_aura" -> Color.argb(95, 56, 189, 248)
                else -> Color.argb(100, 168, 85, 247)
            }
            fxPaint.style = Paint.Style.STROKE
            fxPaint.strokeWidth = 6f
            fxPaint.color = auraColor
            canvas.drawCircle(cx, cy, w * 0.36f * pulse, fxPaint)
            fxPaint.style = Paint.Style.FILL
        }

        // 4. 繪製高清耿鬼本體（含潛影進出縮放與浮動呼吸感）
        val bmp = resolveSprite()
        if (bmp != null) {
            val bobY = if (petState == "idle" || petState == "walk") sin(tick * 0.18f) * 5f else 0f
            var scale = 1f
            var yShift = bobY
            var alpha = 255

            if (petState == "shadow_in") {
                val p = min(1f, stateTick / 20f)
                scale = 0.25f + 0.75f * p
                yShift = (1f - p) * (h * 0.32f)
                alpha = (p * 255).toInt().coerceIn(20, 255)
            } else if (petState == "shadow_out") {
                val p = min(1f, stateTick / 20f)
                scale = max(0.08f, 1f - 0.85f * p)
                yShift = p * (h * 0.34f)
                alpha = ((1f - p) * 255).toInt().coerceIn(0, 255)
            }

            spritePaint.alpha = alpha
            val drawSize = min(w, h) * 0.76f * scale
            val half = drawSize * 0.5f
            val dst = RectF(cx - half, cy - half + yShift, cx + half, cy + half + yShift)
            canvas.drawBitmap(bmp, Rect(0, 0, bmp.width, bmp.height), dst, spritePaint)
            spritePaint.alpha = 255
        }

        // 5. 施放暗影球技能特效
        if (petState == "skill") {
            val p = min(1f, stateTick / 24f)
            val orbR = (16f + 22f * sin(p * PI).toFloat())
            val orbX = cx + facing * (w * 0.22f + p * w * 0.22f)
            val orbY = cy - h * 0.04f
            fxPaint.shader = RadialGradient(
                orbX, orbY, max(6f, orbR * 1.6f),
                intArrayOf(
                    Color.argb(255, 25, 8, 45),
                    Color.argb(235, 147, 51, 234),
                    Color.argb(0, 192, 132, 252)
                ),
                floatArrayOf(0.35f, 0.75f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(orbX, orbY, orbR * 1.6f, fxPaint)
            fxPaint.shader = null
        }

        // 6. 迷你召喚夥伴（鬼斯浮在右上角陪玩）
        if (partnerVisible && petState != "shadow_in" && petState != "shadow_out") {
            val folder = if (skin == "gengar_2d") "gengar_2d" else "gengar_3d"
            val dir = if (facing >= 0) "R" else "L"
            val gFrame = (tick / 5) % 4
            val gastly = loadAssetBitmap("hd/$folder/gastly_${dir}_${gFrame}.png")
            if (gastly != null) {
                val gx = cx - facing * w * 0.29f + cos(tick * 0.12f) * 6f
                val gy = h * 0.24f + sin(tick * 0.16f) * 6f
                val gHalf = w * 0.16f
                canvas.drawBitmap(
                    gastly,
                    Rect(0, 0, gastly.width, gastly.height),
                    RectF(gx - gHalf, gy - gHalf, gx + gHalf, gy + gHalf),
                    spritePaint
                )
            }
        }

        // 7. 頭頂互動徽章氣泡
        val badge = badgeText
        if (!badge.isNullOrEmpty()) {
            val bw = 72f
            val bh = 46f
            val bx = cx
            val by = h * 0.12f
            val rect = RectF(bx - bw * 0.5f, by - bh * 0.5f, bx + bw * 0.5f, by + bh * 0.5f)
            canvas.drawRoundRect(rect, 20f, 20f, badgeBgPaint)
            canvas.drawRoundRect(rect, 20f, 20f, badgeBorderPaint)
            val textY = by - (badgeTextPaint.descent() + badgeTextPaint.ascent()) * 0.5f
            canvas.drawText(badge, bx, textY, badgeTextPaint)
        }
    }
}
