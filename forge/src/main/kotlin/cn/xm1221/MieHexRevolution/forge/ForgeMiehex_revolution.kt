package cn.xm1221.MieHexRevolution.forge

import dev.architectury.platform.forge.EventBuses
import cn.xm1221.MieHexRevolution.Miehex_revolution
import cn.xm1221.MieHexRevolution.forge.datagen.ForgeMiehex_revolutionDatagen
import cn.xm1221.MieHexRevolution.registry.Miehex_revolutionCreativeTabs
import net.minecraft.world.item.ItemStack
import net.minecraftforge.common.MinecraftForge
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent
import net.minecraftforge.fml.common.Mod
import net.minecraftforge.fml.loading.FMLEnvironment
import thedarkcolour.kotlinforforge.forge.MOD_BUS

@Mod(Miehex_revolution.MODID)
class ForgeMiehex_revolution {
    init {
        MOD_BUS.apply {
            EventBuses.registerModEventBus(Miehex_revolution.MODID, this)
            if (FMLEnvironment.dist.isClient) {
                addListener(ForgeMiehex_revolutionClient::init)
                register(ForgeMiehex_revolutionClient)
            }
            addListener(::onBuildCreativeTab)
            addListener(ForgeMiehex_revolutionDatagen::init)
            addListener(ForgeMiehex_revolutionServer::init)
        }
        MinecraftForge.EVENT_BUS.addGenericListener(ItemStack::class.java, ForgePigmentCapabilities::attachItemCaps)
        if (FMLEnvironment.dist.isClient) {
            MinecraftForge.EVENT_BUS.addListener(ForgeMiehex_revolutionClient::onRenderLevelStage)
        }
        Miehex_revolution.init()
    }

    private fun onBuildCreativeTab(event: BuildCreativeModeTabContentsEvent) {
        if (event.tabKey == Miehex_revolutionCreativeTabs.HEX_TAB_KEY) {
            Miehex_revolutionCreativeTabs.buildHexTabEntries().forEach(event::accept)
        }
    }
}
