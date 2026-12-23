package cn.xm1221.MieHexRevolution.client.ideawork

import cn.xm1221.ideawork.api.vfx.BuiltinVfxPresets
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import com.mojang.math.Axis
import net.minecraft.client.Camera
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.RenderType
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.phys.Vec3
import org.joml.Matrix4f
import java.util.Random
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * High-craft world-space 3D additive geometry renderer for IdeaWork genesis/teleport/collapse VFX.
 *
 * Uses smooth high-segment celestial rings, curved Bézier conduits, faceted 3D octahedron crystals,
 * and volumetric tapered light columns (eliminating coarse 6-sided ribbons & flat raster grids)
 * while strictly honoring Z-fighting offsets (`y >= +0.05f` above terrain).
 */
object GenesisWorldVfxRenderer {
    private data class ActiveEffect(
        val instanceId: UUID,
        val presetId: ResourceLocation,
        val dimensionId: ResourceLocation,
        val anchor: Vec3,
        val radius: Float,
        val durationTicks: Int,
        val seed: Long,
        val primaryRgb: Int,
        val accentRgb: Int,
        val startMs: Long,
    )

    private val active = ConcurrentHashMap<UUID, ActiveEffect>()

    fun submit(
        instanceId: UUID,
        presetId: ResourceLocation,
        dimensionId: ResourceLocation,
        anchor: Vec3,
        radius: Float,
        durationTicks: Int,
        seed: Long,
        primaryRgb: Int,
        accentRgb: Int,
        elapsedTicks: Int,
    ) {
        val now = System.currentTimeMillis()
        active.computeIfAbsent(instanceId) {
            ActiveEffect(
                instanceId = instanceId,
                presetId = presetId,
                dimensionId = dimensionId,
                anchor = anchor,
                radius = radius,
                durationTicks = durationTicks.coerceAtLeast(1),
                seed = seed,
                primaryRgb = primaryRgb and 0xFFFFFF,
                accentRgb = accentRgb and 0xFFFFFF,
                startMs = now - elapsedTicks * 50L,
            )
        }
    }

    fun clear() {
        active.clear()
    }

    fun renderWorld(poseStack: PoseStack, camera: Camera, partialTick: Float) {
        if (active.isEmpty()) return
        val mc = Minecraft.getInstance()
        val level = mc.level ?: run {
            active.clear()
            return
        }
        val currentDim = level.dimension().location()
        val now = System.currentTimeMillis()
        val camPos = camera.position
        val buffers = mc.renderBuffers().bufferSource()
        val vc = buffers.getBuffer(RenderType.lightning())
        var drewAny = false

        val it = active.entries.iterator()
        while (it.hasNext()) {
            val effect = it.next().value
            val totalMs = effect.durationTicks * 50L
            val ageMs = now - effect.startMs
            if (ageMs >= totalMs || effect.dimensionId != currentDim) {
                if (ageMs >= totalMs) it.remove()
                continue
            }
            val progress = (ageMs.toDouble() / totalMs.toDouble()).coerceIn(0.0, 1.0).toFloat()
            val ageSec = ageMs / 1000.0
            val distSq = effect.anchor.distanceToSqr(camPos)
            if (distSq > 256.0 * 256.0) continue

            poseStack.pushPose()
            poseStack.translate(
                effect.anchor.x - camPos.x,
                effect.anchor.y - camPos.y,
                effect.anchor.z - camPos.z,
            )

            when (effect.presetId) {
                BuiltinVfxPresets.GENESIS_RIFT -> renderGenesisRift(poseStack, vc, effect, progress, ageSec)
                BuiltinVfxPresets.GENESIS_BLOOM -> renderGenesisBloom(poseStack, vc, effect, progress, ageSec)
                BuiltinVfxPresets.TERRA_PULSE -> renderTerraPulse(poseStack, vc, effect, progress, ageSec)
                BuiltinVfxPresets.REALM_SHIMMER -> renderRealmShimmer(poseStack, vc, effect, progress, ageSec)
                BuiltinVfxPresets.DIMENSIONAL_COLLAPSE -> renderCollapse(poseStack, vc, effect, progress, ageSec)
            }

            poseStack.popPose()
            drewAny = true
        }

        if (drewAny) {
            buffers.endBatch(RenderType.lightning())
        }
    }

