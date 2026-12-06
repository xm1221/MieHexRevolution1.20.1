package cn.xm1221.MieHexRevolution.forge

import at.petrak.hexcasting.api.misc.MediaConstants
import at.petrak.hexcasting.common.items.magic.ItemMediaBattery
import at.petrak.hexcasting.common.lib.HexCreativeTabs
import cn.xm1221.MieHexRevolution.Miehex_revolutionClient
import cn.xm1221.MieHexRevolution.block.idea.client.IdeaBlockEntityRenderer
import cn.xm1221.MieHexRevolution.client.EngravedItemOverlayRenderer
import cn.xm1221.MieHexRevolution.client.pigment.CustomPigmentTextures
import cn.xm1221.MieHexRevolution.registry.Miehex_revolutionBlocks
import net.minecraft.world.item.ItemStack
import net.minecraftforge.client.ConfigScreenHandler.ConfigScreenFactory
import net.minecraftforge.client.event.ModelEvent
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent
import net.minecraftforge.eventbus.api.SubscribeEvent
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent
import thedarkcolour.kotlinforforge.forge.LOADING_CONTEXT

object ForgeMiehex_revolutionClient {
    @Suppress("UNUSED_PARAMETER")
    fun init(event: FMLClientSetupEvent) {
        Miehex_revolutionClient.init()
        IdeaBlockEntityRenderer.register()
        LOADING_CONTEXT.registerExtensionPoint(ConfigScreenFactory::class.java) {
            ConfigScreenFactory { _, parent -> Miehex_revolutionClient.getConfigScreen(parent) }
        }
    }

    @SubscribeEvent
    fun onRegisterReloadListeners(event: RegisterClientReloadListenersEvent) {
        event.registerReloadListener(CustomPigmentTextures.RELOAD_LISTENER)
        event.registerReloadListener(EngravedItemOverlayRenderer.RELOAD_LISTENER)
    }

    @SubscribeEvent
    fun onRegisterAdditionalModels(event: ModelEvent.RegisterAdditional) {
        for (id in EngravedItemOverlayRenderer.allRegisteredModels()) {
            event.register(id)
        }
    }

    @SubscribeEvent
    fun onBuildCreativeTab(event: BuildCreativeModeTabContentsEvent) {
        if (event.tab == HexCreativeTabs.HEX) {
            val stack = ItemStack(Miehex_revolutionBlocks.IDEA_SHARD.get())
            ItemMediaBattery.withMedia(stack, MediaConstants.QUENCHED_SHARD_UNIT, MediaConstants.QUENCHED_SHARD_UNIT)
            event.accept(stack)
            event.accept(ItemStack(Miehex_revolutionBlocks.IDEA_FULL.get()))
            event.accept(ItemStack(Miehex_revolutionBlocks.CUSTOM_PIGMENT.get()))
        }
    }
}
