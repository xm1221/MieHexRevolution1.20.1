package cn.xm1221.MieHexRevolution.client.ideawork

import cn.xm1221.MieHexRevolution.block.keystone.RealmKeystoneBlockEntity
import cn.xm1221.MieHexRevolution.ideawork.RealmPortalSupport
import com.mojang.blaze3d.systems.RenderSystem
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Coordinates first-person cinematic staging for Idea Realm transitions and spatial fractures:
 * - Nether-Portal-style dwell tension (creeping edge curtains + subtle FOV pull-in while waiting inside a rift)
 * - Unhurried vertical cosmic curtain slit parting across the viewport on crossing (`1.55s`)
 * - Smooth FOV decompression breath (`+11.5% -> 0%`) upon emerging into a realm
 * - Subtle distance-attenuated damped camera micro-tremor during spatial rift incision / collapse
 */
object RealmCinematicDirector {

    private var virtualClockMs: Long = 10_000L
    private var lastWallMs: Long = 0L

    private var transitionStartMs: Long = 0L
    private var transitionDurationMs: Long = 1550L
    private var transitionPrimaryRgb: Int = 0x7CE8FF
    private var transitionSecondaryRgb: Int = 0xC694FF

    private var dwellProgress: Float = 0f
    private var dwellPrimaryRgb: Int = 0x7CE8FF
    private var dwellSecondaryRgb: Int = 0xC694FF
    private var awaitingGateExit: Boolean = false
    private var outsideGateTicks: Int = 0
    private var fullDwellTicks: Int = 0
    private var latchedDeniedGatePos: BlockPos? = null

    private var tremorStartMs: Long = 0L
    private var tremorDurationMs: Long = 520L
    private var tremorAmplitudeDeg: Float = 0f

    private var lastOpeningTremorKey: Long = Long.MIN_VALUE

    /** Pause-aware virtual clock so single-player ESC pause freezes transitions and camera tremors. */
    private fun currentClockMs(): Long {
        val wall = System.currentTimeMillis()
        val prev = lastWallMs
        lastWallMs = wall
        val mc = Minecraft.getInstance()
        if (prev != 0L && (mc == null || !mc.isPaused)) {
            virtualClockMs += (wall - prev).coerceIn(0L, 100L)
        }
        return virtualClockMs
    }

    fun clear() {
        transitionStartMs = 0L
        dwellProgress = 0f
        awaitingGateExit = false
        outsideGateTicks = 0
        fullDwellTicks = 0
        latchedDeniedGatePos = null
        tremorStartMs = 0L
        tremorAmplitudeDeg = 0f
        lastOpeningTremorKey = Long.MIN_VALUE
        lastWallMs = 0L
    }

    fun triggerTeleportTransition(primaryRgb: Int, secondaryRgb: Int, @Suppress("UNUSED_PARAMETER") entering: Boolean) {
        val now = currentClockMs()
        transitionPrimaryRgb = primaryRgb and 0xFFFFFF
        transitionSecondaryRgb = secondaryRgb and 0xFFFFFF
        transitionDurationMs = 1550L
        transitionStartMs = now
        dwellProgress = 0f
        fullDwellTicks = 0
        latchedDeniedGatePos = null
        awaitingGateExit = true
        outsideGateTicks = 0
        triggerRawTremor(0.50f, 360L)
    }

