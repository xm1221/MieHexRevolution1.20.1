package cn.xm1221.MieHexRevolution.client.ideawork

import com.mojang.blaze3d.systems.RenderSystem
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.world.phys.Vec3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Coordinates first-person cinematic staging for Idea Realm transitions and spatial fractures:
 * - Vertical cosmic curtain slit parting smoothly across the viewport on gate teleportation
 * - Smooth FOV decompression breath (`+12% -> 0%`) upon emerging into a realm
 * - Subtle distance-attenuated damped camera micro-tremor during spatial rift incision / collapse
 */
object RealmCinematicDirector {

    private var transitionStartMs: Long = 0L
    private var transitionDurationMs: Long = 880L
    private var transitionPrimaryRgb: Int = 0x7CE8FF
    private var transitionSecondaryRgb: Int = 0xC694FF

    private var tremorStartMs: Long = 0L
    private var tremorDurationMs: Long = 420L
    private var tremorAmplitudeDeg: Float = 0f

    private var lastOpeningTremorKey: Long = Long.MIN_VALUE

    fun clear() {
        transitionStartMs = 0L
        tremorStartMs = 0L
        tremorAmplitudeDeg = 0f
        lastOpeningTremorKey = Long.MIN_VALUE
    }

    fun triggerTeleportTransition(primaryRgb: Int, secondaryRgb: Int, @Suppress("UNUSED_PARAMETER") entering: Boolean) {
        transitionPrimaryRgb = primaryRgb and 0xFFFFFF
        transitionSecondaryRgb = secondaryRgb and 0xFFFFFF
        transitionDurationMs = 880L
        transitionStartMs = System.currentTimeMillis()
        // Subtle tactile arrival jolt alongside the parting spatial curtain
        triggerRawTremor(0.45f, 260L)
    }

    fun triggerCameraTremor(strengthDeg: Float, durationMs: Long, sourcePos: Vec3, maxDist: Double = 16.0) {
        val cam = Minecraft.getInstance().gameRenderer.mainCamera.position
        val dist = cam.distanceTo(sourcePos)
        if (dist >= maxDist) return
        val falloff = (1.0 - dist / maxDist).let { it * it }.toFloat()
        val eff = (strengthDeg * falloff).coerceIn(0f, 1.35f)
        if (eff > 0.05f) {
            triggerRawTremor(eff, durationMs)
        }
    }

    fun triggerOpeningFractureTremorOnce(openingStartKey: Long, sourcePos: Vec3) {
        if (openingStartKey == lastOpeningTremorKey) return
        lastOpeningTremorKey = openingStartKey
        triggerCameraTremor(0.95f, 440L, sourcePos, maxDist = 18.0)
    }

    private fun triggerRawTremor(ampDeg: Float, durationMs: Long) {
        val now = System.currentTimeMillis()
        val currentRemaining = currentTremorMagnitude(now)
        if (ampDeg >= currentRemaining * 0.8f) {
            tremorAmplitudeDeg = ampDeg.coerceAtMost(1.35f)
            tremorDurationMs = durationMs.coerceIn(140L, 900L)
            tremorStartMs = now
        }
    }

    private fun currentTremorMagnitude(now: Long): Float {
        if (tremorStartMs == 0L || tremorAmplitudeDeg <= 0.001f) return 0f
        val elapsed = now - tremorStartMs
        if (elapsed < 0L || elapsed >= tremorDurationMs) return 0f
        val t = elapsed.toFloat() / tremorDurationMs.toFloat()
        return tremorAmplitudeDeg * exp(-t * 4.8f)
    }

    /** Returns `(rollDeg, pitchDeg)` damped micro-tremor for `GameRenderer.bobHurt`, or `null` when idle. */
    @JvmStatic
    fun computeCameraTremor(): FloatArray? {
        val now = System.currentTimeMillis()
        val mag = currentTremorMagnitude(now)
        if (mag <= 0.004f) return null
        val sec = (now - tremorStartMs) / 1000.0
        val roll = (sin(sec * 42.0) * mag).toFloat()
        val pitch = (cos(sec * 53.0 + 0.7) * mag * 0.52f).toFloat()
        return floatArrayOf(roll, pitch)
    }

    /** Returns FOV multiplier (`>= 1.0`) for smooth spatial decompression breath after teleporting. */
    @JvmStatic
    fun computeFovMultiplier(): Double {
        if (transitionStartMs == 0L) return 1.0
        val elapsed = System.currentTimeMillis() - transitionStartMs
        if (elapsed < 0L || elapsed >= 680L) return 1.0
        val t = (elapsed.toDouble() / 680.0).coerceIn(0.0, 1.0)
        val inv = 1.0 - t
        val ease = inv * inv * inv * inv
        return 1.0 + 0.115 * ease
    }

