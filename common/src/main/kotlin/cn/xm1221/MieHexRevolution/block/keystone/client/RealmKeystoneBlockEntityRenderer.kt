package cn.xm1221.MieHexRevolution.block.keystone.client

import cn.xm1221.MieHexRevolution.Miehex_revolution
import cn.xm1221.MieHexRevolution.block.keystone.KeystonePhase
import cn.xm1221.MieHexRevolution.block.keystone.RealmKeystoneBlockEntity
import cn.xm1221.MieHexRevolution.client.ideawork.GenesisWorldVfxRenderer
import cn.xm1221.MieHexRevolution.registry.Miehex_revolutionBlockEntities
import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import com.mojang.math.Axis
import dev.architectury.registry.client.rendering.BlockEntityRendererRegistry
import net.minecraft.Util
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.LightTexture
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.resources.ResourceLocation
import org.joml.Matrix3f
import org.joml.Matrix4f
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Multi-pass 3D holographic pedestal & dimensional gate renderer for [RealmKeystoneBlockEntity].
 *
 * - Pass 1 (`RenderType.endPortal()`): non-degenerate standing regular hexagon interior when open.
 * - Pass 2 (`RenderType.entityTranslucent(whiteTex)`): height-shaded solid/translucent 3D terrain
 *   diorama hologram + sea-level water plane (no washed-out additive blowup).
 * - Pass 3 (`RenderType.lightning()`): crisp dual-plane 3D beam frames, pylon laser threads,
 *   wireframe terrain contour lines, chunk grid, rune rings, astrolabe gimbals, and sky beam.
 */