    /** Client-tick Nether-Portal-style dwell progress sensor (zero extra network packets). */
    fun onClientLevelTick(level: ClientLevel) {
        val player = Minecraft.getInstance().player ?: run {
            dwellProgress = 0f
            fullDwellTicks = 0
            latchedDeniedGatePos = null
            awaitingGateExit = false
            outsideGateTicks = 0
            return
        }

        val pBox = player.boundingBox
        val base = player.blockPosition()
        var foundGate: RealmKeystoneBlockEntity? = null
        outer@ for (dy in -3..1) {
            for (dx in -1..1) {
                for (dz in -1..1) {
                    val pos = BlockPos(base.x + dx, base.y + dy, base.z + dz)
                    val be = level.getBlockEntity(pos) as? RealmKeystoneBlockEntity ?: continue
                    if (!be.hasOpenGate) continue
                    val gateBox = RealmPortalSupport.riftTriggerBox(pos, be.isStructureFormed)
                    if (pBox.intersects(gateBox)) {
                        foundGate = be
                        break@outer
                    }
                }
            }
        }

        // Vanilla Nether-Portal exit lock: after arriving directly on top of a portal, stay quiet
        // indefinitely until the player steps completely off the portal for EXIT_CLEAR_TICKS ticks.
        if (awaitingGateExit) {
            if (foundGate != null) {
                outsideGateTicks = 0
                dwellProgress = (dwellProgress - 0.16f).coerceAtLeast(0f)
                fullDwellTicks = 0
                return
            } else {
                outsideGateTicks++
                dwellProgress = (dwellProgress - 0.16f).coerceAtLeast(0f)
                if (outsideGateTicks >= RealmPortalSupport.EXIT_CLEAR_TICKS.toInt()) {
                    awaitingGateExit = false
                    outsideGateTicks = 0
                }
                return
            }
        }

        if (foundGate != null) {
            // If dwell already peaked at 100% without server teleporting (e.g. private ACL denied),
            // smoothly release the screen squeeze and wait until the player steps out of the gate.
            if (latchedDeniedGatePos == foundGate.blockPos) {
                dwellProgress = (dwellProgress - 0.10f).coerceAtLeast(0f)
                return
            }
            if (latchedDeniedGatePos != null && latchedDeniedGatePos != foundGate.blockPos) {
                latchedDeniedGatePos = null
                fullDwellTicks = 0
            }
            val requiredTicks = if (player.abilities.instabuild) {
                RealmPortalSupport.CREATIVE_DWELL_TICKS
            } else {
                RealmPortalSupport.SURVIVAL_DWELL_TICKS
            }
            dwellPrimaryRgb = if (foundGate.isReturnGate) 0x5CEEFF else foundGate.primaryAccentRgb()
            dwellSecondaryRgb = if (foundGate.isReturnGate) 0xE6F8FF else foundGate.secondaryAccentRgb()
            dwellProgress = (dwellProgress + 1f / requiredTicks.toFloat()).coerceIn(0f, 1f)
            if (dwellProgress >= 0.999f) {
                fullDwellTicks++
                if (fullDwellTicks >= 12) {
                    latchedDeniedGatePos = foundGate.blockPos
                    fullDwellTicks = 0
                }
            } else {
                fullDwellTicks = 0
            }
        } else {
            latchedDeniedGatePos = null
            fullDwellTicks = 0
            dwellProgress = (dwellProgress - 0.12f).coerceAtLeast(0f)
        }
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
        triggerCameraTremor(0.95f, 540L, sourcePos, maxDist = 18.0)
    }

    private fun triggerRawTremor(ampDeg: Float, durationMs: Long) {
        val now = currentClockMs()
        val currentRemaining = currentTremorMagnitude(now)
        if (ampDeg >= currentRemaining * 0.8f) {
            tremorAmplitudeDeg = ampDeg.coerceAtMost(1.35f)
            tremorDurationMs = durationMs.coerceIn(180L, 950L)
            tremorStartMs = now
        }
    }

    private fun currentTremorMagnitude(now: Long): Float {
        if (tremorStartMs == 0L || tremorAmplitudeDeg <= 0.001f) return 0f
        val elapsed = now - tremorStartMs
        if (elapsed < 0L || elapsed >= tremorDurationMs) return 0f
        val t = elapsed.toFloat() / tremorDurationMs.toFloat()
        return tremorAmplitudeDeg * exp(-t * 4.2f)
    }

    /** Returns `(rollDeg, pitchDeg)` damped micro-tremor for `GameRenderer.bobHurt`, or `null` when idle. */
    @JvmStatic
    fun computeCameraTremor(): FloatArray? {
        val now = currentClockMs()
        val mag = currentTremorMagnitude(now)
        if (mag <= 0.004f) return null
        val sec = (now - tremorStartMs) / 1000.0
        val roll = (sin(sec * 36.0) * mag).toFloat()
        val pitch = (cos(sec * 46.0 + 0.7) * mag * 0.52f).toFloat()
        return floatArrayOf(roll, pitch)
    }

