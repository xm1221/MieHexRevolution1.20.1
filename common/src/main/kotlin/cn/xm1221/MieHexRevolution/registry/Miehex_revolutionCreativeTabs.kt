package cn.xm1221.MieHexRevolution.registry

import at.petrak.hexcasting.api.item.MediaHolderItem
import at.petrak.hexcasting.api.misc.MediaConstants
import at.petrak.hexcasting.common.lib.HexCreativeTabs
import net.minecraft.resources.ResourceKey
import net.minecraft.world.item.CreativeModeTab
import net.minecraft.world.item.ItemStack

object Miehex_revolutionCreativeTabs {
    @JvmField
    val HEX_TAB_KEY: ResourceKey<CreativeModeTab> = HexCreativeTabs.HEX_KEY

    fun buildHexTabEntries(): List<ItemStack> {
        val shard = ItemStack(Miehex_revolutionBlocks.IDEA_SHARD.get())
        (shard.item as? MediaHolderItem)?.setMedia(shard, MediaConstants.QUENCHED_SHARD_UNIT)
        return listOf(
            ItemStack(Miehex_revolutionBlocks.IDEA_FULL.get()),
            shard,
            ItemStack(Miehex_revolutionBlocks.CUSTOM_PIGMENT.get()),
        )
    }
}
