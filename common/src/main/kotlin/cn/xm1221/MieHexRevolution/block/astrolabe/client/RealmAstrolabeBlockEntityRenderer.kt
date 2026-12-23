package cn.xm1221.MieHexRevolution.block.astrolabe.client

import cn.xm1221.MieHexRevolution.Miehex_revolution
import cn.xm1221.MieHexRevolution.block.astrolabe.RealmAstrolabeBlock
import cn.xm1221.MieHexRevolution.block.astrolabe.RealmAstrolabeBlockEntity
import cn.xm1221.MieHexRevolution.block.astrolabe.RealmSanctumStructure
import cn.xm1221.MieHexRevolution.block.keystone.KeystonePhase
import cn.xm1221.MieHexRevolution.client.ideawork.BiomeSpiritClientVisuals
import cn.xm1221.MieHexRevolution.client.ideawork.GenesisWorldVfxRenderer
import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseChannel
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmBlueprint
import cn.xm1221.MieHexRevolution.registry.Miehex_revolutionBlockEntities
import cn.xm1221.ideawork.api.biome.BiomeVegetationPreset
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
import net.minecraft.core.Direction
import net.minecraft.resources.ResourceLocation
import org.joml.Matrix3f
import org.joml.Matrix4f
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Multi-pass 3D holographic diorama, 3-axis gilded astrolabe orrery, and corner spire conduit
 * renderer for [RealmAstrolabeBlockEntity].
 *
 * Strictly follows Z-fighting prevention rules:
 * - Holograms & aura use `RenderType.entityTranslucentEmissive(whiteTex, false)` (depth-write OFF)
 * - All crossed diamond shards use `45°` (`PI / 4`) Y-axis offset; beam segments use `rollRad = PI / 4`
 * - Sanctuary floor circle sits at `y = 1.04` (well above floor block top `y = 1.0`)
 */
