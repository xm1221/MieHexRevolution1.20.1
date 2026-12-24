package cn.xm1221.MieHexRevolution.client.ideawork

import cn.xm1221.MieHexRevolution.Miehex_revolution
import cn.xm1221.ideawork.api.vfx.BuiltinVfxPresets
import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import com.mojang.math.Axis
import net.minecraft.client.Camera
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.LightTexture
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.phys.Vec3
import org.joml.Matrix3f
import org.joml.Matrix4f
import java.util.Random
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Directed world-space spatial choreography renderer for IdeaWork VFX.
 *
 * Uses a cohesive **spatial fracture & dark-core rift** visual language (dark-obsidian depth-write-OFF
 * cores paired with crisp event-horizon hairlines and tumbling space-glass shards — zero generic
 * glowing ribbon rings, zero cones, zero particle clouds):
 * - `REALM_SHIMMER`: Tall vertical spatial slit opening behind a teleporting traveler & zipping shut.
 * - `GENESIS_RIFT`: Jagged vertical spatial fault crack + peeling dark-glass shards.
 * - `GENESIS_BLOOM`: Crisp 4-point crystalline lens-star glint.
 * - `TERRA_PULSE`: Rising translucent phase-in boundary curtain along a newly materialized chunk edge.
 * - `DIMENSIONAL_COLLAPSE`: Asymmetrical dark-void fracture lines imploding into a black singularity snap.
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
    private var whiteTexId: ResourceLocation? = null

    private fun getWhiteTexture(): ResourceLocation {
        whiteTexId?.let { return it }
        val img = NativeImage(1, 1, false)
        img.setPixelRGBA(0, 0, -1)
        val tex = DynamicTexture(img)
        val id = Minecraft.getInstance().textureManager.register("${Miehex_revolution.MODID}_vfx_white", tex)
        whiteTexId = id
        return id
    }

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

    fun renderWorld(poseStack: PoseStack, camera: Camera, @Suppress("UNUSED_PARAMETER") partialTick: Float) {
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
        val darkRenderType = RenderType.entityTranslucentEmissive(getWhiteTexture(), false)

        val live = ArrayList<Triple<ActiveEffect, Float, Double>>()
        val it = active.entries.iterator()
        while (it.hasNext()) {
            val effect = it.next().value
            val totalMs = effect.durationTicks * 50L
            val ageMs = now - effect.startMs
            if (ageMs >= totalMs || effect.dimensionId != currentDim) {
                if (ageMs >= totalMs) it.remove()
                continue
            }
            if (effect.anchor.distanceToSqr(camPos) > 256.0 * 256.0) continue
            val progress = (ageMs.toDouble() / totalMs.toDouble()).coerceIn(0.0, 1.0).toFloat()
            live.add(Triple(effect, progress, ageMs / 1000.0))
        }
        if (live.isEmpty()) return

        // Pass 1: Depth-write-OFF translucent dark-obsidian cores, flat space-glass shards, and phase-in veils
        val darkVc = buffers.getBuffer(darkRenderType)
        for ((fx, progress, ageSec) in live) {
            poseStack.pushPose()
            poseStack.translate(fx.anchor.x - camPos.x, fx.anchor.y - camPos.y, fx.anchor.z - camPos.z)
            when (fx.presetId) {
                BuiltinVfxPresets.REALM_SHIMMER -> renderTeleportSlitDark(poseStack, darkVc, fx, camPos, progress)
                BuiltinVfxPresets.GENESIS_RIFT -> renderSpatialFractureDark(poseStack, darkVc, fx, camPos, progress, ageSec)
                BuiltinVfxPresets.TERRA_PULSE -> renderPhaseVeilDark(poseStack, darkVc, fx, progress)
                BuiltinVfxPresets.DIMENSIONAL_COLLAPSE -> renderCollapseDark(poseStack, darkVc, fx, camPos, progress, ageSec)
                else -> {}
            }
            poseStack.popPose()
        }
        buffers.endBatch(darkRenderType)

        // Pass 2: Crisp additive event-horizon hairlines, fracture edges, and crystalline glints
        val addVc = buffers.getBuffer(RenderType.lightning())
        for ((fx, progress, ageSec) in live) {
            poseStack.pushPose()
            poseStack.translate(fx.anchor.x - camPos.x, fx.anchor.y - camPos.y, fx.anchor.z - camPos.z)
            when (fx.presetId) {
                BuiltinVfxPresets.REALM_SHIMMER -> renderTeleportSlitRim(poseStack, addVc, fx, camPos, progress)
                BuiltinVfxPresets.GENESIS_RIFT -> renderSpatialFractureRim(poseStack, addVc, fx, camPos, progress, ageSec)
                BuiltinVfxPresets.GENESIS_BLOOM -> renderCrystallineGlint(poseStack, addVc, fx, camPos, progress, ageSec)
                BuiltinVfxPresets.TERRA_PULSE -> renderPhaseVeilRim(poseStack, addVc, fx, progress)
                BuiltinVfxPresets.DIMENSIONAL_COLLAPSE -> renderCollapseRim(poseStack, addVc, fx, camPos, progress, ageSec)
            }
            poseStack.popPose()
        }
        buffers.endBatch(RenderType.lightning())
    }

    // === 1. REALM_SHIMMER: Vertical Spatial Slit Zipping Open & Shut Behind Traveler ===

    private fun billboardYawDeg(anchor: Vec3, camPos: Vec3): Float {
        val dx = camPos.x - anchor.x
        val dz = camPos.z - anchor.z
        return Math.toDegrees(atan2(dx, dz)).toFloat()
    }

    private fun teleportSlitProfile(progress: Float): Triple<Float, Float, Float> {
        // Fast slice-open (0..0.18), brief hold (0.18..0.42), smooth zip-shut from top/bottom (0.42..1.0)
        val openW = when {
            progress < 0.18f -> easeOutCubic(progress / 0.18f)
            progress < 0.42f -> 1f
            else -> 1f - easeInCubic((progress - 0.42f) / 0.58f)
        }
        val openH = when {
            progress < 0.12f -> easeOutCubic(progress / 0.12f)
            progress < 0.55f -> 1f
            else -> 1f - easeInCubic((progress - 0.55f) / 0.45f)
        }
        val alpha = envelope(progress, 0.08f, 0.78f)
        return Triple(openW, openH, alpha)
    }

    private fun renderTeleportSlitDark(
        poseStack: PoseStack,
        vc: VertexConsumer,
        fx: ActiveEffect,
        camPos: Vec3,
        progress: Float,
    ) {
        val (openW, openH, alpha) = teleportSlitProfile(progress)
        if (openW <= 0.01f || openH <= 0.01f || alpha <= 0.01f) return

        poseStack.pushPose()
        poseStack.translate(0.0, 1.05, 0.0)
        poseStack.mulPose(Axis.YP.rotationDegrees(billboardYawDeg(fx.anchor, camPos)))
        val pose = poseStack.last()

        val halfW = 0.36f * openW
        val halfH = 1.08f * openH
        drawSlitDiamondCore(vc, pose, halfW, halfH, z = 0.015f, alpha = 0.90f * alpha)
        drawSlitDiamondCore(vc, pose, halfW, halfH, z = -0.015f, alpha = 0.90f * alpha)
        poseStack.popPose()
    }

    private fun renderTeleportSlitRim(
        poseStack: PoseStack,
        vc: VertexConsumer,
        fx: ActiveEffect,
        camPos: Vec3,
        progress: Float,
    ) {
        val (openW, openH, alpha) = teleportSlitProfile(progress)
        if (openH <= 0.01f || alpha <= 0.01f) return

        poseStack.pushPose()
        poseStack.translate(0.0, 1.05, 0.0)
        poseStack.mulPose(Axis.YP.rotationDegrees(billboardYawDeg(fx.anchor, camPos)))
        val m = poseStack.last().pose()

        val halfW = 0.36f * openW
        val halfH = 1.08f * openH
        val segs = 12
        var prevLx = 0f; var prevRx = 0f; var prevY = -halfH
        for (i in 1..segs) {
            val u = i.toFloat() / segs.toFloat()
            val y = -halfH + u * (halfH * 2f)
            val pinch = sin(u * PI).toFloat().let { it * it }
            val w = halfW * pinch
            val lx = -w
            val rx = w
            val col = if (i % 2 == 0) fx.primaryRgb else fx.accentRgb
            drawBeamSegment3D(m, vc, prevLx, prevY, 0.032f, lx, y, 0.032f, 0.012f, col, 0.85f * alpha, rollRad = (PI / 4.0).toFloat())
            drawBeamSegment3D(m, vc, prevRx, prevY, -0.032f, rx, y, -0.032f, 0.012f, col, 0.85f * alpha, rollRad = (PI / 4.0).toFloat())
            prevLx = lx; prevRx = rx; prevY = y
        }
        poseStack.popPose()
    }

    // === 2. GENESIS_RIFT: Jagged Spatial Glass Fracture + Peeling Dark Shards ===

    private fun renderSpatialFractureDark(
        poseStack: PoseStack,
        vc: VertexConsumer,
        fx: ActiveEffect,
        camPos: Vec3,
        progress: Float,
        ageSec: Double,
    ) {
        val fade = envelope(progress, 0.08f, 0.62f)
        val easeOut = easeOutCubic(progress)
        val scale = (fx.radius / 7.0f).coerceIn(0.75f, 1.25f)
        val slitH = (0.45f + easeOut * 1.15f) * scale
        val slitW = (0.04f + sin(progress * PI).toFloat() * 0.24f) * scale

        poseStack.pushPose()
        poseStack.mulPose(Axis.YP.rotationDegrees(billboardYawDeg(fx.anchor, camPos)))
        val pose = poseStack.last()
        drawSlitDiamondCore(vc, pose, slitW, slitH, z = 0.015f, alpha = 0.88f * fade)

        // 6 flat dark-obsidian space-glass shards peeling outward from the crack
        drawPeelingSpaceShardsDark(
            poseStack, vc,
            count = 6,
            seed = fx.seed,
            progress = progress,
            spreadX = 0.85f * scale,
            spreadY = 0.95f * scale,
            alpha = 0.86f * fade,
            timeSec = ageSec,
        )
        poseStack.popPose()
    }

    private fun renderSpatialFractureRim(
        poseStack: PoseStack,
        vc: VertexConsumer,
        fx: ActiveEffect,
        camPos: Vec3,
        progress: Float,
        ageSec: Double,
    ) {
        val fade = envelope(progress, 0.06f, 0.58f)
        val easeOut = easeOutCubic(progress)
        val scale = (fx.radius / 7.0f).coerceIn(0.75f, 1.25f)
        val halfH = (0.45f + easeOut * 1.15f) * scale

        poseStack.pushPose()
        poseStack.mulPose(Axis.YP.rotationDegrees(billboardYawDeg(fx.anchor, camPos)))
        val m = poseStack.last().pose()

        drawJaggedFaultCrack(
            m, vc,
            halfHeight = halfH,
            jitterX = 0.14f * scale,
            segments = 9,
            seed = fx.seed,
            zOffset = 0.036f,
            halfW = 0.015f * (1f - progress * 0.35f),
            primaryRgb = fx.primaryRgb,
            accentRgb = fx.accentRgb,
            alpha = 0.88f * fade,
            branchCount = 3,
        )
        drawPeelingSpaceShardsRim(
            poseStack, vc,
            count = 6,
            seed = fx.seed,
            progress = progress,
            spreadX = 0.85f * scale,
            spreadY = 0.95f * scale,
            primaryRgb = fx.primaryRgb,
            accentRgb = fx.accentRgb,
            alpha = 0.82f * fade,
            timeSec = ageSec,
        )
        poseStack.popPose()
    }

    // === 3. GENESIS_BLOOM: Crisp 4-Point Crystalline Star-Glint ===

    private fun renderCrystallineGlint(
        poseStack: PoseStack,
        vc: VertexConsumer,
        fx: ActiveEffect,
        camPos: Vec3,
        progress: Float,
        @Suppress("UNUSED_PARAMETER") ageSec: Double,
    ) {
        // Fast crisp expansion (0..0.22) then graceful taper (0.22..1.0)
        val amp = if (progress < 0.22f) {
            easeOutCubic(progress / 0.22f)
        } else {
            1f - easeInCubic((progress - 0.22f) / 0.78f)
        }
        if (amp <= 0.01f) return

        poseStack.pushPose()
        poseStack.mulPose(Axis.YP.rotationDegrees(billboardYawDeg(fx.anchor, camPos)))
        val m = poseStack.last().pose()

        val hLen = 1.15f * amp
        val vLen = 0.62f * amp
        val diagLen = 0.36f * amp
        val thick = 0.016f * (0.45f + 0.55f * amp)

        // Horizontal primary lens flare needle + vertical secondary needle
        drawTaperedNeedle(m, vc, -hLen, 0f, 0.02f, hLen, 0f, 0.02f, thick, fx.accentRgb, 0.92f * amp)
        drawTaperedNeedle(m, vc, 0f, -vLen, 0.028f, 0f, vLen, 0.028f, thick * 0.85f, fx.primaryRgb, 0.84f * amp)
        // Subtle 45-deg crystalline cross-glint
        drawTaperedNeedle(m, vc, -diagLen, -diagLen, 0.036f, diagLen, diagLen, 0.036f, thick * 0.55f, fx.primaryRgb, 0.55f * amp)
        drawTaperedNeedle(m, vc, -diagLen, diagLen, 0.044f, diagLen, -diagLen, 0.044f, thick * 0.55f, fx.primaryRgb, 0.55f * amp)
        poseStack.popPose()
    }

    // === 4. TERRA_PULSE: Rising Phase-In Boundary Curtain (Zero Floor Rings!) ===

    private fun renderPhaseVeilDark(
        poseStack: PoseStack,
        vc: VertexConsumer,
        fx: ActiveEffect,
        progress: Float,
    ) {
        val fade = envelope(progress, 0.10f, 0.55f)
        val half = (fx.radius * 0.48f).coerceIn(1.2f, 7.8f)
        val riseY = 0.06f + easeOutCubic(progress) * 2.2f
        val bandH = 0.55f * (1f - progress * 0.35f)
        val y0 = (riseY - bandH).coerceAtLeast(0.05f)
        val y1 = riseY
        val (r, g, b) = unpackRgb(fx.primaryRgb)
        val aBot = 0.16f * fade
        val pose = poseStack.last()
        val m = pose.pose()
        val n = pose.normal()

        fun wall(x0: Float, z0: Float, x1: Float, z1: Float) {
            emitGradientQuad(vc, m, n, x0, y0, z0, x1, y0, z1, x1, y1, z1, x0, y1, z0, r, g, b, 0f, r, g, b, aBot)
            emitGradientQuad(vc, m, n, x1, y0, z1, x0, y0, z0, x0, y1, z0, x1, y1, z1, r, g, b, 0f, r, g, b, aBot)
        }
        wall(-half, -half, half, -half)
        wall(half, -half, half, half)
        wall(half, half, -half, half)
        wall(-half, half, -half, -half)
    }

    private fun renderPhaseVeilRim(
        poseStack: PoseStack,
        vc: VertexConsumer,
        fx: ActiveEffect,
        progress: Float,
    ) {
        val fade = envelope(progress, 0.10f, 0.55f)
        val half = (fx.radius * 0.48f).coerceIn(1.2f, 7.8f)
        val y = 0.06f + easeOutCubic(progress) * 2.2f
        val m = poseStack.last().pose()
        val w = 0.012f
        val a = 0.52f * fade
        // Rising perimeter hairline (X/Z offset by 0.004 in Y -> zero corner Z-fighting)
        drawBeamSegment3D(m, vc, -half, y, -half, half, y, -half, w, fx.accentRgb, a, rollRad = (PI / 4.0).toFloat())
        drawBeamSegment3D(m, vc, -half, y, half, half, y, half, w, fx.accentRgb, a, rollRad = (PI / 4.0).toFloat())
        drawBeamSegment3D(m, vc, -half, y + 0.004f, -half, -half, y + 0.004f, half, w, fx.primaryRgb, a, rollRad = (PI / 4.0).toFloat())
        drawBeamSegment3D(m, vc, half, y + 0.004f, -half, half, y + 0.004f, half, w, fx.primaryRgb, a, rollRad = (PI / 4.0).toFloat())
    }

    // === 5. DIMENSIONAL_COLLAPSE: Asymmetrical Dark-Void Fracture Implosion ===

    private fun renderCollapseDark(
        poseStack: PoseStack,
        vc: VertexConsumer,
        fx: ActiveEffect,
        camPos: Vec3,
        progress: Float,
        @Suppress("UNUSED_PARAMETER") ageSec: Double,
    ) {
        val inv = (1f - easeInCubic(progress)).coerceIn(0.02f, 1f)
        val fade = envelope(progress, 0.05f, 0.85f)
        poseStack.pushPose()
        poseStack.translate(0.0, 0.5, 0.0)
        poseStack.mulPose(Axis.YP.rotationDegrees(billboardYawDeg(fx.anchor, camPos)))
        drawSlitDiamondCore(vc, poseStack.last(), 0.48f * inv, 1.45f * inv, z = 0.018f, alpha = 0.94f * fade)
        poseStack.popPose()
    }

    private fun renderCollapseRim(
        poseStack: PoseStack,
        vc: VertexConsumer,
        fx: ActiveEffect,
        camPos: Vec3,
        progress: Float,
        @Suppress("UNUSED_PARAMETER") ageSec: Double,
    ) {
        val inv = (1f - easeInCubic(progress)).coerceIn(0.02f, 1f)
        val fade = envelope(progress, 0.05f, 0.82f)
        poseStack.pushPose()
        poseStack.translate(0.0, 0.5, 0.0)
        poseStack.mulPose(Axis.YP.rotationDegrees(billboardYawDeg(fx.anchor, camPos)))
        val m = poseStack.last().pose()

        // 3 asymmetrical jagged fracture cracks snapping inward
        for (k in 0 until 3) {
            poseStack.pushPose()
            poseStack.mulPose(Axis.ZP.rotationDegrees(k * 58f - 45f))
            drawJaggedFaultCrack(
                poseStack.last().pose(), vc,
                halfHeight = (1.6f + k * 0.25f) * inv,
                jitterX = 0.18f * inv,
                segments = 7,
                seed = fx.seed + k * 997L,
                zOffset = 0.032f + k * 0.008f,
                halfW = 0.016f * inv,
                primaryRgb = fx.primaryRgb,
                accentRgb = fx.accentRgb,
                alpha = 0.85f * fade,
                branchCount = 1,
            )
            poseStack.popPose()
        }

        // Crisp closing flash needle at the very end of implosion (0.80 -> 1.00)
        if (progress > 0.78f) {
            val snapT = ((progress - 0.78f) / 0.22f).coerceIn(0f, 1f)
            val snapAmp = sin(snapT * PI).toFloat()
            drawTaperedNeedle(m, vc, -1.25f * snapAmp, 0f, 0.055f, 1.25f * snapAmp, 0f, 0.055f, 0.018f * snapAmp, fx.accentRgb, 0.95f * snapAmp)
        }
        poseStack.popPose()
    }

    // === Shared Spatial Fracture & Space-Glass Primitives (Reused by Keystone BER) ===

    fun drawSlitDiamondCore(
        vc: VertexConsumer,
        pose: PoseStack.Pose,
        halfW: Float,
        halfH: Float,
        z: Float,
        alpha: Float,
    ) {
        val m = pose.pose()
        val n = pose.normal()
        val light = LightTexture.FULL_BRIGHT
        val overlay = OverlayTexture.NO_OVERLAY
        val segs = 10
        for (i in 0 until segs) {
            val u0 = i.toFloat() / segs.toFloat()
            val u1 = (i + 1).toFloat() / segs.toFloat()
            val y0 = -halfH + u0 * (halfH * 2f)
            val y1 = -halfH + u1 * (halfH * 2f)
            val w0 = halfW * sin(u0 * PI).toFloat().let { it * it }
            val w1 = halfW * sin(u1 * PI).toFloat().let { it * it }
            // Deep obsidian-void interior (#070512)
            val r = 0.03f; val g = 0.02f; val b = 0.08f
            vc.vertex(m, -w0, y0, z).color(r, g, b, alpha).uv(0f, 0f).overlayCoords(overlay).uv2(light).normal(n, 0f, 0f, 1f).endVertex()
            vc.vertex(m, w0, y0, z).color(r, g, b, alpha).uv(1f, 0f).overlayCoords(overlay).uv2(light).normal(n, 0f, 0f, 1f).endVertex()
            vc.vertex(m, w1, y1, z).color(r, g, b, alpha).uv(1f, 1f).overlayCoords(overlay).uv2(light).normal(n, 0f, 0f, 1f).endVertex()
            vc.vertex(m, -w1, y1, z).color(r, g, b, alpha).uv(0f, 1f).overlayCoords(overlay).uv2(light).normal(n, 0f, 0f, 1f).endVertex()
        }
    }

    fun drawJaggedFaultCrack(
        m: Matrix4f,
        vc: VertexConsumer,
        halfHeight: Float,
        jitterX: Float,
        segments: Int,
        seed: Long,
        zOffset: Float,
        halfW: Float,
        primaryRgb: Int,
        accentRgb: Int,
        alpha: Float,
        branchCount: Int = 3,
    ) {
        val rng = Random(seed)
        val ptsX = FloatArray(segments + 1)
        val ptsY = FloatArray(segments + 1)
        for (i in 0..segments) {
            val u = i.toFloat() / segments.toFloat()
            ptsY[i] = -halfHeight + u * (halfHeight * 2f)
            val envelopeX = sin(u * PI).toFloat()
            ptsX[i] = if (i == 0 || i == segments) 0f else (rng.nextFloat() - 0.5f) * 2f * jitterX * envelopeX
        }
        for (i in 0 until segments) {
            val midU = (i + 0.5f) / segments.toFloat()
            val taper = 0.35f + 0.65f * sin(midU * PI).toFloat()
            drawBeamSegment3D(
                m, vc,
                ptsX[i], ptsY[i], zOffset,
                ptsX[i + 1], ptsY[i + 1], zOffset,
                halfW * taper,
                if (i % 2 == 0) accentRgb else primaryRgb,
                alpha,
                rollRad = (PI / 4.0).toFloat(),
            )
            // Short asymmetrical glass-fracture branches
            if (branchCount > 0 && i in 2 until (segments - 1) && (i % ((segments / branchCount).coerceAtLeast(2)) == 0)) {
                val side = if (rng.nextBoolean()) 1f else -1f
                val bx = ptsX[i] + side * (0.12f + rng.nextFloat() * 0.16f) * halfHeight
                val by = ptsY[i] + (rng.nextFloat() - 0.5f) * 0.24f * halfHeight
                drawBeamSegment3D(
                    m, vc,
                    ptsX[i], ptsY[i], zOffset + 0.006f,
                    bx, by, zOffset + 0.006f,
                    halfW * 0.55f,
                    primaryRgb,
                    alpha * 0.72f,
                    rollRad = (PI / 4.0).toFloat(),
                )
            }
        }
    }

    fun drawPeelingSpaceShardsDark(
        poseStack: PoseStack,
        vc: VertexConsumer,
        count: Int,
        seed: Long,
        progress: Float,
        spreadX: Float,
        spreadY: Float,
        alpha: Float,
        timeSec: Double,
    ) {
        val rng = Random(seed xor 0x5A3C9E1BL)
        val easeOut = easeOutCubic(progress)
        val shrink = (1f - easeInCubic(((progress - 0.55f) / 0.45f).coerceIn(0f, 1f))).coerceIn(0f, 1f)
        if (shrink <= 0.02f) return
        val light = LightTexture.FULL_BRIGHT
        val overlay = OverlayTexture.NO_OVERLAY

        for (i in 0 until count) {
            val side = if (i % 2 == 0) 1f else -1f
            val baseY = (rng.nextFloat() - 0.5f) * 1.55f * spreadY
            val distX = (0.18f + rng.nextFloat() * 0.65f) * spreadX
            val driftY = (rng.nextFloat() - 0.42f) * 0.40f * spreadY
            val driftZ = (rng.nextFloat() - 0.5f) * 0.35f
            val sz = (0.065f + rng.nextFloat() * 0.075f) * shrink
            val spinYaw = (rng.nextFloat() - 0.5f) * 140f * easeOut + (timeSec * 25.0).toFloat()
            val spinRoll = (rng.nextFloat() - 0.5f) * 160f * easeOut

            poseStack.pushPose()
            poseStack.translate(
                (side * (0.10f + distX * easeOut)).toDouble(),
                (baseY + driftY * easeOut).toDouble(),
                (0.05f + driftZ * easeOut).toDouble(),
            )
            poseStack.mulPose(Axis.YP.rotationDegrees(spinYaw))
            poseStack.mulPose(Axis.ZP.rotationDegrees(spinRoll))
            val pose = poseStack.last()
            val m = pose.pose()
            val n = pose.normal()
            // Flat asymmetrical dark-glass shard quad (both sides emitted cleanly at ±0.003f)
            val r = 0.05f; val g = 0.03f; val b = 0.13f
            vc.vertex(m, -sz, -sz * 0.35f, 0.003f).color(r, g, b, alpha).uv(0f, 0f).overlayCoords(overlay).uv2(light).normal(n, 0f, 0f, 1f).endVertex()
            vc.vertex(m, sz * 0.85f, -sz * 0.55f, 0.003f).color(r, g, b, alpha).uv(1f, 0f).overlayCoords(overlay).uv2(light).normal(n, 0f, 0f, 1f).endVertex()
            vc.vertex(m, sz * 0.45f, sz * 1.15f, 0.003f).color(r, g, b, alpha).uv(1f, 1f).overlayCoords(overlay).uv2(light).normal(n, 0f, 0f, 1f).endVertex()
            vc.vertex(m, -sz * 0.55f, sz * 0.75f, 0.003f).color(r, g, b, alpha).uv(0f, 1f).overlayCoords(overlay).uv2(light).normal(n, 0f, 0f, 1f).endVertex()
            poseStack.popPose()
        }
    }

    fun drawPeelingSpaceShardsRim(
        poseStack: PoseStack,
        vc: VertexConsumer,
        count: Int,
        seed: Long,
        progress: Float,
        spreadX: Float,
        spreadY: Float,
        primaryRgb: Int,
        accentRgb: Int,
        alpha: Float,
        timeSec: Double,
    ) {
        val rng = Random(seed xor 0x5A3C9E1BL)
        val easeOut = easeOutCubic(progress)
        val shrink = (1f - easeInCubic(((progress - 0.55f) / 0.45f).coerceIn(0f, 1f))).coerceIn(0f, 1f)
        if (shrink <= 0.02f) return

        for (i in 0 until count) {
            val side = if (i % 2 == 0) 1f else -1f
            val baseY = (rng.nextFloat() - 0.5f) * 1.55f * spreadY
            val distX = (0.18f + rng.nextFloat() * 0.65f) * spreadX
            val driftY = (rng.nextFloat() - 0.42f) * 0.40f * spreadY
            val driftZ = (rng.nextFloat() - 0.5f) * 0.35f
            val sz = (0.065f + rng.nextFloat() * 0.075f) * shrink
            val spinYaw = (rng.nextFloat() - 0.5f) * 140f * easeOut + (timeSec * 25.0).toFloat()
            val spinRoll = (rng.nextFloat() - 0.5f) * 160f * easeOut

            poseStack.pushPose()
            poseStack.translate(
                (side * (0.10f + distX * easeOut)).toDouble(),
                (baseY + driftY * easeOut).toDouble(),
                (0.05f + driftZ * easeOut).toDouble(),
            )
            poseStack.mulPose(Axis.YP.rotationDegrees(spinYaw))
            poseStack.mulPose(Axis.ZP.rotationDegrees(spinRoll))
            val m = poseStack.last().pose()
            val col = if (i % 2 == 0) accentRgb else primaryRgb
            val w = 0.008f
            drawBeamSegment3D(m, vc, -sz, -sz * 0.35f, 0.008f, sz * 0.85f, -sz * 0.55f, 0.008f, w, col, alpha, rollRad = (PI / 4.0).toFloat())
            drawBeamSegment3D(m, vc, sz * 0.85f, -sz * 0.55f, 0.008f, sz * 0.45f, sz * 1.15f, 0.008f, w, col, alpha, rollRad = (PI / 4.0).toFloat())
            drawBeamSegment3D(m, vc, sz * 0.45f, sz * 1.15f, 0.008f, -sz * 0.55f, sz * 0.75f, 0.008f, w, col, alpha, rollRad = (PI / 4.0).toFloat())
            drawBeamSegment3D(m, vc, -sz * 0.55f, sz * 0.75f, 0.008f, -sz, -sz * 0.35f, 0.008f, w, col, alpha, rollRad = (PI / 4.0).toFloat())
            poseStack.popPose()
        }
    }

    private fun drawTaperedNeedle(
        m: Matrix4f,
        vc: VertexConsumer,
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        centerHalfW: Float,
        rgb: Int,
        alpha: Float,
    ) {
        val mx = (x0 + x1) * 0.5f
        val my = (y0 + y1) * 0.5f
        val mz = (z0 + z1) * 0.5f
        val dx = x1 - x0
        val dy = y1 - y0
        val len = sqrt((dx * dx + dy * dy).toDouble()).toFloat().coerceAtLeast(0.001f)
        val px = (-dy / len) * centerHalfW
        val py = (dx / len) * centerHalfW
        val (r, g, b) = unpackRgb(rgb)

        // Two opposing elongated diamond halves tapering to crisp zero-width tips
        vc.vertex(m, x0, y0, z0).color(r, g, b, 0f).endVertex()
        vc.vertex(m, mx - px, my - py, mz).color(r, g, b, alpha).endVertex()
        vc.vertex(m, x1, y1, z1).color(r, g, b, 0f).endVertex()
        vc.vertex(m, mx + px, my + py, mz).color(r, g, b, alpha).endVertex()
    }

    private fun emitGradientQuad(
        vc: VertexConsumer,
        m: Matrix4f,
        n: Matrix3f,
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        x2: Float, y2: Float, z2: Float,
        x3: Float, y3: Float, z3: Float,
        r0: Float, g0: Float, b0: Float, a0: Float,
        r1: Float, g1: Float, b1: Float, a1: Float,
    ) {
        val light = LightTexture.FULL_BRIGHT
        val overlay = OverlayTexture.NO_OVERLAY
        vc.vertex(m, x0, y0, z0).color(r0, g0, b0, a0).uv(0f, 0f).overlayCoords(overlay).uv2(light).normal(n, 0f, 1f, 0f).endVertex()
        vc.vertex(m, x1, y1, z1).color(r0, g0, b0, a0).uv(1f, 0f).overlayCoords(overlay).uv2(light).normal(n, 0f, 1f, 0f).endVertex()
        vc.vertex(m, x2, y2, z2).color(r1, g1, b1, a1).uv(1f, 1f).overlayCoords(overlay).uv2(light).normal(n, 0f, 1f, 0f).endVertex()
        vc.vertex(m, x3, y3, z3).color(r1, g1, b1, a1).uv(0f, 1f).overlayCoords(overlay).uv2(light).normal(n, 0f, 1f, 0f).endVertex()
    }

    // === Shared Architectural 3D Geometry Primitives ===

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
            vc.vertex(m, vertsX[i], cy, vertsZ[i]).color(r * shadeUp, g * shadeUp, b * shadeUp, alpha).endVertex()
            vc.vertex(m, vertsX[next], cy, vertsZ[next]).color(r * shadeUp, g * shadeUp, b * shadeUp, alpha).endVertex()
            vc.vertex(m, cx, topY, cz).color(1f, 1f, 1f, alpha).endVertex()
            vc.vertex(m, cx, topY, cz).color(1f, 1f, 1f, alpha).endVertex()

            vc.vertex(m, vertsX[next], cy, vertsZ[next]).color(r * shadeDn, g * shadeDn, b * shadeDn, alpha * 0.85f).endVertex()
            vc.vertex(m, vertsX[i], cy, vertsZ[i]).color(r * shadeDn, g * shadeDn, b * shadeDn, alpha * 0.85f).endVertex()
            vc.vertex(m, cx, botY, cz).color(r * 0.45f, g * 0.45f, b * 0.45f, alpha * 0.72f).endVertex()
            vc.vertex(m, cx, botY, cz).color(r * 0.45f, g * 0.45f, b * 0.45f, alpha * 0.72f).endVertex()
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

    private fun easeOutCubic(x: Float): Float {
        val inv = 1f - x.coerceIn(0f, 1f)
        return 1f - inv * inv * inv
    }

    private fun easeInCubic(x: Float): Float {
        val t = x.coerceIn(0f, 1f)
        return t * t * t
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
