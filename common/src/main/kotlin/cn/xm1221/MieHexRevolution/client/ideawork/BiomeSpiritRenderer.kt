package cn.xm1221.MieHexRevolution.client.ideawork

import cn.xm1221.MieHexRevolution.Miehex_revolution
import cn.xm1221.MieHexRevolution.api.client.BiomeSpiritRenderContext
import cn.xm1221.MieHexRevolution.api.client.BiomeSpiritRenderHelpers
import cn.xm1221.MieHexRevolution.api.client.BiomeSpiritRenderRegistry
import cn.xm1221.MieHexRevolution.item.BiomeSpiritItem
import cn.xm1221.MieHexRevolution.item.BiomeSpiritMode
import cn.xm1221.MieHexRevolution.item.BiomeSpiritSpec
import cn.xm1221.ideawork.api.biome.BiomeVegetationPreset
import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import com.mojang.math.Axis
import net.minecraft.Util
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.LightTexture
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.client.renderer.texture.TextureAtlasSprite
import net.minecraft.core.Direction
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.minecraft.util.RandomSource
import net.minecraft.world.inventory.InventoryMenu
import net.minecraft.world.item.ItemDisplayContext
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import org.joml.Matrix3f
import org.joml.Matrix4f
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Renders [BiomeSpiritItem] as an animated 3D rotating miniature floating biome island
 * (or floating crystalline embryo when blank) across GUI, hand, ground, and item frames.
 */
object BiomeSpiritRenderer {

    private val WATER_STILL_LOC = ResourceLocation("minecraft", "block/water_still")
    private val GRASS_SIDE_OVERLAY_LOC = ResourceLocation("minecraft", "block/grass_block_side_overlay")
    private val PINK_PETALS_LOC = ResourceLocation("minecraft", "block/pink_petals")
    private val AMETHYST_CLUSTER_LOC = ResourceLocation("minecraft", "block/amethyst_cluster")
    private val POPPY_LOC = ResourceLocation("minecraft", "block/poppy")
    private val DANDELION_LOC = ResourceLocation("minecraft", "block/dandelion")
    private val CORNFLOWER_LOC = ResourceLocation("minecraft", "block/cornflower")
    private val ALLIUM_LOC = ResourceLocation("minecraft", "block/allium")
    private val OXEYE_DAISY_LOC = ResourceLocation("minecraft", "block/oxeye_daisy")
    private val SHORT_GRASS_LOC = ResourceLocation("minecraft", "block/grass")
    private val DEAD_BUSH_LOC = ResourceLocation("minecraft", "block/dead_bush")
    private val VINE_LOC = ResourceLocation("minecraft", "block/vine")
    private val KELP_PLANT_LOC = ResourceLocation("minecraft", "block/kelp_plant")
    private val SEAGRASS_LOC = ResourceLocation("minecraft", "block/seagrass")
    private val TUBE_CORAL_LOC = ResourceLocation("minecraft", "block/tube_coral")
    private val BRAIN_CORAL_LOC = ResourceLocation("minecraft", "block/brain_coral")
    private val FIRE_CORAL_LOC = ResourceLocation("minecraft", "block/fire_coral")
    private val CAVE_VINES_LIT_LOC = ResourceLocation("minecraft", "block/cave_vines_lit")
    private val SPORE_BLOSSOM_LOC = ResourceLocation("minecraft", "block/spore_blossom")
    private val BIG_DRIPLEAF_TOP_LOC = ResourceLocation("minecraft", "block/big_dripleaf_top")

    private var whiteTexLoc: ResourceLocation? = null
    private var whiteTex: DynamicTexture? = null

    fun clearResources() {
        whiteTexLoc?.let { loc ->
            runCatching { Minecraft.getInstance().textureManager.release(loc) }
        }
        whiteTex?.close()
        whiteTexLoc = null
        whiteTex = null
    }

    private fun getWhiteTexture(): ResourceLocation {
        whiteTexLoc?.let { return it }
        val img = NativeImage(2, 2, false)
        for (y in 0 until 2) {
            for (x in 0 until 2) {
                img.setPixelRGBA(x, y, 0xFFFFFFFF.toInt())
            }
        }
        val dyn = DynamicTexture(img)
        dyn.setFilter(false, false)
        val loc = Miehex_revolution.id("dynamic/biome_spirit_white_px")
        Minecraft.getInstance().textureManager.register(loc, dyn)
        whiteTex = dyn
        whiteTexLoc = loc
        return loc
    }

    fun render(
        stack: ItemStack,
        displayContext: ItemDisplayContext,
        leftHand: Boolean,
        poseStack: PoseStack,
        buffer: MultiBufferSource,
        combinedLight: Int,
        combinedOverlay: Int,
        model: net.minecraft.client.resources.model.BakedModel,
    ): Boolean {
        val spec = BiomeSpiritItem.readSpec(stack)
        val colors = BiomeSpiritClientVisuals.resolveColors(spec)
        val timeSec = (Util.getMillis() % 600_000L) / 1000.0
        val spinDeg = ((timeSec * 28.0) % 360.0).toFloat()
        val bob = (sin(timeSec * 2.4) * 0.032).toFloat()

        val effectiveLight = when (displayContext) {
            ItemDisplayContext.GUI, ItemDisplayContext.FIXED -> LightTexture.FULL_BRIGHT
            else -> boostMinLight(combinedLight)
        }

        poseStack.pushPose()
        when (displayContext) {
            ItemDisplayContext.GUI -> {
                poseStack.translate(0f, bob - 0.03f, 0f)
                poseStack.scale(0.96f, 0.96f, 0.96f)
                poseStack.mulPose(Axis.XP.rotationDegrees(26f))
                poseStack.mulPose(Axis.YP.rotationDegrees(spinDeg))
            }
            ItemDisplayContext.FIXED -> {
                poseStack.translate(0f, bob - 0.02f, 0f)
                poseStack.scale(0.92f, 0.92f, 0.92f)
                poseStack.mulPose(Axis.XP.rotationDegrees(22f))
                poseStack.mulPose(Axis.YP.rotationDegrees(spinDeg))
            }
            ItemDisplayContext.GROUND -> {
                poseStack.translate(0f, bob + 0.08f, 0f)
                poseStack.scale(0.62f, 0.62f, 0.62f)
                poseStack.mulPose(Axis.XP.rotationDegrees(14f))
                poseStack.mulPose(Axis.YP.rotationDegrees(spinDeg * 1.25f))
            }
            else -> {
                model.transforms.getTransform(displayContext).apply(leftHand, poseStack)
                poseStack.translate(0f, bob + 0.02f, 0f)
                poseStack.scale(0.85f, 0.85f, 0.85f)
                poseStack.mulPose(Axis.XP.rotationDegrees(18f))
                poseStack.mulPose(Axis.YP.rotationDegrees(spinDeg))
            }
        }

        if (spec.mode == BiomeSpiritMode.BLANK) {
            renderBlankEmbryo(poseStack, buffer, effectiveLight, combinedOverlay, timeSec)
        } else {
            val visuals = BiomeSpiritClientVisuals.resolveIslandVisuals(spec)
            val handledByExtension = tryRenderExtensions(
                stack, spec, visuals, displayContext, leftHand, poseStack, buffer, effectiveLight, combinedOverlay, timeSec,
            )
            if (!handledByExtension) {
                renderFloatingIsland(spec, visuals, poseStack, buffer, effectiveLight, combinedOverlay, timeSec)
            }
        }

        poseStack.popPose()
        return true
    }

    private fun tryRenderExtensions(
        stack: ItemStack,
        spec: BiomeSpiritSpec,
        visuals: BiomeSpiritClientVisuals.ResolvedIslandVisuals,
        displayContext: ItemDisplayContext,
        leftHand: Boolean,
        poseStack: PoseStack,
        buffer: MultiBufferSource,
        light: Int,
        overlay: Int,
        timeSec: Double,
    ): Boolean {
        val extensions = BiomeSpiritRenderRegistry.findMatching(spec)
        if (extensions.isEmpty()) return false
        val s = 0.135f
        val atlas = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS)
        val helpers = object : BiomeSpiritRenderHelpers {
            override fun drawBlockVoxel(
                vc: VertexConsumer,
                state: BlockState,
                x0: Float,
                y0: Float,
                z0: Float,
                x1: Float,
                y1: Float,
                z1: Float,
                light: Int,
            ) {
                BiomeSpiritRenderer.drawBlockVoxel(poseStack.last(), vc, state, visuals.colors, x0, y0, z0, x1, y1, z1, light, overlay, atlas)
            }

            override fun drawUniformBlockCube(
                vc: VertexConsumer,
                state: BlockState,
                cx: Float,
                y0: Float,
                cz: Float,
                size: Float,
                light: Int,
            ) {
                val half = size * 0.5f
                BiomeSpiritRenderer.drawBlockVoxel(
                    poseStack.last(), vc, state, visuals.colors,
                    cx - half, y0, cz - half,
                    cx + half, y0 + size, cz + half,
                    light, overlay, atlas,
                )
            }

            override fun drawWaterBox(
                x0: Float,
                y0: Float,
                z0: Float,
                x1: Float,
                y1: Float,
                z1: Float,
                rgb: Int,
                alpha: Float,
            ) {
                val vc = buffer.getBuffer(RenderType.entityTranslucentCull(InventoryMenu.BLOCK_ATLAS))
                drawSpriteBox(poseStack.last(), vc, atlas.apply(WATER_STILL_LOC), rgb, alpha, x0, y0, z0, x1, y1, z1, light, overlay)
            }

            override fun drawFlatDecal(
                vc: VertexConsumer,
                spriteLoc: ResourceLocation,
                x0: Float,
                y: Float,
                z0: Float,
                x1: Float,
                z1: Float,
                rgb: Int,
                light: Int,
            ) {
                BiomeSpiritRenderer.drawFlatDecal(poseStack.last(), vc, atlas.apply(spriteLoc), rgb, x0, y, z0, x1, z1, light, overlay)
            }

            override fun drawCrossSprite(
                vc: VertexConsumer,
                spriteLoc: ResourceLocation,
                cx: Float,
                y0: Float,
                cz: Float,
                halfW: Float,
                height: Float,
                rgb: Int,
                light: Int,
            ) {
                BiomeSpiritRenderer.drawCrossSprite(poseStack.last(), vc, atlas.apply(spriteLoc), rgb, cx, y0, cz, halfW, height, light, overlay)
            }

            override fun drawColoredCube(
                vc: VertexConsumer,
                x0: Float,
                y0: Float,
                z0: Float,
                x1: Float,
                y1: Float,
                z1: Float,
                rgb: Int,
                alpha: Float,
                light: Int,
            ) {
                BiomeSpiritRenderer.drawColoredCube(poseStack.last(), vc, x0, y0, z0, x1, y1, z1, rgb, alpha, light, overlay)
            }

            override fun drawDefaultIslandBase(
                topState: BlockState,
                underState: BlockState,
                deepState: BlockState,
                includePond: Boolean,
            ) {
                renderStandardIslandBase(
                    topState, underState, deepState, visuals.colors, includePond,
                    poseStack.last(), cutoutBlockBuffer(), buffer, s, light, overlay, atlas, timeSec,
                )
            }

            override fun drawDefaultAuraAndMotes() {
                renderAuraAndMotes(spec, visuals, poseStack, buffer, s, overlay, timeSec)
            }

            override fun drawHexRing(
                radius: Float,
                halfWidth: Float,
                colorA: Int,
                colorB: Int,
                alpha: Float,
                tiltDeg: Float,
                spinSpeedDeg: Double,
            ) {
                poseStack.pushPose()
                poseStack.translate(0f, 0.04f * s, 0f)
                poseStack.mulPose(Axis.ZP.rotationDegrees(tiltDeg))
                poseStack.mulPose(Axis.YP.rotationDegrees(((timeSec * spinSpeedDeg) % 360.0).toFloat()))
                BiomeSpiritRenderer.drawHexRing(
                    poseStack.last(), translucentEffectBuffer(),
                    radius, halfWidth, colorA, colorB, alpha, LightTexture.FULL_BRIGHT, overlay,
                )
                poseStack.popPose()
            }

            override fun cutoutBlockBuffer(): VertexConsumer =
                buffer.getBuffer(RenderType.entityCutoutNoCull(InventoryMenu.BLOCK_ATLAS))

            override fun translucentEffectBuffer(): VertexConsumer =
                buffer.getBuffer(RenderType.entityTranslucentEmissive(getWhiteTexture(), false))
        }

