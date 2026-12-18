package cn.xm1221.MieHexRevolution.recipe

import at.petrak.hexcasting.api.item.PigmentItem
import cn.xm1221.MieHexRevolution.block.idea.IdeaBlock
import cn.xm1221.MieHexRevolution.item.BiomeSpiritItem
import cn.xm1221.MieHexRevolution.item.BiomeSpiritMobEntry
import cn.xm1221.MieHexRevolution.item.BiomeSpiritSpec
import cn.xm1221.MieHexRevolution.pigment.PigmentColorExtractor
import cn.xm1221.MieHexRevolution.registry.Miehex_revolutionRecipes
import cn.xm1221.ideawork.api.biome.BiomeVegetationPreset
import net.minecraft.Util
import net.minecraft.core.BlockPos
import net.minecraft.core.NonNullList
import net.minecraft.core.RegistryAccess
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.minecraft.tags.BlockTags
import net.minecraft.tags.ItemTags
import net.minecraft.world.inventory.CraftingContainer
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.DyeItem
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.crafting.CraftingBookCategory
import net.minecraft.world.item.crafting.CustomRecipe
import net.minecraft.world.item.crafting.RecipeSerializer
import net.minecraft.world.item.crafting.RecipeType
import net.minecraft.world.level.EmptyBlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.EntityBlock
import net.minecraft.world.level.block.FallingBlock

/**
 * 3x3 slot-positional incremental editor for [BiomeSpiritItem].
 *
 * Grid layout:
 * - `(0,0)` climate catalyst
 * - `(0,1)` sky/fog color (dye or Hex pigment)
 * - `(0,2)` water/waterFog color (dye or Hex pigment)
 * - `(1,0)` surface top block
 * - `(1,1)` center [BiomeSpiritItem] (blank / existing / custom)
 * - `(1,2)` subsurface block
 * - `(2,0)` grass/foliage color (dye or Hex pigment)
 * - `(2,1)` mob spawn catalyst (via [SpiritMobCatalystManager])
 * - `(2,2)` vegetation preset template
 */
