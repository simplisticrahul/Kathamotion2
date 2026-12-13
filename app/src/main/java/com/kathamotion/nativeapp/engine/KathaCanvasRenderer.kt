package com.kathamotion.nativeapp.engine

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.kathamotion.nativeapp.model.ActorDef
import com.kathamotion.nativeapp.model.CastMember
import com.kathamotion.nativeapp.model.KathaProject
import com.kathamotion.nativeapp.model.PaletteDef
import com.kathamotion.nativeapp.model.PrimitiveDef
import com.kathamotion.nativeapp.model.SceneDef
import com.kathamotion.nativeapp.model.ShotDef
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

object KathaCanvasRenderer {

    private const val DESIGN_W = 1920f
    private const val DESIGN_H = 1080f

    fun findShotAtTime(project: KathaProject, timeSec: Float): Pair<ShotDef, Float>? {
        if (project.shots.isEmpty()) return null
        var acc = 0f
        for (shot in project.shots) {
            if (timeSec < acc + shot.duration) {
                return shot to (timeSec - acc).coerceAtLeast(0f)
            }
            acc += shot.duration
        }
        val last = project.shots.last()
        return last to last.duration
    }

    fun renderFrame(
        canvas: Canvas,
        width: Int,
        height: Int,
        project: KathaProject,
        globalTimeSec: Float
    ) {
        val hit = findShotAtTime(project, globalTimeSec) ?: run {
            canvas.drawColor(Color.parseColor("#0B0D12"))
            return
        }
        val (shot, localT) = hit
        val progress = (localT / shot.duration.coerceAtLeast(0.1f)).coerceIn(0f, 1f)

        val palette = project.palettes[shot.palette] ?: PaletteDef()
        val baseScene = project.scenes[shot.scene] ?: SceneDef()
        val activeScene = baseScene.angles[shot.camera.shotType] ?: baseScene

        canvas.save()
        // Scale virtual 1920x1080 stage cleanly into any 16:9 or 9:16 target canvas
        val isPortrait = height > width
        val scale = if (isPortrait) height / DESIGN_H else minOf(width / DESIGN_W, height / DESIGN_H)
        val offsetX = (width - DESIGN_W * scale) * 0.5f
        val offsetY = (height - DESIGN_H * scale) * 0.5f

        canvas.drawColor(palette.sky.firstOrNull() ?: Color.parseColor("#060a14"))
        canvas.translate(offsetX, offsetY)
        canvas.scale(scale, scale)

        // Apply camera pan, zoom & shake
        val cam = shot.camera
        val zoom = lerp(cam.zoom0, cam.zoom1, progress)
        val panX = lerp(cam.x0, cam.x1, progress)
        val panY = lerp(cam.y0, cam.y1, progress)
        val shakeX = if (cam.shake > 0f) sin(localT * 37f) * cam.shake * 3f else 0f
        val shakeY = if (cam.shake > 0f) cos(localT * 43f) * cam.shake * 2.5f else 0f

        canvas.save()
        canvas.translate(DESIGN_W * 0.5f + panX + shakeX, DESIGN_H * 0.5f + panY + shakeY)
        canvas.scale(zoom, zoom)
        canvas.translate(-DESIGN_W * 0.5f, -DESIGN_H * 0.5f)

        // 1. Sky gradient
        drawSky(canvas, palette)

        // 2. Floor
        drawFloor(canvas, activeScene)

        // 3. Background primitives
        for (p in activeScene.bg) {
            drawPrimitive(canvas, p, localT)
        }

        // 4. Cast (2D Cutout Character Rigs)
        for (member in shot.cast) {
            val actor = project.actors[member.actor] ?: ActorDef(id = member.actor, name = member.actor)
            val cx = lerp(member.x, member.x1, progress) * DESIGN_W
            val cy = member.y * DESIGN_H
            drawActorRig(canvas, actor, member, cx, cy, localT, palette)
        }

        // 5. Foreground primitives
        for (p in activeScene.fg) {
            drawPrimitive(canvas, p, localT)
        }

        canvas.restore()

        // 6. Palette atmospheric tint + vignette
        drawAtmosphere(canvas, palette)

        // 7. Transition-in fade/dissolve
        if (shot.transitionIn != "cut" && localT < 0.45f) {
            val fadeAlpha = ((1f - (localT / 0.45f)) * 255f).toInt().coerceIn(0, 255)
            val fadePaint = Paint().apply { color = Color.argb(fadeAlpha, 6, 8, 14) }
            canvas.drawRect(0f, 0f, DESIGN_W, DESIGN_H, fadePaint)
        }

        canvas.restore()

        // 8. Native crisp caption & speaker badge in screen coordinates
        if (shot.caption.isNotBlank()) {
            drawCaptions(canvas, width, height, shot.speaker, shot.caption)
        }
    }

