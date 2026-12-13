package cn.xm1221.MieHexRevolution.recipe

import cn.xm1221.MieHexRevolution.api.casting.iota.ImportsIota
import cn.xm1221.MieHexRevolution.api.item.EngravedItems
import cn.xm1221.MieHexRevolution.registry.Miehex_revolutionRecipes
import net.minecraft.core.HolderLookup
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.crafting.CraftingBookCategory
import net.minecraft.world.item.crafting.CraftingInput
import net.minecraft.world.item.crafting.CustomRecipe
import net.minecraft.world.item.crafting.RecipeSerializer
import net.minecraft.world.level.Level

/**
 * 无序合成：任意实现了 [cn.xm1221.MieHexRevolution.api.item.EngravedItem] 的物品
 * + 写有 [ImportsIota] 的结念绳
 * → 带有刻印集 DataComponent 的目标物品（支持再次合成覆写）。
 */
class EngraveItemRecipe(
    category: CraftingBookCategory,
) : CustomRecipe(category) {

    override fun matches(input: CraftingInput, level: Level): Boolean =
        findIngredients(input) != null

    override fun assemble(input: CraftingInput, registries: HolderLookup.Provider): ItemStack {
        val (target, imports) = findIngredients(input) ?: return ItemStack.EMPTY
        val result = target.copyWithCount(1)
        EngravedItems.setImports(result, imports)
        return result
    }

    override fun canCraftInDimensions(width: Int, height: Int): Boolean = width * height >= 2

    override fun getSerializer(): RecipeSerializer<*> = Miehex_revolutionRecipes.ENGRAVE_ITEM.get()

    private fun findIngredients(input: CraftingInput): Pair<ItemStack, ImportsIota>? {
        var target: ItemStack? = null
        var imports: ImportsIota? = null
        for (slot in 0 until input.size()) {
            val stack = input.getItem(slot)
            if (stack.isEmpty) continue
            val knotImports = EngravedItems.extractImportsFromKnot(stack)
            if (knotImports != null) {
                if (imports != null) return null
                imports = knotImports
            } else if (EngravedItems.isEngravable(stack)) {
                if (target != null) return null
                target = stack
            } else {
                return null
            }
        }
        if (target == null || imports == null) return null
        if (!EngravedItems.canEngraveWith(target, imports)) return null
        return target to imports
    }
}
