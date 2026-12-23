package cn.xm1221.MieHexRevolution.item

import cn.xm1221.MieHexRevolution.ideawork.tooltip.BiomeSpiritTooltipData
import cn.xm1221.MieHexRevolution.registry.Miehex_revolutionBlocks
import cn.xm1221.ideawork.api.biome.BiomeVegetationPreset
import net.minecraft.ChatFormatting
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.nbt.Tag
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.inventory.tooltip.TooltipComponent
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.level.Level
import java.util.Locale
import java.util.Optional

/**
 * Physical catalyst item carrying either a blank embryo, a reference to an existing biome
 * (`EXISTING`), or a custom runtime-synthesized biome configuration (`CUSTOM`).
 */
class BiomeSpiritItem(properties: Properties) : Item(properties) {

    override fun getName(stack: ItemStack): Component {
        val spec = readSpec(stack)
        return when (spec.mode) {
            BiomeSpiritMode.BLANK -> Component.translatable("item.miehex_revolution.biome_spirit.blank")
            BiomeSpiritMode.EXISTING -> {
                val biomeName = biomeDisplayName(spec.existingBiomeId)
                Component.translatable("item.miehex_revolution.biome_spirit.existing", biomeName)
            }
            BiomeSpiritMode.CUSTOM -> BiomeSpiritNaming.buildName(spec)
        }
    }

    override fun appendHoverText(
        stack: ItemStack,
        level: Level?,
        tooltipComponents: MutableList<Component>,
        isAdvanced: TooltipFlag,
    ) {
        val spec = readSpec(stack)
        when (spec.mode) {
            BiomeSpiritMode.BLANK -> Unit
            BiomeSpiritMode.EXISTING -> {
                if (isAdvanced.isAdvanced) {
                    val idText = spec.existingBiomeId?.toString() ?: "minecraft:plains"
                    tooltipComponents.add(
                        Component.literal(idText).withStyle(ChatFormatting.DARK_GRAY),
                    )
                }
            }
            BiomeSpiritMode.CUSTOM -> {
                val precipKey = if (spec.hasPrecipitation) {
                    "miehex_revolution.tooltip.biome_spirit.precip_yes"
                } else {
                    "miehex_revolution.tooltip.biome_spirit.precip_no"
                }
                tooltipComponents.add(
                    Component.translatable(
                        "miehex_revolution.tooltip.biome_spirit.climate",
                        String.format(Locale.ROOT, "%.1f", spec.temperature),
                        String.format(Locale.ROOT, "%.1f", spec.downfall),
                        Component.translatable(precipKey),
                    ).withStyle(ChatFormatting.GRAY),
                )
                if (spec.topBlockId != null || spec.underBlockId != null) {
                    val topName = blockDisplayName(spec.topBlockId)
                    val underName = blockDisplayName(spec.underBlockId)
                    tooltipComponents.add(
                        Component.translatable("miehex_revolution.tooltip.biome_spirit.strata", topName, underName)
                            .withStyle(ChatFormatting.GRAY),
                    )
                }
                if (spec.vegetationPreset != BiomeVegetationPreset.INHERIT) {
                    val vegName = Component.translatable(
                        "miehex_revolution.biome_spirit.vegetation.${spec.vegetationPreset.name.lowercase(Locale.ROOT)}",
                    )
                    tooltipComponents.add(
                        Component.translatable("miehex_revolution.tooltip.biome_spirit.vegetation", vegName)
                            .withStyle(ChatFormatting.DARK_GREEN),
                    )
                }
                if (spec.mobSpawns.isNotEmpty()) {
                    val mobNames = spec.mobSpawns.joinToString(", ") { entry ->
                        BuiltInRegistries.ENTITY_TYPE.getOptional(entry.entityTypeId)
                            .map { it.description.string }
                            .orElse(entry.entityTypeId.path)
                    }
                    tooltipComponents.add(
                        Component.translatable("miehex_revolution.tooltip.biome_spirit.mobs", mobNames)
                            .withStyle(ChatFormatting.GOLD),
                    )
                }
            }
        }
    }

    override fun getTooltipImage(stack: ItemStack): Optional<TooltipComponent> {
        val spec = readSpec(stack)
        return if (spec.mode == BiomeSpiritMode.BLANK) {
            Optional.empty()
        } else {
            Optional.of(BiomeSpiritTooltipData(spec))
        }
    }

    companion object {
        const val TAG_BIOME_SPIRIT = "BiomeSpirit"

        fun readSpec(stack: ItemStack): BiomeSpiritSpec {
            val tag = stack.tag ?: return BiomeSpiritSpec()
            if (!tag.contains(TAG_BIOME_SPIRIT, Tag.TAG_COMPOUND.toInt())) {
                return BiomeSpiritSpec()
            }
            return BiomeSpiritSpec.fromTag(tag.getCompound(TAG_BIOME_SPIRIT))
        }

        fun writeSpec(stack: ItemStack, spec: BiomeSpiritSpec) {
            val tag = stack.orCreateTag
            if (spec.mode == BiomeSpiritMode.BLANK) {
                tag.remove(TAG_BIOME_SPIRIT)
            } else {
                tag.put(TAG_BIOME_SPIRIT, spec.toTag())
            }
        }

        fun createBlankStack(): ItemStack = ItemStack(Miehex_revolutionBlocks.BIOME_SPIRIT.get())

        fun createExistingStack(biomeId: ResourceLocation): ItemStack =
            createBlankStack().also { stack ->
                writeSpec(stack, BiomeSpiritSpec(mode = BiomeSpiritMode.EXISTING, existingBiomeId = biomeId))
            }

        fun createCustomStack(spec: BiomeSpiritSpec): ItemStack =
            createBlankStack().also { stack ->
                writeSpec(stack, spec.copy(mode = BiomeSpiritMode.CUSTOM))
            }

        fun createStackFromSpec(spec: BiomeSpiritSpec): ItemStack = when (spec.mode) {
            BiomeSpiritMode.BLANK -> createBlankStack()
            BiomeSpiritMode.EXISTING -> spec.existingBiomeId?.let { createExistingStack(it) } ?: createBlankStack()
            BiomeSpiritMode.CUSTOM -> createCustomStack(spec)
        }

        fun pureBiomeName(spec: BiomeSpiritSpec): Component = when (spec.mode) {
            BiomeSpiritMode.BLANK -> Component.translatable("miehex_revolution.keystone.preview.default_biome")
            BiomeSpiritMode.EXISTING -> biomeDisplayName(spec.existingBiomeId)
            BiomeSpiritMode.CUSTOM -> BiomeSpiritNaming.buildName(spec, includeSuffix = false)
        }

        private fun biomeDisplayName(id: ResourceLocation?): Component {
            if (id == null) return Component.literal("unknown")
            return Component.translatableWithFallback(
                "biome.${id.namespace}.${id.path}",
                BiomeSpiritSpec.formatBiomeFallbackName(id),
            )
        }

        private fun blockDisplayName(id: ResourceLocation?): Component {
            if (id == null) return Component.literal("-")
            return BuiltInRegistries.BLOCK.getOptional(id)
                .map<Component> { it.name }
                .orElse(Component.literal(id.toString()))
        }
    }
}