    private fun drawSky(canvas: Canvas, palette: PaletteDef) {
        val colors = if (palette.sky.size >= 2) palette.sky.toIntArray() else intArrayOf(
            palette.sky.firstOrNull() ?: Color.BLACK,
            Color.parseColor("#1e293b")
        )
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, 0f, DESIGN_H, colors, null, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, DESIGN_W, DESIGN_H, paint)
    }

    private fun drawFloor(canvas: Canvas, scene: SceneDef) {
        val colors = if (scene.floorGrad.size >= 2) scene.floorGrad.toIntArray() else intArrayOf(
            Color.parseColor("#29221d"), Color.parseColor("#14100d")
        )
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, scene.floorY, 0f, DESIGN_H, colors, null, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, scene.floorY, DESIGN_W, DESIGN_H, paint)
    }

    private fun drawPrimitive(canvas: Canvas, p: PrimitiveDef, t: Float, xOffset: Float = 0f) {
        if (p.type == "repeat" && p.repeatTemplate != null && p.repeatCount > 0) {
            for (i in 0 until p.repeatCount) {
                val ox = p.repeatStartX + i * p.repeatStepX
                drawPrimitive(canvas, p.repeatTemplate, t, ox)
            }
            return
        }

        var alpha = p.alpha
        if (p.animAmp > 0f && p.animFreq > 0f) {
            alpha = (alpha + sin(t * p.animFreq) * p.animAmp).coerceIn(0f, 1f)
        }
        val alphaInt = (alpha * 255f).toInt().coerceIn(0, 255)

        val fillPaint = p.fill?.let { c ->
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = applyAlpha(c, alphaInt)
            }
        }
        val strokePaint = p.stroke?.let { c ->
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = p.lw
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                color = applyAlpha(c, alphaInt)
            }
        }

        val px = p.x + xOffset
        when (p.type) {
            "rect" -> {
                fillPaint?.let { canvas.drawRect(px, p.y, px + p.w, p.y + p.h, it) }
                strokePaint?.let { canvas.drawRect(px, p.y, px + p.w, p.y + p.h, it) }
            }
            "round_rect" -> {
                val rect = RectF(px, p.y, px + p.w, p.y + p.h)
                fillPaint?.let { canvas.drawRoundRect(rect, p.r, p.r, it) }
                strokePaint?.let { canvas.drawRoundRect(rect, p.r, p.r, it) }
            }
            "circle" -> {
                fillPaint?.let { canvas.drawCircle(px, p.y, p.r, it) }
                strokePaint?.let { canvas.drawCircle(px, p.y, p.r, it) }
            }
            "line" -> {
                strokePaint?.let { canvas.drawLine(p.x1 + xOffset, p.y1, p.x2 + xOffset, p.y2, it) }
            }
            "poly" -> {
                if (p.pts.size >= 3) {
                    val path = Path().apply {
                        moveTo(p.pts[0].first + xOffset, p.pts[0].second)
                        for (i in 1 until p.pts.size) {
                            lineTo(p.pts[i].first + xOffset, p.pts[i].second)
                        }
                        close()
                    }
                    fillPaint?.let { canvas.drawPath(path, it) }
                    strokePaint?.let { canvas.drawPath(path, it) }
                }
            }
            "glow" -> {
                val glowColor = p.color ?: p.fill ?: Color.YELLOW
                val centerColor = applyAlpha(glowColor, alphaInt)
                val edgeColor = Color.argb(0, Color.red(glowColor), Color.green(glowColor), Color.blue(glowColor))
                val radius = p.r.coerceAtLeast(10f)
                val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = RadialGradient(px, p.y, radius, centerColor, edgeColor, Shader.TileMode.CLAMP)
                }
                canvas.drawCircle(px, p.y, radius, glowPaint)
            }
        }
    }

    private fun drawActorRig(
        canvas: Canvas,
        actor: ActorDef,
        member: CastMember,
        cx: Float,
        cy: Float,
        t: Float,
        palette: PaletteDef
    ) {
        val inkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.parseColor("#0B0D12")
            strokeWidth = 4.5f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        val breathe = sin(t * 2.4f) * 4f
        val walkSwing = if (member.motion.contains("walk")) sin(t * 7f) * 18f else 0f
        val armGesture = when (member.motion) {
            "phone_call" -> -95f
            "point" -> -55f
            else -> sin(t * 2.1f) * 8f
        }

        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(actor.scale * member.facing.toFloat(), actor.scale)

        val shoulderW = when (actor.build) {
            "broad" -> 76f
            "feminine" -> 54f
            else -> 64f
        }
        val hipW = if (actor.build == "feminine") 66f else 54f

        // Ground shadow
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(90, 0, 0, 0) }
        canvas.drawOval(RectF(-75f, -12f, 75f, 18f), shadowPaint)

        // Legs & shoes
        val legPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = actor.secondary }
        val shoePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = actor.shoeColor }
        val leftLegRect = RectF(-34f + walkSwing * 0.4f, -190f, -6f + walkSwing * 0.4f, -14f)
        val rightLegRect = RectF(6f - walkSwing * 0.4f, -190f, 34f - walkSwing * 0.4f, -14f)
        canvas.drawRoundRect(leftLegRect, 14f, 14f, legPaint)
        canvas.drawRoundRect(leftLegRect, 14f, 14f, inkPaint)
        canvas.drawRoundRect(rightLegRect, 14f, 14f, legPaint)
        canvas.drawRoundRect(rightLegRect, 14f, 14f, inkPaint)

        canvas.drawRoundRect(RectF(leftLegRect.left - 6f, -24f, leftLegRect.right + 12f, 4f), 10f, 10f, shoePaint)
        canvas.drawRoundRect(RectF(rightLegRect.left - 6f, -24f, rightLegRect.right + 12f, 4f), 10f, 10f, shoePaint)

        // Torso / Outfit
        val torsoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = actor.primary }
        val torsoPath = Path().apply {
            moveTo(-shoulderW, -355f + breathe)
            lineTo(shoulderW, -355f + breathe)
            lineTo(hipW, -175f)
            lineTo(-hipW, -175f)
            close()
        }
        canvas.drawPath(torsoPath, torsoPaint)
        canvas.drawPath(torsoPath, inkPaint)

        // Accent shirt/collar V
        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = actor.accent }
        val collarPath = Path().apply {
            moveTo(-22f, -355f + breathe)
            lineTo(22f, -355f + breathe)
            lineTo(0f, -280f + breathe)
            close()
        }
        canvas.drawPath(collarPath, accentPaint)

        // Rim light highlight on torso edge
        val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = palette.rimWarm
            strokeWidth = 3.5f
            alpha = 150
        }
        canvas.drawLine(shoulderW - 2f, -352f + breathe, hipW - 2f, -180f, rimPaint)

        // Arms
        val skinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = actor.skin }
        // Left arm
        canvas.save()
        canvas.translate(-shoulderW + 4f, -342f + breathe)
        canvas.rotate(10f + sin(t * 2f) * 4f)
        val armRectL = RectF(-16f, 0f, 16f, 130f)
        canvas.drawRoundRect(armRectL, 14f, 14f, torsoPaint)
        canvas.drawRoundRect(armRectL, 14f, 14f, inkPaint)
        canvas.drawCircle(0f, 138f, 15f, skinPaint)
        canvas.drawCircle(0f, 138f, 15f, inkPaint)
        canvas.restore()

        // Right arm (expressive motion)
        canvas.save()
        canvas.translate(shoulderW - 4f, -342f + breathe)
        canvas.rotate(armGesture)
        val armRectR = RectF(-16f, 0f, 16f, 130f)
        canvas.drawRoundRect(armRectR, 14f, 14f, torsoPaint)
        canvas.drawRoundRect(armRectR, 14f, 14f, inkPaint)
        canvas.drawCircle(0f, 138f, 15f, skinPaint)
        canvas.drawCircle(0f, 138f, 15f, inkPaint)
        if (member.motion == "phone_call") {
            val phonePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0f172a") }
            val screenGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#38bdf8") }
            canvas.drawRoundRect(RectF(-10f, 125f, 14f, 168f), 4f, 4f, phonePaint)
            canvas.drawRect(-7f, 130f, 11f, 162f, screenGlow)
        }
        canvas.restore()

        // Neck & Head
        canvas.drawRoundRect(RectF(-16f, -392f + breathe, 16f, -348f + breathe), 8f, 8f, skinPaint)

        val headCy = -438f + breathe
        val headRect = RectF(-46f, headCy - 52f, 46f, headCy + 52f)
        canvas.drawOval(headRect, skinPaint)
        canvas.drawOval(headRect, inkPaint)

        // Hair / Hood
        val hairPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = actor.hair }
        when (actor.hairStyle) {
            "sleek_straight" -> {
                val hairBack = RectF(-54f, headCy - 56f, 54f, headCy + 78f)
                canvas.drawRoundRect(hairBack, 36f, 36f, hairPaint)
                canvas.drawOval(headRect, skinPaint)
                canvas.drawOval(headRect, inkPaint)
                canvas.drawArc(RectF(-48f, headCy - 58f, 48f, headCy - 2f), 180f, 180f, true, hairPaint)
            }
            "hooded" -> {
                val hoodPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = actor.primary }
                canvas.drawArc(RectF(-60f, headCy - 66f, 60f, headCy + 54f), 155f, 230f, true, hoodPaint)
                canvas.drawArc(RectF(-60f, headCy - 66f, 60f, headCy + 54f), 155f, 230f, false, inkPaint)
            }
            else -> {
                val pompadour = Path().apply {
                    moveTo(-46f, headCy - 14f)
                    quadTo(-52f, headCy - 72f, 6f, headCy - 66f)
                    quadTo(54f, headCy - 60f, 46f, headCy - 12f)
                    quadTo(12f, headCy - 36f, -46f, headCy - 14f)
                    close()
                }
                canvas.drawPath(pompadour, hairPaint)
                canvas.drawPath(pompadour, inkPaint)
            }
        }

        // Face (unless view == back)
        if (member.view != "back") {
            val isBlinking = (t % 3.6f) > 3.45f
            val eyeY = headCy - 6f
            val eyePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = actor.eyeColor }
            val irisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = actor.irisColor }

            if (isBlinking) {
                canvas.drawLine(-26f, eyeY, -10f, eyeY, inkPaint)
                canvas.drawLine(10f, eyeY, 26f, eyeY, inkPaint)
            } else {
                canvas.drawOval(RectF(-27f, eyeY - 7f, -9f, eyeY + 7f), eyePaint)
                canvas.drawOval(RectF(9f, eyeY - 7f, 27f, eyeY + 7f), eyePaint)
                canvas.drawCircle(-17f, eyeY, 4.5f, irisPaint)
                canvas.drawCircle(19f, eyeY, 4.5f, irisPaint)
            }

            // Eyebrows based on expression
            val browTilt = when (member.expression) {
                "angry" -> 6f
                "fear", "sad" -> -5f
                else -> 0f
            }
            canvas.drawLine(-29f, eyeY - 15f - browTilt, -8f, eyeY - 15f + browTilt, inkPaint)
            canvas.drawLine(8f, eyeY - 15f + browTilt, 29f, eyeY - 15f - browTilt, inkPaint)

            // Mouth + audio-reactive lip-sync simulation when talking
            val mouthY = headCy + 24f
            val mouthPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = actor.lipColor }
            if (member.talking) {
                val open = (abs(sin(t * 14f)) * 11f + 3f)
                canvas.drawOval(RectF(-13f, mouthY - open * 0.5f, 13f, mouthY + open), mouthPaint)
                canvas.drawOval(RectF(-13f, mouthY - open * 0.5f, 13f, mouthY + open), inkPaint)
            } else {
                val smileCurve = when (member.expression) {
                    "happy" -> 8f
                    "sad", "fear", "angry" -> -6f
                    else -> 2f
                }
                val mouthPath = Path().apply {
                    moveTo(-12f, mouthY)
                    quadTo(0f, mouthY + smileCurve, 12f, mouthY)
                }
                canvas.drawPath(mouthPath, inkPaint)
            }
        }

        canvas.restore()
    }

    private fun drawAtmosphere(canvas: Canvas, palette: PaletteDef) {
        val tintPaint = Paint().apply { color = palette.tint }
        canvas.drawRect(0f, 0f, DESIGN_W, DESIGN_H, tintPaint)

        if (palette.vignette > 0.01f) {
            val vAlpha = (palette.vignette * 220f).toInt().coerceIn(0, 230)
            val vigPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    DESIGN_W * 0.5f,
                    DESIGN_H * 0.5f,
                    DESIGN_W * 0.65f,
                    intArrayOf(Color.TRANSPARENT, Color.argb(vAlpha, 0, 0, 0)),
                    floatArrayOf(0.55f, 1.0f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, DESIGN_W, DESIGN_H, vigPaint)
        }
    }

    private fun drawCaptions(canvas: Canvas, width: Int, height: Int, speaker: String, caption: String) {
        val marginX = (width * 0.06f).toInt()
        val maxTextW = (width - marginX * 2).coerceAtLeast(100)
        val textSizePx = (minOf(width, height) * 0.036f).coerceIn(24f, 52f)

        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = textSizePx
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setShadowLayer(4f, 0f, 2f, Color.BLACK)
        }

        val layout = StaticLayout.Builder.obtain(caption, 0, caption.length, tp, maxTextW)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setLineSpacing(4f, 1.1f)
            .build()

        val padX = 24f
        val padY = 16f
        val boxH = layout.height + padY * 2f
        val bottomMargin = height * 0.045f
        val boxTop = height - bottomMargin - boxH
        val boxRect = RectF(marginX - padX, boxTop, width - marginX + padX, boxTop + boxH)

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(185, 8, 11, 18) }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.argb(140, 245, 158, 11)
            strokeWidth = 2.5f
        }
        canvas.drawRoundRect(boxRect, 18f, 18f, bgPaint)
        canvas.drawRoundRect(boxRect, 18f, 18f, borderPaint)

        if (speaker.isNotBlank()) {
            val spPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#0B0D12")
                textSize = textSizePx * 0.68f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val spW = spPaint.measureText(speaker) + 28f
            val spH = spPaint.textSize + 14f
            val badgeRect = RectF(boxRect.left + 16f, boxTop - spH * 0.72f, boxRect.left + 16f + spW, boxTop + spH * 0.28f)
            val badgeBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F59E0B") }
            canvas.drawRoundRect(badgeRect, 10f, 10f, badgeBg)
            canvas.drawText(speaker, badgeRect.left + 14f, badgeRect.bottom - 9f, spPaint)
        }

        canvas.save()
        canvas.translate(marginX.toFloat(), boxTop + padY)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    private fun applyAlpha(color: Int, alpha: Int): Int {
        val combined = (Color.alpha(color) * alpha) / 255
        return Color.argb(combined.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))
    }
}
