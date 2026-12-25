from hexdoc.minecraft.recipe.recipes import CraftingShapedRecipe


class BiomeSpiritShapedRecipe(
    CraftingShapedRecipe,
    type="miehex_revolution:biome_spirit_shaped",
):
    biome: str
