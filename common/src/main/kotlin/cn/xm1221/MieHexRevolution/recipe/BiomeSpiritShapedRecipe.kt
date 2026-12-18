package cn.xm1221.MieHexRevolution.recipe

import cn.xm1221.MieHexRevolution.item.BiomeSpiritItem
import cn.xm1221.MieHexRevolution.registry.Miehex_revolutionRecipes
import com.google.gson.JsonObject
import com.google.gson.JsonSyntaxException
import net.minecraft.core.NonNullList
import net.minecraft.core.RegistryAccess
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.crafting.CraftingBookCategory
import net.minecraft.world.item.crafting.Ingredient
import net.minecraft.world.item.crafting.RecipeSerializer
import net.minecraft.world.item.crafting.ShapedRecipe

/**
 * Standard shaped crafting recipe producing an `EXISTING` [BiomeSpiritItem] with NBT `biomeId`.
 * Subclasses [ShapedRecipe] so JEI/REI/EMI and both Fabric/Forge recipe books understand it directly.
 */
class BiomeSpiritShapedRecipe(
    id: ResourceLocation,
    group: String,
    category: CraftingBookCategory,
    width: Int,
    height: Int,
    ingredients: NonNullList<Ingredient>,
    val biomeId: ResourceLocation,
    showNotification: Boolean,
) : ShapedRecipe(
    id,
    group,
    category,
    width,
    height,
    ingredients,
    BiomeSpiritItem.createExistingStack(biomeId),
    showNotification,
) {
    override fun getSerializer(): RecipeSerializer<*> = Miehex_revolutionRecipes.BIOME_SPIRIT_SHAPED.get()

    object Serializer : RecipeSerializer<BiomeSpiritShapedRecipe> {
        override fun fromJson(recipeId: ResourceLocation, json: JsonObject): BiomeSpiritShapedRecipe {
            val base = RecipeSerializer.SHAPED_RECIPE.fromJson(recipeId, json)
            val biomeRaw = json.get("biome")?.asString
                ?: throw JsonSyntaxException("Missing 'biome' field in biome_spirit_shaped recipe '$recipeId'")
            val biomeId = ResourceLocation.tryParse(biomeRaw)
                ?: throw JsonSyntaxException("Invalid 'biome' ResourceLocation '$biomeRaw' in '$recipeId'")
            return BiomeSpiritShapedRecipe(
                id = recipeId,
                group = base.group,
                category = base.category(),
                width = base.width,
                height = base.height,
                ingredients = base.ingredients,
                biomeId = biomeId,
                showNotification = base.showNotification(),
            )
        }

        override fun fromNetwork(recipeId: ResourceLocation, buffer: FriendlyByteBuf): BiomeSpiritShapedRecipe {
            val base = RecipeSerializer.SHAPED_RECIPE.fromNetwork(recipeId, buffer)
            val biomeId = buffer.readResourceLocation()
            return BiomeSpiritShapedRecipe(
                id = recipeId,
                group = base.group,
                category = base.category(),
                width = base.width,
                height = base.height,
                ingredients = base.ingredients,
                biomeId = biomeId,
                showNotification = base.showNotification(),
            )
        }

        override fun toNetwork(buffer: FriendlyByteBuf, recipe: BiomeSpiritShapedRecipe) {
            RecipeSerializer.SHAPED_RECIPE.toNetwork(buffer, recipe)
            buffer.writeResourceLocation(recipe.biomeId)
        }
    }
}