class BiomeSpiritCraftingRecipe(
    id: ResourceLocation,
    category: CraftingBookCategory,
) : CustomRecipe(id, category) {

    override fun matches(container: CraftingContainer, level: Level): Boolean {
        if (REENTRANT_GUARD.get()) return false
        if (container.width < 3 || container.height < 3) return false

        // Specific shaped/shapeless recipes always take priority.
        REENTRANT_GUARD.set(true)
        val hasStandardMatch = try {
            level.recipeManager.getAllRecipesFor(RecipeType.CRAFTING).any { recipe ->
                !recipe.isSpecial && recipe.matches(container, level)
            }
        } finally {
            REENTRANT_GUARD.set(false)
        }
        if (hasStandardMatch) return false

        return parseAndApply(container, null) != null
    }

    override fun assemble(container: CraftingContainer, registryAccess: RegistryAccess): ItemStack {
        val nextSpec = parseAndApply(container, registryAccess) ?: return ItemStack.EMPTY
        return BiomeSpiritItem.createCustomStack(nextSpec)
    }

    override fun getRemainingItems(container: CraftingContainer): NonNullList<ItemStack> {
        val remaining = super.getRemainingItems(container)
        val w = container.width
        // Slot (0,0) water bucket returns an empty bucket like standard crafting.
        val climateSlot = 0
        if (climateSlot < container.containerSize && container.getItem(climateSlot).item == Items.WATER_BUCKET) {
            remaining[climateSlot] = ItemStack(Items.BUCKET)
        }
        // Keep pigment/dye container? Standard crafting consumes items; only buckets leave containers.
        if (w >= 3) {
            val idx = 0
            if (container.getItem(idx).item == Items.WATER_BUCKET && remaining[idx].isEmpty) {
                remaining[idx] = ItemStack(Items.BUCKET)
            }
        }
        return remaining
    }

    override fun canCraftInDimensions(width: Int, height: Int): Boolean = width >= 3 && height >= 3

    override fun getSerializer(): RecipeSerializer<*> = Miehex_revolutionRecipes.BIOME_SPIRIT_EDIT.get()

    private fun parseAndApply(
        container: CraftingContainer,
        registryAccess: RegistryAccess?,
    ): BiomeSpiritSpec? {
        val w = container.width
        val h = container.height
        if (w < 3 || h < 3) return null

        // Any occupied slot outside the 3x3 top-left region (if grid were ever >3x3) invalidates.
        for (row in 0 until h) {
            for (col in 0 until w) {
                if ((row >= 3 || col >= 3) && !container.getItem(row * w + col).isEmpty) {
                    return null
                }
            }
        }

        val centerStack = container.getItem(1 * w + 1)
        if (centerStack.isEmpty || centerStack.item !is BiomeSpiritItem) return null

        val outerSlots = listOf(
            0 to 0, 0 to 1, 0 to 2,
            1 to 0, /*(1,1)*/ 1 to 2,
            2 to 0, 2 to 1, 2 to 2,
        )
        val hasOuterInput = outerSlots.any { (r, c) -> !container.getItem(r * w + c).isEmpty }
        if (!hasOuterInput) return null

        var spec = BiomeSpiritItem.readSpec(centerStack).upgradeToCustom(registryAccess)

        // (0,0) Climate catalyst
        val climateStack = container.getItem(0)
        if (!climateStack.isEmpty) {
            spec = applyClimateCatalyst(spec, climateStack) ?: return null
        }

        // (0,1) Sky & Fog colors
        val skyStack = container.getItem(1)
        if (!skyStack.isEmpty) {
            val pair = extractColorPair(skyStack) ?: return null
            val fog = pair.second ?: brightenRgb(pair.first, 0.25f)
            spec = spec.copy(skyColor = pair.first, fogColor = fog)
        }

        // (0,2) Water & WaterFog colors
        val waterStack = container.getItem(2)
        if (!waterStack.isEmpty) {
            val pair = extractColorPair(waterStack) ?: return null
            val waterFog = pair.second ?: darkenRgb(pair.first, 0.35f)
            spec = spec.copy(waterColor = pair.first, waterFogColor = waterFog)
        }

        // (1,0) Surface top block
        val topStack = container.getItem(1 * w + 0)
        if (!topStack.isEmpty) {
            val blockId = resolveSafeSurfaceBlockId(topStack) ?: return null
            spec = spec.copy(topBlockId = blockId)
        }

        // (1,2) Subsurface under block
        val underStack = container.getItem(1 * w + 2)
        if (!underStack.isEmpty) {
            val blockId = resolveSafeSurfaceBlockId(underStack) ?: return null
            spec = spec.copy(underBlockId = blockId)
        }

        // (2,0) Grass & Foliage colors
        val grassStack = container.getItem(2 * w + 0)
        if (!grassStack.isEmpty) {
            val pair = extractColorPair(grassStack) ?: return null
            val foliage = pair.second ?: darkenRgb(pair.first, 0.85f)
            spec = spec.copy(grassColor = pair.first, foliageColor = foliage)
        }

        // (2,1) Mob catalyst
        val mobStack = container.getItem(2 * w + 1)
        if (!mobStack.isEmpty) {
            val mobEntry: BiomeSpiritMobEntry = SpiritMobCatalystManager.resolve(mobStack) ?: return null
            spec = spec.addOrUpdateMob(mobEntry) ?: return null
        }

        // (2,2) Vegetation preset
        val vegStack = container.getItem(2 * w + 2)
        if (!vegStack.isEmpty) {
            val veg = resolveVegetationPreset(vegStack) ?: return null
            spec = spec.copy(vegetationPreset = veg)
        }

        return spec
    }

    companion object {
        private val REENTRANT_GUARD: ThreadLocal<Boolean> = ThreadLocal.withInitial { false }

        private val BLOCKED_SURFACE_BLOCKS: Set<Block> by lazy {
            setOf(
                Blocks.AIR,
                Blocks.BEDROCK,
                Blocks.BARRIER,
                Blocks.COMMAND_BLOCK,
                Blocks.CHAIN_COMMAND_BLOCK,
                Blocks.REPEATING_COMMAND_BLOCK,
                Blocks.STRUCTURE_BLOCK,
                Blocks.STRUCTURE_VOID,
                Blocks.JIGSAW,
                Blocks.SPAWNER,
                Blocks.TNT,
                Blocks.END_PORTAL_FRAME,
                Blocks.REINFORCED_DEEPSLATE,
                Blocks.BUDDING_AMETHYST,
            )
        }

        fun isSafeSurfaceBlock(block: Block): Boolean {
            if (block in BLOCKED_SURFACE_BLOCKS) return false
            if (block is EntityBlock || block is IdeaBlock || block is FallingBlock) return false
            val state = block.defaultBlockState()
            if (state.isAir) return false
            return runCatching {
                Block.isShapeFullBlock(state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO))
            }.getOrDefault(false)
        }

        private fun resolveSafeSurfaceBlockId(stack: ItemStack): ResourceLocation? {
            val blockItem = stack.item as? BlockItem ?: return null
            val block = blockItem.block
            if (!isSafeSurfaceBlock(block)) return null
            return BuiltInRegistries.BLOCK.getKey(block)
        }

        private fun applyClimateCatalyst(spec: BiomeSpiritSpec, stack: ItemStack): BiomeSpiritSpec? = when (stack.item) {
            Items.BLUE_ICE -> spec.copy(temperature = -0.8f, hasPrecipitation = true)
            Items.ICE, Items.PACKED_ICE -> spec.copy(temperature = -0.3f, hasPrecipitation = true)
            Items.SNOWBALL, Items.SNOW_BLOCK -> spec.copy(temperature = 0.0f, hasPrecipitation = true)
            Items.WATER_BUCKET -> spec.copy(downfall = 0.95f, hasPrecipitation = true)
            Items.SAND, Items.RED_SAND -> spec.copy(
                temperature = maxOf(spec.temperature, 1.4f),
                downfall = 0.0f,
                hasPrecipitation = false,
            )
            Items.BLAZE_POWDER, Items.MAGMA_CREAM -> spec.copy(
                temperature = 2.0f,
                downfall = 0.0f,
                hasPrecipitation = false,
            )
            else -> null
        }

        private fun extractColorPair(stack: ItemStack): Pair<Int, Int?>? {
            val item = stack.item
            if (item is DyeItem) {
                return (item.dyeColor.fireworkColor and 0xFFFFFF) to null
            }
            if (item is PigmentItem) {
                val colors = PigmentColorExtractor.extractColors(stack, Util.NIL_UUID)
                val primary = (colors.firstOrNull() ?: return null) and 0xFFFFFF
                val secondary = colors.getOrNull(1)?.let { it and 0xFFFFFF }
                return primary to secondary
            }
            return null
        }

        private fun resolveVegetationPreset(stack: ItemStack): BiomeVegetationPreset? {
            val item = stack.item
            return when {
                item == Items.STICK -> BiomeVegetationPreset.NONE
                item == Items.OAK_SAPLING || item == Items.DARK_OAK_SAPLING -> BiomeVegetationPreset.OAK_FOREST
                item == Items.BIRCH_SAPLING -> BiomeVegetationPreset.BIRCH_FOREST
                item == Items.SPRUCE_SAPLING -> BiomeVegetationPreset.SPRUCE_TAIGA
                item == Items.CHERRY_SAPLING || item == Items.PINK_PETALS -> BiomeVegetationPreset.CHERRY_GROVE
                item == Items.JUNGLE_SAPLING || item == Items.MANGROVE_PROPAGULE -> BiomeVegetationPreset.JUNGLE
                item == Items.BAMBOO -> BiomeVegetationPreset.BAMBOO
                item == Items.SUGAR_CANE || item == Items.LILY_PAD -> BiomeVegetationPreset.SWAMP_REEDS
                item == Items.CACTUS || item == Items.DEAD_BUSH -> BiomeVegetationPreset.DESERT_CACTUS
                item == Items.CRIMSON_FUNGUS -> BiomeVegetationPreset.CRIMSON_FUNGUS
                item == Items.WARPED_FUNGUS -> BiomeVegetationPreset.WARPED_FUNGUS
                item == Items.RED_MUSHROOM || item == Items.BROWN_MUSHROOM -> BiomeVegetationPreset.MUSHROOM_ISLAND
                item == Items.AMETHYST_CLUSTER || item == Items.AMETHYST_SHARD -> BiomeVegetationPreset.AMETHYST_CRYSTALS
                stack.`is`(ItemTags.FLOWERS) -> BiomeVegetationPreset.FLOWER_MEADOW
                stack.`is`(ItemTags.SAPLINGS) -> BiomeVegetationPreset.OAK_FOREST
                item is BlockItem && item.block.defaultBlockState().`is`(BlockTags.SAPLINGS) -> BiomeVegetationPreset.OAK_FOREST
                else -> null
            }
        }

        private fun brightenRgb(rgb: Int, towardWhite: Float): Int {
            val r = (((rgb ushr 16) and 0xFF) + (255 - ((rgb ushr 16) and 0xFF)) * towardWhite).toInt().coerceIn(0, 255)
            val g = (((rgb ushr 8) and 0xFF) + (255 - ((rgb ushr 8) and 0xFF)) * towardWhite).toInt().coerceIn(0, 255)
            val b = ((rgb and 0xFF) + (255 - (rgb and 0xFF)) * towardWhite).toInt().coerceIn(0, 255)
            return (r shl 16) or (g shl 8) or b
        }

        private fun darkenRgb(rgb: Int, factor: Float): Int {
            val r = (((rgb ushr 16) and 0xFF) * factor).toInt().coerceIn(0, 255)
            val g = (((rgb ushr 8) and 0xFF) * factor).toInt().coerceIn(0, 255)
            val b = ((rgb and 0xFF) * factor).toInt().coerceIn(0, 255)
            return (r shl 16) or (g shl 8) or b
        }
    }
}
