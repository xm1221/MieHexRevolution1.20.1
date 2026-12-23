package cn.xm1221.MieHexRevolution.block.keystone.client

import cn.xm1221.MieHexRevolution.Miehex_revolution
import cn.xm1221.MieHexRevolution.block.astrolabe.RealmSanctumStructure
import cn.xm1221.MieHexRevolution.block.keystone.KeystonePhase
import cn.xm1221.MieHexRevolution.block.keystone.RealmKeystoneBlock
import cn.xm1221.MieHexRevolution.block.keystone.RealmKeystoneBlockEntity
import cn.xm1221.MieHexRevolution.client.ideawork.BiomeSpiritClientVisuals
import cn.xm1221.MieHexRevolution.client.ideawork.GenesisWorldVfxRenderer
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

        val holoY = if (isFormed) 2.15 else 1.70
        val riftCenterY = if (isFormed) 2.48 else 2.28
        val riftScale = if (isFormed) 1.18f else 1.0f
        val holoBob = sin(timeSec * 1.9) * 0.055
        val holoRotDeg = ((timeSec * 13.0) % 360.0).toFloat()

        poseStack.pushPose()
        poseStack.translate(0.5, 0.0, 0.5)

        val grid = 18
        val halfSpan = if (isFormed) 0.86f else 0.72f
        val yBase = -0.18f
        val riseScale = (0.36f + progress * 0.64f).coerceIn(0.36f, 1.0f)

        val showHologram = !isOpen && (!isOpening || openProgress < 0.28f)
        val holoCollapseScale = if (isOpening && openProgress < 0.28f) {
            (1f - (openProgress / 0.28f)).coerceIn(0.05f, 1f)
        } else {
            1f
        }
        val holoData: HoloGridData? = if (showHologram && !bp.isVoid && heightMap != null) {
            sampleHoloGrid(bp, be.targetRadius, grid, yBase, riseScale)
        } else {
            null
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
        val riftBob = sin(timeSec * 1.6) * 0.045
        val riftPulse = (1.0 + sin(timeSec * 2.1) * 0.022).toFloat()

        // Compute rift opening envelope (width & height scale during Stage 3 & Stage 4)
        val showRiftGeometry = isOpen || (isOpening && openProgress >= 0.42f)
        val (riftScaleX, riftScaleY, riftAlpha) = if (isOpen) {
            Triple(riftScale, riftScale, 1.0f)
        } else if (isOpening && openProgress >= 0.42f) {
            val tearT = ((openProgress - 0.42f) / 0.43f).coerceIn(0f, 1f)
            val easeH = easeOutCubic(tearT)
            val easeW = easeInOutQuart(tearT)
            val settle = if (openProgress > 0.85f) {
                val st = ((openProgress - 0.85f) / 0.15f).coerceIn(0f, 1f)
                1.06f - 0.06f * easeOutCubic(st)
            } else {
                0.95f + 0.11f * easeOutCubic(tearT)
            }
            Triple(
                riftScale * (0.05f + 0.95f * easeW) * settle,
                riftScale * (0.20f + 0.80f * easeH) * settle,
                (0.35f + 0.65f * easeH).coerceIn(0f, 1f),
            )
        } else {
            Triple(0f, 0f, 0f)
        }

        // Camera parallax vector projected into the rift's local plane
        val (parallaxU, parallaxV) = computeRiftParallax(be, facingYawDeg, riftCenterY + riftBob)

        // === Pass 1: Custom Multi-Layer Parallax Cosmic Nebula Rift (NO endPortal!) ===
        if (showRiftGeometry) {
            val riftTex = RealmRiftTextureCache.getOrCreate(primaryRgb, secondaryRgb, be.isReturnGate)
            val contour = buildOrganicRiftContour(timeSec, riftPulse, riftScaleX, riftScaleY)

            poseStack.pushPose()
            poseStack.translate(0.0, riftCenterY + riftBob, 0.0)
            poseStack.mulPose(Axis.YP.rotationDegrees(facingYawDeg))
            val pose = poseStack.last()

            // Layer 1A: Deep Nebula Core (Z = ±0.022f, parallax shift 0.16)
            val coreVc = bufferSource.getBuffer(RenderType.entityTranslucentEmissive(riftTex.nebulaCoreId, false))
            emitParallaxRiftCore(
                coreVc, pose, contour, z = 0.022f, flip = false,
                uvOffU = parallaxU * 0.16f + (timeSec * 0.015).toFloat(),
                uvOffV = parallaxV * 0.16f + (timeSec * 0.010).toFloat(),
                uvScale = 0.42f, alpha = 0.96f * riftAlpha, overlay = packedOverlay,
            )
            emitParallaxRiftCore(
                coreVc, pose, contour, z = -0.022f, flip = true,
                uvOffU = -parallaxU * 0.16f + (timeSec * 0.015).toFloat(),
                uvOffV = parallaxV * 0.16f + (timeSec * 0.010).toFloat(),
                uvScale = 0.42f, alpha = 0.96f * riftAlpha, overlay = packedOverlay,
            )

            // Layer 1B: Counter-rotating Lensing Swirl Veil (Z = ±0.044f, parallax shift 0.28)
            val veilVc = bufferSource.getBuffer(RenderType.entityTranslucentEmissive(riftTex.swirlVeilId, false))
            val rotRad = (timeSec * 0.55).toFloat()
            emitSwirlVeilLayer(
                veilVc, pose, contour, z = 0.044f, flip = false,
                rotRad = rotRad, parU = parallaxU * 0.26f, parV = parallaxV * 0.26f,
                alpha = 0.72f * riftAlpha, overlay = packedOverlay,
            )
            emitSwirlVeilLayer(
                veilVc, pose, contour, z = -0.044f, flip = true,
                rotRad = -rotRad, parU = -parallaxU * 0.26f, parV = parallaxV * 0.26f,
                alpha = 0.72f * riftAlpha, overlay = packedOverlay,
            )
            poseStack.popPose()
        }

        // === Pass 2: Depth-Write-OFF Translucent Interior Mini-World, Hologram Diorama & Rift Distortion Rim ===
        val solidVc = bufferSource.getBuffer(RenderType.entityTranslucentEmissive(getWhiteTexture(), false))
        renderInteriorMiniWorldTranslucent(
            be, bp, poseStack, solidVc, miniData, miniHalfSpan, miniBaseBottom,
            miniBob, miniRotDeg, primaryRgb, packedOverlay,
        )

        if (showRiftGeometry) {
            val contour = buildOrganicRiftContour(timeSec, riftPulse, riftScaleX, riftScaleY)
            renderRiftFeatheredRim(
                poseStack, solidVc, contour, facingYawDeg, riftCenterY + riftBob,
                primaryRgb, secondaryRgb, riftAlpha, packedOverlay,
            )
        }

        if (showHologram && holoData != null) {
            poseStack.pushPose()
            poseStack.translate(0.0, holoY + holoBob, 0.0)
            poseStack.mulPose(Axis.YP.rotationDegrees(holoRotDeg))
            if (holoCollapseScale < 0.999f) {
                poseStack.scale(holoCollapseScale, holoCollapseScale, holoCollapseScale)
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

        // === Pass 3: Additive Celestial Rings, Sanctum Conduits, Opening Sequence & Rift Fractures ===
        val vc = bufferSource.getBuffer(RenderType.lightning())
        val baseM = poseStack.last().pose()

        renderInteriorMiniWorldAccent(
            be, poseStack, vc, miniData, miniHalfSpan, miniBaseBottom,
            miniBob, miniRotDeg, primaryRgb, secondaryRgb, timeSec,
        )

        // Elevated Pedestal / Sanctum Celestial Seal (y = 1.045 & 1.055 avoids all floor Z-fighting)
        poseStack.pushPose()
        poseStack.translate(0.0, 1.045, 0.0)
        poseStack.mulPose(Axis.YP.rotationDegrees(((timeSec * if (isOpen) 9.0 else 16.0) % 360.0).toFloat()))
        GenesisWorldVfxRenderer.drawCelestialRing(
            poseStack.last().pose(), vc,
            radius = if (isFormed) 1.52f else if (isOpen) 0.96f else 1.06f,
            halfWidth = if (isFormed) 0.044f else 0.032f,
            segments = if (isFormed) 44 else 32,
            colorA = primaryRgb,
            colorB = if (isFormed) 0xD9A640 else secondaryRgb,
            alpha = if (isOpen) 0.46f else 0.68f,
            notchStep = 4,
        )
        poseStack.popPose()

        if (isFormed) {
            renderSanctumMultiblockEffects(
                be, poseStack, vc, baseM,
                riftCenterY, holoY, holoBob, riftBob,
                primaryRgb, secondaryRgb, progress, isOpen, isOpening, openProgress, timeSec,
            )
        } else if (!isOpen && !isOpening) {
            poseStack.pushPose()
            poseStack.translate(0.0, 1.095, 0.0)
            poseStack.mulPose(Axis.YP.rotationDegrees(((-timeSec * 24.0) % 360.0).toFloat()))
            GenesisWorldVfxRenderer.drawCelestialRing(poseStack.last().pose(), vc, 0.78f, 0.026f, 28, secondaryRgb, 0xFFFFFF, 0.48f, notchStep = 4)
            poseStack.popPose()
        }

        // Standalone / Unformed hovering rune crystals & orbiting biome spirits during configuration
        if (showHologram) {
            val coreY = holoY.toFloat()
            val orbitScale = holoCollapseScale
            if (!isFormed) {
                for (i in 0 until 6) {
                    val ang = timeSec * 0.42 + i * (PI / 3.0)
                    val px = (cos(ang) * 1.12 * orbitScale).toFloat()
                    val pz = (sin(ang) * 1.12 * orbitScale).toFloat()
                    val py = (1.16 + sin(timeSec * 2.1 + i * 1.1) * 0.12).toFloat()
                    GenesisWorldVfxRenderer.drawOctahedronCrystal(
                        baseM, vc, px, py, pz,
                        0.056f, 0.155f,
                        if (i % 2 == 0) primaryRgb else secondaryRgb,
                        0.82f,
                        rotYRad = (timeSec * 0.8 + i).toFloat(),
                    )
                    if (be.phase != KeystonePhase.CONFIGURING || progress > 0.15f) {
                        val threadAlpha = (0.24f + progress * 0.36f).coerceAtMost(0.66f)
                        GenesisWorldVfxRenderer.drawBeamSegment3D(
                            baseM, vc, px, py, pz, 0f, coreY, 0f,
                            0.011f, primaryRgb, threadAlpha,
                            rollRad = (PI / 4.0).toFloat(),
                        )
                    }
                }
            }

            // Orbiting Biome Spirit crystals
            val biomes = bp.biomes
            if (biomes.isNotEmpty()) {
                val orbCount = biomes.size.coerceAtMost(10)
                val orbRad = (if (isFormed) 1.18 else 0.96) * orbitScale
                for (i in 0 until orbCount) {
                    val c = BiomeSpiritClientVisuals.resolveColors(biomes[i].spirit)
                    val ang = -timeSec * 1.05 + i * (2.0 * PI / orbCount)
                    val ox = (cos(ang) * orbRad).toFloat()
                    val oz = (sin(ang) * orbRad).toFloat()
                    val oy = (coreY + sin(timeSec * 2.3 + i * 0.9) * 0.22).toFloat()
                    GenesisWorldVfxRenderer.drawOctahedronCrystal(
                        baseM, vc, ox, oy, oz,
                        0.072f, 0.115f, c.surfaceRgb, 0.90f,
                        rotYRad = (timeSec * 1.2 + i).toFloat(),
                    )
                }
            }

            renderHologramBaseAndOrrery(
                be, poseStack, vc, holoData, halfSpan, yBase, sideChunks,
                holoY, holoBob, holoRotDeg, holoCollapseScale, isFormed,
                primaryRgb, secondaryRgb, progress, timeSec,
            )
        }

        // Staged Opening Animation Choreography (Convergence -> Singularity Shatter -> Tearing -> Stabilize)
        if (isOpening) {
            renderOpeningSequenceEffects(
                poseStack, vc, baseM,
                facingYawDeg, riftCenterY + riftBob, riftScale,
                openProgress, primaryRgb, secondaryRgb, timeSec,
            )
        }

        // Rift Fracture Rim & Floating Crystal Shards
        if (showRiftGeometry) {
            val contour = buildOrganicRiftContour(timeSec, riftPulse, riftScaleX, riftScaleY)
            renderRiftFractureAndCrystals(
                be, poseStack, vc, contour, facingYawDeg, riftCenterY + riftBob,
                riftScaleX, riftScaleY, riftAlpha, primaryRgb, secondaryRgb, progress, timeSec,
            )
        }

        poseStack.popPose()
    }

    // === Sanctum Multiblock Effects (Curved Bézier Conduits & Smooth 3-Axis Celestial Orrery) ===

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
        // Inner counter-rotating Sanctum seal ring (y = 1.055f, cleanly above 1.045f outer ring)
        poseStack.pushPose()
        poseStack.translate(0.0, 1.055, 0.0)
        poseStack.mulPose(Axis.YP.rotationDegrees(((-timeSec * 18.0) % 360.0).toFloat()))
        GenesisWorldVfxRenderer.drawCelestialRing(
            poseStack.last().pose(), vc,
            radius = 1.12f,
            halfWidth = 0.026f,
            segments = 36,
            colorA = secondaryRgb,
            colorB = 0xFFFFFF,
            alpha = if (isOpen) 0.36f else 0.56f,
            notchStep = 6,
        )
        poseStack.popPose()

        // 4 Curved Quadratic Bézier Energy Conduits from Corner Sconces -> Central Apex
        val apexY = if (isOpen || isOpening) riftCenterY.toFloat() else (holoY + 0.10).toFloat()
        val openingSurge = if (isOpening && openProgress < 0.45f) 0.45f else 0f
        val conduitAlpha = (if (isOpen) 0.42f else (0.36f + progress * 0.40f + openingSurge)).coerceAtMost(0.95f)
        for ((idx, crown) in RealmSanctumStructure.CORNER_CROWN_OFFSETS.withIndex()) {
            val sx = crown.x.toFloat()
            val sy = crown.y + 0.42f
            val sz = crown.z.toFloat()
            val ctrlX = sx * 0.48f
            val ctrlY = sy + 0.85f
            val ctrlZ = sz * 0.48f
            val col = if (idx % 2 == 0) primaryRgb else secondaryRgb
            val pulseT = ((timeSec * (if (isOpening) 2.2 else 0.65) + idx * 0.25) % 1.0).toFloat()

            GenesisWorldVfxRenderer.drawCurvedArcBeam(
                baseM, vc,
                sx, sy, sz,
                ctrlX, ctrlY, ctrlZ,
                0f, apexY, 0f,
                segments = 12,
                halfW = if (isOpening && openProgress < 0.45f) 0.024f else 0.016f,
                rgb = col,
                pulseRgb = 0xFFFFFF,
                alpha = conduitAlpha,
                pulseT = pulseT,
            )

            // Hovering 3D faceted crystal above each corner sconce
            val bob = sin(timeSec * 2.2 + idx * 1.3).toFloat() * 0.045f
            GenesisWorldVfxRenderer.drawOctahedronCrystal(
                baseM, vc, sx, sy + 0.14f + bob, sz,
                0.062f, 0.135f, col, 0.88f,
                rotYRad = (timeSec * 0.95 + idx).toFloat(),
            )
        }

        // Grand 3-Axis Smooth Gilded-Amethyst Celestial Orrery
        val orreryY = if (isOpen || isOpening) riftCenterY + riftBob else holoY + holoBob
        val speedMult = when {
            isOpening && openProgress < 0.45f -> 3.6
            be.phase == KeystonePhase.READY -> 2.1
            be.phase == KeystonePhase.INCUBATING -> 1.3 + progress * 1.1
            isOpen -> 0.72
            else -> 1.0
        }
        val radiusScale = if (isOpening && openProgress < 0.25f) {
            1.0f - (openProgress / 0.25f) * 0.48f
        } else if (isOpening && openProgress < 0.55f) {
            0.52f + ((openProgress - 0.25f) / 0.30f) * 0.54f
        } else {
            1.0f
        }
        val ringRadii = if (isOpen || isOpening) floatArrayOf(1.56f, 1.76f, 1.96f) else floatArrayOf(1.16f, 1.38f, 1.60f)
        for (ring in 0 until 3) {
            poseStack.pushPose()
            poseStack.translate(0.0, orreryY, 0.0)
            poseStack.mulPose(Axis.XP.rotationDegrees(ring * 48f + (timeSec * 22.0 * speedMult * if (ring == 1) -1.0 else 1.0).toFloat()))
            poseStack.mulPose(Axis.ZP.rotationDegrees(ring * 36f + 18f))
            val rCol = when {
                isOpening && openProgress in 0.20f..0.48f -> 0xFFFFFF
                be.phase == KeystonePhase.READY -> 0xFFE680
                ring == 1 -> 0xD9A640
                else -> primaryRgb
            }
            GenesisWorldVfxRenderer.drawCelestialRing(
                poseStack.last().pose(), vc,
                radius = ringRadii[ring] * radiusScale,
                halfWidth = 0.028f,
                segments = 40,
                colorA = rCol,
                colorB = secondaryRgb,
                alpha = if (isOpen) 0.48f else 0.74f,
                notchStep = 4,
            )
            poseStack.popPose()
        }
    }

    // === 4-Stage Rift Opening Sequence Choreography ===

    private fun renderOpeningSequenceEffects(
        poseStack: PoseStack,
        vc: VertexConsumer,
        baseM: Matrix4f,
        facingYawDeg: Float,
        centerY: Double,
        riftScale: Float,
        t: Float,
        primaryRgb: Int,
        secondaryRgb: Int,
        timeSec: Double,
    ) {
        poseStack.pushPose()
        poseStack.translate(0.0, centerY, 0.0)
        poseStack.mulPose(Axis.YP.rotationDegrees(facingYawDeg))
        val m = poseStack.last().pose()

        when {
            // Stage 1: Energy Convergence (0.00 -> 0.25)
            t < 0.25f -> {
                val u = (t / 0.25f).coerceIn(0f, 1f)
                val coreR = (0.08f + u * 0.22f) * riftScale
                GenesisWorldVfxRenderer.drawOctahedronCrystal(m, vc, 0f, 0f, 0f, coreR, coreR * 1.45f, 0xFFFFFF, 0.65f + u * 0.35f, (timeSec * 6.0).toFloat())
                // Inward converging light tendrils
                for (i in 0 until 10) {
                    val ang = timeSec * 2.6 + i * (2.0 * PI / 10.0)
                    val dist = (1.65f - u * 1.35f) * riftScale
                    val ox = (cos(ang) * dist).toFloat()
                    val oy = (sin(ang) * dist * 1.15f).toFloat()
                    val oz = (sin(ang * 2.0 + timeSec) * 0.45f * (1f - u)).toFloat()
                    GenesisWorldVfxRenderer.drawBeamSegment3D(
                        m, vc, ox, oy, oz, 0f, 0f, 0f,
                        0.018f * (0.5f + u), if (i % 2 == 0) primaryRgb else 0xFFFFFF, 0.72f,
                        rollRad = (PI / 4.0).toFloat(),
                    )
                }
            }

            // Stage 2: Spatial Singularity Shatter (0.25 -> 0.45)
            t < 0.45f -> {
                val u = ((t - 0.25f) / 0.20f).coerceIn(0f, 1f)
                val flash = (1f - u * 0.55f).coerceIn(0.25f, 1f)
                val coreR = (0.34f - u * 0.14f) * riftScale
                GenesisWorldVfxRenderer.drawOctahedronCrystal(m, vc, 0f, 0f, 0f, coreR, coreR * 1.6f, 0xFFFFFF, flash, (timeSec * 10.0).toFloat())

                // Vertical razor-thin nascent tear seam lighting up
                val seamH = (0.25f + u * 1.15f) * riftScale
                GenesisWorldVfxRenderer.drawBeamSegment3D(m, vc, 0f, -seamH, 0.04f, 0f, seamH, 0.04f, 0.045f * flash, 0xFFFFFF, 0.95f, rollRad = (PI / 4.0).toFloat())
                GenesisWorldVfxRenderer.drawBeamSegment3D(m, vc, 0f, -seamH, -0.04f, 0f, seamH, -0.04f, 0.038f * flash, primaryRgb, 0.90f, rollRad = (PI / 4.0).toFloat())

                // Radial spatial fracture cracks shooting outward
                for (i in 0 until 8) {
                    val ang = i * (2.0 * PI / 8.0) + 0.35
                    val reach = (0.35f + easeOutCubic(u) * 1.55f) * riftScale
                    GenesisWorldVfxRenderer.drawSpatialBolt(
                        m, vc, 0f, 0f, 0f,
                        (cos(ang) * reach).toFloat(), (sin(ang) * reach * 1.2f).toFloat(), ((i % 2) * 2 - 1) * 0.18f,
                        if (i % 2 == 0) 0xFFFFFF else secondaryRgb,
                        0.88f * flash,
                        seed = 9001L + i * 73L + (timeSec * 12.0).toLong(),
                        baseHalfW = 0.028f,
                    )
                }

                // Expanding shockwave ring in rift plane
                poseStack.pushPose()
                poseStack.mulPose(Axis.XP.rotationDegrees(90f))
                GenesisWorldVfxRenderer.drawCelestialRing(
                    poseStack.last().pose(), vc,
                    radius = (0.25f + easeOutCubic(u) * 1.85f) * riftScale,
                    halfWidth = 0.08f * flash,
                    segments = 36,
                    colorA = 0xFFFFFF,
                    colorB = primaryRgb,
                    alpha = 0.85f * flash,
                    notchStep = 3,
                )
                poseStack.popPose()
            }

            // Stage 3: Tearing Open & Expanding (0.45 -> 0.88)
            t < 0.88f -> {
                val u = ((t - 0.45f) / 0.43f).coerceIn(0f, 1f)
                val arcIntensity = sin(u * PI).toFloat()
                // Crackling tearing arcs spanning horizontally across the widening gap
                val halfGapW = (0.06f + easeInOutQuart(u) * 0.68f) * riftScale
                for (i in 0 until 5) {
                    val yOff = (-0.80f + i * 0.40f) * riftScale
                    GenesisWorldVfxRenderer.drawSpatialBolt(
                        m, vc,
                        -halfGapW, yOff, 0.07f,
                        halfGapW, yOff + sin(timeSec * 8.0 + i).toFloat() * 0.12f, 0.07f,
                        if (i % 2 == 0) 0xFFFFFF else primaryRgb,
                        0.72f * arcIntensity,
                        seed = 4099L + i * 31L + (timeSec * 14.0).toLong(),
                        baseHalfW = 0.018f,
                    )
                }
            }
        }

        poseStack.popPose()
    }

    // === Custom Parallax Spatial Rift Geometry ===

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

        // Project camera direction onto rift's local right vector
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
        // 24-vertex smooth organic asymmetrical spatial tear (graceful vertical peaks & rippling waist)
        val n = 24
        return Array(n) { i ->
            val theta = i * (2.0 * PI / n)
            // Base teardrop/lens silhouette: tall vertical axis, slender tapered tips
            val sinT = sin(theta)
            val cosT = cos(theta)
            val taper = 0.66 + 0.34 * cos(theta * 2.0 - PI * 0.5) * 0.0 + (1.0 - kotlin.math.abs(cosT) * 0.36)
            val asymmetry = 1.0 +
                0.09 * sin(theta * 3.0 + 0.5) +
                0.06 * cos(theta * 5.0 - 0.8) +
                0.032 * sin(timeSec * 2.2 + theta * 4.0)
            val rx = (sinT * 0.72 * taper * asymmetry).toFloat() * pulse * scaleX
            val ry = (cosT * 1.24 * (1.0 + 0.04 * sin(theta * 3.0 + timeSec * 1.4))).toFloat() * pulse * scaleY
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
            val zOuter = 0.074f * zSign
            for (i in 0 until n) {
                val (ax, ay) = contour[i]
                val (bx, by) = contour[(i + 1) % n]
                // Inner incandescent horizon lip (0.95x -> 1.14x)
                emitAuraRibbonQuad(
                    vc, m, nMat,
                    ax * 0.95f, ay * 0.95f, zInner,
                    bx * 0.95f, by * 0.95f, zInner,
                    bx * 1.14f, by * 1.14f, zInner,
                    ax * 1.14f, ay * 1.14f, zInner,
                    (sr * 0.65f + 0.35f), (sg * 0.65f + 0.35f), (sb * 0.65f + 0.35f), 0.72f * riftAlpha,
                    pr, pg, pb, 0.16f * riftAlpha,
                    overlay,
                )
                // Outer soft dimensional lensing halo (1.08x -> 1.40x)
                emitAuraRibbonQuad(
                    vc, m, nMat,
                    ax * 1.08f, ay * 1.08f, zOuter,
                    bx * 1.08f, by * 1.08f, zOuter,
                    bx * 1.40f, by * 1.40f, zOuter,
                    ax * 1.40f, ay * 1.40f, zOuter,
                    pr, pg, pb, 0.28f * riftAlpha,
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
        contour: Array<Pair<Float, Float>>,
        facingYawDeg: Float,
        centerY: Double,
        scaleX: Float,
        scaleY: Float,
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

        // Luminous event-horizon edge contour + delicate spatial crack forks (separated Z = ±0.084f)
        for (i in 0 until n) {
            val (ax, ay) = contour[i]
            val (bx, by) = contour[(i + 1) % n]
            val col = if (i % 3 == 0) 0xFFFFFF else if (i % 2 == 0) primaryRgb else secondaryRgb
            val zEdge = if (i % 2 == 0) 0.084f else -0.084f
            GenesisWorldVfxRenderer.drawBeamSegment3D(
                m, vc,
                ax * 1.01f, ay * 1.01f, zEdge,
                bx * 1.01f, by * 1.01f, zEdge,
                0.017f, col, 0.78f * riftAlpha,
                rollRad = (PI / 4.0).toFloat(),
            )
            if (i % 4 == 1) {
                val spurScale = 1.22f + 0.07f * sin(timeSec * 2.8 + i).toFloat()
                val zSpur = if (i % 8 == 1) 0.098f else -0.098f
                GenesisWorldVfxRenderer.drawBeamSegment3D(
                    m, vc,
                    ax * 1.03f, ay * 1.03f, zSpur,
                    ax * spurScale, ay * spurScale, zSpur * 1.3f,
                    0.012f, 0xFFFFFF, 0.56f * riftAlpha,
                    rollRad = (PI / 4.0).toFloat(),
                )
            }
        }

        // Orbiting 3D faceted amethyst crystal clusters framing the spatial tear
        val crystalClusters = arrayOf(
            Triple(-0.84f, 0.52f, 0.14f),
            Triple(0.82f, 0.58f, -0.14f),
            Triple(-0.92f, -0.12f, -0.15f),
            Triple(0.94f, -0.22f, 0.15f),
            Triple(-0.56f, -0.82f, 0.12f),
            Triple(0.56f, -0.78f, -0.12f),
            Triple(-0.34f, 1.06f, -0.11f),
            Triple(0.36f, 1.02f, 0.11f),
        )
        for ((idx, cluster) in crystalClusters.withIndex()) {
            val (cx, cy, cz) = cluster
            val bob = sin(timeSec * 2.1 + idx * 1.15).toFloat() * 0.045f
            val col = if (idx % 2 == 0) primaryRgb else secondaryRgb
            val cScale = if (idx % 3 == 0) 1.16f else 0.88f
            GenesisWorldVfxRenderer.drawOctahedronCrystal(
                m, vc,
                cx * scaleX, cy * scaleY + bob, cz,
                0.048f * cScale, 0.125f * cScale,
                col, 0.88f * riftAlpha,
                rotYRad = (idx * 0.65f + (timeSec * 0.45).toFloat()),
            )
        }
        poseStack.popPose()

        // Concentric celestial expansion halo when expanding an existing realm (targetRadius > builtRadius)
        if (!be.isReturnGate && be.targetRadius > be.builtRadius) {
            val speed = when (be.phase) {
                KeystonePhase.READY -> 72.0
                KeystonePhase.INCUBATING -> 46.0
                else -> 20.0
            }
            poseStack.pushPose()
            poseStack.translate(0.0, centerY, 0.0)
            poseStack.mulPose(Axis.ZP.rotationDegrees(18f))
            poseStack.mulPose(Axis.YP.rotationDegrees(((timeSec * speed) % 360.0).toFloat()))
            val ringCol = if (be.phase == KeystonePhase.READY) 0xFFE27A else 0x72F0FF
            GenesisWorldVfxRenderer.drawCelestialRing(
                poseStack.last().pose(), vc,
                radius = 1.62f * scaleX.coerceAtLeast(1.0f),
                halfWidth = 0.040f,
                segments = 40,
                colorA = ringCol,
                colorB = primaryRgb,
                alpha = 0.46f + progress * 0.34f,
                notchStep = 4,
            )
            poseStack.popPose()
        }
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
        collapseScale: Float,
        isFormed: Boolean,
        primaryRgb: Int,
        secondaryRgb: Int,
        progress: Float,
        timeSec: Double,
    ) {
        poseStack.pushPose()
        poseStack.translate(0.0, holoY + holoBob, 0.0)
        poseStack.mulPose(Axis.YP.rotationDegrees(holoRotDeg))
        if (collapseScale < 0.999f) {
            poseStack.scale(collapseScale, collapseScale, collapseScale)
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
        poseStack.popPose()

        // Zenith singularity beam & standalone celestial gimbals during INCUBATING / READY
        if (be.phase == KeystonePhase.INCUBATING || be.phase == KeystonePhase.READY) {
            val beamCol = if (be.phase == KeystonePhase.READY) 0xFFE680 else primaryRgb
            val beamH = if (be.phase == KeystonePhase.READY) 24f else (4.5f + progress * 10f)
            GenesisWorldVfxRenderer.drawTaperedColumn(
                poseStack.last().pose(), vc,
                radiusBottom = if (isFormed) 0.22f else 0.18f,
                radiusTop = 0.05f,
                y0 = 1.05f, y1 = beamH,
                segments = 16,
                rgb = beamCol,
                alpha = 0.30f + progress * 0.22f,
                rotRad = timeSec * 2.0,
            )
            if (!isFormed) {
                val speedMult = if (be.phase == KeystonePhase.READY) 2.0 else (1.0 + progress * 1.2)
                for (ring in 0 until 3) {
                    poseStack.pushPose()
                    poseStack.translate(0.0, holoY + holoBob, 0.0)
                    poseStack.mulPose(Axis.XP.rotationDegrees(ring * 52f + (timeSec * 32.0 * speedMult * if (ring == 1) -1.0 else 1.0).toFloat()))
                    poseStack.mulPose(Axis.ZP.rotationDegrees(ring * 33f))
                    val r = 0.90f + ring * 0.16f
                    GenesisWorldVfxRenderer.drawCelestialRing(
                        poseStack.last().pose(), vc, r, 0.026f, 32,
                        if (be.phase == KeystonePhase.READY) 0xFFE680 else primaryRgb,
                        secondaryRgb,
                        0.72f,
                        notchStep = 4,
                    )
                    poseStack.popPose()
                }
            }
        }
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
            val hs = miniData.heights
            val (sr, sg, sb) = unpackRgb(0x3B3452)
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
                m, vc, 0f, 0.036f, 0f, 0.038f, 0.064f,
                if (be.isReturnGate) 0x72F0FF else primaryRgb, 0.88f,
                rotYRad = (timeSec * 1.4).toFloat(),
            )
            poseStack.pushPose()
            poseStack.translate(0.0, -0.018, 0.0)
            GenesisWorldVfxRenderer.drawCelestialRing(poseStack.last().pose(), vc, 0.145f, 0.009f, 24, primaryRgb, secondaryRgb, 0.65f, notchStep = 4)
            poseStack.popPose()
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