    private fun renderGenesisRift(
        poseStack: PoseStack,
        vc: VertexConsumer,
        fx: ActiveEffect,
        progress: Float,
        ageSec: Double,
    ) {
        val fade = envelope(progress, 0.08f, 0.62f)
        val easeOut = 1f - (1f - progress) * (1f - progress) * (1f - progress)
        val m = poseStack.last().pose()

        // 1. Smooth 20-segment tapered celestial singularity column
        val beamRadius = (0.28f + (1f - progress) * 1.15f) * (fx.radius / 6.0f).coerceIn(0.6f, 2.0f)
        drawTaperedColumn(m, vc, beamRadius * 1.40f, beamRadius * 0.55f, -3f, 52f, 20, fx.primaryRgb, 0.22f * fade, ageSec * 1.1)
        drawTaperedColumn(m, vc, beamRadius * 0.68f, beamRadius * 0.22f, -1.5f, 58f, 18, fx.accentRgb, 0.44f * fade, -ageSec * 1.8)
        drawTaperedColumn(m, vc, beamRadius * 0.24f, beamRadius * 0.06f, -0.5f, 64f, 14, 0xFFFFFF, 0.68f * fade, ageSec * 2.6)

        // 2. Smooth expanding spherical distortion shockwave shells
        val domeR1 = 0.7f + easeOut * fx.radius * 2.2f
        drawSmoothShockDome(m, vc, domeR1, fx.primaryRgb, 0.20f * (1f - progress) * fade, ageSec * 0.5)
        if (progress > 0.14f) {
            val p2 = ((progress - 0.14f) / 0.86f).coerceIn(0f, 1f)
            val domeR2 = 0.5f + p2 * fx.radius * 1.65f
            drawSmoothShockDome(m, vc, domeR2, fx.accentRgb, 0.24f * (1f - p2), -ageSec * 0.9)
        }

        // 3. Three smooth 36-segment tilted celestial rings with engraved rune notches
        for (ring in 0 until 3) {
            poseStack.pushPose()
            poseStack.translate(0.0, 0.6 + ring * 0.55, 0.0)
            poseStack.mulPose(Axis.XP.rotationDegrees(ring * 36f - 24f))
            poseStack.mulPose(Axis.ZP.rotationDegrees(ring * 22f + 14f))
            poseStack.mulPose(Axis.YP.rotationDegrees(((ageSec * (44.0 + ring * 22.0) * if (ring % 2 == 0) 1.0 else -1.0) % 360.0).toFloat()))
            val r = fx.radius * (0.48f + ring * 0.24f) * (0.35f + easeOut * 0.85f)
            drawCelestialRing(
                poseStack.last().pose(), vc, r, 0.12f + ring * 0.03f, 36,
                if (ring == 1) fx.accentRgb else fx.primaryRgb,
                if (ring == 2) 0xFFFFFF else fx.accentRgb,
                0.72f * fade,
                notchStep = 3,
            )
            poseStack.popPose()
        }

        // 4. Branching spatial fracture lightning tears radiating outward
        val rng = Random(fx.seed)
        for (b in 0 until 8) {
            val yaw = rng.nextDouble() * 2.0 * PI + ageSec * 0.28
            val len = fx.radius * (0.70f + rng.nextFloat() * 1.05f) * (0.35f + easeOut * 0.80f)
            val h = 1.2f + rng.nextFloat() * 8.0f
            drawSpatialBolt(
                m, vc,
                0f, 0.8f, 0f,
                (cos(yaw) * len).toFloat(), h, (sin(yaw) * len).toFloat(),
                fx.accentRgb, 0.78f * fade * (0.65f + 0.35f * sin(ageSec * 12.0 + b).toFloat()),
                fx.seed + b * 97L + (ageSec * 5.0).toLong(),
            )
        }

        // 5. Ascending 3D faceted octahedron crystal shards
        for (i in 0 until 16) {
            val angle = ageSec * 1.45 + i * (2.0 * PI / 16.0)
            val r = fx.radius * (0.32f + (i % 4) * 0.20f) * (0.55f + easeOut * 0.65f)
            val px = (cos(angle) * r).toFloat()
            val pz = (sin(angle) * r).toFloat()
            val py = ((ageSec * 2.4 + i * 0.65) % 9.5).toFloat() - 0.4f
            drawOctahedronCrystal(
                m, vc, px, py, pz,
                0.14f, 0.42f,
                if (i % 3 == 0) 0xFFFFFF else fx.accentRgb,
                0.80f * fade,
                rotYRad = (angle * 1.6).toFloat(),
            )
        }
    }

