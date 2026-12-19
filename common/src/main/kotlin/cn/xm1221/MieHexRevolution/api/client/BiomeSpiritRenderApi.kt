package cn.xm1221.MieHexRevolution.api.client

import cn.xm1221.MieHexRevolution.Miehex_revolution
import cn.xm1221.MieHexRevolution.item.BiomeSpiritSpec
import cn.xm1221.ideawork.api.biome.BiomeVegetationPreset
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.renderer.LightTexture
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.ItemDisplayContext
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.block.state.BlockState
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Declarative visual profile for a biome (vanilla or modded) used by the unified custom-biome
 * floating-island renderer, tooltip diorama, and world blueprint chunk map.
 *
 * Mod developers who do not need custom 3D geometry can register a [BiomeVisualProfile] via
 * [BiomeSpiritRenderRegistry.registerProfile] and automatically get consistent rendering everywhere.
 */
data class BiomeVisualProfile(
    val topBlockId: ResourceLocation? = null,
    val underBlockId: ResourceLocation? = null,
    val deepBlockId: ResourceLocation? = null,
    val vegetationPreset: BiomeVegetationPreset? = null,
    val isOcean: Boolean = false,
    val isDry: Boolean = false,
    val displayColors: BiomeSpiritSpec.DisplayColors? = null,
)

/**
 * Helper primitives exposed to custom [BiomeSpiritIslandRenderer] implementations so extensions
 * can compose Minecraft block voxels, unstretched cubes, water basins, decals, cross sprites,
 * and standard sky-halo rings without rewriting low-level vertex buffer code.
 */
interface BiomeSpiritRenderHelpers {
    /** Emits a textured block box with proper Minecraft face sprites and grass/foliage tinting. */
    fun drawBlockVoxel(
        vc: VertexConsumer,
        state: BlockState,
        x0: Float,
        y0: Float,
        z0: Float,
        x1: Float,
        y1: Float,
        z1: Float,
        light: Int,
    )

    /** Emits a strict 1:1:1 uniform block cube centered horizontally at `(cx, cz)` resting on `y0`. */
    fun drawUniformBlockCube(
        vc: VertexConsumer,
        state: BlockState,
        cx: Float,
        y0: Float,
        cz: Float,
        size: Float,
        light: Int,
    )

    /** Emits an animated translucent water box tinted with [rgb]. */
    fun drawWaterBox(
        x0: Float,
        y0: Float,
        z0: Float,
        x1: Float,
        y1: Float,
        z1: Float,
        rgb: Int,
        alpha: Float,
    )

    /** Emits a horizontal block-atlas sprite decal (e.g., `minecraft:block/pink_petals`). */
    fun drawFlatDecal(
        vc: VertexConsumer,
        spriteLoc: ResourceLocation,
        x0: Float,
        y: Float,
        z0: Float,
        x1: Float,
        z1: Float,
        rgb: Int,
        light: Int,
    )

    /** Emits a classic X-shaped crossed sprite (flowers, tall grass, vines, corals, crystals). */
    fun drawCrossSprite(
        vc: VertexConsumer,
        spriteLoc: ResourceLocation,
        cx: Float,
        y0: Float,
        cz: Float,
        halfW: Float,
        height: Float,
        rgb: Int,
        light: Int,
    )

    /** Emits an untextured colored translucent cube (particles, sparks, glowing motes). */
    fun drawColoredCube(
        vc: VertexConsumer,
        x0: Float,
        y0: Float,
        z0: Float,
        x1: Float,
        y1: Float,
        z1: Float,
        rgb: Int,
        alpha: Float,
        light: Int = LightTexture.FULL_BRIGHT,
    )

    /** Draws the standard 3x3 floating island platform with tapered underside and optional pond. */
    fun drawDefaultIslandBase(
        topState: BlockState,
        underState: BlockState,
        deepState: BlockState,
        includePond: Boolean = true,
    )

    /** Draws the standard sky-to-fog hexagonal halo ring, climate motes, and mob spirit wisps. */
    fun drawDefaultAuraAndMotes()

    /** Draws a single double-sided hexagonal ring in the current pose space (no z-fighting). */
    fun drawHexRing(
        radius: Float,
        halfWidth: Float,
        colorA: Int,
        colorB: Int,
        alpha: Float,
        tiltDeg: Float = 11f,
        spinSpeedDeg: Double = -22.0,
    )

    /** Returns the cutout block-atlas [VertexConsumer] for solid/cutout island geometry. */
    fun cutoutBlockBuffer(): VertexConsumer

    /** Returns the translucent untextured white-pixel [VertexConsumer] for glowing effects/motes. */
    fun translucentEffectBuffer(): VertexConsumer
}

/**
 * Context passed to [BiomeSpiritIslandRenderer.render].
 *
 * [poseStack] is already translated, bobbed, tilted, and rotated into the floating island's
 * local space (`voxelSize = 0.135f`). Always balance any `pushPose()` with `popPose()`.
 */
class BiomeSpiritRenderContext(
    val stack: ItemStack,
    val spec: BiomeSpiritSpec,
    val colors: BiomeSpiritSpec.DisplayColors,
    val biomeId: ResourceLocation?,
    val displayContext: ItemDisplayContext,
    val leftHand: Boolean,
    val poseStack: PoseStack,
    val buffer: MultiBufferSource,
    val light: Int,
    val overlay: Int,
    val voxelSize: Float,
    val timeSeconds: Double,
    val helpers: BiomeSpiritRenderHelpers,
)

/**
 * Context passed to optional [BiomeSpiritIslandRenderer.renderTooltipDiorama] overrides for
 * drawing inside the `boxSize x boxSize` (58x58) animated tooltip diorama frame.
 */