@Suppress("UNUSED_PARAMETER")
class RealmAstrolabeBlockEntityRenderer(ctx: BlockEntityRendererProvider.Context) :
    BlockEntityRenderer<RealmAstrolabeBlockEntity> {

    private class HoloGridData(
        val grid: Int,
        val heights: Array<FloatArray>,
        val rawHeights: Array<FloatArray>,
        val surfaceRgbs: Array<IntArray>,
        val foliageRgbs: Array<IntArray>,
        val vegPresets: Array<Array<BiomeVegetationPreset>>,
        val isDry: Boolean,
        val seaLevel: Int,
    )

    override fun shouldRenderOffScreen(blockEntity: RealmAstrolabeBlockEntity): Boolean = true

    override fun getViewDistance(): Int = 128

    override fun render(
        be: RealmAstrolabeBlockEntity,
        partialTick: Float,
        poseStack: PoseStack,
        bufferSource: MultiBufferSource,
        packedLight: Int,
        packedOverlay: Int,
    ) {
        val level = be.level ?: return
        val timeSec = ((Util.getMillis() % 600_000L) / 1000.0) + partialTick * 0.05
        val primaryRgb = be.primaryAccentRgb()
        val secondaryRgb = be.secondaryAccentRgb()

        if (!be.isStructureFormed) {
            return
        }

        val req = be.currentRequirement()
        val progress = be.overallProgress(req)
        val isOpen = be.hasOpenGate
        val bp = be.blueprint
        val heightMap = bp.heightMap
        val sideChunks = (2 * be.targetRadius + 1).coerceAtLeast(1)

        val holoBob = sin(timeSec * 1.9) * 0.055
        val holoRotDeg = ((timeSec * 14.0) % 360.0).toFloat()
        val grid = 18
        val halfSpan = 0.85f
        val yBase = -0.20f
        val riseScale = (0.36f + progress * 0.64f).coerceIn(0.36f, 1.0f)

        val holoData: HoloGridData? = if (!isOpen && !bp.isVoid && heightMap != null) {
            sampleHoloGrid(bp, be.targetRadius, grid, yBase, riseScale)
        } else {
            null
        }

        val facingYawDeg = facingToYawDeg(
            if (be.blockState.hasProperty(RealmAstrolabeBlock.FACING)) {
                be.blockState.getValue(RealmAstrolabeBlock.FACING)
            } else {
                Direction.NORTH
            },
        )
        val riftBob = sin(timeSec * 1.6) * 0.045
        val riftPulse = (1.0 + sin(timeSec * 2.1) * 0.025).toFloat()

        poseStack.pushPose()
        poseStack.translate(0.5, 0.0, 0.5)

        // === Pass 1: Grand End Portal core when open ===
        if (isOpen) {
            renderRiftPortalCore(poseStack, bufferSource, facingYawDeg, riftBob, riftPulse, timeSec)
        }

        // === Pass 2: Depth-write-OFF translucent diorama or feathered rift aura ===
        val solidVc = bufferSource.getBuffer(RenderType.entityTranslucentEmissive(getWhiteTexture(), false))
        if (isOpen) {
            renderRiftFeatheredAura(
                poseStack, solidVc, facingYawDeg, riftBob, riftPulse, timeSec,
                primaryRgb, secondaryRgb, packedOverlay,
            )
        } else if (holoData != null) {
            poseStack.pushPose()
            poseStack.translate(0.0, 2.15 + holoBob, 0.0)
            poseStack.mulPose(Axis.YP.rotationDegrees(holoRotDeg))
            val pose = poseStack.last()
            renderBiomeShadedMesh(pose, solidVc, holoData, halfSpan, progress, packedOverlay)
            if (!holoData.isDry) {
                val seaNorm = ((holoData.seaLevel - 32.0) / 140.0).coerceIn(-0.18, 0.78).toFloat()
                val seaY = yBase + (seaNorm + 0.18f) * 0.68f * riseScale + 0.004f
                val waterRgb = bp.biomes.firstOrNull()?.spirit?.let {
                    BiomeSpiritClientVisuals.resolveColors(it).waterRgb
                } ?: 0x3D8CFF
                val (wr, wg, wb) = unpackRgb(waterRgb)
                emitTranslucentQuad(
                    solidVc, pose.pose(), pose.normal(),
                    -halfSpan, seaY, -halfSpan,
                    halfSpan, seaY, -halfSpan,
                    halfSpan, seaY, halfSpan,
                    -halfSpan, seaY, halfSpan,
                    wr, wg, wb, 0.45f, packedOverlay,
                )
            }
            renderVegetationPips(pose, solidVc, holoData, halfSpan, packedOverlay)
            poseStack.popPose()
        }

        // === Pass 3: Additive sanctuary circle, 4 corner conduits, 3-axis astrolabe orrery & rift/wireframe ===
        val vc = bufferSource.getBuffer(RenderType.lightning())
        val baseM = poseStack.last().pose()

        // Elevated sanctuary floor rune ring (y = 1.04 avoids floor Z-fighting)
        poseStack.pushPose()
        poseStack.translate(0.0, 1.04, 0.0)
        poseStack.mulPose(Axis.YP.rotationDegrees(((timeSec * 12.0) % 360.0).toFloat()))
        GenesisWorldVfxRenderer.drawHexArcRing(
            poseStack.last().pose(), vc,
            radius = 1.48f,
            halfWidth = 0.042f,
            colorA = primaryRgb,
            colorB = 0xD9A640,
            alpha = if (isOpen) 0.50f else 0.72f,
        )
        poseStack.popPose()

        // 4 Corner Spire Energy Conduits from (dx, 3.35, dz) -> central apex (0, 2.25, 0)
        val apexY = if (isOpen) 2.45f else 2.25f
        val conduitAlpha = if (isOpen) 0.45f else (0.38f + progress * 0.42f).coerceAtMost(0.85f)
        for ((idx, crown) in RealmSanctumStructure.CORNER_CROWN_OFFSETS.withIndex()) {
            val sx = crown.x.toFloat()
            val sy = crown.y + 0.40f
            val sz = crown.z.toFloat()
            val col = if (idx % 2 == 0) primaryRgb else secondaryRgb
            GenesisWorldVfxRenderer.drawBeamSegment3D(
                baseM, vc,
                sx, sy, sz,
                0f, apexY, 0f,
                halfW = 0.024f,
                rgb = col,
                alpha = conduitAlpha,
                rollRad = (PI / 4.0).toFloat(),
            )
            // Crown hovering glint crystal rotated by 45° on companion shard
            val bob = sin(timeSec * 2.4 + idx * 1.3).toFloat() * 0.04f
            GenesisWorldVfxRenderer.drawPrismShard(
                baseM, vc, sx, sy + 0.12f + bob, sz,
                0.06f, 0.14f, col, 0.88f,
                rotYRad = (timeSec * 0.9 + idx).toFloat(),
            )
            GenesisWorldVfxRenderer.drawPrismShard(
                baseM, vc, sx, sy + 0.12f + bob, sz,
                0.035f, 0.085f, 0xFFFFFF, 0.80f,
                rotYRad = (timeSec * 0.9 + idx + PI / 4.0).toFloat(),
            )
        }

        // Grand 3-Axis Gilded-Amethyst Astrolabe Orrery
        val orreryY = if (isOpen) 2.45 + riftBob else 2.15 + holoBob
        val speedMult = when (be.phase) {
            KeystonePhase.READY -> 2.1
            KeystonePhase.INCUBATING -> 1.3 + progress * 1.2
            KeystonePhase.OPEN -> 0.75
            else -> 1.0
        }
        val ringRadii = if (isOpen) floatArrayOf(1.52f, 1.72f, 1.92f) else floatArrayOf(1.12f, 1.34f, 1.56f)
        for (ring in 0 until 3) {
            poseStack.pushPose()
            poseStack.translate(0.0, orreryY, 0.0)
            poseStack.mulPose(Axis.XP.rotationDegrees(ring * 48f + (timeSec * 24.0 * speedMult * if (ring == 1) -1.0 else 1.0).toFloat()))
            poseStack.mulPose(Axis.ZP.rotationDegrees(ring * 36f + 18f))
            val rCol = if (be.phase == KeystonePhase.READY) 0xFFE680 else if (ring == 1) 0xD9A640 else primaryRgb
            GenesisWorldVfxRenderer.drawHexArcRing(
                poseStack.last().pose(), vc,
                radius = ringRadii[ring],
                halfWidth = 0.030f,
                colorA = rCol,
                colorB = secondaryRgb,
                alpha = if (isOpen) 0.52f else 0.76f,
            )
            poseStack.popPose()
        }

        if (!isOpen) {
            // Wireframe chunk boundary grid & terrain contour lines
            poseStack.pushPose()
            poseStack.translate(0.0, 2.15 + holoBob, 0.0)
            poseStack.mulPose(Axis.YP.rotationDegrees(holoRotDeg))
            val hm = poseStack.last().pose()

            for (i in 0..sideChunks) {
                val t = -halfSpan + (i.toFloat() / sideChunks) * (halfSpan * 2f)
                val isEdge = i == 0 || i == sideChunks
                val col = if (isEdge) 0xFFE27A else secondaryRgb
                val alpha = if (isEdge) 0.76f else 0.45f
                GenesisWorldVfxRenderer.drawBeamSegment3D(hm, vc, t, yBase - 0.004f, -halfSpan, t, yBase - 0.004f, halfSpan, 0.008f, col, alpha)
                GenesisWorldVfxRenderer.drawBeamSegment3D(hm, vc, -halfSpan, yBase + 0.004f, t, halfSpan, yBase + 0.004f, t, 0.008f, col, alpha)
            }

            if (holoData != null) {
                val hs = holoData.heights
                val epsX = 0.014f
                val epsZ = 0.018f
                for (gz in 0..grid step 3) {
                    val z = -halfSpan + (gz.toFloat() / grid) * halfSpan * 2f
                    for (gx in 0 until grid) {
                        val x0 = -halfSpan + (gx.toFloat() / grid) * halfSpan * 2f
                        val x1 = -halfSpan + ((gx + 1).toFloat() / grid) * halfSpan * 2f
                        GenesisWorldVfxRenderer.drawBeamSegment3D(hm, vc, x0, hs[gz][gx] + epsX, z, x1, hs[gz][gx + 1] + epsX, z, 0.005f, 0xD8F8FF, 0.34f)
                    }
                }
                for (gx in 0..grid step 3) {
                    val x = -halfSpan + (gx.toFloat() / grid) * halfSpan * 2f
                    for (gz in 0 until grid) {
                        val z0 = -halfSpan + (gz.toFloat() / grid) * halfSpan * 2f
                        val z1 = -halfSpan + ((gz + 1).toFloat() / grid) * halfSpan * 2f
                        GenesisWorldVfxRenderer.drawBeamSegment3D(hm, vc, x, hs[gz][gx] + epsZ, z0, x, hs[gz + 1][gx] + epsZ, z1, 0.005f, 0xD8F8FF, 0.34f)
                    }
                }
            } else {
                GenesisWorldVfxRenderer.drawPrismShard(hm, vc, 0f, 0.16f, 0f, 0.28f, 0.46f, primaryRgb, 0.88f)
                GenesisWorldVfxRenderer.drawPrismShard(hm, vc, 0f, 0.16f, 0f, 0.18f, 0.30f, 0xFFFFFF, 0.80f, rotYRad = (PI / 4.0).toFloat())
            }
            poseStack.popPose()

            // Incubation / Ready zenith singularity beam
            if (be.phase == KeystonePhase.INCUBATING || be.phase == KeystonePhase.READY) {
                val beamCol = if (be.phase == KeystonePhase.READY) 0xFFE680 else primaryRgb
                val beamH = if (be.phase == KeystonePhase.READY) 24f else (5.0f + progress * 10f)
                GenesisWorldVfxRenderer.drawHexBeam(baseM, vc, 0.22f, 1.05f, beamH, beamCol, 0.34f + progress * 0.24f, timeSec * 2.5)
            }
        } else {
            renderRiftEdgesAndCrystals(poseStack, vc, facingYawDeg, riftBob, riftPulse, primaryRgb, secondaryRgb, timeSec)
        }

        poseStack.popPose()
    }

    // === Rift Core & Aura ===

    private fun buildRiftContour(timeSec: Double, pulse: Float): Array<Pair<Float, Float>> {
        val scale = 1.18f
        val basePts = arrayOf(
            0.00f to 1.24f,
            0.24f to 0.82f,
            0.66f to 0.44f,
            0.54f to 0.12f,
            0.76f to -0.18f,
            0.46f to -0.58f,
            0.14f to -1.04f,
            -0.24f to -0.74f,
            -0.68f to -0.34f,
            -0.50f to 0.02f,
            -0.74f to 0.36f,
            -0.28f to 0.78f,
        )
        return Array(basePts.size) { i ->
            val (bx, by) = basePts[i]
            val breath = 1.0f + sin(timeSec * 2.3 + i * 0.95).toFloat() * 0.032f
            (bx * scale * pulse * breath) to (by * scale * pulse)
        }
    }

    private fun renderRiftPortalCore(
        poseStack: PoseStack,
        bufferSource: MultiBufferSource,
        facingYawDeg: Float,
        riftBob: Double,
        riftPulse: Float,
        timeSec: Double,
    ) {
        val portalVc = bufferSource.getBuffer(RenderType.endPortal())
        val contour = buildRiftContour(timeSec, riftPulse)
        poseStack.pushPose()
        poseStack.translate(0.0, 2.45 + riftBob, 0.0)
        poseStack.mulPose(Axis.YP.rotationDegrees(facingYawDeg))
        val m = poseStack.last().pose()
        emitRiftFan(portalVc, m, contour, 0.036f, flip = false)
        emitRiftFan(portalVc, m, contour, -0.036f, flip = true)
        poseStack.popPose()
    }

    private fun emitRiftFan(
        vc: VertexConsumer,
        m: Matrix4f,
        contour: Array<Pair<Float, Float>>,
        z: Float,
        flip: Boolean,
    ) {
        val n = contour.size
        for (i in 0 until n step 2) {
            val (ax, ay) = contour[i]
            val (bx, by) = contour[(i + 1) % n]
            val (cx, cy) = contour[(i + 2) % n]
            if (!flip) {
                vc.vertex(m, 0f, 0f, z).endVertex()
                vc.vertex(m, cx, cy, z).endVertex()
                vc.vertex(m, bx, by, z).endVertex()
                vc.vertex(m, ax, ay, z).endVertex()
            } else {
                vc.vertex(m, 0f, 0f, z).endVertex()
                vc.vertex(m, ax, ay, z).endVertex()
                vc.vertex(m, bx, by, z).endVertex()
                vc.vertex(m, cx, cy, z).endVertex()
            }
        }
    }

    private fun renderRiftFeatheredAura(
        poseStack: PoseStack,
        vc: VertexConsumer,
        facingYawDeg: Float,
        riftBob: Double,
        riftPulse: Float,
        timeSec: Double,
        primaryRgb: Int,
        secondaryRgb: Int,
        overlay: Int,
    ) {
        val contour = buildRiftContour(timeSec, riftPulse)
        val (pr, pg, pb) = unpackRgb(primaryRgb)
        val (sr, sg, sb) = unpackRgb(secondaryRgb)

        poseStack.pushPose()
        poseStack.translate(0.0, 2.45 + riftBob, 0.0)
        poseStack.mulPose(Axis.YP.rotationDegrees(facingYawDeg))
        val pose = poseStack.last()
        val m = pose.pose()
        val nMat = pose.normal()

        val n = contour.size
        for (zSign in floatArrayOf(1f, -1f)) {
            val zInner = 0.046f * zSign
            val zOuter = 0.058f * zSign
            for (i in 0 until n) {
                val (ax, ay) = contour[i]
                val (bx, by) = contour[(i + 1) % n]
                emitAuraRibbonQuad(
                    vc, m, nMat,
                    ax * 0.97f, ay * 0.97f, zInner,
                    bx * 0.97f, by * 0.97f, zInner,
                    bx * 1.18f, by * 1.18f, zInner,
                    ax * 1.18f, ay * 1.18f, zInner,
                    sr, sg, sb, 0.62f,
                    pr, pg, pb, 0.14f,
                    overlay,
                )
                emitAuraRibbonQuad(
                    vc, m, nMat,
                    ax * 1.12f, ay * 1.12f, zOuter,
                    bx * 1.12f, by * 1.12f, zOuter,
                    bx * 1.44f, by * 1.44f, zOuter,
                    ax * 1.44f, ay * 1.44f, zOuter,
                    pr, pg, pb, 0.28f,
                    pr, pg, pb, 0.0f,
                    overlay,
                )
            }
        }
        poseStack.popPose()
    }

    private fun renderRiftEdgesAndCrystals(
        poseStack: PoseStack,
        vc: VertexConsumer,
        facingYawDeg: Float,
        riftBob: Double,
        riftPulse: Float,
        primaryRgb: Int,
        secondaryRgb: Int,
        timeSec: Double,
    ) {
        val contour = buildRiftContour(timeSec, riftPulse)
        val n = contour.size
        poseStack.pushPose()
        poseStack.translate(0.0, 2.45 + riftBob, 0.0)
        poseStack.mulPose(Axis.YP.rotationDegrees(facingYawDeg))
        val m = poseStack.last().pose()

        for (i in 0 until n) {
            val (ax, ay) = contour[i]
            val (bx, by) = contour[(i + 1) % n]
            val col = if (i % 2 == 0) primaryRgb else secondaryRgb
            val zEdge = if (i % 2 == 0) 0.050f else -0.050f
            GenesisWorldVfxRenderer.drawBeamSegment3D(
                m, vc,
                ax * 1.01f, ay * 1.01f, zEdge,
                bx * 1.01f, by * 1.01f, zEdge,
                0.024f, col, 0.90f,
                rollRad = (PI / 4.0).toFloat(),
            )
        }
        poseStack.popPose()
    }

    // === Hologram Sampling & Mesh ===

    private fun sampleHoloGrid(
        bp: RealmBlueprint,
        targetRadius: Int,
        grid: Int,
        yBase: Float,
        riseScale: Float,
    ): HoloGridData {
        val safeR = targetRadius.coerceIn(0, 8)
        val minBlock = -safeR * 16.0
        val totalBlocks = (2 * safeR + 1) * 16.0

        val heights = Array(grid + 1) { FloatArray(grid + 1) }
        val rawHeights = Array(grid + 1) { FloatArray(grid + 1) }
        val surfaceRgbs = Array(grid + 1) { IntArray(grid + 1) }
        val foliageRgbs = Array(grid + 1) { IntArray(grid + 1) }
        val vegPresets = Array(grid + 1) { Array(grid + 1) { BiomeVegetationPreset.NONE } }

        val resolvedColors = bp.biomes.map { BiomeSpiritClientVisuals.resolveColors(it.spirit) }
        val resolvedVeg = bp.biomes.map { it.spirit.effectiveVegetationPreset() }
        val heightMap = bp.heightMap!!

        for (gz in 0..grid) {
            val wz = minBlock + (gz.toDouble() / grid) * totalBlocks
            for (gx in 0..grid) {
                val wx = minBlock + (gx.toDouble() / grid) * totalBlocks
                val rawY = heightMap.sampleForChannel(wx, wz, NoiseChannel.HEIGHT)
                rawHeights[gz][gx] = rawY.toFloat()
                val normY = ((rawY - 32.0) / 140.0).coerceIn(-0.18, 0.78).toFloat()
                heights[gz][gx] = yBase + (normY + 0.18f) * 0.68f * riseScale

                val bIdx = bp.sampleBiomeIndexAt(wx, wz)
                if (bIdx in resolvedColors.indices) {
                    val col = resolvedColors[bIdx]
                    surfaceRgbs[gz][gx] = col.surfaceRgb
                    foliageRgbs[gz][gx] = col.foliageRgb
                    vegPresets[gz][gx] = resolvedVeg[bIdx]
                } else {
                    surfaceRgbs[gz][gx] = when {
                        rawY > bp.seaLevel + 42 -> 0x928CA8
                        rawY < bp.seaLevel -> 0x46415A
                        else -> 0x6E6884
                    }
                    foliageRgbs[gz][gx] = 0x7A7494
                    vegPresets[gz][gx] = BiomeVegetationPreset.NONE
                }
            }
        }

        return HoloGridData(
            grid = grid,
            heights = heights,
            rawHeights = rawHeights,
            surfaceRgbs = surfaceRgbs,
            foliageRgbs = foliageRgbs,
            vegPresets = vegPresets,
            isDry = bp.seaLevel <= -64,
            seaLevel = bp.seaLevel,
        )
    }

    private fun renderBiomeShadedMesh(
        pose: PoseStack.Pose,
        vc: VertexConsumer,
        data: HoloGridData,
        halfSpan: Float,
        progress: Float,
        overlay: Int,
    ) {
        val m = pose.pose()
        val n = pose.normal()
        val grid = data.grid
        val hs = data.heights
        val alpha = 0.76f + progress * 0.20f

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

                val avgRawY = (data.rawHeights[gz][gx] + data.rawHeights[gz][gx + 1] +
                    data.rawHeights[gz + 1][gx + 1] + data.rawHeights[gz + 1][gx]) * 0.25f
                var baseCol = data.surfaceRgbs[gz][gx]
                if (!data.isDry && avgRawY < data.seaLevel) {
                    baseCol = lerpRgb(baseCol, 0x1A263C, 0.35f)
                } else if (avgRawY > data.seaLevel + 48f) {
                    baseCol = lerpRgb(baseCol, 0xF0F5FF, 0.28f)
                }

                val slope = ((h10 - h00) + (h01 - h00)) * 3.8f
                val shade = (0.88f + slope).coerceIn(0.62f, 1.15f)
                val (br, bg, bb) = unpackRgb(baseCol)
                emitTranslucentQuad(
                    vc, m, n,
                    x0, h00, z0,
                    x0, h01, z1,
                    x1, h11, z1,
                    x1, h10, z0,
                    (br * shade).coerceIn(0f, 1f),
                    (bg * shade).coerceIn(0f, 1f),
                    (bb * shade).coerceIn(0f, 1f),
                    alpha, overlay,
                )
            }
        }
    }

    private fun renderVegetationPips(
        pose: PoseStack.Pose,
        vc: VertexConsumer,
        data: HoloGridData,
        halfSpan: Float,
        overlay: Int,
    ) {
        val m = pose.pose()
        val n = pose.normal()
        val grid = data.grid
        for (gz in 1 until grid step 2) {
            val cz = -halfSpan + ((gz + 0.5f) / grid) * halfSpan * 2f
            for (gx in 1 until grid step 2) {
                val veg = data.vegPresets[gz][gx]
                if (veg == BiomeVegetationPreset.NONE) continue
                val rawY = data.rawHeights[gz][gx]
                if (!data.isDry && rawY < data.seaLevel + 0.5f) continue
                val hash = (gx * 73856093 xor gz * 19349663) and 0xFF
                if (hash > 140) continue

                val cx = -halfSpan + ((gx + 0.5f) / grid) * halfSpan * 2f
                val cy = data.heights[gz][gx] + 0.008f
                val col = when (veg) {
                    BiomeVegetationPreset.CHERRY_GROVE -> 0xFFAAD4
                    BiomeVegetationPreset.MUSHROOM_ISLAND -> 0xE24444
                    BiomeVegetationPreset.AMETHYST_CRYSTALS -> 0xC688FF
                    BiomeVegetationPreset.CRIMSON_FUNGUS -> 0xB82838
                    BiomeVegetationPreset.WARPED_FUNGUS -> 0x1FB8A8
                    BiomeVegetationPreset.DESERT_CACTUS -> 0x4EA24F
                    else -> data.foliageRgbs[gz][gx]
                }
                val (r, g, b) = unpackRgb(col)
                val pw = 0.020f
                val ph = when (veg) {
                    BiomeVegetationPreset.SPRUCE_TAIGA, BiomeVegetationPreset.JUNGLE, BiomeVegetationPreset.BAMBOO -> 0.056f
                    BiomeVegetationPreset.FLOWER_MEADOW -> 0.022f
                    else -> 0.038f
                }
                emitTranslucentQuad(vc, m, n, cx - pw, cy, cz + pw, cx + pw, cy, cz + pw, cx + pw, cy + ph, cz + pw, cx - pw, cy + ph, cz + pw, r, g, b, 0.85f, overlay)
                emitTranslucentQuad(vc, m, n, cx + pw, cy, cz - pw, cx - pw, cy, cz - pw, cx - pw, cy + ph, cz - pw, cx + pw, cy + ph, cz - pw, r, g, b, 0.85f, overlay)
                emitTranslucentQuad(vc, m, n, cx - pw, cy + ph, cz - pw, cx - pw, cy + ph, cz + pw, cx + pw, cy + ph, cz + pw, cx + pw, cy + ph, cz - pw, r, g, b, 0.92f, overlay)
            }
        }
    }

    private fun facingToYawDeg(facing: Direction): Float = when (facing) {
        Direction.NORTH -> 0f
        Direction.EAST -> -90f
        Direction.SOUTH -> 180f
        Direction.WEST -> 90f
        else -> 0f
    }

    private fun emitAuraRibbonQuad(
        vc: VertexConsumer,
        m: Matrix4f,
        n: Matrix3f,
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        x2: Float, y2: Float, z2: Float,
        x3: Float, y3: Float, z3: Float,
        rIn: Float, gIn: Float, bIn: Float, aIn: Float,
        rOut: Float, gOut: Float, bOut: Float, aOut: Float,
        overlay: Int,
    ) {
        val light = LightTexture.FULL_BRIGHT
        vc.vertex(m, x0, y0, z0).color(rIn, gIn, bIn, aIn).uv(0f, 0f).overlayCoords(overlay).uv2(light).normal(n, 0f, 0f, 1f).endVertex()
        vc.vertex(m, x1, y1, z1).color(rIn, gIn, bIn, aIn).uv(1f, 0f).overlayCoords(overlay).uv2(light).normal(n, 0f, 0f, 1f).endVertex()
        vc.vertex(m, x2, y2, z2).color(rOut, gOut, bOut, aOut).uv(1f, 1f).overlayCoords(overlay).uv2(light).normal(n, 0f, 0f, 1f).endVertex()
        vc.vertex(m, x3, y3, z3).color(rOut, gOut, bOut, aOut).uv(0f, 1f).overlayCoords(overlay).uv2(light).normal(n, 0f, 0f, 1f).endVertex()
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
            val id = Minecraft.getInstance().textureManager.register("${Miehex_revolution.MODID}_astrolabe_white", tex)
            whiteTexId = id
            return id
        }

        fun register() {
            BlockEntityRendererRegistry.register(
                Miehex_revolutionBlockEntities.REALM_ASTROLABE_BE.get(),
                ::RealmAstrolabeBlockEntityRenderer,
            )
        }
    }
}