    private fun renderGenesisBloom(
        poseStack: PoseStack,
        vc: VertexConsumer,
        fx: ActiveEffect,
        progress: Float,
        ageSec: Double,
    ) {
        val fade = envelope(progress, 0.08f, 0.55f)
        val easeOut = 1f - (1f - progress) * (1f - progress)
        val m = poseStack.last().pose()

        // Smooth 40-segment expanding ground wavefronts (well above ground at y = +0.05/+0.08)
        val waveR = 0.55f + easeOut * fx.radius * 1.75f
        poseStack.pushPose()
        poseStack.translate(0.0, 0.05, 0.0)
        drawCelestialRing(poseStack.last().pose(), vc, waveR, 0.24f, 40, fx.primaryRgb, fx.accentRgb, 0.80f * fade, notchStep = 4)
        poseStack.popPose()

        poseStack.pushPose()
        poseStack.translate(0.0, 0.08, 0.0)
        drawCelestialRing(poseStack.last().pose(), vc, waveR * 0.72f, 0.12f, 32, 0xFFFFFF, fx.primaryRgb, 0.55f * fade, notchStep = 0)
        poseStack.popPose()

        // Soft luminous rising horizon curtain
        drawTaperedColumn(m, vc, waveR, waveR * 1.06f, 0.05f, 2.8f * (1f - progress * 0.45f), 24, fx.primaryRgb, 0.22f * fade, ageSec * 0.4)

        // Ascending double-helix energy streams
        drawHelixRibbon(m, vc, 2, 1.2f + easeOut * 2.4f, 7.2f, 0.11f, fx.accentRgb, 0.72f * fade, ageSec * 2.2)
        drawHelixRibbon(m, vc, 2, 0.7f + easeOut * 1.6f, 8.6f, 0.07f, 0xFFFFFF, 0.55f * fade, -ageSec * 2.9)
    }

    private fun renderTerraPulse(
        poseStack: PoseStack,
        vc: VertexConsumer,
        fx: ActiveEffect,
        progress: Float,
        ageSec: Double,
    ) {
        val fade = envelope(progress, 0.08f, 0.50f)
        val easeOut = 1f - (1f - progress) * (1f - progress)
        val r = (fx.radius * (0.22f + 0.88f * easeOut)).coerceAtLeast(1.0f)
        val m = poseStack.last().pose()

        // Concentric smooth 36-segment genesis wavefront rings (replaces old flat raster crossing grid!)
        poseStack.pushPose()
        poseStack.translate(0.0, 0.05, 0.0)
        drawCelestialRing(poseStack.last().pose(), vc, r, 0.18f, 36, fx.accentRgb, fx.primaryRgb, 0.82f * fade, notchStep = 3)
        poseStack.popPose()

        poseStack.pushPose()
        poseStack.translate(0.0, 0.08, 0.0)
        drawCelestialRing(poseStack.last().pose(), vc, r * 0.62f, 0.09f, 28, fx.primaryRgb, 0xFFFFFF, 0.52f * fade, notchStep = 0)
        poseStack.popPose()

        // Gentle ascending crystalline motes around the newly materialized chunk
        for (i in 0 until 8) {
            val a = ageSec * 1.1 + i * (2.0 * PI / 8.0)
            val rad = r * (0.45f + (i % 2) * 0.35f)
            val cy = 0.35f + progress * 2.6f + (i % 3) * 0.4f
            drawOctahedronCrystal(
                m, vc,
                (cos(a) * rad).toFloat(), cy, (sin(a) * rad).toFloat(),
                0.08f, 0.22f,
                if (i % 2 == 0) fx.accentRgb else fx.primaryRgb,
                0.74f * fade,
                rotYRad = a.toFloat(),
            )
        }
        drawTaperedColumn(m, vc, r * 0.18f, r * 0.05f, 0.05f, 3.8f * (1f - progress * 0.35f), 14, fx.accentRgb, 0.26f * fade, ageSec * 1.4)
    }

