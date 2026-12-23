package cn.xm1221.MieHexRevolution

import cn.xm1221.MieHexRevolution.api.item.EngravedItems
import cn.xm1221.MieHexRevolution.block.keystone.RealmKeystoneBlock
import cn.xm1221.MieHexRevolution.client.ideawork.GenesisWorldVfxRenderer
import cn.xm1221.MieHexRevolution.client.ideawork.HexGenesisVfxRenderer
import cn.xm1221.MieHexRevolution.client.ideawork.InlineNoiseClientInterop
import cn.xm1221.MieHexRevolution.client.ideawork.RealmAstrolabeScreen
import cn.xm1221.MieHexRevolution.client.ideawork.RealmKeystoneLensOverlay
import cn.xm1221.MieHexRevolution.client.ideawork.RealmKeystonePreviewScreen
import cn.xm1221.MieHexRevolution.client.registerPatternColorWorkers
import cn.xm1221.MieHexRevolution.config.Miehex_revolutionClientConfig
import cn.xm1221.MieHexRevolution.registry.Miehex_revolutionBlocks
import cn.xm1221.MieHexRevolution.registry.Miehex_revolutionMenus
import cn.xm1221.ideawork.api.vfx.VfxRendererRegistry
import dev.architectury.event.events.client.ClientPlayerEvent
import dev.architectury.event.events.client.ClientTooltipEvent
import dev.architectury.platform.Platform
import dev.architectury.registry.client.rendering.RenderTypeRegistry
import dev.architectury.registry.menu.MenuRegistry
import me.shedaniel.autoconfig.AutoConfig
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.renderer.RenderType

object Miehex_revolutionClient {
    fun init() {
        Miehex_revolutionClientConfig.init()
        registerPatternColorWorkers()
        RenderTypeRegistry.register(RenderType.cutout(), Miehex_revolutionBlocks.REALM_KEYSTONE.get())
        RenderTypeRegistry.register(RenderType.cutout(), Miehex_revolutionBlocks.REALM_ASTROLABE.get())
        RenderTypeRegistry.register(RenderType.cutout(), Miehex_revolutionBlocks.REALM_PYLON.get())
        MenuRegistry.registerScreenFactory(Miehex_revolutionMenus.REALM_ASTROLABE.get(), ::RealmAstrolabeScreen)
        VfxRendererRegistry.register(HexGenesisVfxRenderer)
        RealmKeystoneLensOverlay.register()
        RealmKeystoneBlock.openPreviewScreenClient = { pos ->
            val mc = Minecraft.getInstance()
            mc.setScreen(RealmKeystonePreviewScreen(pos))
        }
        ClientPlayerEvent.CLIENT_PLAYER_QUIT.register { _ -> GenesisWorldVfxRenderer.clear() }
        if (Platform.isModLoaded("inline")) {
            InlineNoiseClientInterop.init()
        }
        ClientTooltipEvent.ITEM.register { stack, lines, _ ->
            EngravedItems.buildTooltipLines(stack, lines, Screen.hasShiftDown())
        }
    }

    fun getConfigScreen(parent: Screen): Screen {
        return AutoConfig.getConfigScreen(Miehex_revolutionClientConfig.GlobalConfig::class.java, parent).get()
    }
}
