package cn.xm1221.MieHexRevolution.neoforge

import cn.xm1221.MieHexRevolution.Miehex_revolution
import cn.xm1221.MieHexRevolution.registry.Miehex_revolutionCreativeTabs
import net.neoforged.bus.api.IEventBus
import net.neoforged.fml.ModContainer
import net.neoforged.fml.common.Mod
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent

@Mod(Miehex_revolution.MODID)
class NeoforgeMiehex_revolution(modBus: IEventBus, container: ModContainer) {
    init {
        setModEventBus(modBus)
        modBus.addListener(NeoforgePigmentCapabilities::registerCaps)
        modBus.addListener(::onBuildCreativeTab)
        Miehex_revolution.init()
    }

    private fun onBuildCreativeTab(event: BuildCreativeModeTabContentsEvent) {
        if (event.tabKey == Miehex_revolutionCreativeTabs.HEX_TAB_KEY) {
            Miehex_revolutionCreativeTabs.buildHexTabEntries().forEach(event::accept)
        }
    }
}