class BiomeSpiritDioramaContext(
    val spec: BiomeSpiritSpec,
    val colors: BiomeSpiritSpec.DisplayColors,
    val biomeId: ResourceLocation?,
    val guiGraphics: GuiGraphics,
    val boxX: Int,
    val boxY: Int,
    val boxSize: Int,
    val timeSeconds: Double,
)

/**
 * Extension SPI allowing other mods to provide custom 3D floating-island item rendering (and
 * optionally custom tooltip diorama rendering) for any [BiomeSpiritSpec] or modded biome.
 *
 * Register instances on the client via [BiomeSpiritRenderRegistry.register].
 */
interface BiomeSpiritIslandRenderer {
    /** Unique identifier for this renderer (used for replacement and unregistration). */
    val id: ResourceLocation

    /** Higher priority renderers are queried first. Default is `0`; use positive values to override. */
    val priority: Int get() = 0

    /** Returns `true` if this renderer wants to handle the given spirit / resolved [biomeId]. */
    fun supports(spec: BiomeSpiritSpec, biomeId: ResourceLocation?): Boolean

    /**
     * Renders the 3D floating island for the item.
     * Return `true` if rendering was handled, or `false` to fall through to lower-priority
     * renderers and ultimately the built-in custom-biome renderer.
     */
    fun render(ctx: BiomeSpiritRenderContext): Boolean

    /**
     * Optional hook to customize the animated tooltip diorama inside `[boxX, boxY, boxSize, boxSize]`.
     * Return `false` (default) to use the built-in diorama renderer.
     */
    fun renderTooltipDiorama(ctx: BiomeSpiritDioramaContext): Boolean = false
}

/**
 * Client-side extension registry for [BiomeSpiritIslandRenderer]s and declarative
 * [BiomeVisualProfile]s.
 *
 * Dispatch order for non-blank [BiomeSpiritSpec]s:
 * 1. Registered [BiomeSpiritIslandRenderer] extensions (sorted by descending [BiomeSpiritIslandRenderer.priority], then id).
 * 2. Built-in curated biome showcases (for MieHexRevolution's built-in preset biomes).
 * 3. Unified custom-biome floating-island renderer (using registered [BiomeVisualProfile] if present,
 *    or live client `Biome` registry colors/climate/tags for any arbitrary vanilla or modded biome).
 */
object BiomeSpiritRenderRegistry {
    private val renderers = CopyOnWriteArrayList<BiomeSpiritIslandRenderer>()
    private val profiles = java.util.concurrent.ConcurrentHashMap<ResourceLocation, BiomeVisualProfile>()

    /**
     * Registers (or replaces by matching [BiomeSpiritIslandRenderer.id]) a custom 3D renderer.
     */
    @JvmStatic
    @Synchronized
    fun register(renderer: BiomeSpiritIslandRenderer) {
        val existed = renderers.removeIf { it.id == renderer.id }
        if (existed) {
            Miehex_revolution.LOGGER.warn(
                "Overwriting existing BiomeSpiritIslandRenderer with id '{}'",
                renderer.id,
            )
        }
        renderers.add(renderer)
        val sorted = renderers.sortedWith(
            compareByDescending<BiomeSpiritIslandRenderer> { it.priority }
                .thenBy { it.id.toString() },
        )
        renderers.clear()
        renderers.addAll(sorted)
    }

    /**
     * Convenience helper to register a custom renderer bound to a single [biomeId] (matches both
     * `EXISTING` spirits for that biome and `CUSTOM` spirits derived from it when `includeCustomVariants` is true).
     */
    @JvmStatic
    @JvmOverloads
    fun registerForBiome(
        id: ResourceLocation,
        targetBiomeId: ResourceLocation,
        priority: Int = 10,
        includeCustomVariants: Boolean = false,
        renderFn: (BiomeSpiritRenderContext) -> Boolean,
    ) {
        register(
            object : BiomeSpiritIslandRenderer {
                override val id: ResourceLocation = id
                override val priority: Int = priority

                override fun supports(spec: BiomeSpiritSpec, biomeId: ResourceLocation?): Boolean {
                    if (biomeId != targetBiomeId) return false
                    return includeCustomVariants ||
                        spec.mode == cn.xm1221.MieHexRevolution.item.BiomeSpiritMode.EXISTING
                }

                override fun render(ctx: BiomeSpiritRenderContext): Boolean = renderFn(ctx)
            },
        )
    }

    /** Removes a previously registered [BiomeSpiritIslandRenderer] by its [id]. */
    @JvmStatic
    @Synchronized
    fun unregister(id: ResourceLocation): Boolean = renderers.removeIf { it.id == id }

    /** Registers a declarative [BiomeVisualProfile] for a biome id. */
    @JvmStatic
    fun registerProfile(biomeId: ResourceLocation, profile: BiomeVisualProfile) {
        profiles[biomeId] = profile
    }

    /** Removes a previously registered [BiomeVisualProfile]. */
    @JvmStatic
    fun unregisterProfile(biomeId: ResourceLocation): BiomeVisualProfile? = profiles.remove(biomeId)

    /** Looks up a registered declarative [BiomeVisualProfile] for [biomeId], if any. */
    @JvmStatic
    fun getProfile(biomeId: ResourceLocation?): BiomeVisualProfile? =
        biomeId?.let { profiles[it] }

    /** Returns an immutable snapshot of all registered custom renderers in dispatch order. */
    @JvmStatic
    fun allRenderers(): List<BiomeSpiritIslandRenderer> = renderers.toList()

    /** Finds all registered renderers that claim support for [spec], in priority order. */
    @JvmStatic
    fun findMatching(spec: BiomeSpiritSpec): List<BiomeSpiritIslandRenderer> {
        val biomeId = spec.referenceBiomeId()
        return renderers.filter { it.supports(spec, biomeId) }
    }
}
