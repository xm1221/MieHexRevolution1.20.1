package cn.xm1221.MieHexRevolution.block.keystone.client

import cn.xm1221.MieHexRevolution.Miehex_revolution
import cn.xm1221.MieHexRevolution.block.keystone.KeystonePhase
import cn.xm1221.MieHexRevolution.block.keystone.RealmKeystoneBlock
import cn.xm1221.MieHexRevolution.block.keystone.RealmKeystoneBlockEntity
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
import kotlin.math.max
import kotlin.math.sin

/**
 * Multi-pass 3D holographic diorama & fixed-facing organic spatial rift renderer for
 * [RealmKeystoneBlockEntity], adhering strictly to Z-fighting prevention rules:
 *
 * - Pass 1 (`RenderType.endPortal()`): organic jagged 12-vertex spatial tear core when open.
 * - Pass 2 (`RenderType.entityTranslucentEmissive(whiteTex, false)`): depth-write-disabled
 *   biome-colored 3D terrain diorama + sea plane + miniature vegetation pips, OR feathered rift tear veil.
 * - Pass 3 (`RenderType.lightning()`): jagged spatial fracture lightning arcs, floating rim crystal
 *   clusters, biome spirit orbiters, chunk boundary grid, contour lines, and astrolabe gimbals.
 */
