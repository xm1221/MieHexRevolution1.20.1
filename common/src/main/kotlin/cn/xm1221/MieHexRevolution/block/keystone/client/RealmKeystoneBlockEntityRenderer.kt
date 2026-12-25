package cn.xm1221.MieHexRevolution.block.keystone.client

import cn.xm1221.MieHexRevolution.Miehex_revolution
import cn.xm1221.MieHexRevolution.block.astrolabe.RealmSanctumStructure
import cn.xm1221.MieHexRevolution.block.keystone.KeystonePhase
import cn.xm1221.MieHexRevolution.block.keystone.RealmKeystoneBlock
import cn.xm1221.MieHexRevolution.block.keystone.RealmKeystoneBlockEntity
import cn.xm1221.MieHexRevolution.client.ideawork.BiomeSpiritClientVisuals
import cn.xm1221.MieHexRevolution.client.ideawork.GenesisWorldVfxRenderer
import cn.xm1221.MieHexRevolution.client.ideawork.RealmCinematicDirector
import cn.xm1221.MieHexRevolution.client.ideawork.RealmRiftTextureCache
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
 * Unified 3D renderer for [RealmKeystoneBlockEntity] (both standalone World Keystone & formed
 * 5×5×4 Realm Sanctum multiblock):
 *
 * - **Custom Multi-Layer Parallax Spatial Rift** (zero `RenderType.endPortal()`!):
 *   1. Camera-view parallax Cosmic Nebula Core (`RealmRiftTextureCache.nebulaCoreId`, depth-write OFF, Z = ±0.022)
 *   2. Counter-rotating gravitational lensing Swirl Veil (`RealmRiftTextureCache.swirlVeilId`, depth-write OFF, Z = ±0.044)
 *   3. Feathered Event-Horizon Distortion Ribbon (depth-write OFF, Z = ±0.064)
 *   4. Spatial Fracture Tendrils & 3D Faceted Octahedron Rim Shards (`RenderType.lightning()`, Z = ±0.084+)
 * - **4-Stage Staged Opening Animation (`KeystonePhase.OPENING`)**:
 *   Energy Convergence -> Singularity Shatter -> Progressive Vertical/Horizontal Rift Tear -> Calm Stabilization
 * - **Sanctum Multiblock Grandeur**:
 *   Elevated floor celestial rings (`y = 1.045/1.055`), 4 curved Bézier corner-spire conduits with
 *   traveling pulses, 3-axis smooth 40-segment gilded celestial orrery, and enlarged hologram/rift scale.
 * - **Zero Z-Fighting** across all passes (strict depth-write OFF on translucent layers, safe offsets, no raster grids).
 */
