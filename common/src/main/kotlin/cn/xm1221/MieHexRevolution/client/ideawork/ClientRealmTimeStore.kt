package cn.xm1221.MieHexRevolution.client.ideawork

import cn.xm1221.MieHexRevolution.networking.msg.MsgRealmTimeS2C
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.level.GameRules
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToLong

/**
 * Client-side per-dimension day-night clock advancing smoothly at `24000 / dayCycleTicks`
 * ticks per client tick and applying directly to [ClientLevel.setDayTime].
 */
object ClientRealmTimeStore {
    private data class TimeState(
        var dayCycleTicks: Long,
        var dayTime: Double,
    )

    private val states = ConcurrentHashMap<ResourceLocation, TimeState>()

    fun applySync(msg: MsgRealmTimeS2C) {
        if (msg.dayCycleTicks <= 0L) {
            states.remove(msg.dimension)
            return
        }
        states[msg.dimension] = TimeState(msg.dayCycleTicks, msg.dayTime)
    }

    fun clear() {
        states.clear()
    }

    fun onClientLevelTick(level: ClientLevel) {
        val dimId = level.dimension().location()
        val state = states[dimId] ?: return
        if (state.dayCycleTicks <= 0L || level.dimensionType().hasFixedTime()) return
        if (level.gameRules.getBoolean(GameRules.RULE_DAYLIGHT)) {
            state.dayTime += 24000.0 / state.dayCycleTicks.toDouble()
        }
        level.setDayTime(state.dayTime.roundToLong())
    }
}