    /** Renders the parting vertical cosmic curtain slit & subtle tinted vignette in HUD space. */
    fun renderHudOverlay(gui: GuiGraphics, @Suppress("UNUSED_PARAMETER") partialTick: Float) {
        if (transitionStartMs == 0L) return
        val elapsed = System.currentTimeMillis() - transitionStartMs
        if (elapsed < 0L || elapsed >= transitionDurationMs) {
            if (elapsed >= transitionDurationMs) transitionStartMs = 0L
            return
        }
        val t = (elapsed.toFloat() / transitionDurationMs.toFloat()).coerceIn(0f, 1f)
        val w = gui.guiWidth()
        val h = gui.guiHeight()
        if (w <= 0 || h <= 0) return

        val cx = w * 0.5f
        val pr = (transitionPrimaryRgb ushr 16) and 0xFF
        val pg = (transitionPrimaryRgb ushr 8) and 0xFF
        val pb = transitionPrimaryRgb and 0xFF
        val sr = (transitionSecondaryRgb ushr 16) and 0xFF
        val sg = (transitionSecondaryRgb ushr 8) and 0xFF
        val sb = transitionSecondaryRgb and 0xFF

        RenderSystem.enableBlend()
        RenderSystem.defaultBlendFunc()

        // Phase 1 & 2 (0.00 -> 0.62): Vertical cosmic curtains part smoothly from the center slit
        if (t < 0.64f) {
            val openT = ((t - 0.10f) / 0.54f).coerceIn(0f, 1f)
            val easeOpen = easeInOutCubic(openT)
            val slitHalf = (1.5f + easeOpen * (w * 0.58f)).roundToInt()
            val curtainAlpha = (1f - easeInQuad(((t - 0.38f) / 0.26f).coerceIn(0f, 1f))).coerceIn(0f, 1f) * 0.94f
            val darkArgb = argb((curtainAlpha * 255f).roundToInt(), 9, 7, 19)

            val leftEdge = (cx - slitHalf).roundToInt().coerceAtLeast(0)
            val rightEdge = (cx + slitHalf).roundToInt().coerceAtMost(w)

            // Solid deep-space curtains on left & right of the parting slit
            if (leftEdge > 0) {
                gui.fill(0, 0, leftEdge, h, darkArgb)
            }
            if (rightEdge < w) {
                gui.fill(rightEdge, 0, w, h, darkArgb)
            }

            // Soft feathered event-horizon edge + slender luminous seam along each parting curtain edge
            val featherW = (24 + (1f - openT) * 18).roundToInt().coerceAtLeast(8)
            val seamAlpha = (sin((t / 0.64f).coerceIn(0f, 1f) * PI).toFloat() * 0.85f).coerceIn(0f, 1f)
            val steps = 6
            for (i in 0 until steps) {
                val u0 = i.toFloat() / steps
                val u1 = (i + 1).toFloat() / steps
                val stripAlpha = ((1f - u0) * (1f - u0) * curtainAlpha * 0.62f * 255f).roundToInt().coerceIn(0, 255)
                val mixT = 1f - u0
                val mr = (9 + (pr - 9) * mixT * 0.42f).roundToInt().coerceIn(0, 255)
                val mg = (7 + (pg - 7) * mixT * 0.42f).roundToInt().coerceIn(0, 255)
                val mb = (19 + (pb - 19) * mixT * 0.42f).roundToInt().coerceIn(0, 255)
                val col = argb(stripAlpha, mr, mg, mb)

                val lx0 = leftEdge + (u0 * featherW).roundToInt()
                val lx1 = leftEdge + (u1 * featherW).roundToInt()
                if (lx1 > lx0 && lx0 < w) gui.fill(lx0.coerceIn(0, w), 0, lx1.coerceIn(0, w), h, col)

                val rx0 = rightEdge - (u1 * featherW).roundToInt()
                val rx1 = rightEdge - (u0 * featherW).roundToInt()
                if (rx1 > rx0 && rx1 > 0) gui.fill(rx0.coerceIn(0, w), 0, rx1.coerceIn(0, w), h, col)
            }

            // Crisp 2px horizon glint along the inner edge of each curtain
            val glintAlpha = (seamAlpha * 235f).roundToInt().coerceIn(0, 255)
            val glintCol = argb(glintAlpha, sr, sg, sb)
            if (leftEdge in 1 until w) {
                gui.fill((leftEdge - 1).coerceAtLeast(0), 0, (leftEdge + 1).coerceAtMost(w), h, glintCol)
            }
            if (rightEdge in 1 until w) {
                gui.fill((rightEdge - 1).coerceAtLeast(0), 0, (rightEdge + 1).coerceAtMost(w), h, glintCol)
            }

            // Initial razor-sharp vertical flash right down the slit at t < 0.14
            if (t < 0.14f) {
                val flash = (1f - t / 0.14f).let { it * it }
                val coreCol = argb((flash * 210f).roundToInt().coerceIn(0, 255), 245, 240, 255)
                val cxInt = cx.roundToInt()
                gui.fill((cxInt - 1).coerceAtLeast(0), 0, (cxInt + 1).coerceAtMost(w), h, coreCol)
            }
        }

        // Phase 3 (0.35 -> 1.00): Restrained peripheral tinted afterglow vignette
        if (t > 0.25f) {
            val vigT = ((t - 0.25f) / 0.75f).coerceIn(0f, 1f)
            val vigAlpha = (1f - vigT).let { it * it } * 0.20f
            val border = (h * 0.10f).roundToInt().coerceAtLeast(8)
            val col = argb((vigAlpha * 255f).roundToInt().coerceIn(0, 255), pr, pg, pb)
            val clear = argb(0, pr, pg, pb)
            gui.fillGradient(0, 0, w, border, col, clear)
            gui.fillGradient(0, h - border, w, h, clear, col)
        }
    }

    private fun easeInQuad(x: Float): Float = x * x

    private fun easeInOutCubic(x: Float): Float =
        if (x < 0.5f) 4f * x * x * x else 1f - (-2f * x + 2f).let { it * it * it } / 2f

    private fun argb(a: Int, r: Int, g: Int, b: Int): Int =
        ((a and 0xFF) shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)
}
