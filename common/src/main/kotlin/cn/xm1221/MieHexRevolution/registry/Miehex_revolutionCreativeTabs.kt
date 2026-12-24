package cn.xm1221.MieHexRevolution.registry

import at.petrak.hexcasting.api.HexAPI
import at.petrak.hexcasting.api.misc.MediaConstants
import at.petrak.hexcasting.common.items.magic.ItemMediaBattery
import cn.xm1221.MieHexRevolution.item.BiomeSpiritItem
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.CreativeModeTab
import net.minecraft.world.item.ItemStack

object Miehex_revolutionCreativeTabs {
    @JvmField
    val HEX_TAB_KEY: ResourceKey<CreativeModeTab> =
        ResourceKey.create(Registries.CREATIVE_MODE_TAB, HexAPI.modLoc("hexcasting"))

    fun buildHexTabEntries(): List<ItemStack> {
        val shard = ItemStack(Miehex_revolutionBlocks.IDEA_SHARD.get())
        ItemMediaBattery.withMedia(
            shard,
            MediaConstants.QUENCHED_SHARD_UNIT,
            MediaConstants.QUENCHED_SHARD_UNIT,
        )
        return listOf(
            ItemStack(Miehex_revolutionBlocks.IDEA_FULL.get()),
            ItemStack(Miehex_revolutionBlocks.REALM_KEYSTONE.get()),
            ItemStack(Miehex_revolutionBlocks.REALM_PYLON.get()),
            ItemStack(Miehex_revolutionBlocks.CHRONO_DIAL.get()),
            ItemStack(Miehex_revolutionBlocks.INFINITE_MATTER.get()),
            shard,
            ItemStack(Miehex_revolutionBlocks.CUSTOM_PIGMENT.get()),
            BiomeSpiritItem.createBlankStack(),
            BiomeSpiritItem.createExistingStack(ResourceLocation("minecraft", "plains")),
            BiomeSpiritItem.createExistingStack(ResourceLocation("minecraft", "forest")),
            BiomeSpiritItem.createExistingStack(ResourceLocation("minecraft", "jungle")),
            BiomeSpiritItem.createExistingStack(ResourceLocation("minecraft", "desert")),
            BiomeSpiritItem.createExistingStack(ResourceLocation("minecraft", "ocean")),
            BiomeSpiritItem.createExistingStack(ResourceLocation("minecraft", "warm_ocean")),
            BiomeSpiritItem.createExistingStack(ResourceLocation("minecraft", "frozen_ocean")),
            BiomeSpiritItem.createExistingStack(ResourceLocation("minecraft", "cherry_grove")),
            BiomeSpiritItem.createExistingStack(ResourceLocation("minecraft", "mushroom_fields")),
            BiomeSpiritItem.createExistingStack(ResourceLocation("minecraft", "snowy_slopes")),
            BiomeSpiritItem.createExistingStack(ResourceLocation("minecraft", "badlands")),
            BiomeSpiritItem.createExistingStack(ResourceLocation("minecraft", "crimson_forest")),
            BiomeSpiritItem.createExistingStack(ResourceLocation("minecraft", "warped_forest")),
            BiomeSpiritItem.createExistingStack(ResourceLocation("minecraft", "lush_caves")),
            BiomeSpiritItem.createExistingStack(ResourceLocation("minecraft", "deep_dark")),
        )
    }
}