    private fun renderRealmShimmer(
        poseStack: PoseStack,
        vc: VertexConsumer,
        fx: ActiveEffect,
        progress: Float,
        ageSec: Double,
    ) {
        val fade = envelope(progress, 0.12f, 0.60f)
        val m = poseStack.last().pose()

        drawHelixRibbon(m, vc, 3, (fx.radius * 0.42f).coerceIn(0.85f, 2.6f), 4.4f, 0.10f, fx.primaryRgb, 0.78f * fade, ageSec * 4.0)
        poseStack.pushPose()
        poseStack.translate(0.0, 1.35, 0.0)
        poseStack.mulPose(Axis.YP.rotationDegrees(((ageSec * 65.0) % 360.0).toFloat()))
        drawCelestialRing(poseStack.last().pose(), vc, 1.55f * (1.2f - progress * 0.5f), 0.13f, 32, fx.accentRgb, 0xFFFFFF, 0.80f * fade, notchStep = 4)
        poseStack.popPose()
    }

    private fun renderCollapse(
        poseStack: PoseStack,
        vc: VertexConsumer,
        fx: ActiveEffect,
        progress: Float,
        ageSec: Double,
    ) {
        val inv = (1f - progress).coerceIn(0.05f, 1f)
        val fade = envelope(progress, 0.05f, 0.85f)
        val m = poseStack.last().pose()

        drawSmoothShockDome(m, vc, fx.radius * inv, fx.primaryRgb, 0.48f * fade, -ageSec * 3.4)
        for (k in 0 until 3) {
            poseStack.pushPose()
            poseStack.mulPose(Axis.XP.rotationDegrees(k * 55f))
            poseStack.mulPose(Axis.YP.rotationDegrees(((-ageSec * (105.0 + k * 42.0)) % 360.0).toFloat()))
            drawCelestialRing(poseStack.last().pose(), vc, fx.radius * inv * (1.12f - k * 0.2f), 0.18f, 32, fx.accentRgb, 0x240836, 0.85f * fade, notchStep = 4)
            poseStack.popPose()
        }
        for (i in 0 until 14) {
            val a = ageSec * 3.2 + i * (2.0 * PI / 14.0)
            val r = fx.radius * inv * (0.4f + (i % 4) * 0.25f)
            val py = sin(ageSec * 2.5 + i).toFloat() * fx.radius * inv * 0.5f
            drawOctahedronCrystal(m, vc, (cos(a) * r).toFloat(), py, (sin(a) * r).toFloat(), 0.13f, 0.38f, fx.accentRgb, 0.82f * fade, rotYRad = a.toFloat())
        }
    }

    // === Shared High-Craft 3D Geometry Primitives ===