@Suppress("UNUSED_PARAMETER")
class RealmKeystoneBlockEntityRenderer(ctx: BlockEntityRendererProvider.Context) :
    BlockEntityRenderer<RealmKeystoneBlockEntity> {

    private class HoloGridData(
        val grid: Int,
        val heights: Array<FloatArray>,
        val rawHeights: Array<FloatArray>,
        val surfaceRgbs: Array<IntArray>,
        val waterRgbs: Array<IntArray>,
        val vegPresets: Array<Array<BiomeVegetationPreset>>,
        val foliageRgbs: Array<IntArray>,
        val isDry: Boolean,
        val seaLevel: Int,
    )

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
        val primaryRgb = if (be.isReturnGate) 0x5CEEFF else be.primaryAccentRgb()
        val secondaryRgb = if (be.isReturnGate) 0xE6F8FF else be.secondaryAccentRgb()
        val req = be.currentRequirement()
        val progress = be.overallProgress(req)
        val isOpen = be.hasOpenGate

        val bp = be.blueprint
        val heightMap = bp.heightMap
        val sideChunks = (2 * be.targetRadius + 1).coerceAtLeast(1)
        val holoBob = sin(timeSec * 2.1) * 0.06
        val holoRotDeg = ((timeSec * 15.0) % 360.0).toFloat()

        poseStack.pushPose()
        poseStack.translate(0.5, 0.0, 0.5)

        val grid = 18
        val halfSpan = 0.72f
        val yBase = -0.18f
        val riseScale = (0.34f + progress * 0.66f).coerceIn(0.34f, 1.0f)

        val holoData: HoloGridData? = if (!isOpen && !bp.isVoid && heightMap != null) {
            sampleHoloGrid(bp, be.targetRadius, grid, yBase, riseScale)
        } else {
            null
        }

        val miniGrid = 10
        val miniHalfSpan = 0.165f
        val miniYBase = -0.04f
        val miniRiseScale = 0.28f
        val miniBaseBottom = miniYBase - 0.032f
        val miniBob = sin(timeSec * 1.9) * 0.015
        val miniRotDeg = ((timeSec * 22.0) % 360.0).toFloat()
        val miniData: HoloGridData? = if (!be.isReturnGate && !bp.isVoid && heightMap != null) {
            sampleHoloGrid(bp, be.targetRadius, miniGrid, miniYBase, miniRiseScale)
        } else {
            null
        }

        val facingYawDeg = facingToYawDeg(
            if (be.blockState.hasProperty(RealmKeystoneBlock.FACING)) {
                be.blockState.getValue(RealmKeystoneBlock.FACING)
            } else {
                Direction.NORTH
            },
        )
        val riftBob = sin(timeSec * 1.6) * 0.045
        val riftPulse = (1.0 + sin(timeSec * 2.1) * 0.025).toFloat()

        // === Pass 1: Fixed-facing organic torn spatial rift End Portal core ===
        if (isOpen) {
            renderRiftPortalCore(poseStack, bufferSource, facingYawDeg, riftBob, riftPulse, timeSec)
        }

        // === Pass 2: Depth-write-OFF translucent interior miniature world + overhead hologram / rift aura ===
        val solidVc = bufferSource.getBuffer(RenderType.entityTranslucentEmissive(getWhiteTexture(), false))
        renderInteriorMiniWorldTranslucent(
            be, bp, poseStack, solidVc, miniData, miniHalfSpan, miniBaseBottom,
            miniBob, miniRotDeg, primaryRgb, packedOverlay,
        )
        if (isOpen) {
            renderRiftFeatheredAura(
                poseStack, solidVc, facingYawDeg, riftBob, riftPulse, timeSec,
                primaryRgb, secondaryRgb, packedOverlay,
            )
        } else if (holoData != null) {
            poseStack.pushPose()
            poseStack.translate(0.0, 1.68 + holoBob, 0.0)
            poseStack.mulPose(Axis.YP.rotationDegrees(holoRotDeg))
            val pose = poseStack.last()
            renderBiomeShadedHologramMesh(
                pose, solidVc, holoData, halfSpan, progress, packedOverlay,
            )
            if (!holoData.isDry) {
                val seaNorm = ((holoData.seaLevel - 32.0) / 140.0).coerceIn(-0.18, 0.78).toFloat()
                val seaY = yBase + (seaNorm + 0.18f) * 0.68f * riseScale + 0.002f
                val waterRgb = bp.biomes.firstOrNull()?.spirit?.let {
                    BiomeSpiritClientVisuals.resolveColors(it).waterRgb
                } ?: 0x3D8CFF
                val (wr, wg, wb) = unpackRgb(waterRgb)
                val m = pose.pose()
                val n = pose.normal()
                emitTranslucentQuad(
                    solidVc, m, n,
                    -halfSpan, seaY, -halfSpan,
                    halfSpan, seaY, -halfSpan,
                    halfSpan, seaY, halfSpan,
                    -halfSpan, seaY, halfSpan,
                    wr, wg, wb, 0.44f, packedOverlay,
                )
            }
            renderHologramVegetationPips(pose, solidVc, holoData, halfSpan, packedOverlay)
            poseStack.popPose()
        }

        // === Pass 3: Additive interior accents, fractures, rim crystals, pylons, rune rings, astrolabe ===
        val vc = bufferSource.getBuffer(RenderType.lightning())
        renderInteriorMiniWorldAccent(
            be, poseStack, vc, miniData, miniHalfSpan, miniBaseBottom,
            miniBob, miniRotDeg, primaryRgb, secondaryRgb, timeSec,
        )

        // Base rune circle at pedestal crown (single ring when open, dual counter-rotating while configuring)
        poseStack.pushPose()
        poseStack.translate(0.0, 1.04, 0.0)
        poseStack.mulPose(Axis.YP.rotationDegrees(((timeSec * if (isOpen) 10.0 else 18.0) % 360.0).toFloat()))
        GenesisWorldVfxRenderer.drawHexArcRing(
            poseStack.last().pose(), vc,
            radius = if (isOpen) 0.96f else 1.06f,
            halfWidth = if (isOpen) 0.028f else 0.040f,
            colorA = primaryRgb,
            colorB = secondaryRgb,
            alpha = if (isOpen) 0.42f else 0.65f,
        )
        poseStack.popPose()

        if (!isOpen) {
            poseStack.pushPose()
            poseStack.translate(0.0, 1.10, 0.0)
            poseStack.mulPose(Axis.YP.rotationDegrees(((-timeSec * 28.0) % 360.0).toFloat()))
            GenesisWorldVfxRenderer.drawHexArcRing(poseStack.last().pose(), vc, 0.78f, 0.032f, secondaryRgb, 0xFFFFFF, 0.54f)
            poseStack.popPose()

            // 6 hovering rune pylons during configuration/incubation
            val coreY = 1.68f
            val baseM = poseStack.last().pose()
            for (i in 0 until 6) {
                val ang = timeSec * 0.42 + i * (PI / 3.0)
                val px = (cos(ang) * 1.12).toFloat()
                val pz = (sin(ang) * 1.12).toFloat()
                val py = (1.16 + sin(timeSec * 2.1 + i * 1.1) * 0.12).toFloat()
                GenesisWorldVfxRenderer.drawPrismShard(baseM, vc, px, py, pz, 0.064f, 0.18f, if (i % 2 == 0) primaryRgb else secondaryRgb, 0.84f)
                if (be.phase != KeystonePhase.CONFIGURING || progress > 0.15f) {
                    val threadAlpha = (0.24f + progress * 0.38f).coerceAtMost(0.68f)
                    GenesisWorldVfxRenderer.drawBeamSegment3D(baseM, vc, px, py, pz, 0f, coreY, 0f, 0.013f, primaryRgb, threadAlpha)
                }
            }

            // Orbiting biome spirit crystals
            val biomes = bp.biomes
            if (biomes.isNotEmpty()) {
                val orbCount = biomes.size.coerceAtMost(10)
                for (i in 0 until orbCount) {
                    val c = BiomeSpiritClientVisuals.resolveColors(biomes[i].spirit)
                    val ang = -timeSec * 1.1 + i * (2.0 * PI / orbCount)
                    val ox = (cos(ang) * 0.96).toFloat()
                    val oz = (sin(ang) * 0.96).toFloat()
                    val oy = (coreY + sin(timeSec * 2.5 + i * 0.9) * 0.24).toFloat()
                    GenesisWorldVfxRenderer.drawPrismShard(baseM, vc, ox, oy, oz, 0.085f, 0.125f, c.surfaceRgb, 0.92f)
                    GenesisWorldVfxRenderer.drawPrismShard(baseM, vc, ox, oy + 0.04f, oz, 0.052f, 0.088f, c.skyRgb, 0.85f, rotYRad = (PI / 4.0).toFloat())
                }
            }

            renderHologramWireframeAndAstrolabe(
                be, poseStack, vc, holoData, halfSpan, yBase, sideChunks,
                primaryRgb, secondaryRgb, progress, holoBob, holoRotDeg, timeSec,
            )
        } else {
            renderRiftFractureAndCrystals(
                be, poseStack, vc, facingYawDeg, riftBob, riftPulse,
                primaryRgb, secondaryRgb, progress, timeSec,
            )
        }

        poseStack.popPose()
    }

    // === Organic Spatial Rift Geometry ===

    private fun buildRiftContour(timeSec: Double, pulse: Float): Array<Pair<Float, Float>> {
        // 12-vertex asymmetrical organic spatial tear (tapered top/bottom tips, jagged waist)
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
            (bx * pulse * breath) to (by * pulse)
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
        poseStack.translate(0.0, 2.28 + riftBob, 0.0)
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
        // Emit pairs of triangles as convex quads fanning from center (0, 0)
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
        poseStack.translate(0.0, 2.28 + riftBob, 0.0)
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
                // Inner bright torn rim (0.97x -> 1.18x)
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
                // Outer soft dimensional veil (1.12x -> 1.44x)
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

    private fun renderRiftFractureAndCrystals(
        be: RealmKeystoneBlockEntity,
        poseStack: PoseStack,
        vc: VertexConsumer,
        facingYawDeg: Float,
        riftBob: Double,
        riftPulse: Float,
        primaryRgb: Int,
        secondaryRgb: Int,
        progress: Float,
        timeSec: Double,
    ) {
        val contour = buildRiftContour(timeSec, riftPulse)
        val n = contour.size

        poseStack.pushPose()
        poseStack.translate(0.0, 2.28 + riftBob, 0.0)
        poseStack.mulPose(Axis.YP.rotationDegrees(facingYawDeg))
        val m = poseStack.last().pose()

        // Irregular jagged spatial tear edges + outward micro-fracture forks
        for (i in 0 until n) {
            val (ax, ay) = contour[i]
            val (bx, by) = contour[(i + 1) % n]
            val col = if (i % 2 == 0) primaryRgb else secondaryRgb
            val zEdge = if (i % 2 == 0) 0.050f else -0.050f
            GenesisWorldVfxRenderer.drawBeamSegment3D(
                m, vc,
                ax * 1.01f, ay * 1.01f, zEdge,
                bx * 1.01f, by * 1.01f, zEdge,
                0.022f, col, 0.90f,
                rollRad = (PI / 4.0).toFloat(),
            )
            // Occasional jagged outward spatial crack spur
            if (i % 2 == 1) {
                val spurScale = 1.24f + 0.08f * sin(timeSec * 3.1 + i).toFloat()
                val zSpur = if (i % 4 == 1) 0.066f else -0.066f
                GenesisWorldVfxRenderer.drawBeamSegment3D(
                    m, vc,
                    ax * 1.04f, ay * 1.04f, zSpur,
                    ax * spurScale, ay * spurScale, zSpur * 1.35f,
                    0.015f, 0xFFFFFF, 0.65f,
                    rollRad = (PI / 4.0).toFloat(),
                )
            }
        }

        // Hovering rim amethyst crystal clusters framing the spatial tear (outside core Z)
        val crystalClusters = arrayOf(
            Triple(-0.84f, 0.52f, 0.11f),
            Triple(0.82f, 0.58f, -0.10f),
            Triple(-0.92f, -0.12f, -0.12f),
            Triple(0.94f, -0.22f, 0.12f),
            Triple(-0.58f, -0.82f, 0.09f),
            Triple(0.56f, -0.78f, -0.09f),
            Triple(-0.34f, 1.06f, -0.08f),
            Triple(0.36f, 1.02f, 0.09f),
        )
        for ((idx, cluster) in crystalClusters.withIndex()) {
            val (cx, cy, cz) = cluster
            val bob = sin(timeSec * 2.2 + idx * 1.15).toFloat() * 0.045f
            val col = if (idx % 2 == 0) primaryRgb else secondaryRgb
            val scale = if (idx % 3 == 0) 1.18f else 0.92f
            GenesisWorldVfxRenderer.drawPrismShard(
                m, vc,
                cx * riftPulse, cy * riftPulse + bob, cz,
                0.052f * scale, 0.135f * scale,
                col, 0.90f,
                rotYRad = (idx * 0.65f + (timeSec * 0.4).toFloat()),
            )
            // Small companion inner glint shard rotated by 45° to avoid coplanar overlap
            GenesisWorldVfxRenderer.drawPrismShard(
                m, vc,
                cx * riftPulse, cy * riftPulse + bob + 0.025f, cz + (if (cz >= 0f) 0.03f else -0.03f),
                0.028f * scale, 0.075f * scale,
                0xFFFFFF, 0.78f,
                rotYRad = (idx * 0.65f + (PI / 4.0).toFloat()),
            )
        }
        poseStack.popPose()

        // Outer concentric fracture halo when expanding (targetRadius > builtRadius)
        if (!be.isReturnGate && be.targetRadius > be.builtRadius) {
            val speed = when (be.phase) {
                KeystonePhase.READY -> 82.0
                KeystonePhase.INCUBATING -> 50.0
                else -> 22.0
            }
            poseStack.pushPose()
            poseStack.translate(0.0, 2.28 + riftBob, 0.0)
            poseStack.mulPose(Axis.ZP.rotationDegrees(18f))
            poseStack.mulPose(Axis.YP.rotationDegrees(((timeSec * speed) % 360.0).toFloat()))
            val ringCol = if (be.phase == KeystonePhase.READY) 0xFFE27A else 0x72F0FF
            GenesisWorldVfxRenderer.drawHexArcRing(poseStack.last().pose(), vc, 1.56f, 0.048f, ringCol, primaryRgb, 0.48f + progress * 0.36f)
            poseStack.popPose()
        }
    }

    // === Upgraded Biome-Colored 3D Hologram Diorama ===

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
        val waterRgbs = Array(grid + 1) { IntArray(grid + 1) }
        val vegPresets = Array(grid + 1) { Array(grid + 1) { BiomeVegetationPreset.NONE } }
        val foliageRgbs = Array(grid + 1) { IntArray(grid + 1) }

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
                    waterRgbs[gz][gx] = col.waterRgb
                    foliageRgbs[gz][gx] = col.foliageRgb
                    vegPresets[gz][gx] = resolvedVeg[bIdx]
                } else {
                    // Default unsealed biome is minecraft:the_void -> shaded void-slate palette
                    surfaceRgbs[gz][gx] = when {
                        rawY > bp.seaLevel + 42 -> 0x928CA8
                        rawY < bp.seaLevel -> 0x46415A
                        else -> 0x6E6884
                    }
                    waterRgbs[gz][gx] = 0x3D5EB2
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
            waterRgbs = waterRgbs,
            vegPresets = vegPresets,
            foliageRgbs = foliageRgbs,
            isDry = bp.seaLevel <= -64,
            seaLevel = bp.seaLevel,
        )
    }

    private fun renderBiomeShadedHologramMesh(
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
        val alpha = 0.74f + progress * 0.22f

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
                val r = (br * shade).coerceIn(0f, 1f)
                val g = (bg * shade).coerceIn(0f, 1f)
                val b = (bb * shade).coerceIn(0f, 1f)
                emitTranslucentQuad(vc, m, n, x0, h00, z0, x0, h01, z1, x1, h11, z1, x1, h10, z0, r, g, b, alpha, overlay)
            }
        }
    }

    private fun renderHologramVegetationPips(
        pose: PoseStack.Pose,
        vc: VertexConsumer,
        data: HoloGridData,
        halfSpan: Float,
        overlay: Int,
        pipScale: Float = 1.0f,
        yOffset: Float = 0.008f,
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
                val cy = data.heights[gz][gx] + yOffset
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
                val pw = 0.018f * pipScale
                val ph = when (veg) {
                    BiomeVegetationPreset.SPRUCE_TAIGA, BiomeVegetationPreset.JUNGLE, BiomeVegetationPreset.BAMBOO -> 0.052f
                    BiomeVegetationPreset.FLOWER_MEADOW -> 0.020f
                    else -> 0.036f
                } * pipScale
                // Tiny floating translucent canopy / feature prism (above terrain mesh -> no Z-fighting)
                emitTranslucentQuad(vc, m, n, cx - pw, cy, cz + pw, cx + pw, cy, cz + pw, cx + pw, cy + ph, cz + pw, cx - pw, cy + ph, cz + pw, r, g, b, 0.85f, overlay)
                emitTranslucentQuad(vc, m, n, cx + pw, cy, cz - pw, cx - pw, cy, cz - pw, cx - pw, cy + ph, cz - pw, cx + pw, cy + ph, cz - pw, r, g, b, 0.85f, overlay)
                emitTranslucentQuad(vc, m, n, cx - pw, cy + ph, cz - pw, cx - pw, cy + ph, cz + pw, cx + pw, cy + ph, cz + pw, cx + pw, cy + ph, cz - pw, r, g, b, 0.92f, overlay)
            }
        }
    }

    private fun renderHologramWireframeAndAstrolabe(
        be: RealmKeystoneBlockEntity,
        poseStack: PoseStack,
        vc: VertexConsumer,
        data: HoloGridData?,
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
        poseStack.translate(0.0, 1.68 + holoBob, 0.0)
        poseStack.mulPose(Axis.YP.rotationDegrees(holoRotDeg))
        val m = poseStack.last().pose()

        // Crisp finite chunk boundary grid underneath the hologram (offset X/Z bars in Y)
        for (i in 0..sideChunks) {
            val t = -halfSpan + (i.toFloat() / sideChunks) * (halfSpan * 2f)
            val isEdge = i == 0 || i == sideChunks
            val col = if (isEdge) 0xFFE27A else secondaryRgb
            val alpha = if (isEdge) 0.78f else 0.50f
            GenesisWorldVfxRenderer.drawBeamSegment3D(m, vc, t, yBase - 0.002f, -halfSpan, t, yBase - 0.002f, halfSpan, 0.008f, col, alpha)
            GenesisWorldVfxRenderer.drawBeamSegment3D(m, vc, -halfSpan, yBase + 0.002f, t, halfSpan, yBase + 0.002f, t, 0.008f, col, alpha)
        }

        // Highlight already-built inner ring perimeter when expanding
        if (be.builtRadius in 0 until be.targetRadius) {
            val bStart = -halfSpan + ((be.targetRadius - be.builtRadius).toFloat() / sideChunks) * (halfSpan * 2f)
            val bEnd = -halfSpan + ((be.targetRadius + be.builtRadius + 1).toFloat() / sideChunks) * (halfSpan * 2f)
            val builtY = yBase + 0.006f
            GenesisWorldVfxRenderer.drawBeamSegment3D(m, vc, bStart, builtY, bStart, bEnd, builtY, bStart, 0.011f, 0x56E8FF, 0.88f)
            GenesisWorldVfxRenderer.drawBeamSegment3D(m, vc, bStart, builtY, bEnd, bEnd, builtY, bEnd, 0.011f, 0x56E8FF, 0.88f)
            GenesisWorldVfxRenderer.drawBeamSegment3D(m, vc, bStart, builtY + 0.003f, bStart, bStart, builtY + 0.003f, bEnd, 0.011f, 0x56E8FF, 0.88f)
            GenesisWorldVfxRenderer.drawBeamSegment3D(m, vc, bEnd, builtY + 0.003f, bStart, bEnd, builtY + 0.003f, bEnd, 0.011f, 0x56E8FF, 0.88f)
        }

        if (data != null) {
            val grid = data.grid
            val hs = data.heights
            val epsX = 0.014f
            val epsZ = 0.018f
            for (gz in 0..grid step 3) {
                val z = -halfSpan + (gz.toFloat() / grid) * halfSpan * 2f
                for (gx in 0 until grid) {
                    val x0 = -halfSpan + (gx.toFloat() / grid) * halfSpan * 2f
                    val x1 = -halfSpan + ((gx + 1).toFloat() / grid) * halfSpan * 2f
                    GenesisWorldVfxRenderer.drawBeamSegment3D(
                        m, vc,
                        x0, hs[gz][gx] + epsX, z,
                        x1, hs[gz][gx + 1] + epsX, z,
                        0.005f, 0xD8F8FF, 0.34f,
                    )
                }
            }
            for (gx in 0..grid step 3) {
                val x = -halfSpan + (gx.toFloat() / grid) * halfSpan * 2f
                for (gz in 0 until grid) {
                    val z0 = -halfSpan + (gz.toFloat() / grid) * halfSpan * 2f
                    val z1 = -halfSpan + ((gz + 1).toFloat() / grid) * halfSpan * 2f
                    GenesisWorldVfxRenderer.drawBeamSegment3D(
                        m, vc,
                        x, hs[gz][gx] + epsZ, z0,
                        x, hs[gz + 1][gx] + epsZ, z1,
                        0.005f, 0xD8F8FF, 0.34f,
                    )
                }
            }
        } else {
            // Void blueprint shimmering core crystal
            GenesisWorldVfxRenderer.drawPrismShard(m, vc, 0f, 0.16f, 0f, 0.25f, 0.42f, primaryRgb, 0.85f)
            GenesisWorldVfxRenderer.drawPrismShard(m, vc, 0f, 0.16f, 0f, 0.16f, 0.28f, 0xFFFFFF, 0.78f, rotYRad = (PI / 4.0).toFloat())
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
                val r = 0.90f + ring * 0.16f
                GenesisWorldVfxRenderer.drawHexArcRing(
                    poseStack.last().pose(), vc, r, 0.030f,
                    if (be.phase == KeystonePhase.READY) 0xFFE680 else primaryRgb,
                    secondaryRgb,
                    0.78f,
                )
                poseStack.popPose()
            }
        }
    }

    private fun renderInteriorMiniWorldTranslucent(
        be: RealmKeystoneBlockEntity,
        bp: RealmBlueprint,
        poseStack: PoseStack,
        vc: VertexConsumer,
        miniData: HoloGridData?,
        halfSpan: Float,
        baseBottom: Float,
        bob: Double,
        rotDeg: Float,
        primaryRgb: Int,
        overlay: Int,
    ) {
        poseStack.pushPose()
        poseStack.translate(0.0, 0.52 + bob, 0.0)
        poseStack.mulPose(Axis.YP.rotationDegrees(rotDeg))
        val pose = poseStack.last()
        val m = pose.pose()
        val n = pose.normal()

        if (miniData != null && !be.isReturnGate) {
            val grid = miniData.grid
            val hs = miniData.heights
            val (sr, sg, sb) = unpackRgb(0x3B3452)
            // Perimeter rock skirt + flat base underside inside the hollow pedestal chamber
            for (i in 0 until grid) {
                val c0 = -halfSpan + (i.toFloat() / grid) * halfSpan * 2f
                val c1 = -halfSpan + ((i + 1).toFloat() / grid) * halfSpan * 2f
                emitTranslucentQuad(vc, m, n, c0, baseBottom, -halfSpan, c1, baseBottom, -halfSpan, c1, hs[0][i + 1], -halfSpan, c0, hs[0][i], -halfSpan, sr * 0.85f, sg * 0.85f, sb * 0.85f, 0.92f, overlay)
                emitTranslucentQuad(vc, m, n, c1, baseBottom, halfSpan, c0, baseBottom, halfSpan, c0, hs[grid][i], halfSpan, c1, hs[grid][i + 1], halfSpan, sr, sg, sb, 0.92f, overlay)
                emitTranslucentQuad(vc, m, n, -halfSpan, baseBottom, c1, -halfSpan, baseBottom, c0, -halfSpan, hs[i][0], c0, -halfSpan, hs[i + 1][0], c1, sr * 0.9f, sg * 0.9f, sb * 0.9f, 0.92f, overlay)
                emitTranslucentQuad(vc, m, n, halfSpan, baseBottom, c0, halfSpan, baseBottom, c1, halfSpan, hs[i + 1][grid], c1, halfSpan, hs[i][grid], c0, sr * 0.9f, sg * 0.9f, sb * 0.9f, 0.92f, overlay)
            }
            emitTranslucentQuad(
                vc, m, n,
                -halfSpan, baseBottom, -halfSpan,
                halfSpan, baseBottom, -halfSpan,
                halfSpan, baseBottom, halfSpan,
                -halfSpan, baseBottom, halfSpan,
                sr * 0.7f, sg * 0.7f, sb * 0.7f, 0.94f, overlay,
            )

            renderBiomeShadedHologramMesh(pose, vc, miniData, halfSpan, 1.0f, overlay)
            if (!miniData.isDry) {
                val seaNorm = ((miniData.seaLevel - 32.0) / 140.0).coerceIn(-0.18, 0.78).toFloat()
                val seaY = -0.04f + (seaNorm + 0.18f) * 0.68f * 0.28f + 0.002f
                val waterRgb = bp.biomes.firstOrNull()?.spirit?.let {
                    BiomeSpiritClientVisuals.resolveColors(it).waterRgb
                } ?: 0x3D5EB2
                val (wr, wg, wb) = unpackRgb(waterRgb)
                emitTranslucentQuad(
                    vc, m, n,
                    -halfSpan, seaY, -halfSpan,
                    halfSpan, seaY, -halfSpan,
                    halfSpan, seaY, halfSpan,
                    -halfSpan, seaY, halfSpan,
                    wr, wg, wb, 0.50f, overlay,
                )
            }
            renderHologramVegetationPips(pose, vc, miniData, halfSpan, overlay, pipScale = 0.40f, yOffset = 0.004f)
        } else {
            // Void / Return Gate miniature floating plinth slab inside the chamber
            val slabHalf = 0.115f
            val yBot = -0.046f
            val yTop = -0.022f
            val tint = if (be.isReturnGate) 0x264B63 else lerpRgb(0x28213D, primaryRgb, 0.30f)
            val (r, g, b) = unpackRgb(tint)
            emitTranslucentQuad(vc, m, n, -slabHalf, yTop, -slabHalf, -slabHalf, yTop, slabHalf, slabHalf, yTop, slabHalf, slabHalf, yTop, -slabHalf, r * 1.15f, g * 1.15f, b * 1.15f, 0.88f, overlay)
            emitTranslucentQuad(vc, m, n, -slabHalf, yBot, -slabHalf, slabHalf, yBot, -slabHalf, slabHalf, yBot, slabHalf, -slabHalf, yBot, slabHalf, r * 0.75f, g * 0.75f, b * 0.75f, 0.88f, overlay)
            emitTranslucentQuad(vc, m, n, -slabHalf, yBot, -slabHalf, slabHalf, yBot, -slabHalf, slabHalf, yTop, -slabHalf, -slabHalf, yTop, -slabHalf, r * 0.9f, g * 0.9f, b * 0.9f, 0.86f, overlay)
            emitTranslucentQuad(vc, m, n, slabHalf, yBot, slabHalf, -slabHalf, yBot, slabHalf, -slabHalf, yTop, slabHalf, slabHalf, yTop, slabHalf, r * 0.9f, g * 0.9f, b * 0.9f, 0.86f, overlay)
            emitTranslucentQuad(vc, m, n, -slabHalf, yBot, slabHalf, -slabHalf, yBot, -slabHalf, -slabHalf, yTop, -slabHalf, -slabHalf, yTop, slabHalf, r * 0.95f, g * 0.95f, b * 0.95f, 0.86f, overlay)
            emitTranslucentQuad(vc, m, n, slabHalf, yBot, -slabHalf, slabHalf, yBot, slabHalf, slabHalf, yTop, slabHalf, slabHalf, yTop, -slabHalf, r * 0.95f, g * 0.95f, b * 0.95f, 0.86f, overlay)
        }
        poseStack.popPose()
    }

    private fun renderInteriorMiniWorldAccent(
        be: RealmKeystoneBlockEntity,
        poseStack: PoseStack,
        vc: VertexConsumer,
        miniData: HoloGridData?,
        halfSpan: Float,
        baseBottom: Float,
        bob: Double,
        rotDeg: Float,
        primaryRgb: Int,
        secondaryRgb: Int,
        timeSec: Double,
    ) {
        poseStack.pushPose()
        poseStack.translate(0.0, 0.52 + bob, 0.0)

        if (miniData != null && !be.isReturnGate) {
            poseStack.mulPose(Axis.YP.rotationDegrees(rotDeg))
            val m = poseStack.last().pose()
            val yX = baseBottom - 0.003f
            val yZ = baseBottom - 0.006f
            GenesisWorldVfxRenderer.drawBeamSegment3D(m, vc, -halfSpan, yX, -halfSpan, halfSpan, yX, -halfSpan, 0.005f, primaryRgb, 0.72f)
            GenesisWorldVfxRenderer.drawBeamSegment3D(m, vc, -halfSpan, yX, halfSpan, halfSpan, yX, halfSpan, 0.005f, primaryRgb, 0.72f)
            GenesisWorldVfxRenderer.drawBeamSegment3D(m, vc, -halfSpan, yZ, -halfSpan, -halfSpan, yZ, halfSpan, 0.005f, secondaryRgb, 0.72f)
            GenesisWorldVfxRenderer.drawBeamSegment3D(m, vc, halfSpan, yZ, -halfSpan, halfSpan, yZ, halfSpan, 0.005f, secondaryRgb, 0.72f)
        } else {
            poseStack.pushPose()
            poseStack.mulPose(Axis.YP.rotationDegrees(rotDeg))
            val m = poseStack.last().pose()
            GenesisWorldVfxRenderer.drawPrismShard(m, vc, 0f, 0.036f, 0f, 0.062f, 0.098f, primaryRgb, 0.88f)
            GenesisWorldVfxRenderer.drawPrismShard(
                m, vc, 0f, 0.036f, 0f, 0.038f, 0.064f,
                if (be.isReturnGate) 0xE6F8FF else 0xFFFFFF, 0.82f,
                rotYRad = (PI / 4.0).toFloat(),
            )
            for (i in 0 until 4) {
                val ang = timeSec * 1.6 + i * (PI / 2.0)
                val mx = (cos(ang) * 0.145).toFloat()
                val mz = (sin(ang) * 0.145).toFloat()
                val my = (0.035 + sin(timeSec * 2.8 + i * 1.4) * 0.025).toFloat()
                GenesisWorldVfxRenderer.drawPrismShard(m, vc, mx, my, mz, 0.016f, 0.026f, secondaryRgb, 0.80f)
            }
            poseStack.popPose()

            poseStack.pushPose()
            poseStack.translate(0.0, 0.025, 0.0)
            poseStack.mulPose(Axis.XP.rotationDegrees(24f))
            poseStack.mulPose(Axis.YP.rotationDegrees((-rotDeg * 1.4f) % 360f))
            GenesisWorldVfxRenderer.drawHexArcRing(poseStack.last().pose(), vc, 0.165f, 0.011f, primaryRgb, secondaryRgb, 0.65f)
            poseStack.popPose()
        }
        poseStack.popPose()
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