    /**
     * Returns FOV multiplier:
     * - While dwelling inside a gate: smooth tension pull-in (`1.0 -> 0.87`)
     * - After crossing: smooth spatial decompression breath (`+11.5% -> 0%` over `1.15s`)
     */
    @JvmStatic
    fun computeFovMultiplier(): Double {
        val now = currentClockMs()
        if (transitionStartMs != 0L) {
            val elapsed = now - transitionStartMs
            if (elapsed in 0L until 1150L) {
                val t = (elapsed.toDouble() / 1150.0).coerceIn(0.0, 1.0)
                val inv = 1.0 - t
                val ease = inv * inv * inv
                return 1.0 + 0.115 * ease
            }
        }
        if (dwellProgress > 0.005f) {
            val ease = dwellProgress * dwellProgress
            return 1.0 - 0.13 * ease
        }
        return 1.0
    }

    /** Renders both Nether-Portal-style dwell tension curtains and the parting vertical teleport curtain. */
    fun renderHudOverlay(gui: GuiGraphics, @Suppress("UNUSED_PARAMETER") partialTick: Float) {
        val w = gui.guiWidth()
        val h = gui.guiHeight()
        if (w <= 0 || h <= 0) return

        // 1. Active teleport transition curtain (highest priority)
        if (transitionStartMs != 0L) {
            val elapsed = currentClockMs() - transitionStartMs
            if (elapsed in 0L until transitionDurationMs) {
                renderTeleportCurtain(gui, w, h, elapsed.toFloat() / transitionDurationMs.toFloat())
                return
            } else if (elapsed >= transitionDurationMs) {
                transitionStartMs = 0L
            }
        }

        // 2. Nether-Portal-style dwell charge-up curtains creeping gently inward from screen edges
        if (dwellProgress > 0.01f) {
            renderDwellChargeOverlay(gui, w, h, dwellProgress)
        }
    }

    private fun renderDwellChargeOverlay(gui: GuiGraphics, w: Int, h: Int, p: Float) {
        val ease = p * p
        val pr = (dwellPrimaryRgb ushr 16) and 0xFF
        val pg = (dwellPrimaryRgb ushr 8) and 0xFF
        val pb = dwellPrimaryRgb and 0xFF
        val sr = (dwellSecondaryRgb ushr 16) and 0xFF
        val sg = (dwellSecondaryRgb ushr 8) and 0xFF
        val sb = dwellSecondaryRgb and 0xFF

        RenderSystem.enableBlend()
        RenderSystem.defaultBlendFunc()

        val curtainW = (w * 0.22f * ease).roundToInt()
        val darkAlpha = (ease * 0.72f * 255f).roundToInt().coerceIn(0, 255)
        val darkArgb = argb(darkAlpha, 9, 7, 20)
        if (curtainW > 0) {
            gui.fill(0, 0, curtainW, h, darkArgb)
            gui.fill(w - curtainW, 0, w, h, darkArgb)
        }

        // Soft feathered cosmic mist + subtle tinted rim line on the encroaching curtain borders
        val featherW = (28 + ease * 36).roundToInt()
        val steps = 6
        for (i in 0 until steps) {
            val u0 = i.toFloat() / steps
            val u1 = (i + 1).toFloat() / steps
            val a = ((1f - u0) * (1f - u0) * ease * 0.48f * 255f).roundToInt().coerceIn(0, 255)
            val mr = (9 + (pr - 9) * (1f - u0) * 0.45f).roundToInt().coerceIn(0, 255)
            val mg = (7 + (pg - 7) * (1f - u0) * 0.45f).roundToInt().coerceIn(0, 255)
            val mb = (20 + (pb - 20) * (1f - u0) * 0.45f).roundToInt().coerceIn(0, 255)
            val col = argb(a, mr, mg, mb)

            val lx0 = curtainW + (u0 * featherW).roundToInt()
            val lx1 = curtainW + (u1 * featherW).roundToInt()
            if (lx1 > lx0 && lx0 < w) gui.fill(lx0.coerceIn(0, w), 0, lx1.coerceIn(0, w), h, col)

            val rx0 = (w - curtainW) - (u1 * featherW).roundToInt()
            val rx1 = (w - curtainW) - (u0 * featherW).roundToInt()
            if (rx1 > rx0 && rx1 > 0) gui.fill(rx0.coerceIn(0, w), 0, rx1.coerceIn(0, w), h, col)
        }

        if (curtainW > 1) {
            val rimAlpha = (ease * 185f).roundToInt().coerceIn(0, 255)
            val rimCol = argb(rimAlpha, sr, sg, sb)
            gui.fill(curtainW - 1, 0, (curtainW + 1).coerceAtMost(w), h, rimCol)
            gui.fill((w - curtainW - 1).coerceAtLeast(0), 0, (w - curtainW + 1).coerceAtMost(w), h, rimCol)
        }
    }

