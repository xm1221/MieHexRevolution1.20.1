package cn.xm1221.MieHexRevolution.item

import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.level.Level

/**
 * Creative-only catalyst that instantly satisfies all material & media requirements
 * of a World Keystone (without being consumed) and transitions it directly to READY.
 */
class InfiniteMatterItem(properties: Properties) : Item(properties) {

    override fun isFoil(stack: ItemStack): Boolean = true

    override fun appendHoverText(
        stack: ItemStack,
        level: Level?,
        tooltipComponents: MutableList<Component>,
        isAdvanced: TooltipFlag,
    ) {
        tooltipComponents.add(
            Component.translatable("item.miehex_revolution.infinite_matter.tooltip")
                .withStyle(ChatFormatting.LIGHT_PURPLE),
        )
    }
}