    /**
     * Smooth N-segment celestial ring with feathered gradient edge and optional arcane rune notches.
     */
    fun drawCelestialRing(
        m: Matrix4f,
        vc: VertexConsumer,
        radius: Float,
        halfWidth: Float,
        segments: Int = 36,
        colorA: Int,
        colorB: Int,
        alpha: Float,
        notchStep: Int = 3,
    ) {
        val segs = segments.coerceAtLeast(12)
        val rIn = (radius - halfWidth).coerceAtLeast(0.03f)
        val rOut = radius + halfWidth
        val (ar, ag, ab) = unpackRgb(colorA)
        val (br, bg, bb) = unpackRgb(colorB)

        for (i in 0 until segs) {
            val a0 = i * (2.0 * PI / segs)
            val a1 = (i + 1) * (2.0 * PI / segs)
            val c0 = cos(a0).toFloat()
            val s0 = sin(a0).toFloat()
            val c1 = cos(a1).toFloat()
            val s1 = sin(a1).toFloat()

            val wave0 = (0.5f + 0.5f * sin(a0 * 3.0).toFloat())
            val wave1 = (0.5f + 0.5f * sin(a1 * 3.0).toFloat())
            val r0 = ar + (br - ar) * wave0
            val g0 = ag + (bg - ag) * wave0
            val b0 = ab + (bb - ab) * wave0
            val r1 = ar + (br - ar) * wave1
            val g1 = ag + (bg - ag) * wave1
            val b1 = ab + (bb - ab) * wave1

            val segAlpha0 = if (notchStep > 0 && i % notchStep == 0) alpha * 1.15f else alpha * 0.80f
            val segAlpha1 = if (notchStep > 0 && (i + 1) % notchStep == 0) alpha * 1.15f else alpha * 0.80f
            val a0Clamped = segAlpha0.coerceIn(0f, 1f)
            val a1Clamped = segAlpha1.coerceIn(0f, 1f)

            // Main celestial band
            vc.vertex(m, c0 * rIn, 0f, s0 * rIn).color(r0, g0, b0, a0Clamped * 0.65f).endVertex()
            vc.vertex(m, c0 * radius, 0f, s0 * radius).color(r0, g0, b0, a0Clamped).endVertex()
            vc.vertex(m, c1 * radius, 0f, s1 * radius).color(r1, g1, b1, a1Clamped).endVertex()
            vc.vertex(m, c1 * rIn, 0f, s1 * rIn).color(r1, g1, b1, a1Clamped * 0.65f).endVertex()

            vc.vertex(m, c0 * radius, 0f, s0 * radius).color(r0, g0, b0, a0Clamped).endVertex()
            vc.vertex(m, c0 * rOut, 0f, s0 * rOut).color(r0, g0, b0, a0Clamped * 0.18f).endVertex()
            vc.vertex(m, c1 * rOut, 0f, s1 * rOut).color(r1, g1, b1, a1Clamped * 0.18f).endVertex()
            vc.vertex(m, c1 * radius, 0f, s1 * radius).color(r1, g1, b1, a1Clamped).endVertex()
        }
    }

    /** Backwards-compatible delegate upgraded to smooth celestial ring geometry. */
    fun drawHexArcRing(
        m: Matrix4f,
        vc: VertexConsumer,
        radius: Float,
        halfWidth: Float,
        colorA: Int,
        colorB: Int,
        alpha: Float,
    ) = drawCelestialRing(m, vc, radius, halfWidth, 32, colorA, colorB, alpha, notchStep = 4)

    /**
     * Smooth tapered volumetric column of light (replaces coarse 6-sided flat prism).
     */
    fun drawTaperedColumn(
        m: Matrix4f,
        vc: VertexConsumer,
        radiusBottom: Float,
        radiusTop: Float,
        y0: Float,
        y1: Float,
        segments: Int,
        rgb: Int,
        alpha: Float,
        rotRad: Double,
    ) {
        val segs = segments.coerceAtLeast(8)
        val (r, g, b) = unpackRgb(rgb)
        for (i in 0 until segs) {
            val a0 = rotRad + i * (2.0 * PI / segs)
            val a1 = rotRad + (i + 1) * (2.0 * PI / segs)
            val c0 = cos(a0).toFloat()
            val s0 = sin(a0).toFloat()
            val c1 = cos(a1).toFloat()
            val s1 = sin(a1).toFloat()
            vc.vertex(m, c0 * radiusBottom, y0, s0 * radiusBottom).color(r, g, b, alpha).endVertex()
            vc.vertex(m, c1 * radiusBottom, y0, s1 * radiusBottom).color(r, g, b, alpha).endVertex()
            vc.vertex(m, c1 * radiusTop, y1, s1 * radiusTop).color(r, g, b, alpha * 0.04f).endVertex()
            vc.vertex(m, c0 * radiusTop, y1, s0 * radiusTop).color(r, g, b, alpha * 0.04f).endVertex()
        }
    }

    fun drawHexBeam(
        m: Matrix4f,
        vc: VertexConsumer,
        radius: Float,
        y0: Float,
        y1: Float,
        rgb: Int,
        alpha: Float,
        rotRad: Double,
    ) = drawTaperedColumn(m, vc, radius, radius * 0.45f, y0, y1, 16, rgb, alpha, rotRad)