@Suppress("UNUSED_PARAMETER")
class RealmKeystoneBlockEntityRenderer(ctx: BlockEntityRendererProvider.Context) :
    BlockEntityRenderer<RealmKeystoneBlockEntity> {

    private class CachedHoloSample(
        val grid: Int,
        val normOffsets: Array<FloatArray>,
        val rawHeights: Array<FloatArray>,
        val surfaceRgbs: Array<IntArray>,
        val waterRgbs: Array<IntArray>,
        val vegPresets: Array<Array<BiomeVegetationPreset>>,
        val foliageRgbs: Array<IntArray>,
        val isDry: Boolean,
        val seaLevel: Int,
    )

    private class HoloGridData(
        val sample: CachedHoloSample,
        val yBase: Float,
        val riseScale: Float,
    ) {
        val grid: Int get() = sample.grid
        val rawHeights: Array<FloatArray> get() = sample.rawHeights
        val surfaceRgbs: Array<IntArray> get() = sample.surfaceRgbs
        val waterRgbs: Array<IntArray> get() = sample.waterRgbs
        val vegPresets: Array<Array<BiomeVegetationPreset>> get() = sample.vegPresets
        val foliageRgbs: Array<IntArray> get() = sample.foliageRgbs
        val isDry: Boolean get() = sample.isDry
        val seaLevel: Int get() = sample.seaLevel

        fun heightAt(gz: Int, gx: Int): Float =
            yBase + sample.normOffsets[gz][gx] * riseScale
    }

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
        val isFormed = be.isStructureFormed && !be.isReturnGate
        val isOpening = be.isOpeningRift
        val isOpen = be.hasOpenGate
        val bp = be.blueprint
        val heightMap = bp.heightMap
        val sideChunks = (2 * be.targetRadius + 1).coerceAtLeast(1)

        // Smooth frame-interpolated opening progress t ∈ [0, 1]
        val openProgress = if (isOpening) {
            val lvl = be.level
            val elapsed = if (lvl != null && be.openingStartGameTime > 0L) {
                (lvl.gameTime - be.openingStartGameTime).coerceAtLeast(be.openingTicks.toLong()).toFloat() + partialTick
            } else {
                be.openingTicks.toFloat() + partialTick
            }
            (elapsed / RealmKeystoneBlockEntity.OPENING_DURATION_TICKS.toFloat()).coerceIn(0f, 1f)
        } else {
            if (isOpen) 1f else 0f
        }

        val holoY = if (isFormed) 2.10 else 1.70
        val riftCenterY = if (isFormed) 2.45 else 2.25
        val riftScale = if (isFormed) 1.16f else 1.0f
        val holoBob = sin(timeSec * 1.6) * 0.045
        val baseHoloRotDeg = ((timeSec * 11.0) % 360.0).toFloat()

        poseStack.pushPose()
        poseStack.translate(0.5, 0.0, 0.5)

        val grid = 18
        val halfSpan = if (isFormed) 0.86f else 0.72f
        val yBase = -0.18f
        val riseScale = (0.36f + progress * 0.64f).coerceIn(0.36f, 1.0f)

        // Beat 1 (0.00 -> 0.30, ~2.1s): Hologram accelerates spin, lifts into rift focal center, and folds flat into a vertical plane
        val showHologram = !isOpen && (!isOpening || openProgress < 0.30f)
        val foldU = if (isOpening) (openProgress / 0.30f).coerceIn(0f, 1f) else 0f
        val foldEase = foldU * foldU * foldU
        val holoCollapseXZ = if (isOpening) (1f - foldEase * 0.96f).coerceIn(0.03f, 1f) else 1f
        val holoCollapseY = if (isOpening) (1f + sin(foldU * PI).toFloat() * 0.36f - foldEase * 0.55f).coerceIn(0.35f, 1.4f) else 1f
        val effectiveHoloY = if (isOpening) holoY + (riftCenterY - holoY) * easeOutCubic(foldU) else holoY
        val holoRotDeg = if (isOpening) (baseHoloRotDeg + foldU * foldU * 540f) % 360f else baseHoloRotDeg
        val holoData: HoloGridData? = if (showHologram && !bp.isVoid && heightMap != null) {
            sampleHoloGrid(bp, be.targetRadius, grid, yBase, riseScale)
        } else {
            null
        }

        // Trigger one crisp damped camera micro-tremor right at Beat 2B spatial fracture (t = 0.38)
        if (isOpening && openProgress >= 0.38f && openProgress < 0.56f) {
            val tremorKey = be.blockPos.asLong() xor (be.openingStartGameTime * 31L)
            RealmCinematicDirector.triggerOpeningFractureTremorOnce(
                tremorKey,
                net.minecraft.world.phys.Vec3(be.blockPos.x + 0.5, be.blockPos.y + riftCenterY, be.blockPos.z + 0.5),
            )
        }

        // Miniature interior diorama inside the hollow pedestal chamber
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

        val facingDir = if (be.blockState.hasProperty(RealmKeystoneBlock.FACING)) {
            be.blockState.getValue(RealmKeystoneBlock.FACING)
        } else {
            Direction.NORTH
        }
        val facingYawDeg = facingToYawDeg(facingDir)
        val riftBob = sin(timeSec * 1.25) * 0.032
        val riftPulse = (1.0 + sin(timeSec * 1.5) * 0.012).toFloat()

        // Compute rift opening envelope (width & height scale during Beat 3 & Beat 4)
        val showRiftGeometry = isOpen || (isOpening && openProgress >= 0.56f)
        val (riftScaleX, riftScaleY, riftAlpha) = if (isOpen) {
            Triple(riftScale, riftScale, 1.0f)
        } else if (isOpening && openProgress >= 0.56f) {
            val tearT = ((openProgress - 0.56f) / 0.32f).coerceIn(0f, 1f)
            val easeH = easeOutCubic(tearT)
            val easeW = easeInOutQuart(tearT)
            val settle = if (openProgress > 0.88f) {
                val st = ((openProgress - 0.88f) / 0.12f).coerceIn(0f, 1f)
                1.05f - 0.05f * easeOutCubic(st)
            } else {
                0.96f + 0.09f * easeOutCubic(tearT)
            }
            Triple(
                riftScale * (0.04f + 0.96f * easeW) * settle,
                riftScale * (0.24f + 0.76f * easeH) * settle,
                (0.45f + 0.55f * easeH).coerceIn(0f, 1f),
            )
        } else {
            Triple(0f, 0f, 0f)
        }

        val riftContour = if (showRiftGeometry) {
            buildOrganicRiftContour(timeSec, riftPulse, riftScaleX, riftScaleY)
        } else {
            null
        }
        val (parallaxU, parallaxV) = if (riftContour != null) {
            computeRiftParallax(be, facingYawDeg, riftCenterY + riftBob)
        } else {
            0f to 0f
        }

        // === Pass 1: Multi-Layer Parallax Cosmic Nebula Spatial Rift (depth-write OFF, zero Z-fighting) ===
        if (riftContour != null) {
            val riftTex = RealmRiftTextureCache.getOrCreate(primaryRgb, secondaryRgb, be.isReturnGate)
            poseStack.pushPose()
            poseStack.translate(0.0, riftCenterY + riftBob, 0.0)
            poseStack.mulPose(Axis.YP.rotationDegrees(facingYawDeg))
            val pose = poseStack.last()

            // Layer 1A: Deep Nebula Core (Z = ±0.022f)
            val coreVc = bufferSource.getBuffer(RenderType.entityTranslucentEmissive(riftTex.nebulaCoreId, false))
            emitParallaxRiftCore(
                coreVc, pose, riftContour, z = 0.022f, flip = false,
                uvOffU = parallaxU * 0.16f + (timeSec * 0.015).toFloat(),
                uvOffV = parallaxV * 0.16f + (timeSec * 0.010).toFloat(),
                uvScale = 0.42f, alpha = 0.96f * riftAlpha, overlay = packedOverlay,
            )
            emitParallaxRiftCore(
                coreVc, pose, riftContour, z = -0.022f, flip = true,
                uvOffU = -parallaxU * 0.16f + (timeSec * 0.015).toFloat(),
                uvOffV = parallaxV * 0.16f + (timeSec * 0.010).toFloat(),
                uvScale = 0.42f, alpha = 0.96f * riftAlpha, overlay = packedOverlay,
            )

            // Layer 1B: Counter-rotating Lensing Swirl Veil (Z = ±0.044f)
            val veilVc = bufferSource.getBuffer(RenderType.entityTranslucentEmissive(riftTex.swirlVeilId, false))
            val rotRad = (timeSec * 0.50).toFloat()
            emitSwirlVeilLayer(
                veilVc, pose, riftContour, z = 0.044f, flip = false,
                rotRad = rotRad, parU = parallaxU * 0.24f, parV = parallaxV * 0.24f,
                alpha = 0.68f * riftAlpha, overlay = packedOverlay,
            )
            emitSwirlVeilLayer(
                veilVc, pose, riftContour, z = -0.044f, flip = true,
                rotRad = -rotRad, parU = -parallaxU * 0.24f, parV = parallaxV * 0.24f,
                alpha = 0.68f * riftAlpha, overlay = packedOverlay,
            )
            poseStack.popPose()
        }

        // === Pass 2: Depth-Write-OFF Translucent Interior Mini-World, Soft Rift Horizon Rim & Hologram Diorama ===
        val solidVc = bufferSource.getBuffer(RenderType.entityTranslucentEmissive(getWhiteTexture(), false))
        renderInteriorMiniWorldTranslucent(
            be, bp, poseStack, solidVc, miniData, miniHalfSpan, miniBaseBottom,
            miniBob, miniRotDeg, primaryRgb, packedOverlay,
        )

        if (riftContour != null) {
            renderRiftFeatheredRim(
                poseStack, solidVc, riftContour, facingYawDeg, riftCenterY + riftBob,
                primaryRgb, secondaryRgb, riftAlpha, packedOverlay,
            )
        }

        // Opening choreography Pass 2: Dark-void hit-stop core, fissure seam, and flat peeling space-glass shards
        if (isOpening) {
            renderOpeningSequenceDark(
                be, poseStack, solidVc,
                facingYawDeg, riftCenterY + riftBob, riftScale,
                openProgress, timeSec,
            )
        }

        if (showHologram && holoData != null) {
            poseStack.pushPose()
            poseStack.translate(0.0, effectiveHoloY + holoBob * (1f - foldU), 0.0)
            poseStack.mulPose(Axis.YP.rotationDegrees(holoRotDeg))
            if (isOpening) {
                poseStack.scale(holoCollapseXZ, holoCollapseY, holoCollapseXZ)
            }
            val pose = poseStack.last()
            renderBiomeShadedHologramMesh(pose, solidVc, holoData, halfSpan, progress, packedOverlay)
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
                    wr, wg, wb, 0.44f, packedOverlay,
                )
            }
            renderHologramVegetationPips(pose, solidVc, holoData, halfSpan, packedOverlay)
            poseStack.popPose()
        }

        // === Pass 3: Sanctum Conduits, Crystal Accents, Rift Incision & Contour Hairline (Zero Ribbon Rings) ===
        val vc = bufferSource.getBuffer(RenderType.lightning())
        val baseM = poseStack.last().pose()

        renderInteriorMiniWorldAccent(
            be, poseStack, vc, miniData, miniHalfSpan, miniBaseBottom,
            miniBob, miniRotDeg, primaryRgb, secondaryRgb, timeSec,
        )

        if (isFormed) {
            renderSanctumMultiblockEffects(
                be, poseStack, vc, baseM,
                riftCenterY, holoY, holoBob, riftBob,
                primaryRgb, secondaryRgb, progress, isOpen, isOpening, openProgress, timeSec,
            )
        }

        // Subtle orbiting biome spirit pips during configuration (spiral inward during Beat 1 fold)
        if (showHologram) {
            val coreY = effectiveHoloY.toFloat()
            val orbitScale = holoCollapseXZ
            val biomes = bp.biomes
            if (biomes.isNotEmpty()) {
                val orbCount = biomes.size.coerceAtMost(8)
                val orbRad = (if (isFormed) 1.08 else 0.90) * orbitScale
                for (i in 0 until orbCount) {
                    val c = BiomeSpiritClientVisuals.resolveColors(biomes[i].spirit)
                    val ang = -timeSec * (if (isOpening) 3.8 else 0.75) + i * (2.0 * PI / orbCount)
                    val ox = (cos(ang) * orbRad).toFloat()
                    val oz = (sin(ang) * orbRad).toFloat()
                    val oy = (coreY + sin(timeSec * 1.8 + i * 0.9) * 0.14 * orbitScale).toFloat()
                    GenesisWorldVfxRenderer.drawOctahedronCrystal(
                        baseM, vc, ox, oy, oz,
                        0.044f * (0.4f + 0.6f * orbitScale), 0.072f * (0.4f + 0.6f * orbitScale), c.surfaceRgb, 0.72f,
                        rotYRad = (timeSec * 0.8 + i).toFloat(),
                    )
                }
            }

            renderHologramBaseAndOrrery(
                be, poseStack, vc, holoData, halfSpan, yBase, sideChunks,
                effectiveHoloY, holoBob * (1f - foldU), holoRotDeg, holoCollapseXZ, holoCollapseY, isFormed,
                primaryRgb, secondaryRgb, progress, timeSec,
            )
        }

        // Opening choreography Pass 3: Jagged spatial glass fracture lines & bright shard rims
        if (isOpening) {
            renderOpeningSequenceEffects(
                be, poseStack, vc, baseM,
                facingYawDeg, riftCenterY + riftBob, riftScale,
                openProgress, primaryRgb, secondaryRgb, timeSec,
            )
        }

        // Architectural double-hairline frame around the void monolith
        if (riftContour != null) {
            renderRiftArchitecturalFrame(
                be, poseStack, vc, riftContour, facingYawDeg, riftCenterY + riftBob,
                riftScaleX, riftAlpha, primaryRgb, secondaryRgb, progress, timeSec,
            )
        }

        poseStack.popPose()
    }

    // === Sanctum Multiblock Effects (Restrained Corner Resonance Threads) ===

    private fun renderSanctumMultiblockEffects(
        be: RealmKeystoneBlockEntity,
        poseStack: PoseStack,
        vc: VertexConsumer,
        baseM: Matrix4f,
        riftCenterY: Double,
        holoY: Double,
        holoBob: Double,
        riftBob: Double,
        primaryRgb: Int,
        secondaryRgb: Int,
        progress: Float,
        isOpen: Boolean,
        isOpening: Boolean,
        openProgress: Float,
        timeSec: Double,
    ) {
        // Quiet curved energy threads from the 4 corner crowns to the central anchor
        val apexY = if (isOpen || isOpening) (riftCenterY - 0.95).toFloat() else (holoY - 0.15).toFloat()
        val openingSurge = if (isOpening && openProgress < 0.45f) 0.34f else 0f
        val conduitAlpha = when {
            isOpening && openProgress < 0.45f -> 0.56f
            be.phase == KeystonePhase.READY -> 0.42f
            be.phase == KeystonePhase.INCUBATING -> (0.24f + progress * 0.22f).coerceAtMost(0.46f)
            isOpen -> 0.16f
            else -> (0.14f + progress * 0.16f + openingSurge).coerceAtMost(0.36f)
        }
        val threadWidth = if (isOpening && openProgress < 0.45f) 0.014f else 0.0075f
        for ((idx, crown) in RealmSanctumStructure.CORNER_CROWN_OFFSETS.withIndex()) {
            val sx = crown.x.toFloat()
            val sy = crown.y + 0.42f
            val sz = crown.z.toFloat()
            val ctrlX = sx * 0.50f
            val ctrlY = sy + 0.52f
            val ctrlZ = sz * 0.50f
            val col = if (idx % 2 == 0) primaryRgb else 0xC8A458
            val pulseT = ((timeSec * (if (isOpening) 1.8 else 0.35) + idx * 0.25) % 1.0).toFloat()

            GenesisWorldVfxRenderer.drawCurvedArcBeam(
                baseM, vc,
                sx, sy, sz,
                ctrlX, ctrlY, ctrlZ,
                0f, apexY, 0f,
                segments = 10,
                halfW = threadWidth,
                rgb = col,
                pulseRgb = secondaryRgb,
                alpha = conduitAlpha,
                pulseT = pulseT,
            )

            // Small calm corner gem above each sconce
            val bob = sin(timeSec * 1.6 + idx * 1.3).toFloat() * 0.025f
            GenesisWorldVfxRenderer.drawOctahedronCrystal(
                baseM, vc, sx, sy + 0.12f + bob, sz,
                0.032f, 0.068f, col, if (isOpen) 0.52f else 0.68f,
                rotYRad = (timeSec * 0.55 + idx).toFloat(),
            )
        }
    }

    // === Directed 4-Beat Rift Opening Choreography ===
    // Beat 1 (0.00..0.26): Hologram folds flat into the focal vertical plane (handled above)
    // Beat 2 (0.26..0.44): Hit-stop obsidian void seed -> jagged vertical glass-space fracture crack
    // Beat 3 (0.44..0.84): Nebula curtains part while 8 flat space-glass shards peel off the tearing edges
    // Beat 4 (0.84..1.00): Overshoot settle into calm parallax rift

    private fun renderOpeningSequenceDark(
        be: RealmKeystoneBlockEntity,
        poseStack: PoseStack,
        vc: VertexConsumer,
        facingYawDeg: Float,
        centerY: Double,
        riftScale: Float,
        t: Float,
        timeSec: Double,
    ) {
        val crackSeed = be.blockPos.asLong() xor (be.openingStartGameTime * 131L)
        poseStack.pushPose()
        poseStack.translate(0.0, centerY, 0.0)
        poseStack.mulPose(Axis.YP.rotationDegrees(facingYawDeg))
        val pose = poseStack.last()

        when {
            // Beat 2A (0.30 -> 0.38, ~0.55s): Dense obsidian hit-stop seed hovering at the focal center
            t in 0.30f..0.38f -> {
                val u = ((t - 0.30f) / 0.08f).coerceIn(0f, 1f)
                val pulse = 1f - u * 0.22f
                GenesisWorldVfxRenderer.drawSlitDiamondCore(vc, pose, 0.075f * riftScale * pulse, 0.24f * riftScale, z = 0.018f, alpha = 0.94f)
                GenesisWorldVfxRenderer.drawSlitDiamondCore(vc, pose, 0.075f * riftScale * pulse, 0.24f * riftScale, z = -0.018f, alpha = 0.94f)
            }
            // Beat 2B (0.38 -> 0.57, ~1.25s): Obsidian void fissure widens along the ripping vertical fault crack
            t in 0.38f..0.57f -> {
                val u = ((t - 0.38f) / 0.19f).coerceIn(0f, 1f)
                val slitH = (0.24f + easeOutCubic(u) * 0.94f) * riftScale
                val slitW = (0.045f + easeOutCubic(u) * 0.11f) * riftScale
                GenesisWorldVfxRenderer.drawSlitDiamondCore(vc, pose, slitW, slitH, z = 0.018f, alpha = 0.94f)
                GenesisWorldVfxRenderer.drawSlitDiamondCore(vc, pose, slitW, slitH, z = -0.018f, alpha = 0.94f)
            }
            // Beat 3 (0.56 -> 0.94, ~2.6s): 8 flat obsidian space-glass shards peel off left & right tearing borders
            t in 0.56f..0.94f -> {
                val shardT = ((t - 0.56f) / 0.38f).coerceIn(0f, 1f)
                GenesisWorldVfxRenderer.drawPeelingSpaceShardsDark(
                    poseStack, vc,
                    count = 8,
                    seed = crackSeed,
                    progress = shardT,
                    spreadX = 0.82f * riftScale,
                    spreadY = 1.05f * riftScale,
                    alpha = 0.90f * (1f - shardT * 0.75f),
                    timeSec = timeSec,
                )
            }
        }
        poseStack.popPose()
    }

    private fun renderOpeningSequenceEffects(
        be: RealmKeystoneBlockEntity,
        poseStack: PoseStack,
        vc: VertexConsumer,
        @Suppress("UNUSED_PARAMETER") baseM: Matrix4f,
        facingYawDeg: Float,
        centerY: Double,
        riftScale: Float,
        t: Float,
        primaryRgb: Int,
        secondaryRgb: Int,
        timeSec: Double,
    ) {
        val crackSeed = be.blockPos.asLong() xor (be.openingStartGameTime * 131L)
        poseStack.pushPose()
        poseStack.translate(0.0, centerY, 0.0)
        poseStack.mulPose(Axis.YP.rotationDegrees(facingYawDeg))
        val m = poseStack.last().pose()

        when {
            // Beat 2A (0.30 -> 0.38): Razor specular rim framing the hit-stop dark seed
            t in 0.30f..0.38f -> {
                val h = 0.24f * riftScale
                GenesisWorldVfxRenderer.drawBeamSegment3D(
                    m, vc, 0f, -h, 0.032f, 0f, h, 0.032f,
                    0.012f, secondaryRgb, 0.92f, rollRad = (PI / 4.0).toFloat(),
                )
            }
            // Beat 2B (0.38 -> 0.58): Jagged 9-segment spatial glass fault crack + 3 branching twigs
            t in 0.38f..0.58f -> {
                val u = ((t - 0.38f) / 0.20f).coerceIn(0f, 1f)
                val faultH = (0.26f + easeOutCubic(u) * 0.96f) * riftScale
                val pulse = 0.72f + 0.25f * sin(u * PI).toFloat()
                GenesisWorldVfxRenderer.drawJaggedFaultCrack(
                    m, vc,
                    halfHeight = faultH,
                    jitterX = 0.13f * riftScale,
                    segments = 9,
                    seed = crackSeed,
                    zOffset = 0.038f,
                    halfW = 0.015f,
                    primaryRgb = primaryRgb,
                    accentRgb = secondaryRgb,
                    alpha = pulse,
                    branchCount = 3,
                )
                GenesisWorldVfxRenderer.drawJaggedFaultCrack(
                    m, vc,
                    halfHeight = faultH,
                    jitterX = 0.13f * riftScale,
                    segments = 9,
                    seed = crackSeed,
                    zOffset = -0.038f,
                    halfW = 0.013f,
                    primaryRgb = primaryRgb,
                    accentRgb = secondaryRgb,
                    alpha = pulse * 0.90f,
                    branchCount = 3,
                )
            }
            // Beat 3 (0.56 -> 0.94): Luminous rim edges on the 8 peeling space-glass shards
            t in 0.56f..0.94f -> {
                val shardT = ((t - 0.56f) / 0.38f).coerceIn(0f, 1f)
                GenesisWorldVfxRenderer.drawPeelingSpaceShardsRim(
                    poseStack, vc,
                    count = 8,
                    seed = crackSeed,
                    progress = shardT,
                    spreadX = 0.82f * riftScale,
                    spreadY = 1.05f * riftScale,
                    primaryRgb = primaryRgb,
                    accentRgb = secondaryRgb,
                    alpha = 0.86f * (1f - shardT * 0.80f),
                    timeSec = timeSec,
                )
            }
        }

        poseStack.popPose()
    }

    // === Multi-Layer Parallax Spatial Rift Geometry ===

    private fun computeRiftParallax(
        be: RealmKeystoneBlockEntity,
        facingYawDeg: Float,
        centerYOffset: Double,
    ): Pair<Float, Float> {
        val cam = Minecraft.getInstance().gameRenderer.mainCamera.position
        val rx = be.blockPos.x + 0.5
        val ry = be.blockPos.y + centerYOffset
        val rz = be.blockPos.z + 0.5
        val dx = (cam.x - rx).toFloat()
        val dy = (cam.y - ry).toFloat()
        val dz = (cam.z - rz).toFloat()
        val dist = kotlin.math.sqrt((dx * dx + dy * dy + dz * dz).toDouble()).toFloat().coerceAtLeast(0.5f)
        val nx = dx / dist
        val ny = dy / dist
        val nz = dz / dist

        val yawRad = Math.toRadians(facingYawDeg.toDouble())
        val rightX = cos(yawRad).toFloat()
        val rightZ = -sin(yawRad).toFloat()
        val localRight = (nx * rightX + nz * rightZ).coerceIn(-1f, 1f)
        val localUp = ny.coerceIn(-1f, 1f)
        return localRight to localUp
    }

    private fun buildOrganicRiftContour(
        timeSec: Double,
        pulse: Float,
        scaleX: Float,
        scaleY: Float,
    ): Array<Pair<Float, Float>> {
        val n = 24
        return Array(n) { i ->
            val theta = i * (2.0 * PI / n)
            val sinT = sin(theta)
            val cosT = cos(theta)
            val taper = 1.0 - kotlin.math.abs(cosT) * 0.36
            val asymmetry = 1.0 +
                0.08 * sin(theta * 3.0 + 0.5) +
                0.05 * cos(theta * 5.0 - 0.8) +
                0.025 * sin(timeSec * 1.8 + theta * 4.0)
            val rx = (sinT * 0.68 * taper * asymmetry).toFloat() * pulse * scaleX
            val ry = (cosT * 1.18 * (1.0 + 0.03 * sin(theta * 3.0 + timeSec * 1.2))).toFloat() * pulse * scaleY
            rx to ry
        }
    }

    private fun emitParallaxRiftCore(
        vc: VertexConsumer,
        pose: PoseStack.Pose,
        contour: Array<Pair<Float, Float>>,
        z: Float,
        flip: Boolean,
        uvOffU: Float,
        uvOffV: Float,
        uvScale: Float,
        alpha: Float,
        overlay: Int,
    ) {
        val m = pose.pose()
        val nMat = pose.normal()
        val nz = if (!flip) 1f else -1f
        val light = LightTexture.FULL_BRIGHT
        val n = contour.size

        fun uOf(x: Float) = 0.5f + x * uvScale + uvOffU
        fun vOf(y: Float) = 0.5f - y * uvScale + uvOffV

        for (i in 0 until n step 2) {
            val (ax, ay) = contour[i]
            val (bx, by) = contour[(i + 1) % n]
            val (cx, cy) = contour[(i + 2) % n]
            if (!flip) {
                vc.vertex(m, 0f, 0f, z).color(1f, 1f, 1f, alpha).uv(uOf(0f), vOf(0f)).overlayCoords(overlay).uv2(light).normal(nMat, 0f, 0f, nz).endVertex()
                vc.vertex(m, cx, cy, z).color(0.92f, 0.92f, 1f, alpha).uv(uOf(cx), vOf(cy)).overlayCoords(overlay).uv2(light).normal(nMat, 0f, 0f, nz).endVertex()
                vc.vertex(m, bx, by, z).color(0.92f, 0.92f, 1f, alpha).uv(uOf(bx), vOf(by)).overlayCoords(overlay).uv2(light).normal(nMat, 0f, 0f, nz).endVertex()
                vc.vertex(m, ax, ay, z).color(0.92f, 0.92f, 1f, alpha).uv(uOf(ax), vOf(ay)).overlayCoords(overlay).uv2(light).normal(nMat, 0f, 0f, nz).endVertex()
            } else {
                vc.vertex(m, 0f, 0f, z).color(1f, 1f, 1f, alpha).uv(uOf(0f), vOf(0f)).overlayCoords(overlay).uv2(light).normal(nMat, 0f, 0f, nz).endVertex()
                vc.vertex(m, ax, ay, z).color(0.92f, 0.92f, 1f, alpha).uv(uOf(ax), vOf(ay)).overlayCoords(overlay).uv2(light).normal(nMat, 0f, 0f, nz).endVertex()
                vc.vertex(m, bx, by, z).color(0.92f, 0.92f, 1f, alpha).uv(uOf(bx), vOf(by)).overlayCoords(overlay).uv2(light).normal(nMat, 0f, 0f, nz).endVertex()
                vc.vertex(m, cx, cy, z).color(0.92f, 0.92f, 1f, alpha).uv(uOf(cx), vOf(cy)).overlayCoords(overlay).uv2(light).normal(nMat, 0f, 0f, nz).endVertex()
            }
        }
    }

    private fun emitSwirlVeilLayer(
        vc: VertexConsumer,
        pose: PoseStack.Pose,
        contour: Array<Pair<Float, Float>>,
        z: Float,
        flip: Boolean,
        rotRad: Float,
        parU: Float,
        parV: Float,
        alpha: Float,
        overlay: Int,
    ) {
        val m = pose.pose()
        val nMat = pose.normal()
        val nz = if (!flip) 1f else -1f
        val light = LightTexture.FULL_BRIGHT
        val cosR = cos(rotRad.toDouble()).toFloat()
        val sinR = sin(rotRad.toDouble()).toFloat()
        val n = contour.size

        fun uvPair(x: Float, y: Float): Pair<Float, Float> {
            val sx = x * 0.56f
            val sy = y * 0.36f
            val rx = sx * cosR - sy * sinR
            val ry = sx * sinR + sy * cosR
            return (0.5f + rx + parU) to (0.5f - ry + parV)
        }

        val (u0, v0) = uvPair(0f, 0f)
        for (i in 0 until n step 2) {
            val (ax, ay) = contour[i]
            val (bx, by) = contour[(i + 1) % n]
            val (cx, cy) = contour[(i + 2) % n]
            val (ua, va) = uvPair(ax, ay)
            val (ub, vb) = uvPair(bx, by)
            val (uc, vcCoord) = uvPair(cx, cy)
            if (!flip) {
                vc.vertex(m, 0f, 0f, z).color(1f, 1f, 1f, alpha * 0.55f).uv(u0, v0).overlayCoords(overlay).uv2(light).normal(nMat, 0f, 0f, nz).endVertex()
                vc.vertex(m, cx * 0.99f, cy * 0.99f, z).color(1f, 1f, 1f, alpha).uv(uc, vcCoord).overlayCoords(overlay).uv2(light).normal(nMat, 0f, 0f, nz).endVertex()
                vc.vertex(m, bx * 0.99f, by * 0.99f, z).color(1f, 1f, 1f, alpha).uv(ub, vb).overlayCoords(overlay).uv2(light).normal(nMat, 0f, 0f, nz).endVertex()
                vc.vertex(m, ax * 0.99f, ay * 0.99f, z).color(1f, 1f, 1f, alpha).uv(ua, va).overlayCoords(overlay).uv2(light).normal(nMat, 0f, 0f, nz).endVertex()
            } else {
                vc.vertex(m, 0f, 0f, z).color(1f, 1f, 1f, alpha * 0.55f).uv(u0, v0).overlayCoords(overlay).uv2(light).normal(nMat, 0f, 0f, nz).endVertex()
                vc.vertex(m, ax * 0.99f, ay * 0.99f, z).color(1f, 1f, 1f, alpha).uv(ua, va).overlayCoords(overlay).uv2(light).normal(nMat, 0f, 0f, nz).endVertex()
                vc.vertex(m, bx * 0.99f, by * 0.99f, z).color(1f, 1f, 1f, alpha).uv(ub, vb).overlayCoords(overlay).uv2(light).normal(nMat, 0f, 0f, nz).endVertex()
                vc.vertex(m, cx * 0.99f, cy * 0.99f, z).color(1f, 1f, 1f, alpha).uv(uc, vcCoord).overlayCoords(overlay).uv2(light).normal(nMat, 0f, 0f, nz).endVertex()
            }
        }
    }

    private fun renderRiftFeatheredRim(
        poseStack: PoseStack,
        vc: VertexConsumer,
        contour: Array<Pair<Float, Float>>,
        facingYawDeg: Float,
        centerY: Double,
        primaryRgb: Int,
        secondaryRgb: Int,
        riftAlpha: Float,
        overlay: Int,
    ) {
        val (pr, pg, pb) = unpackRgb(primaryRgb)
        val (sr, sg, sb) = unpackRgb(secondaryRgb)

        poseStack.pushPose()
        poseStack.translate(0.0, centerY, 0.0)
        poseStack.mulPose(Axis.YP.rotationDegrees(facingYawDeg))
        val pose = poseStack.last()
        val m = pose.pose()
        val nMat = pose.normal()
        val n = contour.size

        for (zSign in floatArrayOf(1f, -1f)) {
            val zInner = 0.062f * zSign
            for (i in 0 until n) {
                val (ax, ay) = contour[i]
                val (bx, by) = contour[(i + 1) % n]
                emitAuraRibbonQuad(
                    vc, m, nMat,
                    ax * 0.96f, ay * 0.96f, zInner,
                    bx * 0.96f, by * 0.96f, zInner,
                    bx * 1.12f, by * 1.12f, zInner,
                    ax * 1.12f, ay * 1.12f, zInner,
                    sr * 0.72f + 0.22f, sg * 0.72f + 0.22f, sb * 0.72f + 0.22f, 0.52f * riftAlpha,
                    pr, pg, pb, 0.0f,
                    overlay,
                )
            }
        }
        poseStack.popPose()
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

    private fun renderRiftArchitecturalFrame(
        be: RealmKeystoneBlockEntity,
        poseStack: PoseStack,
        vc: VertexConsumer,
        contour: Array<Pair<Float, Float>>,
        facingYawDeg: Float,
        centerY: Double,
        scaleX: Float,
        riftAlpha: Float,
        primaryRgb: Int,
        secondaryRgb: Int,
        progress: Float,
        timeSec: Double,
    ) {
        val n = contour.size
        poseStack.pushPose()
        poseStack.translate(0.0, centerY, 0.0)
        poseStack.mulPose(Axis.YP.rotationDegrees(facingYawDeg))
        val m = poseStack.last().pose()

        val expanding = !be.isReturnGate && be.targetRadius > be.builtRadius
        val edgeColA = when {
            be.isReturnGate -> 0x5CC8D8
            expanding && be.phase == KeystonePhase.READY -> 0xE6C66A
            expanding -> 0x62D8E8
            else -> primaryRgb
        }
        val edgeColB = if (be.isReturnGate) 0xA8F0FF else secondaryRgb
        val rimPulse = if (expanding) 0.60f + 0.22f * sin(timeSec * 3.0).toFloat() else 0.56f

        // Crisp slender event-horizon rim cleanly outside the nebula layers (Z = ±0.078f)
        for (i in 0 until n) {
            val (ax, ay) = contour[i]
            val (bx, by) = contour[(i + 1) % n]
            val zEdge = if (i % 2 == 0) 0.078f else -0.078f
            val col = if (i % 2 == 0) edgeColA else edgeColB
            GenesisWorldVfxRenderer.drawBeamSegment3D(
                m, vc,
                ax * 1.01f, ay * 1.01f, zEdge,
                bx * 1.01f, by * 1.01f, zEdge,
                if (expanding) 0.013f else 0.011f, col, rimPulse * riftAlpha,
                rollRad = (PI / 4.0).toFloat(),
            )
        }
        poseStack.popPose()
    }

    // === Refined Biome-Colored 3D Hologram Diorama (No Harsh Raster Contours) ===

    private fun sampleHoloGrid(
        bp: RealmBlueprint,
        targetRadius: Int,
        grid: Int,
        yBase: Float,
        riseScale: Float,
    ): HoloGridData {
        val safeR = targetRadius.coerceIn(0, 8)
        val cacheKey = "${bp.cacheKey()}:$safeR:$grid"
        val cached = holoSampleCache[cacheKey] ?: run {
            val minBlock = -safeR * 16.0
            val totalBlocks = (2 * safeR + 1) * 16.0

            val normOffsets = Array(grid + 1) { FloatArray(grid + 1) }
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
                    normOffsets[gz][gx] = (normY + 0.18f) * 0.68f

                    val bIdx = bp.sampleBiomeIndexAt(wx, wz)
                    if (bIdx in resolvedColors.indices) {
                        val col = resolvedColors[bIdx]
                        surfaceRgbs[gz][gx] = col.surfaceRgb
                        waterRgbs[gz][gx] = col.waterRgb
                        foliageRgbs[gz][gx] = col.foliageRgb
                        vegPresets[gz][gx] = resolvedVeg[bIdx]
                    } else {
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
            CachedHoloSample(
                grid = grid,
                normOffsets = normOffsets,
                rawHeights = rawHeights,
                surfaceRgbs = surfaceRgbs,
                waterRgbs = waterRgbs,
                vegPresets = vegPresets,
                foliageRgbs = foliageRgbs,
                isDry = bp.seaLevel <= -64,
                seaLevel = bp.seaLevel,
            ).also { holoSampleCache[cacheKey] = it }
        }

        return HoloGridData(cached, yBase, riseScale)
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
        val alpha = 0.76f + progress * 0.20f

        for (gz in 0 until grid) {
            val z0 = -halfSpan + (gz.toFloat() / grid) * halfSpan * 2f
            val z1 = -halfSpan + ((gz + 1).toFloat() / grid) * halfSpan * 2f
            for (gx in 0 until grid) {
                val x0 = -halfSpan + (gx.toFloat() / grid) * halfSpan * 2f
                val x1 = -halfSpan + ((gx + 1).toFloat() / grid) * halfSpan * 2f
                val h00 = data.heightAt(gz, gx)
                val h10 = data.heightAt(gz, gx + 1)
                val h11 = data.heightAt(gz + 1, gx + 1)
                val h01 = data.heightAt(gz + 1, gx)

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
                    x0, h00, z0, x0, h01, z1, x1, h11, z1, x1, h10, z0,
                    (br * shade).coerceIn(0f, 1f),
                    (bg * shade).coerceIn(0f, 1f),
                    (bb * shade).coerceIn(0f, 1f),
                    alpha, overlay,
                )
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
                val cy = data.heightAt(gz, gx) + yOffset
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
                emitTranslucentQuad(vc, m, n, cx - pw, cy, cz + pw, cx + pw, cy, cz + pw, cx + pw, cy + ph, cz + pw, cx - pw, cy + ph, cz + pw, r, g, b, 0.85f, overlay)
                emitTranslucentQuad(vc, m, n, cx + pw, cy, cz - pw, cx - pw, cy, cz - pw, cx - pw, cy + ph, cz - pw, cx + pw, cy + ph, cz - pw, r, g, b, 0.85f, overlay)
                emitTranslucentQuad(vc, m, n, cx - pw, cy + ph, cz - pw, cx - pw, cy + ph, cz + pw, cx + pw, cy + ph, cz + pw, cx + pw, cy + ph, cz - pw, r, g, b, 0.92f, overlay)
            }
        }
    }

    private fun renderHologramBaseAndOrrery(
        be: RealmKeystoneBlockEntity,
        poseStack: PoseStack,
        vc: VertexConsumer,
        data: HoloGridData?,
        halfSpan: Float,
        yBase: Float,
        sideChunks: Int,
        holoY: Double,
        holoBob: Double,
        holoRotDeg: Float,
        collapseXZ: Float,
        collapseY: Float,
        isFormed: Boolean,
        primaryRgb: Int,
        secondaryRgb: Int,
        progress: Float,
        timeSec: Double,
    ) {
        poseStack.pushPose()
        poseStack.translate(0.0, holoY + holoBob, 0.0)
        poseStack.mulPose(Axis.YP.rotationDegrees(holoRotDeg))
        if (collapseXZ < 0.999f || collapseY != 1f) {
            poseStack.scale(collapseXZ, collapseY, collapseXZ)
        }
        val m = poseStack.last().pose()

        // Refined gilded perimeter bezel & subtle base chunk markers (offset X/Z in Y -> zero Z-fighting)
        for (i in 0..sideChunks) {
            val t = -halfSpan + (i.toFloat() / sideChunks) * (halfSpan * 2f)
            val isEdge = i == 0 || i == sideChunks
            val col = if (isEdge) 0xE8C060 else secondaryRgb
            val alpha = if (isEdge) 0.72f else 0.24f
            val w = if (isEdge) 0.008f else 0.004f
            GenesisWorldVfxRenderer.drawBeamSegment3D(m, vc, t, yBase - 0.003f, -halfSpan, t, yBase - 0.003f, halfSpan, w, col, alpha, rollRad = (PI / 4.0).toFloat())
            GenesisWorldVfxRenderer.drawBeamSegment3D(m, vc, -halfSpan, yBase + 0.003f, t, halfSpan, yBase + 0.003f, t, w, col, alpha, rollRad = (PI / 4.0).toFloat())
        }

        // Highlight already-built inner ring perimeter when expanding
        if (be.builtRadius in 0 until be.targetRadius) {
            val bStart = -halfSpan + ((be.targetRadius - be.builtRadius).toFloat() / sideChunks) * (halfSpan * 2f)
            val bEnd = -halfSpan + ((be.targetRadius + be.builtRadius + 1).toFloat() / sideChunks) * (halfSpan * 2f)
            val builtY = yBase + 0.008f
            GenesisWorldVfxRenderer.drawBeamSegment3D(m, vc, bStart, builtY, bStart, bEnd, builtY, bStart, 0.010f, 0x56E8FF, 0.84f, rollRad = (PI / 4.0).toFloat())
            GenesisWorldVfxRenderer.drawBeamSegment3D(m, vc, bStart, builtY, bEnd, bEnd, builtY, bEnd, 0.010f, 0x56E8FF, 0.84f, rollRad = (PI / 4.0).toFloat())
            GenesisWorldVfxRenderer.drawBeamSegment3D(m, vc, bStart, builtY + 0.004f, bStart, bStart, builtY + 0.004f, bEnd, 0.010f, 0x56E8FF, 0.84f, rollRad = (PI / 4.0).toFloat())
            GenesisWorldVfxRenderer.drawBeamSegment3D(m, vc, bEnd, builtY + 0.004f, bStart, bEnd, builtY + 0.004f, bEnd, 0.010f, 0x56E8FF, 0.84f, rollRad = (PI / 4.0).toFloat())
        }

        if (data == null) {
            // Void blueprint shimmering 3D faceted octahedron crystal core
            GenesisWorldVfxRenderer.drawOctahedronCrystal(m, vc, 0f, 0.16f, 0f, 0.24f, 0.42f, primaryRgb, 0.86f, rotYRad = (timeSec * 0.6).toFloat())
            GenesisWorldVfxRenderer.drawOctahedronCrystal(m, vc, 0f, 0.16f, 0f, 0.14f, 0.26f, 0xFFFFFF, 0.78f, rotYRad = (-timeSec * 0.9 + PI / 4.0).toFloat())
        }

        // Calm corner octahedron markers glow gold when READY (no ribbon rings or light cones)
        if (be.phase == KeystonePhase.INCUBATING || be.phase == KeystonePhase.READY) {
            val pipCol = if (be.phase == KeystonePhase.READY) 0xE6C66A else primaryRgb
            val pipAlpha = if (be.phase == KeystonePhase.READY) 0.82f else (0.35f + progress * 0.40f)
            val cornerOff = halfSpan + 0.04f
            for (sx in floatArrayOf(-cornerOff, cornerOff)) {
                for (sz in floatArrayOf(-cornerOff, cornerOff)) {
                    GenesisWorldVfxRenderer.drawOctahedronCrystal(
                        m, vc, sx, yBase + 0.04f, sz,
                        0.026f, 0.052f, pipCol, pipAlpha,
                        rotYRad = (timeSec * 1.1).toFloat(),
                    )
                }
            }
        }
        poseStack.popPose()
    }

    // === Interior Hollow Chamber Miniature Diorama ===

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
            val (sr, sg, sb) = unpackRgb(0x3B3452)
            for (i in 0 until grid) {
                val c0 = -halfSpan + (i.toFloat() / grid) * halfSpan * 2f
                val c1 = -halfSpan + ((i + 1).toFloat() / grid) * halfSpan * 2f
                emitTranslucentQuad(vc, m, n, c0, baseBottom, -halfSpan, c1, baseBottom, -halfSpan, c1, miniData.heightAt(0, i + 1), -halfSpan, c0, miniData.heightAt(0, i), -halfSpan, sr * 0.85f, sg * 0.85f, sb * 0.85f, 0.92f, overlay)
                emitTranslucentQuad(vc, m, n, c1, baseBottom, halfSpan, c0, baseBottom, halfSpan, c0, miniData.heightAt(grid, i), halfSpan, c1, miniData.heightAt(grid, i + 1), halfSpan, sr, sg, sb, 0.92f, overlay)
                emitTranslucentQuad(vc, m, n, -halfSpan, baseBottom, c1, -halfSpan, baseBottom, c0, -halfSpan, miniData.heightAt(i, 0), c0, -halfSpan, miniData.heightAt(i + 1, 0), c1, sr * 0.9f, sg * 0.9f, sb * 0.9f, 0.92f, overlay)
                emitTranslucentQuad(vc, m, n, halfSpan, baseBottom, c0, halfSpan, baseBottom, c1, halfSpan, miniData.heightAt(i + 1, grid), c1, halfSpan, miniData.heightAt(i, grid), c0, sr * 0.9f, sg * 0.9f, sb * 0.9f, 0.92f, overlay)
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
        poseStack.mulPose(Axis.YP.rotationDegrees(rotDeg))
        val m = poseStack.last().pose()

        if (miniData != null && !be.isReturnGate) {
            val rimY = baseBottom - 0.002f
            GenesisWorldVfxRenderer.drawBeamSegment3D(m, vc, -halfSpan, rimY, -halfSpan, halfSpan, rimY, -halfSpan, 0.004f, secondaryRgb, 0.65f, rollRad = (PI / 4.0).toFloat())
            GenesisWorldVfxRenderer.drawBeamSegment3D(m, vc, -halfSpan, rimY, halfSpan, halfSpan, rimY, halfSpan, 0.004f, secondaryRgb, 0.65f, rollRad = (PI / 4.0).toFloat())
            GenesisWorldVfxRenderer.drawBeamSegment3D(m, vc, -halfSpan, rimY + 0.002f, -halfSpan, -halfSpan, rimY + 0.002f, halfSpan, 0.004f, secondaryRgb, 0.65f, rollRad = (PI / 4.0).toFloat())
            GenesisWorldVfxRenderer.drawBeamSegment3D(m, vc, halfSpan, rimY + 0.002f, -halfSpan, halfSpan, rimY + 0.002f, halfSpan, 0.004f, secondaryRgb, 0.65f, rollRad = (PI / 4.0).toFloat())
        } else {
            GenesisWorldVfxRenderer.drawOctahedronCrystal(
                m, vc, 0f, 0.020f, 0f, 0.042f, 0.072f,
                if (be.isReturnGate) 0x72F0FF else primaryRgb, 0.88f,
                rotYRad = (timeSec * 1.4).toFloat(),
            )
        }
        poseStack.popPose()
    }

    // === Helpers ===

    private fun easeOutCubic(x: Float): Float {
        val inv = 1f - x.coerceIn(0f, 1f)
        return 1f - inv * inv * inv
    }

    private fun easeInOutQuart(x: Float): Float {
        val t = x.coerceIn(0f, 1f)
        return if (t < 0.5f) 8f * t * t * t * t else 1f - (-2f * t + 2f).let { it * it * it * it } / 2f
    }

    private fun facingToYawDeg(facing: Direction): Float = when (facing) {
        Direction.NORTH -> 0f
        Direction.EAST -> -90f
        Direction.SOUTH -> 180f
        Direction.WEST -> 90f
        else -> 0f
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
        private const val MAX_HOLO_CACHE = 32
        private var whiteTexId: ResourceLocation? = null

        private val holoSampleCache = object : LinkedHashMap<String, CachedHoloSample>(40, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedHoloSample>?): Boolean =
                size > MAX_HOLO_CACHE
        }

        fun clearHoloCache() {
            holoSampleCache.clear()
        }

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
