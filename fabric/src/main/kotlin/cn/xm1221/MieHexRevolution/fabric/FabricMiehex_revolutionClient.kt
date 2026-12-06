package cn.xm1221.MieHexRevolution.fabric

import at.petrak.hexcasting.api.misc.MediaConstants
import at.petrak.hexcasting.common.items.magic.ItemMediaBattery
import at.petrak.hexcasting.common.lib.HexCreativeTabs
import cn.xm1221.MieHexRevolution.Miehex_revolution
import cn.xm1221.MieHexRevolution.Miehex_revolutionClient
import cn.xm1221.MieHexRevolution.block.idea.client.IdeaBlockEntityRenderer
import cn.xm1221.MieHexRevolution.client.EngravedItemOverlayRenderer
import cn.xm1221.MieHexRevolution.client.pigment.CustomPigmentTextures
import cn.xm1221.MieHexRevolution.registry.Miehex_revolutionBlocks
import dev.architectury.registry.ReloadListenerRegistry
import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.server.packs.PackType
import net.minecraft.world.item.ItemStack

object FabricMiehex_revolutionClient : ClientModInitializer {
    override fun onInitializeClient() {
        Miehex_revolutionClient.init()
        IdeaBlockEntityRenderer.register()
        ReloadListenerRegistry.register(
            PackType.CLIENT_RESOURCES,
            CustomPigmentTextures.RELOAD_LISTENER,
            Miehex_revolution.id("custom_pigment_textures"),
        )
        ReloadListenerRegistry.register(
            PackType.CLIENT_RESOURCES,
            EngravedItemOverlayRenderer.RELOAD_LISTENER,
            Miehex_revolution.id("engraved_item_overlays"),
        )
        ModelLoadingPlugin.register { ctx ->
            ctx.addModels(EngravedItemOverlayRenderer.allRegisteredModels())
        }

        val hexTab = BuiltInRegistries.CREATIVE_MODE_TAB.getResourceKey(HexCreativeTabs.HEX) ?: return
        ItemGroupEvents.modifyEntriesEvent(hexTab.get()).register { entries ->
            val stack = ItemStack(Miehex_revolutionBlocks.IDEA_SHARD.get())
            ItemMediaBattery.withMedia(stack, MediaConstants.QUENCHED_SHARD_UNIT, MediaConstants.QUENCHED_SHARD_UNIT)
            entries.accept(stack)
            entries.accept(ItemStack(Miehex_revolutionBlocks.IDEA_FULL.get()))
            entries.accept(ItemStack(Miehex_revolutionBlocks.CUSTOM_PIGMENT.get()))
        }
    }
}