    /**
     * Smooth curved quadratic Bézier energy conduit arc with a traveling luminous pulse bead.
     */
    fun drawCurvedArcBeam(
        m: Matrix4f,
        vc: VertexConsumer,
        x0: Float, y0: Float, z0: Float,
        cx: Float, cy: Float, cz: Float,
        x1: Float, y1: Float, z1: Float,
        segments: Int,
        halfW: Float,
        rgb: Int,
        pulseRgb: Int,
        alpha: Float,
        pulseT: Float,
    ) {
        val segs = segments.coerceAtLeast(6)
        var px = x0
        var py = y0
        var pz = z0
        for (i in 1..segs) {
            val t = i.toFloat() / segs.toFloat()
            val inv = 1f - t
            val nx = inv * inv * x0 + 2f * inv * t * cx + t * t * x1
            val ny = inv * inv * y0 + 2f * inv * t * cy + t * t * y1
            val nz = inv * inv * z0 + 2f * inv * t * cz + t * t * z1

            val midT = (i - 0.5f) / segs.toFloat()
            val dPulse = kotlin.math.abs(midT - pulseT)
            val pulseBoost = (1f - (dPulse / 0.16f).coerceIn(0f, 1f))
            val w = halfW * (0.75f + 0.55f * sin(midT * PI).toFloat() + pulseBoost * 0.95f)
            val segAlpha = (alpha * (0.65f + 0.35f * sin(midT * PI).toFloat()) + pulseBoost * 0.35f).coerceIn(0f, 1f)
            val col = if (pulseBoost > 0.35f) pulseRgb else rgb

            drawBeamSegment3D(
                m, vc,
                px, py, pz,
                nx, ny, nz,
                w, col, segAlpha,
                rollRad = (PI / 4.0).toFloat(),
            )
            px = nx
            py = ny
            pz = nz
        }
    }

    /**
     * True 3D 8-facet bipyramid / octahedron crystal (replaces flat crossed diamond planes).
     */
    fun drawOctahedronCrystal(
        m: Matrix4f,
        vc: VertexConsumer,
        cx: Float,
        cy: Float,
        cz: Float,
        radius: Float,
        halfH: Float,
        rgb: Int,
        alpha: Float,
        rotYRad: Float = 0f,
    ) {
        val (r, g, b) = unpackRgb(rgb)
        val vertsX = FloatArray(4)
        val vertsZ = FloatArray(4)
        for (i in 0 until 4) {
            val ang = rotYRad + i * (PI * 0.5)
            vertsX[i] = cx + (cos(ang) * radius).toFloat()
            vertsZ[i] = cz + (sin(ang) * radius).toFloat()
        }
        val topY = cy + halfH
        val botY = cy - halfH

        for (i in 0 until 4) {
            val next = (i + 1) % 4
            val shadeUp = if (i % 2 == 0) 1.0f else 0.82f
            val shadeDn = if (i % 2 == 0) 0.72f else 0.56f
            // Upper facet (degenerate quad -> clean triangle)
            vc.vertex(m, vertsX[i], cy, vertsZ[i]).color(r * shadeUp, g * shadeUp, b * shadeUp, alpha).endVertex()
            vc.vertex(m, vertsX[next], cy, vertsZ[next]).color(r * shadeUp, g * shadeUp, b * shadeUp, alpha).endVertex()
            vc.vertex(m, cx, topY, cz).color(1f, 1f, 1f, alpha).endVertex()
            vc.vertex(m, cx, topY, cz).color(1f, 1f, 1f, alpha).endVertex()

            // Lower facet
            vc.vertex(m, vertsX[next], cy, vertsZ[next]).color(r * shadeDn, g * shadeDn, b * shadeDn, alpha * 0.85f).endVertex()
            vc.vertex(m, vertsX[i], cy, vertsZ[i]).color(r * shadeDn, g * shadeDn, b * shadeDn, alpha * 0.85f).endVertex()
            vc.vertex(m, cx, botY, cz).color(r * 0.45f, g * 0.45f, b * 0.45f, alpha * 0.72f).endVertex()
            vc.vertex(m, cx, botY, cz).color(r * 0.45f, g * 0.45f, b * 0.45f, alpha * 0.72f).endVertex()
        }
    }

