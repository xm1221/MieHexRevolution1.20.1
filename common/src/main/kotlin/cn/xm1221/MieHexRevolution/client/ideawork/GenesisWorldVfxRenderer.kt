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
 * Unrestrained world-space 3D additive geometry renderer for IdeaWork genesis/teleport/collapse VFX.
 *
 * Uses `RenderType.lightning()` (additive luminous quads, no culling) directly in world space,
 * completely free from vanilla particle limits or sprite look.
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
        val fade = envelope(progress, 0.10f, 0.65f)
        val easeOut = 1f - (1f - progress) * (1f - progress) * (1f - progress)
        val m = poseStack.last().pose()

        // 1. Sky-piercing multi-layer hexagonal Genesis Pillar (64 blocks tall)
        val beamRadius = (0.35f + (1f - progress) * 1.45f) * (fx.radius / 6.0f).coerceIn(0.6f, 2.2f)
        drawHexBeam(m, vc, beamRadius * 1.45f, -4f, 64f, fx.primaryRgb, 0.28f * fade, ageSec * 1.4)
        drawHexBeam(m, vc, beamRadius * 0.72f, -2f, 68f, fx.accentRgb, 0.52f * fade, -ageSec * 2.2)
        drawHexBeam(m, vc, beamRadius * 0.30f, -1f, 72f, 0xFFFFFF, 0.72f * fade, ageSec * 3.1)

        // 2. Dual expanding 3D geodesic shockwave shells
        val domeR1 = 0.8f + easeOut * fx.radius * 2.3f
        drawGeodesicDome(m, vc, domeR1, fx.primaryRgb, 0.24f * (1f - progress) * fade, ageSec * 0.6)
        if (progress > 0.12f) {
            val p2 = ((progress - 0.12f) / 0.88f).coerceIn(0f, 1f)
            val domeR2 = 0.6f + p2 * fx.radius * 1.75f
            drawGeodesicDome(m, vc, domeR2, fx.accentRgb, 0.30f * (1f - p2), -ageSec * 1.1)
        }

        // 3. Triple tilted counter-rotating arcane astrolabe rings
        for (ring in 0 until 3) {
            poseStack.pushPose()
            poseStack.translate(0.0, 0.8 + ring * 0.6, 0.0)
            poseStack.mulPose(Axis.XP.rotationDegrees(ring * 38f - 28f))
            poseStack.mulPose(Axis.ZP.rotationDegrees(ring * 24f + 16f))
            poseStack.mulPose(Axis.YP.rotationDegrees(((ageSec * (48.0 + ring * 26.0) * if (ring % 2 == 0) 1.0 else -1.0) % 360.0).toFloat()))
            val r = fx.radius * (0.55f + ring * 0.25f) * (0.4f + easeOut * 0.85f)
            drawHexArcRing(
                poseStack.last().pose(), vc, r, 0.18f + ring * 0.04f,
                if (ring == 1) fx.accentRgb else fx.primaryRgb,
                if (ring == 2) 0xFFFFFF else fx.accentRgb,
                0.78f * fade,
            )
            poseStack.popPose()
        }

        // 4. Spatial fracture lightning bolts tearing outward
        val rng = Random(fx.seed)
        val boltCount = 8
        for (b in 0 until boltCount) {
            val yaw = rng.nextDouble() * 2.0 * PI + ageSec * 0.35
            val len = fx.radius * (0.75f + rng.nextFloat() * 1.1f) * (0.4f + easeOut * 0.8f)
            val h = 1.5f + rng.nextFloat() * 9.0f
            drawSpatialBolt(
                m, vc,
                0f, 1.0f, 0f,
                (cos(yaw) * len).toFloat(), h, (sin(yaw) * len).toFloat(),
                fx.accentRgb, 0.82f * fade * (0.65f + 0.35f * sin(ageSec * 14.0 + b).toFloat()),
                fx.seed + b * 97L + (ageSec * 6.0).toLong(),
            )
        }

        // 5. Ascending rotating prism shards
        for (i in 0 until 18) {
            val angle = ageSec * 1.6 + i * (2.0 * PI / 18.0)
            val r = fx.radius * (0.35f + (i % 5) * 0.18f) * (0.6f + easeOut * 0.6f)
            val px = (cos(angle) * r).toFloat()
            val pz = (sin(angle) * r).toFloat()
            val py = ((ageSec * 2.8 + i * 0.7) % 10.0).toFloat() - 0.5f
            drawPrismShard(m, vc, px, py, pz, 0.16f, 0.55f, if (i % 3 == 0) 0xFFFFFF else fx.accentRgb, 0.85f * fade)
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

        // Expanding ground-hugging hexagonal wavefront + glowing curtain wall
        val waveR = 0.6f + easeOut * fx.radius * 1.8f
        poseStack.pushPose()
        poseStack.translate(0.0, 0.04, 0.0)
        drawHexArcRing(poseStack.last().pose(), vc, waveR, 0.32f, fx.primaryRgb, fx.accentRgb, 0.85f * fade)
        poseStack.popPose()
        drawHexBeam(m, vc, waveR, 0f, 3.2f * (1f - progress * 0.5f), fx.primaryRgb, 0.28f * fade, ageSec * 0.5)

        // Ascending double-helix ribbons
        drawHelixRibbon(m, vc, 2, 1.4f + easeOut * 2.6f, 7.5f, 0.14f, fx.accentRgb, 0.78f * fade, ageSec * 2.4)
        drawHelixRibbon(m, vc, 2, 0.8f + easeOut * 1.8f, 9.0f, 0.09f, 0xFFFFFF, 0.60f * fade, -ageSec * 3.1)
    }

    private fun renderTerraPulse(
        poseStack: PoseStack,
        vc: VertexConsumer,
        fx: ActiveEffect,
        progress: Float,
        ageSec: Double,
    ) {
        val fade = envelope(progress, 0.08f, 0.50f)
        val r = (fx.radius * (0.25f + 0.85f * progress)).coerceAtLeast(1.0f)
        val m = poseStack.last().pose()

        // Chunk-aligned pulsing lattice crossbars
        val half = r
        val step = (half * 0.5f).coerceAtLeast(1.0f)
        val y = 0.18f
        var o = -half
        while (o <= half + 0.01f) {
            drawRibbonSegment(m, vc, o, y, -half, o, y, half, 0.045f, fx.primaryRgb, 0.65f * fade)
            drawRibbonSegment(m, vc, -half, y + 0.006f, o, half, y + 0.006f, o, 0.045f, fx.primaryRgb, 0.65f * fade)
            o += step
        }
        poseStack.pushPose()
        poseStack.translate(0.0, 0.04, 0.0)
        drawHexArcRing(poseStack.last().pose(), vc, r, 0.18f, fx.accentRgb, fx.primaryRgb, 0.85f * fade)
        poseStack.popPose()
        drawHexBeam(m, vc, r * 0.25f, 0f, 4.5f * (1f - progress * 0.4f), fx.accentRgb, 0.35f * fade, ageSec * 1.6)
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

        // Double-helix warp ribbon vortex
        drawHelixRibbon(m, vc, 3, (fx.radius * 0.45f).coerceIn(0.9f, 2.8f), 4.6f, 0.12f, fx.primaryRgb, 0.82f * fade, ageSec * 4.2)
        poseStack.pushPose()
        poseStack.translate(0.0, 1.4, 0.0)
        poseStack.mulPose(Axis.YP.rotationDegrees(((ageSec * 70.0) % 360.0).toFloat()))
        drawHexArcRing(poseStack.last().pose(), vc, 1.6f * (1.2f - progress * 0.5f), 0.16f, fx.accentRgb, 0xFFFFFF, 0.85f * fade)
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

        // Imploding core shell & violent inward fracture rings
        drawGeodesicDome(m, vc, fx.radius * inv, fx.primaryRgb, 0.55f * fade, -ageSec * 3.8)
        for (k in 0 until 3) {
            poseStack.pushPose()
            poseStack.mulPose(Axis.XP.rotationDegrees(k * 55f))
            poseStack.mulPose(Axis.YP.rotationDegrees(((-ageSec * (110.0 + k * 45.0)) % 360.0).toFloat()))
            drawHexArcRing(poseStack.last().pose(), vc, fx.radius * inv * (1.15f - k * 0.2f), 0.22f, fx.accentRgb, 0x240836, 0.90f * fade)
            poseStack.popPose()
        }
        // Inward-sucking prism shards
        for (i in 0 until 14) {
            val a = ageSec * 3.4 + i * (2.0 * PI / 14.0)
            val r = fx.radius * inv * (0.4f + (i % 4) * 0.25f)
            val py = sin(ageSec * 2.5 + i).toFloat() * fx.radius * inv * 0.5f
            drawPrismShard(m, vc, (cos(a) * r).toFloat(), py, (sin(a) * r).toFloat(), 0.14f, 0.42f, fx.accentRgb, 0.85f * fade)
        }
    }

    // === Shared 3D Additive Geometry Primitives ===

    fun drawHexBeam(
        m: Matrix4f,
        vc: VertexConsumer,
        radius: Float,
        y0: Float,
        y1: Float,
        rgb: Int,
        alpha: Float,
        rotRad: Double,
    ) {
        val (r, g, b) = unpackRgb(rgb)
        for (i in 0 until 6) {
            val a0 = rotRad + i * (PI / 3.0)
            val a1 = rotRad + (i + 1) * (PI / 3.0)
            val x0 = (cos(a0) * radius).toFloat()
            val z0 = (sin(a0) * radius).toFloat()
            val x1 = (cos(a1) * radius).toFloat()
            val z1 = (sin(a1) * radius).toFloat()
            vc.vertex(m, x0, y0, z0).color(r, g, b, alpha).endVertex()
            vc.vertex(m, x1, y0, z1).color(r, g, b, alpha).endVertex()
            vc.vertex(m, x1, y1, z1).color(r, g, b, alpha * 0.08f).endVertex()
            vc.vertex(m, x0, y1, z0).color(r, g, b, alpha * 0.08f).endVertex()
        }
    }

    fun drawHexArcRing(
        m: Matrix4f,
        vc: VertexConsumer,
        radius: Float,
        halfWidth: Float,
        colorA: Int,
        colorB: Int,
        alpha: Float,
    ) {
        val rIn = (radius - halfWidth).coerceAtLeast(0.05f)
        val rOut = radius + halfWidth
        val (ar, ag, ab) = unpackRgb(colorA)
        val (br, bg, bb) = unpackRgb(colorB)
        for (i in 0 until 6) {
            val a0 = i * (PI / 3.0)
            val a1 = (i + 1) * (PI / 3.0)
            val c0 = cos(a0).toFloat()
            val s0 = sin(a0).toFloat()
            val c1 = cos(a1).toFloat()
            val s1 = sin(a1).toFloat()
            val cr0 = if (i % 2 == 0) ar else br
            val cg0 = if (i % 2 == 0) ag else bg
            val cb0 = if (i % 2 == 0) ab else bb
            val cr1 = if (i % 2 == 0) br else ar
            val cg1 = if (i % 2 == 0) bg else ag
            val cb1 = if (i % 2 == 0) bb else ab
            vc.vertex(m, c0 * rIn, 0f, s0 * rIn).color(cr0, cg0, cb0, alpha).endVertex()
            vc.vertex(m, c0 * rOut, 0f, s0 * rOut).color(cr0, cg0, cb0, alpha).endVertex()
            vc.vertex(m, c1 * rOut, 0f, s1 * rOut).color(cr1, cg1, cb1, alpha).endVertex()
            vc.vertex(m, c1 * rIn, 0f, s1 * rIn).color(cr1, cg1, cb1, alpha).endVertex()
        }
    }

    private fun drawGeodesicDome(
        m: Matrix4f,
        vc: VertexConsumer,
        radius: Float,
        rgb: Int,
        alpha: Float,
        rotRad: Double,
    ) {
        val (r, g, b) = unpackRgb(rgb)
        val latBands = 6
        val lonSegs = 12
        for (lat in 0 until latBands) {
            val t0 = -0.35 * PI + (lat.toDouble() / latBands) * (0.85 * PI)
            val t1 = -0.35 * PI + ((lat + 1).toDouble() / latBands) * (0.85 * PI)
            val y0 = (sin(t0) * radius).toFloat()
            val y1 = (sin(t1) * radius).toFloat()
            val r0 = (cos(t0) * radius).toFloat()
            val r1 = (cos(t1) * radius).toFloat()
            for (lon in 0 until lonSegs) {
                val p0 = rotRad + lon * (2.0 * PI / lonSegs)
                val p1 = rotRad + (lon + 1) * (2.0 * PI / lonSegs)
                val aBand = if ((lat + lon) % 2 == 0) alpha else alpha * 0.45f
                vc.vertex(m, (cos(p0) * r0).toFloat(), y0, (sin(p0) * r0).toFloat()).color(r, g, b, aBand).endVertex()
                vc.vertex(m, (cos(p1) * r0).toFloat(), y0, (sin(p1) * r0).toFloat()).color(r, g, b, aBand).endVertex()
                vc.vertex(m, (cos(p1) * r1).toFloat(), y1, (sin(p1) * r1).toFloat()).color(r, g, b, aBand * 0.7f).endVertex()
                vc.vertex(m, (cos(p0) * r1).toFloat(), y1, (sin(p0) * r1).toFloat()).color(r, g, b, aBand * 0.7f).endVertex()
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
        val segs = 28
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

    private fun drawSpatialBolt(
        m: Matrix4f,
        vc: VertexConsumer,
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        rgb: Int,
        alpha: Float,
        seed: Long,
    ) {
        val rng = Random(seed)
        val segs = 6
        var px = x0
        var py = y0
        var pz = z0
        for (i in 1..segs) {
            val t = i.toFloat() / segs
            val jitter = if (i == segs) 0f else 0.55f
            val nx = x0 + (x1 - x0) * t + (rng.nextFloat() - 0.5f) * jitter * 2f
            val ny = y0 + (y1 - y0) * t + (rng.nextFloat() - 0.5f) * jitter * 2f
            val nz = z0 + (z1 - z0) * t + (rng.nextFloat() - 0.5f) * jitter * 2f
            drawBeamSegment3D(m, vc, px, py, pz, nx, ny, nz, 0.085f * (1f - t * 0.45f), rgb, alpha)
            px = nx
            py = ny
            pz = nz
        }
    }

    /**
     * Draws two orthogonal quads along an arbitrary 3D segment `(x0,y0,z0) -> (x1,y1,z1)`
     * so vertical, diagonal, and horizontal glowing beams remain crisp from every camera angle.
     */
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

        // Choose a non-parallel reference axis for the orthonormal frame
        val refX: Float
        val refY: Float
        val refZ: Float
        if (kotlin.math.abs(ty) < 0.9f) {
            refX = 0f; refY = 1f; refZ = 0f
        } else {
            refX = 1f; refY = 0f; refZ = 0f
        }

        // u = normalize(t x ref)
        var ux = ty * refZ - tz * refY
        var uy = tz * refX - tx * refZ
        var uz = tx * refY - ty * refX
        val uLen = sqrt((ux * ux + uy * uy + uz * uz).toDouble()).toFloat()
        if (uLen < 0.0005f) return
        ux = (ux / uLen) * halfW
        uy = (uy / uLen) * halfW
        uz = (uz / uLen) * halfW

        // v = normalize(t x u)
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

        // Orthogonal plane 1
        vc.vertex(m, x0 - ux, y0 - uy, z0 - uz).color(r, g, b, alpha).endVertex()
        vc.vertex(m, x0 + ux, y0 + uy, z0 + uz).color(r, g, b, alpha).endVertex()
        vc.vertex(m, x1 + ux, y1 + uy, z1 + uz).color(r, g, b, alpha).endVertex()
        vc.vertex(m, x1 - ux, y1 - uy, z1 - uz).color(r, g, b, alpha).endVertex()

        // Orthogonal plane 2
        vc.vertex(m, x0 - vx, y0 - vy, z0 - vz).color(r, g, b, alpha).endVertex()
        vc.vertex(m, x0 + vx, y0 + vy, z0 + vz).color(r, g, b, alpha).endVertex()
        vc.vertex(m, x1 + vx, y1 + vy, z1 + vz).color(r, g, b, alpha).endVertex()
        vc.vertex(m, x1 - vx, y1 - vy, z1 - vz).color(r, g, b, alpha).endVertex()
    }

    fun drawRibbonSegment(
        m: Matrix4f,
        vc: VertexConsumer,
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        halfW: Float,
        rgb: Int,
        alpha: Float,
    ) {
        val (r, g, b) = unpackRgb(rgb)
        val dx = x1 - x0
        val dz = z1 - z0
        val len = sqrt((dx * dx + dz * dz).toDouble()).toFloat()
        val ox: Float
        val oz: Float
        if (len > 0.001f) {
            ox = (-dz / len) * halfW
            oz = (dx / len) * halfW
        } else {
            ox = halfW
            oz = 0f
        }
        vc.vertex(m, x0 - ox, y0, z0 - oz).color(r, g, b, alpha).endVertex()
        vc.vertex(m, x0 + ox, y0, z0 + oz).color(r, g, b, alpha).endVertex()
        vc.vertex(m, x1 + ox, y1, z1 + oz).color(r, g, b, alpha).endVertex()
        vc.vertex(m, x1 - ox, y1, z1 - oz).color(r, g, b, alpha).endVertex()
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
    ) {
        val (r, g, b) = unpackRgb(rgb)
        val c = cos(rotYRad.toDouble()).toFloat()
        val s = sin(rotYRad.toDouble()).toFloat()
        val dx1 = c * halfW
        val dz1 = s * halfW
        val dx2 = -s * halfW
        val dz2 = c * halfW
        // Crossed diamond planes for glowing 3D shard silhouette
        vc.vertex(m, cx - dx1, cy, cz - dz1).color(r, g, b, alpha).endVertex()
        vc.vertex(m, cx, cy + halfH, cz).color(1f, 1f, 1f, alpha).endVertex()
        vc.vertex(m, cx + dx1, cy, cz + dz1).color(r, g, b, alpha).endVertex()
        vc.vertex(m, cx, cy - halfH, cz).color(r, g, b, alpha * 0.7f).endVertex()

        vc.vertex(m, cx - dx2, cy, cz - dz2).color(r, g, b, alpha).endVertex()
        vc.vertex(m, cx, cy + halfH, cz).color(1f, 1f, 1f, alpha).endVertex()
        vc.vertex(m, cx + dx2, cy, cz + dz2).color(r, g, b, alpha).endVertex()
        vc.vertex(m, cx, cy - halfH, cz).color(r, g, b, alpha * 0.7f).endVertex()
    }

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