        val ctx = BiomeSpiritRenderContext(
            stack = stack,
            spec = spec,
            colors = visuals.colors,
            biomeId = spec.referenceBiomeId(),
            displayContext = displayContext,
            leftHand = leftHand,
            poseStack = poseStack,
            buffer = buffer,
            light = light,
            overlay = overlay,
            voxelSize = s,
            timeSeconds = timeSec,
            helpers = helpers,
        )
        for (renderer in extensions) {
            if (renderer.render(ctx)) return true
        }
        return false
    }

    private fun renderBlankEmbryo(
        poseStack: PoseStack,
        buffer: MultiBufferSource,
        light: Int,
        overlay: Int,
        timeSec: Double,
    ) {
        val whiteVc = buffer.getBuffer(RenderType.entityTranslucentEmissive(getWhiteTexture(), false))
        val pose = poseStack.last()

        // Inner pulsing media spark
        val pulse = (0.11f + 0.02f * sin(timeSec * 4.2)).toFloat()
        drawOctahedron(pose, whiteVc, 0f, 0.03f, 0f, pulse, pulse * 1.35f, 0xF5E6FF, 0.95f, LightTexture.FULL_BRIGHT, overlay)

        // Outer translucent crystalline diamond
        drawOctahedron(pose, whiteVc, 0f, 0.03f, 0f, 0.22f, 0.30f, 0xB894FF, 0.42f, LightTexture.FULL_BRIGHT, overlay)

        // Two counter-rotating tilted hexagonal arcane rings
        poseStack.pushPose()
        poseStack.translate(0f, 0.03f, 0f)
        poseStack.mulPose(Axis.ZP.rotationDegrees(24f))
        poseStack.mulPose(Axis.YP.rotationDegrees(((timeSec * 40.0) % 360.0).toFloat()))
        drawHexRing(poseStack.last(), whiteVc, 0.34f, 0.024f, 0x9AD8FF, 0xD2A8FF, 0.72f, LightTexture.FULL_BRIGHT, overlay)
        poseStack.popPose()

        poseStack.pushPose()
        poseStack.translate(0f, 0.03f, 0f)
        poseStack.mulPose(Axis.XP.rotationDegrees(-32f))
        poseStack.mulPose(Axis.YP.rotationDegrees(((-timeSec * 52.0) % 360.0).toFloat()))
        drawHexRing(poseStack.last(), whiteVc, 0.29f, 0.018f, 0xE6B8FF, 0x7CE8FF, 0.58f, LightTexture.FULL_BRIGHT, overlay)
        poseStack.popPose()
    }

    private fun renderFloatingIsland(
        spec: BiomeSpiritSpec,
        visuals: BiomeSpiritClientVisuals.ResolvedIslandVisuals,
        poseStack: PoseStack,
        buffer: MultiBufferSource,
        light: Int,
        overlay: Int,
        timeSec: Double,
    ) {
        val mc = Minecraft.getInstance()
        val atlas = mc.getTextureAtlas(InventoryMenu.BLOCK_ATLAS)
        val pose = poseStack.last()
        val colors = visuals.colors

        val topBlock = resolveBlock(visuals.topBlockId, Blocks.GRASS_BLOCK)
        val underBlock = resolveBlock(visuals.underBlockId, Blocks.DIRT)
        val deepBlock = visuals.deepBlockId?.let { resolveBlock(it, Blocks.STONE) }
            ?: resolveDeepBlock(underBlock, visuals.temperature)
        val topState = topBlock.defaultBlockState()
        val underState = underBlock.defaultBlockState()
        val deepState = deepBlock.defaultBlockState()

        val s = 0.135f // Voxel size in item-space units

        if (visuals.isOcean) {
            renderOceanBasin(spec, colors, pose, buffer, s, light, overlay, atlas, timeSec)
        } else {
            val solidVc = buffer.getBuffer(RenderType.entityCutout(InventoryMenu.BLOCK_ATLAS))
            val spriteVc = buffer.getBuffer(RenderType.entityCutoutNoCull(InventoryMenu.BLOCK_ATLAS))
            renderStandardIslandBlocks(
                topState, underState, deepState, colors, !visuals.isDry,
                pose, solidVc, s, light, overlay, atlas,
            )
            // --- 4. Miniature 3D Vegetation / Biome Feature ---
            renderVegetation(spec, visuals, pose, solidVc, spriteVc, s, light, overlay, atlas)
            // --- 5. Translucent Water Pool (corner 1, 1) drawn after all cutout geometry ---
            if (!visuals.isDry) {
                renderStandardIslandPond(colors, pose, buffer, s, light, overlay, atlas, timeSec)
            }
        }

        // --- 6. Dynamic Atmospheric Halo, Hexagonal Ring, Climate Motes & Fauna Wisps ---
        renderAuraAndMotes(spec, visuals, poseStack, buffer, s, overlay, timeSec)
    }

    private fun renderStandardIslandBase(
        topState: BlockState,
        underState: BlockState,
        deepState: BlockState,
        colors: BiomeSpiritSpec.DisplayColors,
        includePond: Boolean,
        pose: PoseStack.Pose,
        cutoutVc: VertexConsumer,
        buffer: MultiBufferSource,
        s: Float,
        light: Int,
        overlay: Int,
        atlas: java.util.function.Function<ResourceLocation, TextureAtlasSprite>,
        timeSec: Double,
    ) {
        renderStandardIslandBlocks(
            topState, underState, deepState, colors, includePond,
            pose, cutoutVc, s, light, overlay, atlas,
        )
        if (includePond) {
            renderStandardIslandPond(colors, pose, buffer, s, light, overlay, atlas, timeSec)
        }
    }

    private fun renderStandardIslandBlocks(
        topState: BlockState,
        underState: BlockState,
        deepState: BlockState,
        colors: BiomeSpiritSpec.DisplayColors,
        includePond: Boolean,
        pose: PoseStack.Pose,
        cutoutVc: VertexConsumer,
        s: Float,
        light: Int,
        overlay: Int,
        atlas: java.util.function.Function<ResourceLocation, TextureAtlasSprite>,
    ) {
        // --- 1. Tapered Underside Spire (y = -1.75..-0.96, flush with center subsurface bottom) ---
        drawBlockVoxel(
            pose, cutoutVc, deepState, colors,
            -0.38f * s, -1.75f * s, -0.38f * s,
            0.38f * s, -0.96f * s, 0.38f * s,
            light, overlay, atlas,
            skipFaces = setOf(Direction.UP),
        )

        // --- 2. Subsurface Cross Layer (y = -1..0) ---
        for (ix in -1..1) {
            for (iz in -1..1) {
                if (abs(ix) + abs(iz) > 1) continue
                val x0 = (ix - 0.5f) * s
                val z0 = (iz - 0.5f) * s
                val depth = if (ix == 0 && iz == 0) 0.96f else 0.72f
                val skip = mutableSetOf(Direction.UP)
                if (ix == 1) skip.add(Direction.WEST)
                if (ix == -1) skip.add(Direction.EAST)
                if (iz == 1) skip.add(Direction.NORTH)
                if (iz == -1) skip.add(Direction.SOUTH)
                drawBlockVoxel(
                    pose, cutoutVc, underState, colors,
                    x0, -depth * s, z0,
                    x0 + s, 0f, z0 + s,
                    light, overlay, atlas,
                    skipFaces = skip,
                )
            }
        }

        // --- 3. 3x3 Surface Layer (y = 0..1) ---
        fun surfaceHeight(cx: Int, cz: Int): Float = when {
            cx == 1 && cz == 1 && includePond -> 0.28f * s
            cx == -1 && cz == -1 -> 1.18f * s
            !includePond && cx == 1 && cz == 1 -> 0.84f * s
            else -> s
        }
        val neighborDirs = arrayOf(
            Triple(-1, 0, Direction.WEST),
            Triple(1, 0, Direction.EAST),
            Triple(0, -1, Direction.NORTH),
            Triple(0, 1, Direction.SOUTH),
        )
        for (ix in -1..1) {
            for (iz in -1..1) {
                val x0 = (ix - 0.5f) * s
                val z0 = (iz - 0.5f) * s
                val skip = mutableSetOf<Direction>()
                if (abs(ix) + abs(iz) <= 1) skip.add(Direction.DOWN)
                if (ix == 1 && iz == 1 && includePond) {
                    skip.add(Direction.WEST)
                    skip.add(Direction.NORTH)
                    // Pond basin floor
                    drawBlockVoxel(
                        pose, cutoutVc, underState, colors,
                        x0, -0.15f * s, z0,
                        x0 + s, 0.28f * s, z0 + s,
                        light, overlay, atlas,
                        skipFaces = skip,
                    )
                } else {
                    val hTop = surfaceHeight(ix, iz)
                    for ((dx, dz, dir) in neighborDirs) {
                        val nx = ix + dx
                        val nz = iz + dz
                        if (nx in -1..1 && nz in -1..1 && surfaceHeight(nx, nz) >= hTop) {
                            skip.add(dir)
                        }
                    }
                    drawBlockVoxel(
                        pose, cutoutVc, topState, colors,
                        x0, 0f, z0,
                        x0 + s, hTop, z0 + s,
                        light, overlay, atlas,
                        skipFaces = skip,
                    )
                }
            }
        }

    }

    private fun renderStandardIslandPond(
        colors: BiomeSpiritSpec.DisplayColors,
        pose: PoseStack.Pose,
        buffer: MultiBufferSource,
        s: Float,
        light: Int,
        overlay: Int,
        atlas: java.util.function.Function<ResourceLocation, TextureAtlasSprite>,
        timeSec: Double,
    ) {
        val translucentAtlasVc = buffer.getBuffer(RenderType.entityTranslucentCull(InventoryMenu.BLOCK_ATLAS))
        val waterSprite = atlas.apply(WATER_STILL_LOC)
        val waterBob = (sin(timeSec * 3.1) * 0.03f * s).toFloat()
        val wx0 = 0.5f * s
        val wz0 = 0.5f * s
        val pad = 0.016f * s
        drawSpriteBox(
            pose, translucentAtlasVc, waterSprite, colors.waterRgb, 0.84f,
            wx0 + pad, 0.28f * s + pad, wz0 + pad,
            wx0 + s - pad, 0.86f * s + waterBob, wz0 + s - pad,
            light, overlay,
            skipFaces = setOf(Direction.WEST, Direction.NORTH, Direction.DOWN),
        )
    }

    private fun renderAuraAndMotes(
        spec: BiomeSpiritSpec,
        visuals: BiomeSpiritClientVisuals.ResolvedIslandVisuals,
        poseStack: PoseStack,
        buffer: MultiBufferSource,
        s: Float,
        overlay: Int,
        timeSec: Double,
    ) {
        val colors = visuals.colors
        val whiteVc = buffer.getBuffer(RenderType.entityTranslucentEmissive(getWhiteTexture(), false))
        val pose = poseStack.last()

        // Rotating sky-to-fog hexagonal aura ring encircling the floating island
        poseStack.pushPose()
        poseStack.translate(0f, 0.04f * s, 0f)
        poseStack.mulPose(Axis.ZP.rotationDegrees(11f))
        poseStack.mulPose(Axis.YP.rotationDegrees(((-timeSec * 22.0) % 360.0).toFloat()))
        drawHexRing(
            poseStack.last(), whiteVc,
            radius = 2.48f * s,
            halfWidth = 0.14f * s,
            colorA = colors.skyRgb,
            colorB = colors.fogRgb,
            alpha = 0.56f,
            light = LightTexture.FULL_BRIGHT,
            overlay = overlay,
        )
        poseStack.popPose()

        // Weather / atmosphere motes drifting around the island
        val refPath = spec.referenceBiomeId()?.path
        renderAtmosphereMotes(
            pose, whiteVc, colors, refPath, visuals.vegetationPreset,
            visuals.temperature, visuals.downfall, visuals.hasPrecipitation, s, timeSec, overlay,
        )

        // Golden fauna spirit wisps orbiting for sealed mob spawns
        if (spec.mobSpawns.isNotEmpty()) {
            val count = spec.mobSpawns.size.coerceAtMost(4)
            for (i in 0 until count) {
                val angle = timeSec * 1.9 + i * (2.0 * PI / count)
                val r = 2.05f * s
                val mx = (cos(angle) * r).toFloat()
                val mz = (sin(angle) * r).toFloat()
                val my = (0.75f + 0.35f * sin(timeSec * 3.2 + i * 1.7)).toFloat() * s
                drawColoredCube(
                    pose, whiteVc,
                    mx - 0.14f * s, my - 0.14f * s, mz - 0.14f * s,
                    mx + 0.14f * s, my + 0.14f * s, mz + 0.14f * s,
                    0xFFD866, 0.92f, LightTexture.FULL_BRIGHT, overlay,
                )
            }
        }
    }

    private fun renderOceanBasin(
        spec: BiomeSpiritSpec,
        colors: BiomeSpiritSpec.DisplayColors,
        pose: PoseStack.Pose,
        buffer: MultiBufferSource,
        s: Float,
        light: Int,
        overlay: Int,
        atlas: java.util.function.Function<ResourceLocation, TextureAtlasSprite>,
        timeSec: Double,
    ) {
        val solidVc = buffer.getBuffer(RenderType.entityCutout(InventoryMenu.BLOCK_ATLAS))
        val spriteVc = buffer.getBuffer(RenderType.entityCutoutNoCull(InventoryMenu.BLOCK_ATLAS))
        val refPath = spec.referenceBiomeId()?.path ?: "ocean"
        val isWarm = refPath.contains("warm") || refPath.contains("lukewarm")
        val isFrozen = refPath.contains("frozen")

        val seabedState = when {
            isWarm -> Blocks.SAND.defaultBlockState()
            isFrozen -> Blocks.GRAVEL.defaultBlockState()
            else -> Blocks.SAND.defaultBlockState()
        }
        val deepState = when {
            isWarm -> Blocks.SANDSTONE.defaultBlockState()
            isFrozen -> Blocks.PACKED_ICE.defaultBlockState()
            else -> Blocks.STONE.defaultBlockState()
        }

        // Tapered seabed underside (flush at -0.90s with center subsurface bottom)
        drawBlockVoxel(
            pose, solidVc, deepState, colors,
            -0.38f * s, -1.65f * s, -0.38f * s,
            0.38f * s, -0.90f * s, 0.38f * s,
            light, overlay, atlas,
            skipFaces = setOf(Direction.UP),
        )
        for (ix in -1..1) {
            for (iz in -1..1) {
                if (abs(ix) + abs(iz) > 1) continue
                val x0 = (ix - 0.5f) * s
                val z0 = (iz - 0.5f) * s
                val depth = if (ix == 0 && iz == 0) 0.90f else 0.68f
                val skip = mutableSetOf(Direction.UP)
                if (ix == 1) skip.add(Direction.WEST)
                if (ix == -1) skip.add(Direction.EAST)
                if (iz == 1) skip.add(Direction.NORTH)
                if (iz == -1) skip.add(Direction.SOUTH)
                drawBlockVoxel(
                    pose, solidVc, deepState, colors,
                    x0, -depth * s, z0,
                    x0 + s, -0.15f * s, z0 + s,
                    light, overlay, atlas,
                    skipFaces = skip,
                )
            }
        }

        // 3x3 seabed floor slab (y = -0.15s .. 0.26s)
        for (ix in -1..1) {
            for (iz in -1..1) {
                val x0 = (ix - 0.5f) * s
                val z0 = (iz - 0.5f) * s
                val skip = mutableSetOf<Direction>()
                if (abs(ix) + abs(iz) <= 1) skip.add(Direction.DOWN)
                if (ix > -1) skip.add(Direction.WEST)
                if (ix < 1) skip.add(Direction.EAST)
                if (iz > -1) skip.add(Direction.NORTH)
                if (iz < 1) skip.add(Direction.SOUTH)
                drawBlockVoxel(
                    pose, solidVc, seabedState, colors,
                    x0, -0.15f * s, z0,
                    x0 + s, 0.26f * s, z0 + s,
                    light, overlay, atlas,
                    skipFaces = skip,
                )
            }
        }

        // Biome-specific ocean centerpiece (drawn before translucent water so coral/kelp show through!)
        when {
            isWarm -> {
                // Coral reef cubes (strict 1:1:1 cubes) + vibrant coral fans
                val brainCoral = Blocks.BRAIN_CORAL_BLOCK.defaultBlockState()
                val tubeCoral = Blocks.TUBE_CORAL_BLOCK.defaultBlockState()
                val c1 = 0.62f * s
                drawBlockVoxel(pose, solidVc, brainCoral, colors, -1.18f * s, 0.26f * s, -1.15f * s, -1.18f * s + c1, 0.26f * s + c1, -1.15f * s + c1, light, overlay, atlas, skipFaces = setOf(Direction.DOWN))
                val c2 = 0.52f * s
                drawBlockVoxel(pose, solidVc, tubeCoral, colors, 0.45f * s, 0.26f * s, -0.95f * s, 0.45f * s + c2, 0.26f * s + c2, -0.95f * s + c2, light, overlay, atlas, skipFaces = setOf(Direction.DOWN))
                drawCrossSprite(pose, spriteVc, atlas.apply(TUBE_CORAL_LOC), 0xFFFFFF, -0.86f * s, 0.26f * s + c1, -0.84f * s, 0.34f * s, 0.55f * s, LightTexture.FULL_BRIGHT, overlay)
                drawCrossSprite(pose, spriteVc, atlas.apply(FIRE_CORAL_LOC), 0xFFFFFF, 0.12f * s, 0.26f * s, 0.35f * s, 0.36f * s, 0.62f * s, LightTexture.FULL_BRIGHT, overlay)
                drawCrossSprite(pose, spriteVc, atlas.apply(BRAIN_CORAL_LOC), 0xFFFFFF, -0.55f * s, 0.26f * s, 0.62f * s, 0.34f * s, 0.55f * s, LightTexture.FULL_BRIGHT, overlay)
            }
            isFrozen -> {
                // Floating 1:1:1 packed ice + blue ice iceberg rising above the frozen water (non-intersecting)
                val packed = Blocks.PACKED_ICE.defaultBlockState()
                val blueIce = Blocks.BLUE_ICE.defaultBlockState()
                val snow = Blocks.SNOW_BLOCK.defaultBlockState()
                val iceA = 0.92f * s
                drawBlockVoxel(pose, solidVc, packed, colors, -1.15f * s, 0.62f * s, -1.15f * s, -1.15f * s + iceA, 0.62f * s + iceA, -1.15f * s + iceA, light, overlay, atlas)
                val iceB = 0.68f * s
                drawBlockVoxel(pose, solidVc, blueIce, colors, -0.22f * s, 0.85f * s, -0.82f * s, -0.22f * s + iceB, 0.85f * s + iceB, -0.82f * s + iceB, light, overlay, atlas)
                val cap = 0.60f * s
                drawBlockVoxel(pose, solidVc, snow, colors, -1.00f * s, 0.62f * s + iceA, -1.00f * s, -1.00f * s + cap, 0.62f * s + iceA + 0.26f * s, -1.00f * s + cap, light, overlay, atlas, skipFaces = setOf(Direction.DOWN))
                // Small drifting ice floe
                drawBlockVoxel(pose, solidVc, packed, colors, 0.38f * s, 0.78f * s, 0.35f * s, 1.12f * s, 1.18f * s, 1.08f * s, light, overlay, atlas)
            }
            else -> {
                // Classic Ocean: tiny rocky sandbar + underwater swaying kelp & seagrass
                val stone = Blocks.STONE.defaultBlockState()
                val rock = 0.64f * s
                drawBlockVoxel(pose, solidVc, stone, colors, -1.20f * s, 0.26f * s, -1.18f * s, -1.20f * s + rock, 0.26f * s + rock, -1.18f * s + rock, light, overlay, atlas, skipFaces = setOf(Direction.DOWN))
                val kelpSprite = atlas.apply(KELP_PLANT_LOC)
                val grassSprite = atlas.apply(SEAGRASS_LOC)
                drawCrossSprite(pose, spriteVc, kelpSprite, 0xFFFFFF, 0.45f * s, 0.26f * s, -0.45f * s, 0.32f * s, 0.92f * s, light, overlay)
                drawCrossSprite(pose, spriteVc, kelpSprite, 0xFFFFFF, -0.35f * s, 0.26f * s, 0.55f * s, 0.30f * s, 0.78f * s, light, overlay)
                drawCrossSprite(pose, spriteVc, grassSprite, 0xFFFFFF, 0.58f * s, 0.26f * s, 0.52f * s, 0.34f * s, 0.52f * s, light, overlay)
            }
        }

        // Full 3x3 translucent animated water volume
        val translucentAtlasVc = buffer.getBuffer(RenderType.entityTranslucentCull(InventoryMenu.BLOCK_ATLAS))
        val waterSprite = atlas.apply(WATER_STILL_LOC)
        val wave = (sin(timeSec * 2.8) * 0.035f * s).toFloat()
        drawSpriteBox(
            pose, translucentAtlasVc, waterSprite, colors.waterRgb, 0.72f,
            -1.47f * s, 0.278f * s, -1.47f * s,
            1.47f * s, 1.06f * s + wave, 1.47f * s,
            light, overlay,
            skipFaces = setOf(Direction.DOWN),
        )
    }

    private fun renderVegetation(
        spec: BiomeSpiritSpec,
        visuals: BiomeSpiritClientVisuals.ResolvedIslandVisuals,
        pose: PoseStack.Pose,
        solidVc: VertexConsumer,
        spriteVc: VertexConsumer,
        s: Float,
        light: Int,
        overlay: Int,
        atlas: java.util.function.Function<ResourceLocation, TextureAtlasSprite>,
    ) {
        val colors = visuals.colors
        val veg = visuals.vegetationPreset
        val refBiome = spec.referenceBiomeId()
        val refPath = refBiome?.path

        if (refPath == "deep_dark" && spec.vegetationPreset == BiomeVegetationPreset.INHERIT) {
            // Keep Deep Dark sculk catalyst and amethyst block as strict 1:1:1 uniform cubes (no stretching)
            val catalyst = Blocks.SCULK_CATALYST.defaultBlockState()
            val crystal = Blocks.AMETHYST_BLOCK.defaultBlockState()
            val catSize = 0.68f * s
            drawBlockVoxel(
                pose, solidVc, catalyst, colors,
                -1.30f * s, 1.18f * s, -1.30f * s,
                -1.30f * s + catSize, 1.18f * s + catSize, -1.30f * s + catSize,
                light, overlay, atlas,
                skipFaces = setOf(Direction.DOWN),
            )
            val crySize = 0.56f * s
            drawBlockVoxel(
                pose, solidVc, crystal, colors,
                -0.38f * s, 1.00f * s, -1.08f * s,
                -0.38f * s + crySize, 1.00f * s + crySize, -1.08f * s + crySize,
                LightTexture.FULL_BRIGHT, overlay, atlas,
                skipFaces = setOf(Direction.DOWN),
            )
            return
        }

        if (refPath == "lush_caves" && spec.vegetationPreset == BiomeVegetationPreset.INHERIT) {
            // Authentic Lush Caves: flowering azalea bush, azalea leaves, glowing cave berries & big dripleaf (no wool!)
            val flowAzalea = Blocks.FLOWERING_AZALEA_LEAVES.defaultBlockState()
            val azalea = Blocks.AZALEA_LEAVES.defaultBlockState()
            val bushA = 0.64f * s
            drawBlockVoxel(
                pose, solidVc, flowAzalea, colors,
                -1.26f * s, 1.18f * s, -1.26f * s,
                -1.26f * s + bushA, 1.18f * s + bushA, -1.26f * s + bushA,
                light, overlay, atlas,
                skipFaces = setOf(Direction.DOWN),
            )
            val bushB = 0.48f * s
            drawBlockVoxel(
                pose, solidVc, azalea, colors,
                -0.68f * s, 1.00f * s, -1.10f * s,
                -0.68f * s + bushB, 1.00f * s + bushB, -1.10f * s + bushB,
                light, overlay, atlas,
                skipFaces = setOf(Direction.DOWN),
            )
            // Glowing cave vine with glow berries + spore blossom + dripleaf pad
            drawCrossSprite(pose, spriteVc, atlas.apply(CAVE_VINES_LIT_LOC), 0xFFFFFF, 0.25f * s, 1.00f * s, -0.68f * s, 0.34f * s, 0.88f * s, LightTexture.FULL_BRIGHT, overlay)
            drawCrossSprite(pose, spriteVc, atlas.apply(SPORE_BLOSSOM_LOC), 0xFFFFFF, -0.78f * s, 1.00f * s, 0.38f * s, 0.36f * s, 0.56f * s, LightTexture.FULL_BRIGHT, overlay)
            drawFlatDecal(pose, spriteVc, atlas.apply(BIG_DRIPLEAF_TOP_LOC), 0xFFFFFF, -0.30f * s, 1.435f * s, 0.15f * s, 0.34f * s, 0.78f * s, light, overlay)
            drawBlockVoxel(pose, solidVc, Blocks.MOSS_BLOCK.defaultBlockState(), colors, -0.04f * s, 1.00f * s, 0.40f * s, 0.08f * s, 1.42f * s, 0.52f * s, light, overlay, atlas, skipFaces = setOf(Direction.DOWN, Direction.UP))
            return
        }

        if (refPath == "plains" && spec.vegetationPreset == BiomeVegetationPreset.INHERIT) {
            // Open sunny plains: tinted grass tufts + scattered wildflowers (no tree crowding)
            val grassSprite = atlas.apply(SHORT_GRASS_LOC)
            drawCrossSprite(pose, spriteVc, grassSprite, colors.grassRgb, -0.82f * s, 1.18f * s, -0.82f * s, 0.42f * s, 0.65f * s, light, overlay)
            drawCrossSprite(pose, spriteVc, grassSprite, colors.grassRgb, 0.18f * s, 1.00f * s, -0.78f * s, 0.38f * s, 0.58f * s, light, overlay)
            drawCrossSprite(pose, spriteVc, grassSprite, colors.grassRgb, -0.82f * s, 1.00f * s, 0.28f * s, 0.38f * s, 0.58f * s, light, overlay)
            drawCrossSprite(pose, spriteVc, atlas.apply(DANDELION_LOC), 0xFFFFFF, -0.15f * s, 1.00f * s, -0.10f * s, 0.34f * s, 0.62f * s, light, overlay)
            drawCrossSprite(pose, spriteVc, atlas.apply(POPPY_LOC), 0xFFFFFF, -0.85f * s, 1.00f * s, 0.85f * s, 0.34f * s, 0.62f * s, light, overlay)
            drawCrossSprite(pose, spriteVc, atlas.apply(OXEYE_DAISY_LOC), 0xFFFFFF, 0.82f * s, 1.00f * s, -0.78f * s, 0.34f * s, 0.62f * s, light, overlay)
            return
        }

        // Base anchor on the raised corner (-1, -1) -> flush with top surface (-s, 1.18s, -s)
        val tx = -0.82f * s
        val tz = -0.82f * s
        val ty = 1.18f * s

        when (veg) {
            BiomeVegetationPreset.NONE -> Unit

            BiomeVegetationPreset.OAK_FOREST, BiomeVegetationPreset.INHERIT -> {
                val log = Blocks.OAK_LOG.defaultBlockState()
                val leaves = Blocks.OAK_LEAVES.defaultBlockState()
                drawBlockVoxel(pose, solidVc, log, colors, tx - 0.18f * s, ty, tz - 0.18f * s, tx + 0.18f * s, ty + 1.15f * s, tz + 0.18f * s, light, overlay, atlas, skipFaces = setOf(Direction.DOWN))
                drawBlockVoxel(pose, solidVc, leaves, colors, tx - 0.65f * s, ty + 0.85f * s, tz - 0.65f * s, tx + 0.65f * s, ty + 1.60f * s, tz + 0.65f * s, light, overlay, atlas)
                drawBlockVoxel(pose, solidVc, leaves, colors, tx - 0.42f * s, ty + 1.60f * s, tz - 0.42f * s, tx + 0.42f * s, ty + 2.02f * s, tz + 0.42f * s, light, overlay, atlas, skipFaces = setOf(Direction.DOWN))
                // Forest companion mini birch sapling + woodland poppy
                if (refPath == "forest") {
                    val bLog = Blocks.BIRCH_LOG.defaultBlockState()
                    val bLeaves = Blocks.BIRCH_LEAVES.defaultBlockState()
                    val bx = 0.72f * s
                    val bz = -0.72f * s
                    drawBlockVoxel(pose, solidVc, bLog, colors, bx - 0.13f * s, 1.00f * s, bz - 0.13f * s, bx + 0.13f * s, 1.82f * s, bz + 0.13f * s, light, overlay, atlas, skipFaces = setOf(Direction.DOWN))
                    drawBlockVoxel(pose, solidVc, bLeaves, colors, bx - 0.42f * s, 1.62f * s, bz - 0.42f * s, bx + 0.42f * s, 2.24f * s, bz + 0.42f * s, light, overlay, atlas)
                    drawCrossSprite(pose, spriteVc, atlas.apply(POPPY_LOC), 0xFFFFFF, -0.78f * s, 1.00f * s, 0.58f * s, 0.30f * s, 0.56f * s, light, overlay)
                }
            }

            BiomeVegetationPreset.BIRCH_FOREST -> {
                val log = Blocks.BIRCH_LOG.defaultBlockState()
                val leaves = Blocks.BIRCH_LEAVES.defaultBlockState()
                drawBlockVoxel(pose, solidVc, log, colors, tx - 0.17f * s, ty, tz - 0.17f * s, tx + 0.17f * s, ty + 1.25f * s, tz + 0.17f * s, light, overlay, atlas, skipFaces = setOf(Direction.DOWN))
                drawBlockVoxel(pose, solidVc, leaves, colors, tx - 0.60f * s, ty + 0.95f * s, tz - 0.60f * s, tx + 0.60f * s, ty + 1.70f * s, tz + 0.60f * s, light, overlay, atlas)
                drawBlockVoxel(pose, solidVc, leaves, colors, tx - 0.36f * s, ty + 1.70f * s, tz - 0.36f * s, tx + 0.36f * s, ty + 2.10f * s, tz + 0.36f * s, light, overlay, atlas, skipFaces = setOf(Direction.DOWN))
            }

            BiomeVegetationPreset.SPRUCE_TAIGA -> {
                val log = Blocks.SPRUCE_LOG.defaultBlockState()
                val leaves = Blocks.SPRUCE_LEAVES.defaultBlockState()
                drawBlockVoxel(pose, solidVc, log, colors, tx - 0.18f * s, ty, tz - 0.18f * s, tx + 0.18f * s, ty + 0.9f * s, tz + 0.18f * s, light, overlay, atlas, skipFaces = setOf(Direction.DOWN))
                drawBlockVoxel(pose, solidVc, leaves, colors, tx - 0.64f * s, ty + 0.55f * s, tz - 0.64f * s, tx + 0.64f * s, ty + 1.14f * s, tz + 0.64f * s, light, overlay, atlas)
                drawBlockVoxel(pose, solidVc, leaves, colors, tx - 0.44f * s, ty + 1.14f * s, tz - 0.44f * s, tx + 0.44f * s, ty + 1.68f * s, tz + 0.44f * s, light, overlay, atlas, skipFaces = setOf(Direction.DOWN))
                drawBlockVoxel(pose, solidVc, leaves, colors, tx - 0.22f * s, ty + 1.68f * s, tz - 0.22f * s, tx + 0.22f * s, ty + 2.18f * s, tz + 0.22f * s, light, overlay, atlas, skipFaces = setOf(Direction.DOWN))
            }

            BiomeVegetationPreset.CHERRY_GROVE -> {
                val log = Blocks.CHERRY_LOG.defaultBlockState()
                val leaves = Blocks.CHERRY_LEAVES.defaultBlockState()
                // Slightly curved cherry trunk + non-overlapping side bough
                drawBlockVoxel(pose, solidVc, log, colors, tx - 0.17f * s, ty, tz - 0.17f * s, tx + 0.17f * s, ty + 0.95f * s, tz + 0.17f * s, light, overlay, atlas, skipFaces = setOf(Direction.DOWN, Direction.UP))
                drawBlockVoxel(pose, solidVc, log, colors, tx + 0.17f * s, ty + 0.65f * s, tz - 0.14f * s, tx + 0.42f * s, ty + 0.95f * s, tz + 0.16f * s, light, overlay, atlas, skipFaces = setOf(Direction.WEST, Direction.UP))
                // Wide fluffy pink cherry blossom canopy (untinted pure cherry pink)
                drawBlockVoxel(pose, solidVc, leaves, colors, tx - 0.62f * s, ty + 0.95f * s, tz - 0.68f * s, tx + 0.92f * s, ty + 1.68f * s, tz + 0.72f * s, light, overlay, atlas)
                drawBlockVoxel(pose, solidVc, leaves, colors, tx - 0.25f * s, ty + 1.68f * s, tz - 0.48f * s, tx + 0.68f * s, ty + 2.12f * s, tz + 0.48f * s, light, overlay, atlas, skipFaces = setOf(Direction.DOWN))
                // Ground pink petals carpets resting gently above grass tiles
                val petalSprite = atlas.apply(PINK_PETALS_LOC)
                val petalY = 1.018f * s
                drawFlatDecal(pose, spriteVc, petalSprite, 0xFFFFFF, -0.45f * s, petalY, -0.45f * s, 0.42f * s, 0.42f * s, light, overlay)
                drawFlatDecal(pose, spriteVc, petalSprite, 0xFFFFFF, -1.40f * s, petalY, 0.55f * s, -0.58f * s, 1.38f * s, light, overlay)
                drawFlatDecal(pose, spriteVc, petalSprite, 0xFFFFFF, 0.55f * s, petalY, -1.38f * s, 1.38f * s, -0.56f * s, light, overlay)
            }

            BiomeVegetationPreset.JUNGLE -> {
                val log = Blocks.JUNGLE_LOG.defaultBlockState()
                val leaves = Blocks.JUNGLE_LEAVES.defaultBlockState()
                drawBlockVoxel(pose, solidVc, log, colors, tx - 0.22f * s, ty, tz - 0.22f * s, tx + 0.22f * s, ty + 1.55f * s, tz + 0.22f * s, light, overlay, atlas, skipFaces = setOf(Direction.DOWN))
                drawBlockVoxel(pose, solidVc, leaves, colors, tx - 0.78f * s, ty + 1.32f * s, tz - 0.78f * s, tx + 0.78f * s, ty + 1.94f * s, tz + 0.78f * s, light, overlay, atlas)
                drawBlockVoxel(pose, solidVc, leaves, colors, tx - 0.46f * s, ty + 1.94f * s, tz - 0.46f * s, tx + 0.46f * s, ty + 2.28f * s, tz + 0.46f * s, light, overlay, atlas, skipFaces = setOf(Direction.DOWN))
                // Hanging jungle vines & dense undergrowth fern/grass
                val vineSprite = atlas.apply(VINE_LOC)
                drawCrossSprite(pose, spriteVc, vineSprite, colors.foliageRgb, tx + 0.56f * s, ty + 0.45f * s, tz + 0.42f * s, 0.24f * s, 0.90f * s, light, overlay)
                drawCrossSprite(pose, spriteVc, vineSprite, colors.foliageRgb, tx - 0.52f * s, ty + 0.55f * s, tz + 0.46f * s, 0.24f * s, 0.80f * s, light, overlay)
                drawCrossSprite(pose, spriteVc, atlas.apply(SHORT_GRASS_LOC), colors.grassRgb, 0.55f * s, 1.00f * s, -0.65f * s, 0.36f * s, 0.62f * s, light, overlay)
            }

            BiomeVegetationPreset.FLOWER_MEADOW -> {
                // Real Minecraft wildflowers & grass tufts (zero wool!)
                val grassSprite = atlas.apply(SHORT_GRASS_LOC)
                drawCrossSprite(pose, spriteVc, grassSprite, colors.grassRgb, tx, ty, tz, 0.44f * s, 0.68f * s, light, overlay)
                drawCrossSprite(pose, spriteVc, atlas.apply(POPPY_LOC), 0xFFFFFF, tx + 0.26f * s, ty, tz - 0.16f * s, 0.34f * s, 0.66f * s, light, overlay)
                drawCrossSprite(pose, spriteVc, atlas.apply(DANDELION_LOC), 0xFFFFFF, 0.28f * s, 1.00f * s, -0.72f * s, 0.36f * s, 0.68f * s, light, overlay)
                drawCrossSprite(pose, spriteVc, atlas.apply(CORNFLOWER_LOC), 0xFFFFFF, -0.72f * s, 1.00f * s, 0.42f * s, 0.36f * s, 0.68f * s, light, overlay)
                drawCrossSprite(pose, spriteVc, atlas.apply(ALLIUM_LOC), 0xFFFFFF, -0.10f * s, 1.00f * s, 0.08f * s, 0.36f * s, 0.70f * s, light, overlay)
            }

            BiomeVegetationPreset.MUSHROOM_ISLAND -> {
                val stem = Blocks.MUSHROOM_STEM.defaultBlockState()
                val redCap = Blocks.RED_MUSHROOM_BLOCK.defaultBlockState()
                val brownCap = Blocks.BROWN_MUSHROOM_BLOCK.defaultBlockState()
                drawBlockVoxel(pose, solidVc, stem, colors, tx - 0.20f * s, ty, tz - 0.20f * s, tx + 0.20f * s, ty + 0.95f * s, tz + 0.20f * s, light, overlay, atlas, skipFaces = setOf(Direction.DOWN, Direction.UP))
                drawBlockVoxel(pose, solidVc, redCap, colors, tx - 0.65f * s, ty + 0.95f * s, tz - 0.65f * s, tx + 0.65f * s, ty + 1.65f * s, tz + 0.65f * s, light, overlay, atlas)
                // Small companion brown mushroom
                drawBlockVoxel(pose, solidVc, stem, colors, 0.08f * s, 1.0f * s, -0.78f * s, 0.28f * s, 1.42f * s, -0.58f * s, light, overlay, atlas, skipFaces = setOf(Direction.DOWN, Direction.UP))
                drawBlockVoxel(pose, solidVc, brownCap, colors, -0.10f * s, 1.42f * s, -0.96f * s, 0.46f * s, 1.68f * s, -0.40f * s, light, overlay, atlas)
            }

            BiomeVegetationPreset.AMETHYST_CRYSTALS -> {
                val crystal = Blocks.AMETHYST_BLOCK.defaultBlockState()
                val mainSize = 0.62f * s
                val sideSize = 0.44f * s
                drawBlockVoxel(pose, solidVc, crystal, colors, tx - mainSize * 0.5f, ty, tz - mainSize * 0.5f, tx + mainSize * 0.5f, ty + mainSize, tz + mainSize * 0.5f, LightTexture.FULL_BRIGHT, overlay, atlas, skipFaces = setOf(Direction.DOWN))
                drawBlockVoxel(pose, solidVc, crystal, colors, -0.80f * s, 1.0f * s, 0.25f * s, -0.80f * s + sideSize, 1.0f * s + sideSize, 0.25f * s + sideSize, LightTexture.FULL_BRIGHT, overlay, atlas, skipFaces = setOf(Direction.DOWN))
                // Crossed amethyst cluster sprite atop the base crystal cube
                val clusterSprite = atlas.apply(AMETHYST_CLUSTER_LOC)
                drawCrossSprite(pose, spriteVc, clusterSprite, 0xFFFFFF, tx, ty + mainSize, tz, 0.38f * s, 0.72f * s, LightTexture.FULL_BRIGHT, overlay)
            }

            BiomeVegetationPreset.BAMBOO -> {
                val bamboo = Blocks.BAMBOO_BLOCK.defaultBlockState()
                val leaves = Blocks.OAK_LEAVES.defaultBlockState()
                drawBlockVoxel(pose, solidVc, bamboo, colors, tx - 0.14f * s, ty, tz - 0.14f * s, tx + 0.14f * s, ty + 1.95f * s, tz + 0.14f * s, light, overlay, atlas, skipFaces = setOf(Direction.DOWN))
                drawBlockVoxel(pose, solidVc, bamboo, colors, tx + 0.28f * s, ty, tz + 0.12f * s, tx + 0.50f * s, ty + 1.45f * s, tz + 0.34f * s, light, overlay, atlas, skipFaces = setOf(Direction.DOWN))
                drawBlockVoxel(pose, solidVc, leaves, colors, tx - 0.38f * s, ty + 1.60f * s, tz - 0.38f * s, tx + 0.38f * s, ty + 2.02f * s, tz + 0.38f * s, light, overlay, atlas)
            }

            BiomeVegetationPreset.SWAMP_REEDS -> {
                val log = Blocks.DARK_OAK_LOG.defaultBlockState()
                val leaves = Blocks.OAK_LEAVES.defaultBlockState()
                drawBlockVoxel(pose, solidVc, log, colors, tx - 0.18f * s, ty, tz - 0.18f * s, tx + 0.18f * s, ty + 1.05f * s, tz + 0.18f * s, light, overlay, atlas, skipFaces = setOf(Direction.DOWN))
                drawBlockVoxel(pose, solidVc, leaves, colors, tx - 0.68f * s, ty + 0.80f * s, tz - 0.68f * s, tx + 0.68f * s, ty + 1.48f * s, tz + 0.68f * s, light, overlay, atlas)
                val vineSprite = atlas.apply(VINE_LOC)
                drawCrossSprite(pose, spriteVc, vineSprite, colors.foliageRgb, tx + 0.52f * s, ty + 0.20f * s, tz + 0.38f * s, 0.22f * s, 0.65f * s, light, overlay)
            }

            BiomeVegetationPreset.DESERT_CACTUS -> {
                val cactus = Blocks.CACTUS.defaultBlockState()
                drawBlockVoxel(pose, solidVc, cactus, colors, tx - 0.24f * s, ty, tz - 0.24f * s, tx + 0.24f * s, ty + 1.68f * s, tz + 0.24f * s, light, overlay, atlas, skipFaces = setOf(Direction.DOWN))
                drawBlockVoxel(pose, solidVc, cactus, colors, tx + 0.24f * s, ty + 0.72f * s, tz - 0.18f * s, tx + 0.58f * s, ty + 1.38f * s, tz + 0.18f * s, light, overlay, atlas, skipFaces = setOf(Direction.WEST))
                // Dry desert dead bush accent
                drawCrossSprite(pose, spriteVc, atlas.apply(DEAD_BUSH_LOC), 0xFFFFFF, 0.42f * s, 1.00f * s, -0.62f * s, 0.36f * s, 0.62f * s, light, overlay)
            }

            BiomeVegetationPreset.CRIMSON_FUNGUS -> {
                val stem = Blocks.CRIMSON_STEM.defaultBlockState()
                val cap = Blocks.NETHER_WART_BLOCK.defaultBlockState()
                val shroom = Blocks.SHROOMLIGHT.defaultBlockState()
                drawBlockVoxel(pose, solidVc, stem, colors, tx - 0.20f * s, ty, tz - 0.20f * s, tx + 0.20f * s, ty + 1.02f * s, tz + 0.20f * s, light, overlay, atlas, skipFaces = setOf(Direction.DOWN, Direction.UP))
                drawBlockVoxel(pose, solidVc, cap, colors, tx - 0.68f * s, ty + 1.02f * s, tz - 0.68f * s, tx + 0.68f * s, ty + 1.72f * s, tz + 0.68f * s, light, overlay, atlas)
                drawBlockVoxel(pose, solidVc, shroom, colors, tx + 0.22f * s, ty + 0.74f * s, tz + 0.18f * s, tx + 0.52f * s, ty + 1.02f * s, tz + 0.48f * s, LightTexture.FULL_BRIGHT, overlay, atlas, skipFaces = setOf(Direction.UP))
            }

            BiomeVegetationPreset.WARPED_FUNGUS -> {
                val stem = Blocks.WARPED_STEM.defaultBlockState()
                val cap = Blocks.WARPED_WART_BLOCK.defaultBlockState()
                val shroom = Blocks.SHROOMLIGHT.defaultBlockState()
                drawBlockVoxel(pose, solidVc, stem, colors, tx - 0.20f * s, ty, tz - 0.20f * s, tx + 0.20f * s, ty + 1.02f * s, tz + 0.20f * s, light, overlay, atlas, skipFaces = setOf(Direction.DOWN, Direction.UP))
                drawBlockVoxel(pose, solidVc, cap, colors, tx - 0.68f * s, ty + 1.02f * s, tz - 0.68f * s, tx + 0.68f * s, ty + 1.72f * s, tz + 0.68f * s, light, overlay, atlas)
                drawBlockVoxel(pose, solidVc, shroom, colors, tx - 0.50f * s, ty + 0.74f * s, tz + 0.18f * s, tx - 0.20f * s, ty + 1.02f * s, tz + 0.48f * s, LightTexture.FULL_BRIGHT, overlay, atlas, skipFaces = setOf(Direction.UP, Direction.EAST))
            }
        }
    }

    private fun renderAtmosphereMotes(
        pose: PoseStack.Pose,
        vc: VertexConsumer,
        colors: BiomeSpiritSpec.DisplayColors,
        refPath: String?,
        veg: BiomeVegetationPreset,
        temp: Float,
        downfall: Float,
        hasPrecip: Boolean,
        s: Float,
        timeSec: Double,
        overlay: Int,
    ) {
        val isCherry = veg == BiomeVegetationPreset.CHERRY_GROVE
        val isLush = refPath == "lush_caves"
        val isOceanBubble = refPath?.contains("ocean") == true && !refPath.contains("frozen")
        val isSnow = !isCherry && !isLush && hasPrecip && temp < 0.15f
        val isRain = !isCherry && !isLush && !isOceanBubble && hasPrecip && !isSnow && downfall >= 0.7f
        val isHot = !isCherry && !isLush && !hasPrecip && temp >= 1.5f

        val moteCount = if (isCherry) 6 else 4
        for (i in 0 until moteCount) {
            val speed = when {
                isRain -> 1.6
                isCherry -> 0.55
                isLush || isOceanBubble -> 0.50
                else -> 0.75
            }
            val phase = ((timeSec * speed + i * (1.0 / moteCount)) % 1.0).toFloat()
            val angle = i * (2.0 * PI / moteCount) + timeSec * (if (isCherry) 0.95 else 0.65)
            val sway = if (isCherry || isLush) (sin(timeSec * 3.1 + i * 2.1) * 0.26f * s).toFloat() else 0f
            val r = (0.72f + (i % 2) * 0.60f) * s
            val mx = (cos(angle) * r).toFloat() + sway
            val mz = (sin(angle) * r).toFloat() - sway * 0.6f
            val my = when {
                isCherry -> (2.85f - phase * 1.75f) * s
                isLush || isOceanBubble -> (1.15f + phase * 1.55f) * s
                isSnow || isRain -> (2.75f - phase * 1.55f) * s
                isHot -> (1.10f + phase * 1.65f) * s
                else -> (2.20f + 0.28f * sin(timeSec * 2.2 + i * 1.5).toFloat()) * s
            }
            val halfW = when {
                isRain -> 0.055f * s
                isCherry -> 0.115f * s
                else -> 0.095f * s
            }
            val halfH = when {
                isRain -> 0.16f * s
                isCherry -> 0.045f * s
                else -> 0.095f * s
            }
            val moteRgb = when {
                isCherry -> if (i % 2 == 0) 0xFFA6D2 else 0xFFD8EC
                isLush -> if (i % 2 == 0) 0x8AF078 else 0xFFE27A
                isOceanBubble -> 0xB8F0FF
                isSnow -> 0xF0F8FF
                isRain -> colors.waterRgb
                isHot -> 0xFF9442
                else -> colors.skyRgb
            }
            val fade = sin(phase * PI).toFloat().coerceIn(0.25f, 1.0f)
            drawColoredCube(
                pose, vc,
                mx - halfW, my - halfH, mz - halfW,
                mx + halfW, my + halfH, mz + halfW,
                moteRgb, (if (isCherry) 0.92f else 0.78f) * fade, LightTexture.FULL_BRIGHT, overlay,
            )
        }
    }

    private fun resolveBlock(id: ResourceLocation, fallback: Block): Block {
        val found = BuiltInRegistries.BLOCK.getOptional(id).orElse(null)
        return if (found != null && found != Blocks.AIR) found else fallback
    }

    private fun resolveDeepBlock(underBlock: Block, temperature: Float): Block {
        return when (underBlock) {
            Blocks.NETHERRACK, Blocks.BLACKSTONE, Blocks.SOUL_SOIL -> Blocks.BLACKSTONE
            Blocks.PACKED_ICE, Blocks.BLUE_ICE, Blocks.SNOW_BLOCK -> Blocks.BLUE_ICE
            Blocks.TERRACOTTA, Blocks.RED_SANDSTONE -> Blocks.TERRACOTTA
            Blocks.SANDSTONE, Blocks.SAND -> Blocks.SANDSTONE
            Blocks.END_STONE -> Blocks.END_STONE
            Blocks.DEEPSLATE -> Blocks.DEEPSLATE
            else -> if (temperature < 0.0f) Blocks.PACKED_ICE else Blocks.STONE
        }
    }

    private fun drawBlockVoxel(
        pose: PoseStack.Pose,
        vc: VertexConsumer,
        state: BlockState,
        colors: BiomeSpiritSpec.DisplayColors,
        x0: Float,
        y0: Float,
        z0: Float,
        x1: Float,
        y1: Float,
        z1: Float,
        light: Int,
        overlay: Int,
        atlas: java.util.function.Function<ResourceLocation, TextureAtlasSprite>,
        skipFaces: Set<Direction> = emptySet(),
    ) {
        val mc = Minecraft.getInstance()
        val model = mc.blockRenderer.getBlockModel(state)
        val rand = RandomSource.create(42L)
        val isGrassBlock = state.block == Blocks.GRASS_BLOCK
        val isUntintedLeaves = state.block == Blocks.CHERRY_LEAVES ||
            state.block == Blocks.AZALEA_LEAVES ||
            state.block == Blocks.FLOWERING_AZALEA_LEAVES
        val isTintedLeafBlock = state.block == Blocks.OAK_LEAVES ||
            state.block == Blocks.BIRCH_LEAVES ||
            state.block == Blocks.SPRUCE_LEAVES ||
            state.block == Blocks.JUNGLE_LEAVES ||
            state.block == Blocks.ACACIA_LEAVES ||
            state.block == Blocks.DARK_OAK_LEAVES ||
            state.block == Blocks.MANGROVE_LEAVES

        for (dir in Direction.entries) {
            if (dir in skipFaces) continue
            rand.setSeed(42L)
            val quads = model.getQuads(state, dir, rand).ifEmpty {
                rand.setSeed(42L)
                model.getQuads(state, null, rand).filter { it.direction == dir }
            }
            val firstQuad = quads.firstOrNull()
            val sprite = firstQuad?.sprite ?: model.particleIcon
            val tint = when {
                isUntintedLeaves -> 0xFFFFFF
                isGrassBlock && dir == Direction.UP -> colors.grassRgb
                isTintedLeafBlock -> colors.foliageRgb
                firstQuad != null && firstQuad.tintIndex >= 0 -> {
                    val vanillaColor = mc.blockColors.getColor(state, null, null, firstQuad.tintIndex)
                    if (vanillaColor == -1) 0xFFFFFF else colors.grassRgb
                }
                else -> 0xFFFFFF
            }
            emitFace(pose, vc, dir, sprite, tint, 1.0f, x0, y0, z0, x1, y1, z1, light, overlay)

            // Draw tinted grass overhang overlay on the 4 horizontal sides of grass_block
            if (isGrassBlock && dir.axis.isHorizontal) {
                val overlaySprite = atlas.apply(GRASS_SIDE_OVERLAY_LOC)
                val eps = 0.0012f
                val ox0 = if (dir == Direction.WEST) x0 - eps else x0
                val ox1 = if (dir == Direction.EAST) x1 + eps else x1
                val oz0 = if (dir == Direction.NORTH) z0 - eps else z0
                val oz1 = if (dir == Direction.SOUTH) z1 + eps else z1
                emitFace(
                    pose, vc, dir, overlaySprite, colors.grassRgb, 1.0f,
                    ox0, y0, oz0,
                    ox1, y1, oz1,
                    light, overlay,
                )
            }
        }
    }

    private fun drawSpriteBox(
        pose: PoseStack.Pose,
        vc: VertexConsumer,
        sprite: TextureAtlasSprite,
        rgb: Int,
        alpha: Float,
        x0: Float,
        y0: Float,
        z0: Float,
        x1: Float,
        y1: Float,
        z1: Float,
        light: Int,
        overlay: Int,
        skipFaces: Set<Direction> = emptySet(),
    ) {
        for (dir in Direction.entries) {
            if (dir in skipFaces) continue
            emitFace(pose, vc, dir, sprite, rgb, alpha, x0, y0, z0, x1, y1, z1, light, overlay)
        }
    }

    private fun drawFlatDecal(
        pose: PoseStack.Pose,
        vc: VertexConsumer,
        sprite: TextureAtlasSprite,
        rgb: Int,
        x0: Float,
        y: Float,
        z0: Float,
        x1: Float,
        z1: Float,
        light: Int,
        overlay: Int,
    ) {
        val r = ((rgb ushr 16) and 0xFF) / 255f
        val g = ((rgb ushr 8) and 0xFF) / 255f
        val b = (rgb and 0xFF) / 255f
        val m = pose.pose()
        val n = pose.normal()
        vtx(vc, m, n, x0, y, z1, r, g, b, 1f, sprite.u0, sprite.v1, 0f, 1f, 0f, light, overlay)
        vtx(vc, m, n, x1, y, z1, r, g, b, 1f, sprite.u1, sprite.v1, 0f, 1f, 0f, light, overlay)
        vtx(vc, m, n, x1, y, z0, r, g, b, 1f, sprite.u1, sprite.v0, 0f, 1f, 0f, light, overlay)
        vtx(vc, m, n, x0, y, z0, r, g, b, 1f, sprite.u0, sprite.v0, 0f, 1f, 0f, light, overlay)
    }

    private fun drawCrossSprite(
        pose: PoseStack.Pose,
        vc: VertexConsumer,
        sprite: TextureAtlasSprite,
        rgb: Int,
        cx: Float,
        y0: Float,
        cz: Float,
        halfW: Float,
        height: Float,
        light: Int,
        overlay: Int,
    ) {
        val r = ((rgb ushr 16) and 0xFF) / 255f
        val g = ((rgb ushr 8) and 0xFF) / 255f
        val b = (rgb and 0xFF) / 255f
        val m = pose.pose()
        val n = pose.normal()
        val y1 = y0 + height
        // Diagonal plane 1
        vtx(vc, m, n, cx - halfW, y0, cz - halfW, r, g, b, 1f, sprite.u0, sprite.v1, 0.707f, 0f, -0.707f, light, overlay)
        vtx(vc, m, n, cx + halfW, y0, cz + halfW, r, g, b, 1f, sprite.u1, sprite.v1, 0.707f, 0f, -0.707f, light, overlay)
        vtx(vc, m, n, cx + halfW, y1, cz + halfW, r, g, b, 1f, sprite.u1, sprite.v0, 0.707f, 0f, -0.707f, light, overlay)
        vtx(vc, m, n, cx - halfW, y1, cz - halfW, r, g, b, 1f, sprite.u0, sprite.v0, 0.707f, 0f, -0.707f, light, overlay)
        // Diagonal plane 2
        vtx(vc, m, n, cx - halfW, y0, cz + halfW, r, g, b, 1f, sprite.u0, sprite.v1, 0.707f, 0f, 0.707f, light, overlay)
        vtx(vc, m, n, cx + halfW, y0, cz - halfW, r, g, b, 1f, sprite.u1, sprite.v1, 0.707f, 0f, 0.707f, light, overlay)
        vtx(vc, m, n, cx + halfW, y1, cz - halfW, r, g, b, 1f, sprite.u1, sprite.v0, 0.707f, 0f, 0.707f, light, overlay)
        vtx(vc, m, n, cx - halfW, y1, cz + halfW, r, g, b, 1f, sprite.u0, sprite.v0, 0.707f, 0f, 0.707f, light, overlay)
    }

    private fun emitFace(
        pose: PoseStack.Pose,
        vc: VertexConsumer,
        dir: Direction,
        sprite: TextureAtlasSprite,
        rgb: Int,
        alpha: Float,
        x0: Float,
        y0: Float,
        z0: Float,
        x1: Float,
        y1: Float,
        z1: Float,
        light: Int,
        overlay: Int,
    ) {
        val shade = when (dir) {
            Direction.UP -> 1.00f
            Direction.NORTH, Direction.SOUTH -> 0.93f
            Direction.EAST, Direction.WEST -> 0.86f
            Direction.DOWN -> 0.72f
        }
        val r = (((rgb ushr 16) and 0xFF) / 255f) * shade
        val g = (((rgb ushr 8) and 0xFF) / 255f) * shade
        val b = ((rgb and 0xFF) / 255f) * shade

        val u0 = sprite.u0
        val u1 = sprite.u1
        val v0 = sprite.v0
        val v1 = sprite.v1

        val m = pose.pose()
        val n = pose.normal()
        val nx = dir.stepX.toFloat()
        val ny = dir.stepY.toFloat()
        val nz = dir.stepZ.toFloat()

        when (dir) {
            Direction.UP -> {
                vtx(vc, m, n, x0, y1, z1, r, g, b, alpha, u0, v1, nx, ny, nz, light, overlay)
                vtx(vc, m, n, x1, y1, z1, r, g, b, alpha, u1, v1, nx, ny, nz, light, overlay)
                vtx(vc, m, n, x1, y1, z0, r, g, b, alpha, u1, v0, nx, ny, nz, light, overlay)
                vtx(vc, m, n, x0, y1, z0, r, g, b, alpha, u0, v0, nx, ny, nz, light, overlay)
            }
            Direction.DOWN -> {
                vtx(vc, m, n, x0, y0, z0, r, g, b, alpha, u0, v0, nx, ny, nz, light, overlay)
                vtx(vc, m, n, x1, y0, z0, r, g, b, alpha, u1, v0, nx, ny, nz, light, overlay)
                vtx(vc, m, n, x1, y0, z1, r, g, b, alpha, u1, v1, nx, ny, nz, light, overlay)
                vtx(vc, m, n, x0, y0, z1, r, g, b, alpha, u0, v1, nx, ny, nz, light, overlay)
            }
            Direction.NORTH -> {
                vtx(vc, m, n, x1, y0, z0, r, g, b, alpha, u0, v1, nx, ny, nz, light, overlay)
                vtx(vc, m, n, x0, y0, z0, r, g, b, alpha, u1, v1, nx, ny, nz, light, overlay)
                vtx(vc, m, n, x0, y1, z0, r, g, b, alpha, u1, v0, nx, ny, nz, light, overlay)
                vtx(vc, m, n, x1, y1, z0, r, g, b, alpha, u0, v0, nx, ny, nz, light, overlay)
            }
            Direction.SOUTH -> {
                vtx(vc, m, n, x0, y0, z1, r, g, b, alpha, u0, v1, nx, ny, nz, light, overlay)
                vtx(vc, m, n, x1, y0, z1, r, g, b, alpha, u1, v1, nx, ny, nz, light, overlay)
                vtx(vc, m, n, x1, y1, z1, r, g, b, alpha, u1, v0, nx, ny, nz, light, overlay)
                vtx(vc, m, n, x0, y1, z1, r, g, b, alpha, u0, v0, nx, ny, nz, light, overlay)
            }
            Direction.WEST -> {
                vtx(vc, m, n, x0, y0, z0, r, g, b, alpha, u0, v1, nx, ny, nz, light, overlay)
                vtx(vc, m, n, x0, y0, z1, r, g, b, alpha, u1, v1, nx, ny, nz, light, overlay)
                vtx(vc, m, n, x0, y1, z1, r, g, b, alpha, u1, v0, nx, ny, nz, light, overlay)
                vtx(vc, m, n, x0, y1, z0, r, g, b, alpha, u0, v0, nx, ny, nz, light, overlay)
            }
            Direction.EAST -> {
                vtx(vc, m, n, x1, y0, z1, r, g, b, alpha, u0, v1, nx, ny, nz, light, overlay)
                vtx(vc, m, n, x1, y0, z0, r, g, b, alpha, u1, v1, nx, ny, nz, light, overlay)
                vtx(vc, m, n, x1, y1, z0, r, g, b, alpha, u1, v0, nx, ny, nz, light, overlay)
                vtx(vc, m, n, x1, y1, z1, r, g, b, alpha, u0, v0, nx, ny, nz, light, overlay)
            }
        }
    }

    private fun drawColoredCube(
        pose: PoseStack.Pose,
        vc: VertexConsumer,
        x0: Float,
        y0: Float,
        z0: Float,
        x1: Float,
        y1: Float,
        z1: Float,
        rgb: Int,
        alpha: Float,
        light: Int,
        overlay: Int,
    ) {
        val m = pose.pose()
        val n = pose.normal()
        val br = ((rgb ushr 16) and 0xFF) / 255f
        val bg = ((rgb ushr 8) and 0xFF) / 255f
        val bb = (rgb and 0xFF) / 255f

        fun quad(
            ax: Float, ay: Float, az: Float,
            bx: Float, by: Float, bz: Float,
            cx: Float, cy: Float, cz: Float,
            dx: Float, dy: Float, dz: Float,
            nx: Float, ny: Float, nz: Float,
            shade: Float,
        ) {
            val r = br * shade
            val g = bg * shade
            val b = bb * shade
            vtx(vc, m, n, ax, ay, az, r, g, b, alpha, 0f, 1f, nx, ny, nz, light, overlay)
            vtx(vc, m, n, bx, by, bz, r, g, b, alpha, 1f, 1f, nx, ny, nz, light, overlay)
            vtx(vc, m, n, cx, cy, cz, r, g, b, alpha, 1f, 0f, nx, ny, nz, light, overlay)
            vtx(vc, m, n, dx, dy, dz, r, g, b, alpha, 0f, 0f, nx, ny, nz, light, overlay)
        }

        quad(x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0, 0f, 1f, 0f, 1.0f)
        quad(x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, 0f, -1f, 0f, 0.65f)
        quad(x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, 0f, 0f, 1f, 0.88f)
        quad(x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, 0f, 0f, -1f, 0.88f)
        quad(x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, -1f, 0f, 0f, 0.78f)
        quad(x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, 1f, 0f, 0f, 0.78f)
    }

    private fun drawHexRing(
        pose: PoseStack.Pose,
        vc: VertexConsumer,
        radius: Float,
        halfWidth: Float,
        colorA: Int,
        colorB: Int,
        alpha: Float,
        light: Int,
        overlay: Int,
    ) {
        val m = pose.pose()
        val n = pose.normal()
        val rIn = radius - halfWidth
        val rOut = radius + halfWidth
        val segments = 6
        for (i in 0 until segments) {
            val a0 = (i.toDouble() / segments) * 2.0 * PI
            val a1 = ((i + 1).toDouble() / segments) * 2.0 * PI
            val c0 = cos(a0).toFloat()
            val s0 = sin(a0).toFloat()
            val c1 = cos(a1).toFloat()
            val s1 = sin(a1).toFloat()
            val rgb = if (i % 2 == 0) colorA else colorB
            val r = ((rgb ushr 16) and 0xFF) / 255f
            val g = ((rgb ushr 8) and 0xFF) / 255f
            val b = (rgb and 0xFF) / 255f

            // Single quad per segment: RenderType.entityTranslucent disables backface culling,
            // so emitting a second coplanar underside face at y = 0 would cause z-fighting.
            vtx(vc, m, n, c0 * rIn, 0f, s0 * rIn, r, g, b, alpha, 0f, 0f, 0f, 1f, 0f, light, overlay)
            vtx(vc, m, n, c0 * rOut, 0f, s0 * rOut, r, g, b, alpha, 1f, 0f, 0f, 1f, 0f, light, overlay)
            vtx(vc, m, n, c1 * rOut, 0f, s1 * rOut, r, g, b, alpha, 1f, 1f, 0f, 1f, 0f, light, overlay)
            vtx(vc, m, n, c1 * rIn, 0f, s1 * rIn, r, g, b, alpha, 0f, 1f, 0f, 1f, 0f, light, overlay)
        }
    }

    private fun drawOctahedron(
        pose: PoseStack.Pose,
        vc: VertexConsumer,
        cx: Float,
        cy: Float,
        cz: Float,
        rx: Float,
        ry: Float,
        rgb: Int,
        alpha: Float,
        light: Int,
        overlay: Int,
    ) {
        val m = pose.pose()
        val n = pose.normal()
        val br = ((rgb ushr 16) and 0xFF) / 255f
        val bg = ((rgb ushr 8) and 0xFF) / 255f
        val bb = (rgb and 0xFF) / 255f

        val ring = arrayOf(
            floatArrayOf(cx + rx, cy, cz),
            floatArrayOf(cx, cy, cz + rx),
            floatArrayOf(cx - rx, cy, cz),
            floatArrayOf(cx, cy, cz - rx),
        )
        for (i in 0 until 4) {
            val a = ring[i]
            val b = ring[(i + 1) % 4]
            val shadeTop = if (i % 2 == 0) 1.0f else 0.86f
            val shadeBot = if (i % 2 == 0) 0.72f else 0.60f

            // Upper pyramid facet (degenerate quad -> triangle)
            vtx(vc, m, n, cx, cy + ry, cz, br * shadeTop, bg * shadeTop, bb * shadeTop, alpha, 0.5f, 0f, 0f, 1f, 0f, light, overlay)
            vtx(vc, m, n, a[0], a[1], a[2], br * shadeTop, bg * shadeTop, bb * shadeTop, alpha, 0f, 1f, 0f, 1f, 0f, light, overlay)
            vtx(vc, m, n, b[0], b[1], b[2], br * shadeTop, bg * shadeTop, bb * shadeTop, alpha, 1f, 1f, 0f, 1f, 0f, light, overlay)
            vtx(vc, m, n, b[0], b[1], b[2], br * shadeTop, bg * shadeTop, bb * shadeTop, alpha, 1f, 1f, 0f, 1f, 0f, light, overlay)

            // Lower pyramid facet
            vtx(vc, m, n, cx, cy - ry, cz, br * shadeBot, bg * shadeBot, bb * shadeBot, alpha, 0.5f, 1f, 0f, -1f, 0f, light, overlay)
            vtx(vc, m, n, b[0], b[1], b[2], br * shadeBot, bg * shadeBot, bb * shadeBot, alpha, 1f, 0f, 0f, -1f, 0f, light, overlay)
            vtx(vc, m, n, a[0], a[1], a[2], br * shadeBot, bg * shadeBot, bb * shadeBot, alpha, 0f, 0f, 0f, -1f, 0f, light, overlay)
            vtx(vc, m, n, a[0], a[1], a[2], br * shadeBot, bg * shadeBot, bb * shadeBot, alpha, 0f, 0f, 0f, -1f, 0f, light, overlay)
        }
    }

    private fun vtx(
        vc: VertexConsumer,
        m: Matrix4f,
        n: Matrix3f,
        x: Float,
        y: Float,
        z: Float,
        r: Float,
        g: Float,
        b: Float,
        a: Float,
        u: Float,
        v: Float,
        nx: Float,
        ny: Float,
        nz: Float,
        light: Int,
        overlay: Int,
    ) {
        vc.vertex(m, x, y, z)
            .color(r.coerceIn(0f, 1f), g.coerceIn(0f, 1f), b.coerceIn(0f, 1f), a.coerceIn(0f, 1f))
            .uv(u, v)
            .overlayCoords(overlay)
            .uv2(light)
            .normal(n, nx, ny, nz)
            .endVertex()
    }

    private fun boostMinLight(combinedLight: Int): Int {
        val block = LightTexture.block(combinedLight).coerceAtLeast(10)
        val sky = LightTexture.sky(combinedLight).coerceAtLeast(10)
        return LightTexture.pack(block, sky)
    }
}
