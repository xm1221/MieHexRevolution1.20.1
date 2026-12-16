package cn.xm1221.MieHexRevolution.ideawork

import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import cn.xm1221.MieHexRevolution.block.idea.IdeaBlock
import cn.xm1221.MieHexRevolution.pigment.PigmentColorExtractor
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.DyeColor
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.biome.Biome
import net.minecraft.world.level.biome.Biomes
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.EntityBlock
import net.minecraft.world.level.block.state.BlockState
import kotlin.math.max

/**
 * Resolves realm palette and physical atmosphere from the caster's Pigment and optional offhand Seed Item.
 */
data class RealmPalette(
    val primaryRgb: Int,
    val secondaryRgb: Int,
    val dyeColor: DyeColor,
    val coreBlock: BlockState,
    val subsurfaceBlock: BlockState,
    val surfaceBlock: BlockState,
    val accentBlock: BlockState,
    val lightBlock: BlockState,
    val fluidBlock: BlockState,
    val seaLevel: Int,
    val dimensionTypeId: ResourceLocation,
    val biomeKey: ResourceKey<Biome>,
    val seedItemId: ResourceLocation?,
) {
    companion object {
        const val SEED_OVERRIDE_PERSISTENT_DUST = 500.0
        const val SEED_OVERRIDE_EPHEMERAL_DUST = 100.0
        const val SEED_OVERRIDE_LOCAL_DUST = 50.0
        const val REAL_BLOCK_MATERIALIZE_DUST = 0.5

        val DIM_TYPE_NIGHT = ResourceLocation("miehex_revolution", "idea_night")
        val DIM_TYPE_TWILIGHT = ResourceLocation("miehex_revolution", "idea_twilight")
        val DIM_TYPE_DAY = ResourceLocation("miehex_revolution", "idea_day")
        val DIM_TYPE_END = ResourceLocation("miehex_revolution", "idea_end")
        val DIM_TYPE_NETHER = ResourceLocation("miehex_revolution", "idea_nether")

        private val DYE_GLASS: Map<DyeColor, Block> by lazy {
            mapOf(
                DyeColor.WHITE to Blocks.WHITE_STAINED_GLASS,
                DyeColor.ORANGE to Blocks.ORANGE_STAINED_GLASS,
                DyeColor.MAGENTA to Blocks.MAGENTA_STAINED_GLASS,
                DyeColor.LIGHT_BLUE to Blocks.LIGHT_BLUE_STAINED_GLASS,
                DyeColor.YELLOW to Blocks.YELLOW_STAINED_GLASS,
                DyeColor.LIME to Blocks.LIME_STAINED_GLASS,
                DyeColor.PINK to Blocks.PINK_STAINED_GLASS,
                DyeColor.GRAY to Blocks.GRAY_STAINED_GLASS,
                DyeColor.LIGHT_GRAY to Blocks.LIGHT_GRAY_STAINED_GLASS,
                DyeColor.CYAN to Blocks.CYAN_STAINED_GLASS,
                DyeColor.PURPLE to Blocks.PURPLE_STAINED_GLASS,
                DyeColor.BLUE to Blocks.BLUE_STAINED_GLASS,
                DyeColor.BROWN to Blocks.BROWN_STAINED_GLASS,
                DyeColor.GREEN to Blocks.GREEN_STAINED_GLASS,
                DyeColor.RED to Blocks.RED_STAINED_GLASS,
                DyeColor.BLACK to Blocks.BLACK_STAINED_GLASS,
            )
        }

        private val DYE_TERRACOTTA: Map<DyeColor, Block> by lazy {
            mapOf(
                DyeColor.WHITE to Blocks.WHITE_TERRACOTTA,
                DyeColor.ORANGE to Blocks.ORANGE_TERRACOTTA,
                DyeColor.MAGENTA to Blocks.MAGENTA_TERRACOTTA,
                DyeColor.LIGHT_BLUE to Blocks.LIGHT_BLUE_TERRACOTTA,
                DyeColor.YELLOW to Blocks.YELLOW_TERRACOTTA,
                DyeColor.LIME to Blocks.LIME_TERRACOTTA,
                DyeColor.PINK to Blocks.PINK_TERRACOTTA,
                DyeColor.GRAY to Blocks.GRAY_TERRACOTTA,
                DyeColor.LIGHT_GRAY to Blocks.LIGHT_GRAY_TERRACOTTA,
                DyeColor.CYAN to Blocks.CYAN_TERRACOTTA,
                DyeColor.PURPLE to Blocks.PURPLE_TERRACOTTA,
                DyeColor.BLUE to Blocks.BLUE_TERRACOTTA,
                DyeColor.BROWN to Blocks.BROWN_TERRACOTTA,
                DyeColor.GREEN to Blocks.GREEN_TERRACOTTA,
                DyeColor.RED to Blocks.RED_TERRACOTTA,
                DyeColor.BLACK to Blocks.BLACK_TERRACOTTA,
            )
        }

        fun fromEnv(env: CastingEnvironment): RealmPalette {
            val pigment = env.pigment
            val rawColors = PigmentColorExtractor.extractColors(pigment.item, pigment.owner)
            val primaryRgb = (rawColors.firstOrNull() ?: 0xB388FF) and 0xFFFFFF
            val secondaryRgb = (rawColors.getOrNull(1) ?: primaryRgb) and 0xFFFFFF
            val seedStack = findOffhandSeed(env)
            return fromColorsAndSeed(primaryRgb, secondaryRgb, seedStack)
        }

        fun fromPigmentOnly(env: CastingEnvironment): RealmPalette {
            val pigment = env.pigment
            val rawColors = PigmentColorExtractor.extractColors(pigment.item, pigment.owner)
            val primaryRgb = (rawColors.firstOrNull() ?: 0xB388FF) and 0xFFFFFF
            val secondaryRgb = (rawColors.getOrNull(1) ?: primaryRgb) and 0xFFFFFF
            return fromColorsAndSeed(primaryRgb, secondaryRgb, ItemStack.EMPTY)
        }

        fun fromMeta(
            primaryRgb: Int,
            secondaryRgb: Int,
            seedItemId: ResourceLocation?,
        ): RealmPalette {
            val stack = seedItemId?.let { id ->
                BuiltInRegistries.ITEM.getOptional(id).map { ItemStack(it) }.orElse(ItemStack.EMPTY)
            } ?: ItemStack.EMPTY
            return fromColorsAndSeed(primaryRgb and 0xFFFFFF, secondaryRgb and 0xFFFFFF, stack)
        }

        fun fromColorsAndSeed(
            primaryRgb: Int,
            secondaryRgb: Int,
            seedStack: ItemStack,
        ): RealmPalette {
            val dye = nearestDyeColor(primaryRgb)
            val tintedGlass = (DYE_GLASS[dye] ?: Blocks.PURPLE_STAINED_GLASS).defaultBlockState()
            val tintedTerracotta = (DYE_TERRACOTTA[dye] ?: Blocks.PURPLE_TERRACOTTA).defaultBlockState()

            if (seedStack.isEmpty) {
                return RealmPalette(
                    primaryRgb = primaryRgb,
                    secondaryRgb = secondaryRgb,
                    dyeColor = dye,
                    coreBlock = Blocks.DEEPSLATE.defaultBlockState(),
                    subsurfaceBlock = Blocks.STONE.defaultBlockState(),
                    surfaceBlock = Blocks.GRASS_BLOCK.defaultBlockState(),
                    accentBlock = tintedGlass,
                    lightBlock = Blocks.SEA_LANTERN.defaultBlockState(),
                    fluidBlock = Blocks.AIR.defaultBlockState(),
                    seaLevel = -64,
                    dimensionTypeId = DIM_TYPE_TWILIGHT,
                    biomeKey = Biomes.PLAINS,
                    seedItemId = null,
                )
            }

            val item = seedStack.item
            val itemId = BuiltInRegistries.ITEM.getKey(item)

            // Curated theme presets first
            curatedPreset(item, itemId, primaryRgb, secondaryRgb, dye, tintedGlass, tintedTerracotta)?.let {
                return it
            }

            // Arbitrary non-EntityBlock solid BlockItem
            if (item is BlockItem) {
                val block = item.block
                if (block !is EntityBlock && block !is IdeaBlock && block != Blocks.AIR) {
                    val state = block.defaultBlockState()
                    val dimType = if (state.lightEmission >= 8) DIM_TYPE_DAY else DIM_TYPE_NIGHT
                    return RealmPalette(
                        primaryRgb = primaryRgb,
                        secondaryRgb = secondaryRgb,
                        dyeColor = dye,
                        coreBlock = state,
                        subsurfaceBlock = state,
                        surfaceBlock = state,
                        accentBlock = tintedGlass,
                        lightBlock = if (state.lightEmission > 0) state else Blocks.SEA_LANTERN.defaultBlockState(),
                        fluidBlock = Blocks.AIR.defaultBlockState(),
                        seaLevel = -64,
                        dimensionTypeId = dimType,
                        biomeKey = Biomes.THE_VOID,
                        seedItemId = itemId,
                    )
                }
            }

            // Non-block items (focus, spellbook, staff, etc.) never override terrain
            return RealmPalette(
                primaryRgb = primaryRgb,
                secondaryRgb = secondaryRgb,
                dyeColor = dye,
                coreBlock = Blocks.DEEPSLATE.defaultBlockState(),
                subsurfaceBlock = Blocks.STONE.defaultBlockState(),
                surfaceBlock = Blocks.GRASS_BLOCK.defaultBlockState(),
                accentBlock = tintedGlass,
                lightBlock = Blocks.SEA_LANTERN.defaultBlockState(),
                fluidBlock = Blocks.AIR.defaultBlockState(),
                seaLevel = -64,
                dimensionTypeId = DIM_TYPE_TWILIGHT,
                biomeKey = Biomes.PLAINS,
                seedItemId = null,
            )
        }

        private fun curatedPreset(
            item: Item,
            itemId: ResourceLocation,
            primaryRgb: Int,
            secondaryRgb: Int,
            dye: DyeColor,
            tintedGlass: BlockState,
            tintedTerracotta: BlockState,
        ): RealmPalette? = when (item) {
            Items.GRASS_BLOCK, Items.MOSS_BLOCK, Items.OAK_SAPLING, Items.BIRCH_SAPLING,
            Items.SPRUCE_SAPLING, Items.JUNGLE_SAPLING, Items.ACACIA_SAPLING, Items.DARK_OAK_SAPLING,
            Items.CHERRY_SAPLING, Items.AZALEA -> RealmPalette(
                primaryRgb, secondaryRgb, dye,
                coreBlock = Blocks.DEEPSLATE.defaultBlockState(),
                subsurfaceBlock = Blocks.DIRT.defaultBlockState(),
                surfaceBlock = if (item == Items.MOSS_BLOCK) Blocks.MOSS_BLOCK.defaultBlockState() else Blocks.GRASS_BLOCK.defaultBlockState(),
                accentBlock = tintedGlass,
                lightBlock = Blocks.SHROOMLIGHT.defaultBlockState(),
                fluidBlock = Blocks.WATER.defaultBlockState(),
                seaLevel = 0,
                dimensionTypeId = DIM_TYPE_DAY,
                biomeKey = Biomes.MEADOW,
                seedItemId = itemId,
            )

            Items.END_STONE, Items.CHORUS_FRUIT, Items.CHORUS_FLOWER, Items.ENDER_PEARL,
            Items.PURPUR_BLOCK -> RealmPalette(
                primaryRgb, secondaryRgb, dye,
                coreBlock = Blocks.END_STONE.defaultBlockState(),
                subsurfaceBlock = Blocks.END_STONE_BRICKS.defaultBlockState(),
                surfaceBlock = Blocks.END_STONE.defaultBlockState(),
                accentBlock = Blocks.PURPUR_BLOCK.defaultBlockState(),
                lightBlock = Blocks.END_ROD.defaultBlockState(),
                fluidBlock = Blocks.AIR.defaultBlockState(),
                seaLevel = -64,
                dimensionTypeId = DIM_TYPE_END,
                biomeKey = Biomes.END_HIGHLANDS,
                seedItemId = itemId,
            )

            Items.NETHERRACK, Items.MAGMA_BLOCK, Items.BLAZE_POWDER, Items.CRIMSON_NYLIUM,
            Items.WARPED_NYLIUM, Items.BLACKSTONE -> RealmPalette(
                primaryRgb, secondaryRgb, dye,
                coreBlock = Blocks.BLACKSTONE.defaultBlockState(),
                subsurfaceBlock = Blocks.NETHERRACK.defaultBlockState(),
                surfaceBlock = when (item) {
                    Items.CRIMSON_NYLIUM -> Blocks.CRIMSON_NYLIUM.defaultBlockState()
                    Items.WARPED_NYLIUM -> Blocks.WARPED_NYLIUM.defaultBlockState()
                    else -> Blocks.BASALT.defaultBlockState()
                },
                accentBlock = Blocks.MAGMA_BLOCK.defaultBlockState(),
                lightBlock = Blocks.GLOWSTONE.defaultBlockState(),
                fluidBlock = Blocks.LAVA.defaultBlockState(),
                seaLevel = -32,
                dimensionTypeId = DIM_TYPE_NETHER,
                biomeKey = Biomes.NETHER_WASTES,
                seedItemId = itemId,
            )

            Items.ICE, Items.PACKED_ICE, Items.BLUE_ICE, Items.SNOW_BLOCK -> RealmPalette(
                primaryRgb, secondaryRgb, dye,
                coreBlock = Blocks.PACKED_ICE.defaultBlockState(),
                subsurfaceBlock = Blocks.BLUE_ICE.defaultBlockState(),
                surfaceBlock = Blocks.SNOW_BLOCK.defaultBlockState(),
                accentBlock = Blocks.ICE.defaultBlockState(),
                lightBlock = Blocks.SEA_LANTERN.defaultBlockState(),
                fluidBlock = Blocks.WATER.defaultBlockState(),
                seaLevel = 0,
                dimensionTypeId = DIM_TYPE_DAY,
                biomeKey = Biomes.FROZEN_PEAKS,
                seedItemId = itemId,
            )

            Items.AMETHYST_SHARD, Items.AMETHYST_BLOCK, Items.QUARTZ, Items.QUARTZ_BLOCK,
            Items.PRISMARINE -> RealmPalette(
                primaryRgb, secondaryRgb, dye,
                coreBlock = Blocks.CALCITE.defaultBlockState(),
                subsurfaceBlock = Blocks.QUARTZ_BRICKS.defaultBlockState(),
                surfaceBlock = Blocks.AMETHYST_BLOCK.defaultBlockState(),
                accentBlock = tintedGlass,
                lightBlock = Blocks.SEA_LANTERN.defaultBlockState(),
                fluidBlock = Blocks.AIR.defaultBlockState(),
                seaLevel = -64,
                dimensionTypeId = DIM_TYPE_NIGHT,
                biomeKey = Biomes.THE_VOID,
                seedItemId = itemId,
            )

            Items.SAND, Items.SANDSTONE, Items.RED_SAND -> RealmPalette(
                primaryRgb, secondaryRgb, dye,
                coreBlock = Blocks.SANDSTONE.defaultBlockState(),
                subsurfaceBlock = Blocks.SMOOTH_SANDSTONE.defaultBlockState(),
                surfaceBlock = if (item == Items.RED_SAND) Blocks.RED_SAND.defaultBlockState() else Blocks.SAND.defaultBlockState(),
                accentBlock = tintedTerracotta,
                lightBlock = Blocks.GLOWSTONE.defaultBlockState(),
                fluidBlock = Blocks.AIR.defaultBlockState(),
                seaLevel = -64,
                dimensionTypeId = DIM_TYPE_DAY,
                biomeKey = Biomes.DESERT,
                seedItemId = itemId,
            )

            else -> null
        }

        private fun isValidSeedItem(item: Item): Boolean {
            if (item in CURATED_SEED_ITEMS) return true
            if (item is BlockItem) {
                val block = item.block
                return block !is EntityBlock && block !is IdeaBlock && block != Blocks.AIR
            }
            return false
        }

        private val CURATED_SEED_ITEMS: Set<Item> by lazy {
            setOf(
                Items.GRASS_BLOCK, Items.MOSS_BLOCK, Items.OAK_SAPLING, Items.BIRCH_SAPLING,
                Items.SPRUCE_SAPLING, Items.JUNGLE_SAPLING, Items.ACACIA_SAPLING, Items.DARK_OAK_SAPLING,
                Items.CHERRY_SAPLING, Items.AZALEA,
                Items.END_STONE, Items.CHORUS_FRUIT, Items.CHORUS_FLOWER, Items.ENDER_PEARL,
                Items.PURPUR_BLOCK,
                Items.NETHERRACK, Items.MAGMA_BLOCK, Items.BLAZE_POWDER, Items.CRIMSON_NYLIUM,
                Items.WARPED_NYLIUM, Items.BLACKSTONE,
                Items.ICE, Items.PACKED_ICE, Items.BLUE_ICE, Items.SNOW_BLOCK,
                Items.AMETHYST_SHARD, Items.AMETHYST_BLOCK, Items.QUARTZ, Items.QUARTZ_BLOCK,
                Items.PRISMARINE,
                Items.SAND, Items.SANDSTONE, Items.RED_SAND,
            )
        }

        private fun findOffhandSeed(env: CastingEnvironment): ItemStack {
            val living = env.castingEntity as? LivingEntity
            if (living != null) {
                val off = living.offhandItem
                return if (!off.isEmpty && isValidSeedItem(off.item)) off else ItemStack.EMPTY
            }
            return env.getHeldItemToOperateOn { !it.isEmpty && isValidSeedItem(it.item) }?.stack ?: ItemStack.EMPTY
        }

        fun nearestDyeColor(rgb: Int): DyeColor {
            val r = (rgb ushr 16) and 0xFF
            val g = (rgb ushr 8) and 0xFF
            val b = rgb and 0xFF
            var best = DyeColor.PURPLE
            var bestDist = Int.MAX_VALUE
            for (dye in DyeColor.entries) {
                val c = dye.textColor
                val dr = ((c ushr 16) and 0xFF) - r
                val dg = ((c ushr 8) and 0xFF) - g
                val db = (c and 0xFF) - b
                val dist = dr * dr + dg * dg + db * db
                if (dist < bestDist) {
                    bestDist = dist
                    best = dye
                }
            }
            return best
        }
    }
}