    private fun drawSmoothShockDome(
        m: Matrix4f,
        vc: VertexConsumer,
        radius: Float,
        rgb: Int,
        alpha: Float,
        rotRad: Double,
    ) {
        val (r, g, b) = unpackRgb(rgb)
        val latBands = 8
        val lonSegs = 20
        for (lat in 0 until latBands) {
            val t0 = -0.30 * PI + (lat.toDouble() / latBands) * (0.80 * PI)
            val t1 = -0.30 * PI + ((lat + 1).toDouble() / latBands) * (0.80 * PI)
            val y0 = (sin(t0) * radius).toFloat()
            val y1 = (sin(t1) * radius).toFloat()
            val r0 = (cos(t0) * radius).toFloat()
            val r1 = (cos(t1) * radius).toFloat()
            val bandAlpha = alpha * sin(((lat + 0.5) / latBands) * PI).toFloat()
            for (lon in 0 until lonSegs) {
                val p0 = rotRad + lon * (2.0 * PI / lonSegs)
                val p1 = rotRad + (lon + 1) * (2.0 * PI / lonSegs)
                vc.vertex(m, (cos(p0) * r0).toFloat(), y0, (sin(p0) * r0).toFloat()).color(r, g, b, bandAlpha).endVertex()
                vc.vertex(m, (cos(p1) * r0).toFloat(), y0, (sin(p1) * r0).toFloat()).color(r, g, b, bandAlpha).endVertex()
                vc.vertex(m, (cos(p1) * r1).toFloat(), y1, (sin(p1) * r1).toFloat()).color(r, g, b, bandAlpha * 0.65f).endVertex()
                vc.vertex(m, (cos(p0) * r1).toFloat(), y1, (sin(p0) * r1).toFloat()).color(r, g, b, bandAlpha * 0.65f).endVertex()
            }
        }
    }

    private fun drawHelixRibbon(
        m: Matrix4f,
        vc: VertexConsumer,
        strands: Int,
        radius: Float,
        height: Float,
        width: Float,
        rgb: Int,
        alpha: Float,
        phaseRad: Double,
    ) {
        val (r, g, b) = unpackRgb(rgb)
        val segs = 32
        for (s in 0 until strands) {
            val baseAng = phaseRad + s * (2.0 * PI / strands)
            for (i in 0 until segs) {
                val u0 = i.toFloat() / segs
                val u1 = (i + 1).toFloat() / segs
                val a0 = baseAng + u0 * PI * 3.5
                val a1 = baseAng + u1 * PI * 3.5
                val x0 = (cos(a0) * radius).toFloat()
                val z0 = (sin(a0) * radius).toFloat()
                val x1 = (cos(a1) * radius).toFloat()
                val z1 = (sin(a1) * radius).toFloat()
                val y0 = u0 * height
                val y1 = u1 * height
                val fade0 = alpha * sin(u0 * PI).toFloat()
                val fade1 = alpha * sin(u1 * PI).toFloat()
                vc.vertex(m, x0, y0 - width, z0).color(r, g, b, fade0).endVertex()
                vc.vertex(m, x0, y0 + width, z0).color(r, g, b, fade0).endVertex()
                vc.vertex(m, x1, y1 + width, z1).color(r, g, b, fade1).endVertex()
                vc.vertex(m, x1, y1 - width, z1).color(r, g, b, fade1).endVertex()
            }
        }
    }

    fun drawSpatialBolt(
        m: Matrix4f,
        vc: VertexConsumer,
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        rgb: Int,
        alpha: Float,
        seed: Long,
        baseHalfW: Float = 0.065f,
    ) {
        val rng = Random(seed)
        val segs = 6
        var px = x0
        var py = y0
        var pz = z0
        for (i in 1..segs) {
            val t = i.toFloat() / segs
            val jitter = if (i == segs) 0f else 0.42f
            val nx = x0 + (x1 - x0) * t + (rng.nextFloat() - 0.5f) * jitter * 2f
            val ny = y0 + (y1 - y0) * t + (rng.nextFloat() - 0.5f) * jitter * 2f
            val nz = z0 + (z1 - z0) * t + (rng.nextFloat() - 0.5f) * jitter * 2f
            drawBeamSegment3D(
                m, vc, px, py, pz, nx, ny, nz,
                baseHalfW * (1f - t * 0.55f),
                rgb, alpha,
                rollRad = (PI / 4.0).toFloat(),
            )
            px = nx
            py = ny
            pz = nz
        }
    }

