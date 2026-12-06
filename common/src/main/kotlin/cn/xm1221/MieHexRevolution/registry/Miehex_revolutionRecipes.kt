package cn.xm1221.MieHexRevolution.registry

import cn.xm1221.MieHexRevolution.Miehex_revolution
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

    fun init() {
        RECIPE_SERIALIZERS.register()
    }
}
