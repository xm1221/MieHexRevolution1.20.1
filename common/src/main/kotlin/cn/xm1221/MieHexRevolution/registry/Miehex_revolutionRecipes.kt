package cn.xm1221.MieHexRevolution.registry

import cn.xm1221.MieHexRevolution.Miehex_revolution
import cn.xm1221.MieHexRevolution.recipe.BiomeSpiritCraftingRecipe
import cn.xm1221.MieHexRevolution.recipe.BiomeSpiritShapedRecipe
import cn.xm1221.MieHexRevolution.recipe.BiomeSpiritWashRecipe
import cn.xm1221.MieHexRevolution.recipe.EngraveItemRecipe
import dev.architectury.registry.registries.DeferredRegister
import dev.architectury.registry.registries.RegistrySupplier
import net.minecraft.core.registries.Registries
import net.minecraft.world.item.crafting.RecipeSerializer
import net.minecraft.world.item.crafting.SimpleCraftingRecipeSerializer

object Miehex_revolutionRecipes {
    private val RECIPE_SERIALIZERS = DeferredRegister.create(Miehex_revolution.MODID, Registries.RECIPE_SERIALIZER)

    val ENGRAVE_ITEM: RegistrySupplier<RecipeSerializer<EngraveItemRecipe>> =
        RECIPE_SERIALIZERS.register("engrave_item") {
            SimpleCraftingRecipeSerializer(::EngraveItemRecipe)
        }
    val BIOME_SPIRIT_SHAPED: RegistrySupplier<RecipeSerializer<BiomeSpiritShapedRecipe>> =
        RECIPE_SERIALIZERS.register("biome_spirit_shaped") {
            BiomeSpiritShapedRecipe.Serializer
        }
    val BIOME_SPIRIT_EDIT: RegistrySupplier<RecipeSerializer<BiomeSpiritCraftingRecipe>> =
        RECIPE_SERIALIZERS.register("biome_spirit_edit") {
            SimpleCraftingRecipeSerializer(::BiomeSpiritCraftingRecipe)
        }
    val BIOME_SPIRIT_WASH: RegistrySupplier<RecipeSerializer<BiomeSpiritWashRecipe>> =
        RECIPE_SERIALIZERS.register("biome_spirit_wash") {
            SimpleCraftingRecipeSerializer(::BiomeSpiritWashRecipe)
        }

    fun init() {
        RECIPE_SERIALIZERS.register()
    }
}