@Suppress("UNUSED_PARAMETER")
class RealmKeystoneBlockEntityRenderer(ctx: BlockEntityRendererProvider.Context) :
    BlockEntityRenderer<RealmKeystoneBlockEntity> {

    override fun shouldRenderOffScreen(blockEntity: RealmKeystoneBlockEntity): Boolean = true

    override fun getViewDistance(): Int = 128

    override fun render(
        be: RealmKeystoneBlockEntity,
        partialTick: Float,
        poseStack: PoseStack,
        bufferSource: MultiBufferSource,
        packedLight: Int,
        packedOverlay: Int,
    ) {
        val timeSec = ((Util.getMillis() % 600_000L) / 1000.0) + partialTick * 0.05
        val primaryRgb = be.primaryAccentRgb()
        val secondaryRgb = be.secondaryAccentRgb()
        val req = be.currentRequirement()
        val progress = be.overallProgress(req)
        val isOpen = be.isCreated

        val bp = be.blueprint
        val heightMap = bp.heightMap
        val sideChunks = (2 * be.targetRadius + 1).coerceAtLeast(1)
        val holoBob = sin(timeSec * 2.1) * 0.06
        val holoRotDeg = ((timeSec * 15.0) % 360.0).toFloat()

        poseStack.pushPose()
        poseStack.translate(0.5, 0.0, 0.5)

        // Precompute terrain height samples when showing hologram
        val grid = 12
        val halfSpan = 0.64f
        val yBase = -0.16f
        val riseScale = (0.30f + progress * 0.70f).coerceIn(0.30f, 1.0f)
        val terrainHeights: Array<FloatArray>? = if (!isOpen && !bp.isVoid && heightMap != null) {
            val worldRadius = (sideChunks * 8.0).coerceAtLeast(8.0)
            Array(grid + 1) { gz ->
                val wz = ((gz.toDouble() / grid) - 0.5) * 2.0 * worldRadius
                FloatArray(grid + 1) { gx ->
                    val wx = ((gx.toDouble() / grid) - 0.5) * 2.0 * worldRadius
                    val rawY = heightMap.sample(wx, wz, -64.0, 319.0)
                    val normY = ((rawY - 32.0) / 140.0).coerceIn(-0.18, 0.78).toFloat()
                    yBase + (normY + 0.18f) * 0.68f * riseScale
                }
            }
        } else {
            null
        }

        // === Pass 1: Genuine parallax End Portal interior when gate is open ===
        if (isOpen) {
            renderEndPortalGateInterior(poseStack, bufferSource, timeSec)
        }

        // === Pass 2: Non-additive height-shaded terrain diorama mesh + sea plane ===
        if (terrainHeights != null) {
            val solidVc = bufferSource.getBuffer(RenderType.entityTranslucent(getWhiteTexture()))
            poseStack.pushPose()
            poseStack.translate(0.0, 1.66 + holoBob, 0.0)
            poseStack.mulPose(Axis.YP.rotationDegrees(holoRotDeg))
            val pose = poseStack.last()
            renderShadedHologramMesh(
                pose, solidVc, terrainHeights, grid, halfSpan,
                primaryRgb, secondaryRgb, progress, packedOverlay,
            )
            if (bp.seaLevel > -64) {
                val seaNorm = ((bp.seaLevel - 32.0) / 140.0).coerceIn(-0.18, 0.78).toFloat()
                val seaY = yBase + (seaNorm + 0.18f) * 0.68f * riseScale
                val waterRgb = bp.biomes.firstOrNull()?.spirit?.resolveDisplayColors()?.waterRgb ?: 0x3D8CFF
                val (wr, wg, wb) = unpackRgb(waterRgb)
                val m = pose.pose()
                val n = pose.normal()
                emitTranslucentQuad(solidVc, m, n, -halfSpan, seaY, -halfSpan, halfSpan, seaY, -halfSpan, halfSpan, seaY, halfSpan, -halfSpan, seaY, halfSpan, wr, wg, wb, 0.44f, packedOverlay)
            }
            poseStack.popPose()
        }

        // === Pass 3: Additive luminous 3D beams, wireframes, pylons, rune rings, astrolabe ===
        val vc = bufferSource.getBuffer(RenderType.lightning())

        // Base counter-rotating hexagonal rune circles (distinct Y planes -> zero Z-fighting)
        poseStack.pushPose()
        poseStack.translate(0.0, 1.03, 0.0)
        poseStack.mulPose(Axis.YP.rotationDegrees(((timeSec * 18.0) % 360.0).toFloat()))
        GenesisWorldVfxRenderer.drawHexArcRing(poseStack.last().pose(), vc, 1.02f, 0.042f, primaryRgb, secondaryRgb, 0.68f)
        poseStack.popPose()

        poseStack.pushPose()
        poseStack.translate(0.0, 1.09, 0.0)
        poseStack.mulPose(Axis.YP.rotationDegrees(((-timeSec * 28.0) % 360.0).toFloat()))
        GenesisWorldVfxRenderer.drawHexArcRing(poseStack.last().pose(), vc, 0.74f, 0.032f, secondaryRgb, 0xFFFFFF, 0.56f)
        poseStack.popPose()

        // 6 hovering rune pylons with true 3D dual-plane laser threads toward the core
        val coreY = if (isOpen) 2.25f else 1.66f
        val baseM = poseStack.last().pose()
        for (i in 0 until 6) {
            val ang = timeSec * 0.42 + i * (PI / 3.0)
            val px = (cos(ang) * 1.08).toFloat()
            val pz = (sin(ang) * 1.08).toFloat()
            val py = (1.16 + sin(timeSec * 2.1 + i * 1.1) * 0.12).toFloat()
            GenesisWorldVfxRenderer.drawPrismShard(baseM, vc, px, py, pz, 0.068f, 0.19f, if (i % 2 == 0) primaryRgb else secondaryRgb, 0.85f)
            if (be.phase != KeystonePhase.CONFIGURING || progress > 0.15f) {
                val threadAlpha = (0.26f + progress * 0.42f).coerceAtMost(0.75f)
                GenesisWorldVfxRenderer.drawBeamSegment3D(baseM, vc, px, py, pz, 0f, coreY, 0f, 0.014f, primaryRgb, threadAlpha)
            }
        }

        // Orbiting biome spirit crystals
        val biomes = bp.biomes
        if (biomes.isNotEmpty()) {
            val orbCount = biomes.size.coerceAtMost(10)
            for (i in 0 until orbCount) {
                val c = biomes[i].spirit.resolveDisplayColors()
                val ang = -timeSec * 1.1 + i * (2.0 * PI / orbCount)
                val r = if (isOpen) 1.52 else 0.90
                val ox = (cos(ang) * r).toFloat()
                val oz = (sin(ang) * r).toFloat()
                val oy = (coreY + sin(timeSec * 2.5 + i * 0.9) * 0.24).toFloat()
                GenesisWorldVfxRenderer.drawPrismShard(baseM, vc, ox, oy, oz, 0.09f, 0.13f, c.surfaceRgb, 0.92f)
                GenesisWorldVfxRenderer.drawPrismShard(baseM, vc, ox, oy + 0.04f, oz, 0.055f, 0.09f, c.skyRgb, 0.85f)
            }
        }

        if (!isOpen) {
            renderHologramWireframeAndAstrolabe(
                be, poseStack, vc, terrainHeights, grid, halfSpan, yBase, sideChunks,
                primaryRgb, secondaryRgb, progress, holoBob, holoRotDeg, timeSec,
            )
        } else {
            renderOpenGateFrame(be, poseStack, vc, primaryRgb, secondaryRgb, progress, timeSec)
        }

        poseStack.popPose()
    }

    private fun renderShadedHologramMesh(
        pose: PoseStack.Pose,
        vc: VertexConsumer,
        hs: Array<FloatArray>,
        grid: Int,
        halfSpan: Float,
        primaryRgb: Int,
        secondaryRgb: Int,
        progress: Float,
        overlay: Int,
    ) {
        val m = pose.pose()
        val n = pose.normal()
        val minH = hs.minOf { row -> row.minOrNull() ?: 0f }
        val maxH = hs.maxOf { row -> row.maxOrNull() ?: 1f }
        val span = (maxH - minH).coerceAtLeast(0.05f)
        val alpha = 0.68f + progress * 0.24f

        val deepRgb = 0x242038
        val midRgb = secondaryRgb
        val peakRgb = lerpRgb(primaryRgb, 0xF5EEFF, 0.45f)

        for (gz in 0 until grid) {
            val z0 = -halfSpan + (gz.toFloat() / grid) * halfSpan * 2f
            val z1 = -halfSpan + ((gz + 1).toFloat() / grid) * halfSpan * 2f
            for (gx in 0 until grid) {
                val x0 = -halfSpan + (gx.toFloat() / grid) * halfSpan * 2f
                val x1 = -halfSpan + ((gx + 1).toFloat() / grid) * halfSpan * 2f
                val h00 = hs[gz][gx]
                val h10 = hs[gz][gx + 1]
                val h11 = hs[gz + 1][gx + 1]
                val h01 = hs[gz + 1][gx]
                val avgNorm = (((h00 + h10 + h11 + h01) * 0.25f) - minH) / span
                val col = if (avgNorm < 0.55f) {
                    lerpRgb(deepRgb, midRgb, (avgNorm / 0.55f).coerceIn(0f, 1f))
                } else {
                    lerpRgb(midRgb, peakRgb, ((avgNorm - 0.55f) / 0.45f).coerceIn(0f, 1f))
                }
                // Subtle directional slope shade so ridges read clearly
                val slope = ((h10 - h00) + (h01 - h00)) * 3.5f
                val shade = (0.85f + slope).coerceIn(0.60f, 1.15f)
                val (br, bg, bb) = unpackRgb(col)
                val r = (br * shade).coerceIn(0f, 1f)
                val g = (bg * shade).coerceIn(0f, 1f)
                val b = (bb * shade).coerceIn(0f, 1f)
                emitTranslucentQuad(vc, m, n, x0, h00, z0, x0, h01, z1, x1, h11, z1, x1, h10, z0, r, g, b, alpha, overlay)
            }
        }
    }

    private fun renderEndPortalGateInterior(
        poseStack: PoseStack,
        bufferSource: MultiBufferSource,
        timeSec: Double,
    ) {
        val portalVc = bufferSource.getBuffer(RenderType.endPortal())
        val bob = sin(timeSec * 1.7) * 0.06
        poseStack.pushPose()
        poseStack.translate(0.0, 2.25 + bob, 0.0)
        poseStack.mulPose(Axis.YP.rotationDegrees(((timeSec * 14.0) % 360.0).toFloat()))
        val m = poseStack.last().pose()

        // Clean non-degenerate standing 6-vertex regular hexagon split into 2 convex trapezoids
        val rx = 0.88f
        val topX = rx * 0.50f
        val ry = 0.96f
        emitPortalRegularHex(portalVc, m, rx, topX, ry, 0.025f, flip = false)
        emitPortalRegularHex(portalVc, m, rx, topX, ry, -0.025f, flip = true)
        poseStack.popPose()
    }

    private fun emitPortalRegularHex(
        vc: VertexConsumer,
        m: Matrix4f,
        rx: Float,
        topX: Float,
        ry: Float,
        z: Float,
        flip: Boolean,
    ) {
        if (!flip) {
            // Upper trapezoid
            vc.vertex(m, -rx, 0f, z).endVertex()
            vc.vertex(m, rx, 0f, z).endVertex()
            vc.vertex(m, topX, ry, z).endVertex()
            vc.vertex(m, -topX, ry, z).endVertex()
            // Lower trapezoid
            vc.vertex(m, -topX, -ry, z).endVertex()
            vc.vertex(m, topX, -ry, z).endVertex()
            vc.vertex(m, rx, 0f, z).endVertex()
            vc.vertex(m, -rx, 0f, z).endVertex()
        } else {
            // Upper trapezoid (reversed winding)
            vc.vertex(m, -topX, ry, z).endVertex()
            vc.vertex(m, topX, ry, z).endVertex()
            vc.vertex(m, rx, 0f, z).endVertex()
            vc.vertex(m, -rx, 0f, z).endVertex()
            // Lower trapezoid (reversed winding)
            vc.vertex(m, -rx, 0f, z).endVertex()
            vc.vertex(m, rx, 0f, z).endVertex()
            vc.vertex(m, topX, -ry, z).endVertex()
            vc.vertex(m, -topX, -ry, z).endVertex()
        }
    }

    private fun renderOpenGateFrame(
        be: RealmKeystoneBlockEntity,
        poseStack: PoseStack,
        vc: VertexConsumer,
        primaryRgb: Int,
        secondaryRgb: Int,
        progress: Float,
        timeSec: Double,
    ) {
        val bob = sin(timeSec * 1.7) * 0.06
        poseStack.pushPose()
        poseStack.translate(0.0, 2.25 + bob, 0.0)
        poseStack.mulPose(Axis.YP.rotationDegrees(((timeSec * 14.0) % 360.0).toFloat()))
        val m = poseStack.last().pose()

        // 6-edge matching regular hexagon frame built with true 3D dual-plane beams
        val rx = 0.93f
        val topX = rx * 0.50f
        val ry = 1.01f
        val verts = listOf(
            -rx to 0f,
            -topX to ry,
            topX to ry,
            rx to 0f,
            topX to -ry,
            -topX to -ry,
        )
        for (i in verts.indices) {
            val (ax, ay) = verts[i]
            val (bx, by) = verts[(i + 1) % verts.size]
            val col = if (i % 2 == 0) primaryRgb else secondaryRgb
            GenesisWorldVfxRenderer.drawBeamSegment3D(m, vc, ax, ay, 0f, bx, by, 0f, 0.055f, col, 0.92f)
            GenesisWorldVfxRenderer.drawBeamSegment3D(m, vc, ax * 1.12f, ay * 1.12f, 0f, bx * 1.12f, by * 1.12f, 0f, 0.020f, 0xFFFFFF, 0.65f)
            GenesisWorldVfxRenderer.drawPrismShard(m, vc, ax, ay, 0f, 0.065f, 0.085f, 0xFFFFFF, 0.85f)
        }
        poseStack.popPose()

        // Outer concentric ring when expanding (targetRadius > builtRadius)
        if (be.targetRadius > be.builtRadius) {
            val speed = when (be.phase) {
                KeystonePhase.READY -> 95.0
                KeystonePhase.INCUBATING -> 58.0
                else -> 24.0
            }
            poseStack.pushPose()
            poseStack.translate(0.0, 2.25 + bob, 0.0)
            poseStack.mulPose(Axis.ZP.rotationDegrees(22f))
            poseStack.mulPose(Axis.YP.rotationDegrees(((timeSec * speed) % 360.0).toFloat()))
            val ringCol = if (be.phase == KeystonePhase.READY) 0xFFE27A else 0x72F0FF
            GenesisWorldVfxRenderer.drawHexArcRing(poseStack.last().pose(), vc, 1.46f, 0.065f, ringCol, primaryRgb, 0.55f + progress * 0.4f)
            poseStack.popPose()
        }
    }

    private fun renderHologramWireframeAndAstrolabe(
        be: RealmKeystoneBlockEntity,
        poseStack: PoseStack,
        vc: VertexConsumer,
        terrainHeights: Array<FloatArray>?,
        grid: Int,
        halfSpan: Float,
        yBase: Float,
        sideChunks: Int,
        primaryRgb: Int,
        secondaryRgb: Int,
        progress: Float,
        holoBob: Double,
        holoRotDeg: Float,
        timeSec: Double,
    ) {
        poseStack.pushPose()
        poseStack.translate(0.0, 1.66 + holoBob, 0.0)
        poseStack.mulPose(Axis.YP.rotationDegrees(holoRotDeg))
        val m = poseStack.last().pose()

        // Crisp finite chunk boundary grid underneath the hologram
        for (i in 0..sideChunks) {
            val t = -halfSpan + (i.toFloat() / sideChunks) * (halfSpan * 2f)
            GenesisWorldVfxRenderer.drawBeamSegment3D(m, vc, t, yBase, -halfSpan, t, yBase, halfSpan, 0.009f, secondaryRgb, 0.58f)
            GenesisWorldVfxRenderer.drawBeamSegment3D(m, vc, -halfSpan, yBase, t, halfSpan, yBase, t, 0.009f, secondaryRgb, 0.58f)
        }

        if (terrainHeights != null) {
            // Subtle contour wireframe lines riding over the solid shaded hologram (every 2 cells)
            val eps = 0.008f
            for (gz in 0..grid step 2) {
                val z = -halfSpan + (gz.toFloat() / grid) * halfSpan * 2f
                for (gx in 0 until grid) {
                    val x0 = -halfSpan + (gx.toFloat() / grid) * halfSpan * 2f
                    val x1 = -halfSpan + ((gx + 1).toFloat() / grid) * halfSpan * 2f
                    GenesisWorldVfxRenderer.drawBeamSegment3D(
                        m, vc,
                        x0, terrainHeights[gz][gx] + eps, z,
                        x1, terrainHeights[gz][gx + 1] + eps, z,
                        0.006f, 0xD8F8FF, 0.42f,
                    )
                }
            }
            for (gx in 0..grid step 2) {
                val x = -halfSpan + (gx.toFloat() / grid) * halfSpan * 2f
                for (gz in 0 until grid) {
                    val z0 = -halfSpan + (gz.toFloat() / grid) * halfSpan * 2f
                    val z1 = -halfSpan + ((gz + 1).toFloat() / grid) * halfSpan * 2f
                    GenesisWorldVfxRenderer.drawBeamSegment3D(
                        m, vc,
                        x, terrainHeights[gz][gx] + eps, z0,
                        x, terrainHeights[gz + 1][gx] + eps, z1,
                        0.006f, 0xD8F8FF, 0.42f,
                    )
                }
            }
        } else {
            // Void blueprint shimmering core crystal
            GenesisWorldVfxRenderer.drawPrismShard(m, vc, 0f, 0.16f, 0f, 0.25f, 0.42f, primaryRgb, 0.85f)
            GenesisWorldVfxRenderer.drawPrismShard(m, vc, 0f, 0.16f, 0f, 0.16f, 0.28f, 0xFFFFFF, 0.78f)
        }
        poseStack.popPose()

        // Accelerating 3-axis astrolabe gimbal rings & singularity beam during INCUBATING / READY
        if (be.phase == KeystonePhase.INCUBATING || be.phase == KeystonePhase.READY) {
            val speedMult = if (be.phase == KeystonePhase.READY) 2.2 else (1.0 + progress * 1.4)
            val beamCol = if (be.phase == KeystonePhase.READY) 0xFFE680 else primaryRgb
            val beamH = if (be.phase == KeystonePhase.READY) 22f else (4.5f + progress * 10f)
            GenesisWorldVfxRenderer.drawHexBeam(poseStack.last().pose(), vc, 0.20f, 1.05f, beamH, beamCol, 0.34f + progress * 0.24f, timeSec * 2.5)
            for (ring in 0 until 3) {
                poseStack.pushPose()
                poseStack.translate(0.0, 1.72 + holoBob, 0.0)
                poseStack.mulPose(Axis.XP.rotationDegrees(ring * 52f + (timeSec * 36.0 * speedMult * if (ring == 1) -1.0 else 1.0).toFloat()))
                poseStack.mulPose(Axis.ZP.rotationDegrees(ring * 33f))
                val r = 0.86f + ring * 0.16f
                GenesisWorldVfxRenderer.drawHexArcRing(
                    poseStack.last().pose(), vc, r, 0.032f,
                    if (be.phase == KeystonePhase.READY) 0xFFE680 else primaryRgb,
                    secondaryRgb,
                    0.78f,
                )
                poseStack.popPose()
            }
        }
    }

    private fun emitTranslucentQuad(
        vc: VertexConsumer,
        m: Matrix4f,
        n: Matrix3f,
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        x2: Float, y2: Float, z2: Float,
        x3: Float, y3: Float, z3: Float,
        r: Float, g: Float, b: Float, a: Float,
        overlay: Int,
    ) {
        val light = LightTexture.FULL_BRIGHT
        vc.vertex(m, x0, y0, z0).color(r, g, b, a).uv(0f, 0f).overlayCoords(overlay).uv2(light).normal(n, 0f, 1f, 0f).endVertex()
        vc.vertex(m, x1, y1, z1).color(r, g, b, a).uv(0f, 1f).overlayCoords(overlay).uv2(light).normal(n, 0f, 1f, 0f).endVertex()
        vc.vertex(m, x2, y2, z2).color(r, g, b, a).uv(1f, 1f).overlayCoords(overlay).uv2(light).normal(n, 0f, 1f, 0f).endVertex()
        vc.vertex(m, x3, y3, z3).color(r, g, b, a).uv(1f, 0f).overlayCoords(overlay).uv2(light).normal(n, 0f, 1f, 0f).endVertex()
    }

    private fun unpackRgb(rgb: Int): Triple<Float, Float, Float> = Triple(
        ((rgb ushr 16) and 0xFF) / 255f,
        ((rgb ushr 8) and 0xFF) / 255f,
        (rgb and 0xFF) / 255f,
    )

    private fun lerpRgb(a: Int, b: Int, t: Float): Int {
        val u = t.coerceIn(0f, 1f)
        val r = (((a ushr 16) and 0xFF) + (((b ushr 16) and 0xFF) - ((a ushr 16) and 0xFF)) * u).toInt().coerceIn(0, 255)
        val g = (((a ushr 8) and 0xFF) + (((b ushr 8) and 0xFF) - ((a ushr 8) and 0xFF)) * u).toInt().coerceIn(0, 255)
        val bl = ((a and 0xFF) + ((b and 0xFF) - (a and 0xFF)) * u).toInt().coerceIn(0, 255)
        return (r shl 16) or (g shl 8) or bl
    }

    companion object {
        private var whiteTexId: ResourceLocation? = null

        private fun getWhiteTexture(): ResourceLocation {
            whiteTexId?.let { return it }
            val img = NativeImage(1, 1, false)
            img.setPixelRGBA(0, 0, -1)
            val tex = DynamicTexture(img)
            val id = Minecraft.getInstance().textureManager.register("${Miehex_revolution.MODID}_keystone_white", tex)
            whiteTexId = id
            return id
        }

        fun register() {
            BlockEntityRendererRegistry.register(
                Miehex_revolutionBlockEntities.REALM_KEYSTONE_BE.get(),
                ::RealmKeystoneBlockEntityRenderer,
            )
        }
    }
}
