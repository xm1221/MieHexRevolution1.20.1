package cn.xm1221.MieHexRevolution

import cn.xm1221.MieHexRevolution.api.item.EngravedItems
import cn.xm1221.MieHexRevolution.client.registerPatternColorWorkers
import cn.xm1221.MieHexRevolution.config.Miehex_revolutionClientConfig
import dev.architectury.event.events.client.ClientTooltipEvent
import me.shedaniel.autoconfig.AutoConfig
import net.minecraft.client.gui.screens.Screen

object Miehex_revolutionClient {
    fun init() {
        Miehex_revolutionClientConfig.init()
        registerPatternColorWorkers()
        ClientTooltipEvent.ITEM.register { stack, lines, _, _ ->
            EngravedItems.buildTooltipLines(stack, lines, Screen.hasShiftDown())
        }
    }

    fun getConfigScreen(parent: Screen): Screen {
        return AutoConfig.getConfigScreen(Miehex_revolutionClientConfig.GlobalConfig::class.java, parent).get()
    }
}