    fun drawBeamSegment3D(
        m: Matrix4f,
        vc: VertexConsumer,
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        halfW: Float,
        rgb: Int,
        alpha: Float,
        rollRad: Float = 0f,
    ) {
        val (r, g, b) = unpackRgb(rgb)
        val dx = x1 - x0
        val dy = y1 - y0
        val dz = z1 - z0
        val len = sqrt((dx * dx + dy * dy + dz * dz).toDouble()).toFloat()
        if (len < 0.0005f) return
        val tx = dx / len
        val ty = dy / len
        val tz = dz / len

        val refX: Float
        val refY: Float
        val refZ: Float
        if (kotlin.math.abs(ty) < 0.9f) {
            refX = 0f; refY = 1f; refZ = 0f
        } else {
            refX = 1f; refY = 0f; refZ = 0f
        }

        var ux = ty * refZ - tz * refY
        var uy = tz * refX - tx * refZ
        var uz = tx * refY - ty * refX
        val uLen = sqrt((ux * ux + uy * uy + uz * uz).toDouble()).toFloat()
        if (uLen < 0.0005f) return
        ux = (ux / uLen) * halfW
        uy = (uy / uLen) * halfW
        uz = (uz / uLen) * halfW

        var vx = ty * uz - tz * uy
        var vy = tz * ux - tx * uz
        var vz = tx * uy - ty * ux
        val vLen = sqrt((vx * vx + vy * vy + vz * vz).toDouble()).toFloat()
        if (vLen < 0.0005f) return
        vx = (vx / vLen) * halfW
        vy = (vy / vLen) * halfW
        vz = (vz / vLen) * halfW

        if (rollRad != 0f) {
            val rc = cos(rollRad.toDouble()).toFloat()
            val rs = sin(rollRad.toDouble()).toFloat()
            val rux = ux * rc + vx * rs
            val ruy = uy * rc + vy * rs
            val ruz = uz * rc + vz * rs
            val rvx = -ux * rs + vx * rc
            val rvy = -uy * rs + vy * rc
            val rvz = -uz * rs + vz * rc
            ux = rux; uy = ruy; uz = ruz
            vx = rvx; vy = rvy; vz = rvz
        }

        vc.vertex(m, x0 - ux, y0 - uy, z0 - uz).color(r, g, b, alpha).endVertex()
        vc.vertex(m, x0 + ux, y0 + uy, z0 + uz).color(r, g, b, alpha).endVertex()
        vc.vertex(m, x1 + ux, y1 + uy, z1 + uz).color(r, g, b, alpha).endVertex()
        vc.vertex(m, x1 - ux, y1 - uy, z1 - uz).color(r, g, b, alpha).endVertex()

        vc.vertex(m, x0 - vx, y0 - vy, z0 - vz).color(r, g, b, alpha).endVertex()
        vc.vertex(m, x0 + vx, y0 + vy, z0 + vz).color(r, g, b, alpha).endVertex()
        vc.vertex(m, x1 + vx, y1 + vy, z1 + vz).color(r, g, b, alpha).endVertex()
        vc.vertex(m, x1 - vx, y1 - vy, z1 - vz).color(r, g, b, alpha).endVertex()
    }

    fun drawPrismShard(
        m: Matrix4f,
        vc: VertexConsumer,
        cx: Float,
        cy: Float,
        cz: Float,
        halfW: Float,
        halfH: Float,
        rgb: Int,
        alpha: Float,
        rotYRad: Float = 0f,
    ) = drawOctahedronCrystal(m, vc, cx, cy, cz, halfW, halfH, rgb, alpha, rotYRad)

    private fun envelope(progress: Float, fadeIn: Float, fadeOutStart: Float): Float = when {
        progress < fadeIn -> (progress / fadeIn.coerceAtLeast(0.01f)).coerceIn(0f, 1f)
        progress > fadeOutStart -> (1f - (progress - fadeOutStart) / (1f - fadeOutStart).coerceAtLeast(0.01f)).coerceIn(0f, 1f)
        else -> 1f
    }

    private fun unpackRgb(rgb: Int): Triple<Float, Float, Float> = Triple(
        ((rgb ushr 16) and 0xFF) / 255f,
        ((rgb ushr 8) and 0xFF) / 255f,
        (rgb and 0xFF) / 255f,
    )
}
