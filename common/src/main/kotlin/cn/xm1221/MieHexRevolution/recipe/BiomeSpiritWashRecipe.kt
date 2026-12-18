package cn.xm1221.MieHexRevolution.recipe

import cn.xm1221.MieHexRevolution.item.BiomeSpiritItem
import cn.xm1221.MieHexRevolution.registry.Miehex_revolutionRecipes
import net.minecraft.core.NonNullList
import net.minecraft.core.RegistryAccess
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.inventory.CraftingContainer
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.crafting.CraftingBookCategory
import net.minecraft.world.item.crafting.CustomRecipe
import net.minecraft.world.item.crafting.RecipeSerializer
import net.minecraft.world.level.Level

/**
 * Shapeless washing recipe: a [BiomeSpiritItem] with mob spawns + a Wet Sponge -> clears its mob
 * spawn list and leaves behind a dry Sponge.
 */
class BiomeSpiritWashRecipe(
    id: ResourceLocation,
    category: CraftingBookCategory,
) : CustomRecipe(id, category) {

    override fun matches(container: CraftingContainer, level: Level): Boolean =
        findPair(container) != null

    override fun assemble(container: CraftingContainer, registryAccess: RegistryAccess): ItemStack {
        val spiritStack = findPair(container)?.first ?: return ItemStack.EMPTY
        val spec = BiomeSpiritItem.readSpec(spiritStack)
        return BiomeSpiritItem.createCustomStack(spec.copy(mobSpawns = emptyList()))
    }

    override fun getRemainingItems(container: CraftingContainer): NonNullList<ItemStack> {
        val remaining = super.getRemainingItems(container)
        val spongeSlot = findPair(container)?.second ?: return remaining
        remaining[spongeSlot] = ItemStack(Items.SPONGE)
        return remaining
    }

    override fun canCraftInDimensions(width: Int, height: Int): Boolean = width * height >= 2

    override fun getSerializer(): RecipeSerializer<*> = Miehex_revolutionRecipes.BIOME_SPIRIT_WASH.get()

    private fun findPair(container: CraftingContainer): Pair<ItemStack, Int>? {
        var spiritStack: ItemStack? = null
        var spongeSlot = -1
        for (slot in 0 until container.containerSize) {
            val stack = container.getItem(slot)
            if (stack.isEmpty) continue
            when {
                stack.item is BiomeSpiritItem -> {
                    if (spiritStack != null) return null
                    val spec = BiomeSpiritItem.readSpec(stack)
                    if (spec.mobSpawns.isEmpty()) return null
                    spiritStack = stack
                }
                stack.item == Items.WET_SPONGE -> {
                    if (spongeSlot >= 0) return null
                    spongeSlot = slot
                }
                else -> return null
            }
        }
        return if (spiritStack != null && spongeSlot >= 0) spiritStack to spongeSlot else null
    }
}
