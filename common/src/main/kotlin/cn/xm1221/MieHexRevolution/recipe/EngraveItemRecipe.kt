package cn.xm1221.MieHexRevolution.recipe

import cn.xm1221.MieHexRevolution.api.item.EngravedItems
import cn.xm1221.MieHexRevolution.registry.Miehex_revolutionRecipes
import net.minecraft.core.RegistryAccess
import net.minecraft.nbt.CompoundTag
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.inventory.CraftingContainer
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.crafting.CraftingBookCategory
import net.minecraft.world.item.crafting.CustomRecipe
import net.minecraft.world.item.crafting.RecipeSerializer
import net.minecraft.world.level.Level

/**
 * 无序合成：任意实现了 [cn.xm1221.MieHexRevolution.api.item.EngravedItem] 的物品
 * + 写有 [cn.xm1221.MieHexRevolution.api.casting.iota.ImportsIota] 的结念绳
 * → 带有刻印集 NBT 的目标物品（支持再次合成覆写）。
 */
class EngraveItemRecipe(
    id: ResourceLocation,
    category: CraftingBookCategory,
) : CustomRecipe(id, category) {

    override fun matches(container: CraftingContainer, level: Level): Boolean =
        findIngredients(container) != null

    override fun assemble(container: CraftingContainer, registryAccess: RegistryAccess): ItemStack {
        val (target, importsTag) = findIngredients(container) ?: return ItemStack.EMPTY
        val result = target.copyWithCount(1)
        EngravedItems.setImportsTag(result, importsTag)
        return result
    }

    override fun canCraftInDimensions(width: Int, height: Int): Boolean = width * height >= 2

    override fun getSerializer(): RecipeSerializer<*> = Miehex_revolutionRecipes.ENGRAVE_ITEM.get()

    private fun findIngredients(container: CraftingContainer): Pair<ItemStack, CompoundTag>? {
        var target: ItemStack? = null
        var importsTag: CompoundTag? = null
        for (slot in 0 until container.containerSize) {
            val stack = container.getItem(slot)
            if (stack.isEmpty) continue
            val knotTag = EngravedItems.extractImportsTagFromKnot(stack)
            if (knotTag != null) {
                if (importsTag != null) return null
                importsTag = knotTag
            } else if (EngravedItems.isEngravable(stack)) {
                if (target != null) return null
                target = stack
            } else {
                return null
            }
        }
        if (target == null || importsTag == null) return null
        if (!EngravedItems.canEngraveWith(target, importsTag)) return null
        return target to importsTag
    }
}
