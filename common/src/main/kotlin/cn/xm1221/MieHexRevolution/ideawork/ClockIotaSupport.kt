package cn.xm1221.MieHexRevolution.ideawork

import at.petrak.hexcasting.api.casting.iota.DoubleIota
import at.petrak.hexcasting.api.casting.iota.Iota
import net.minecraft.server.level.ServerLevel

/**
 * Native Hex Casting [at.petrak.hexcasting.api.addldata.ADIotaHolder] logic for vanilla Clocks.
 *
 * Returns `DoubleIota(dayCycleTicks)` in dimensions with an active day-night cycle, or `null`
 * in fixed-time dimensions (Nether, End, frozen Idea Realms) so vanilla `OpRead` naturally
 * throws its standard unreadable-item mishap (`iota.read`) and `OpReadable` returns `false`.
 */
object ClockIotaSupport {
    fun readClockCycleIota(world: ServerLevel?): Iota? {
        if (world == null || world.dimensionType().hasFixedTime()) return null
        val cycleTicks = IdeaRealmRuntime.getDayCycleTicks(world)
        if (cycleTicks <= 0L) return null
        return DoubleIota(cycleTicks.toDouble())
    }
}