    private fun renderTeleportCurtain(gui: GuiGraphics, w: Int, h: Int, t: Float) {
        val cx = w * 0.5f
        val pr = (transitionPrimaryRgb ushr 16) and 0xFF
        val pg = (transitionPrimaryRgb ushr 8) and 0xFF
        val pb = transitionPrimaryRgb and 0xFF
        val sr = (transitionSecondaryRgb ushr 16) and 0xFF
        val sg = (transitionSecondaryRgb ushr 8) and 0xFF
        val sb = transitionSecondaryRgb and 0xFF

        RenderSystem.enableBlend()
        RenderSystem.defaultBlendFunc()

        // Phase 1 & 2 (0.00 -> 0.68): Unhurried vertical cosmic curtains part smoothly from center slit
        if (t < 0.70f) {
            val openT = ((t - 0.14f) / 0.56f).coerceIn(0f, 1f)
            val easeOpen = easeInOutCubic(openT)
            val slitHalf = (1.5f + easeOpen * (w * 0.58f)).roundToInt()
            val curtainAlpha = (1f - easeInQuad(((t - 0.44f) / 0.26f).coerceIn(0f, 1f))).coerceIn(0f, 1f) * 0.94f
            val darkArgb = argb((curtainAlpha * 255f).roundToInt(), 9, 7, 19)

            val leftEdge = (cx - slitHalf).roundToInt().coerceAtLeast(0)
            val rightEdge = (cx + slitHalf).roundToInt().coerceAtMost(w)

            if (leftEdge > 0) gui.fill(0, 0, leftEdge, h, darkArgb)
            if (rightEdge < w) gui.fill(rightEdge, 0, w, h, darkArgb)

            val featherW = (28 + (1f - openT) * 22).roundToInt().coerceAtLeast(10)
            val seamAlpha = (sin((t / 0.70f).coerceIn(0f, 1f) * PI).toFloat() * 0.86f).coerceIn(0f, 1f)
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

            val glintAlpha = (seamAlpha * 235f).roundToInt().coerceIn(0, 255)
            val glintCol = argb(glintAlpha, sr, sg, sb)
            if (leftEdge in 1 until w) gui.fill((leftEdge - 1).coerceAtLeast(0), 0, (leftEdge + 1).coerceAtMost(w), h, glintCol)
            if (rightEdge in 1 until w) gui.fill((rightEdge - 1).coerceAtLeast(0), 0, (rightEdge + 1).coerceAtMost(w), h, glintCol)

            if (t < 0.18f) {
                val flash = (1f - t / 0.18f).let { it * it }
                val coreCol = argb((flash * 215f).roundToInt().coerceIn(0, 255), 245, 240, 255)
                val cxInt = cx.roundToInt()
                gui.fill((cxInt - 1).coerceAtLeast(0), 0, (cxInt + 1).coerceAtMost(w), h, coreCol)
            }
        }

        // Phase 3 (0.30 -> 1.00): Restrained peripheral tinted afterglow vignette
        if (t > 0.30f) {
            val vigT = ((t - 0.30f) / 0.70f).coerceIn(0f, 1f)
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
