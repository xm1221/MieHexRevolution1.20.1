package cn.xm1221.MieHexRevolution.item

import at.petrak.hexcasting.api.casting.iota.DoubleIota
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.iota.IotaType
import at.petrak.hexcasting.api.item.IotaHolderItem
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmBlueprint
import net.minecraft.ChatFormatting
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.chat.Component
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.level.Level
import java.util.Locale
import kotlin.math.roundToLong

/**
 * Dedicated Hex-writable Chrono Dial (`chrono_dial`) storing a target day-night cycle period
 * in ticks (`0` = frozen/fixed time, `200..240000` = custom cycle period where `24000` is 1×).
 *
 * Players write a numeric cycle period via standard Hex Casting `Write` (`书吏之策略`), read it
 * via `Read` (`书吏之反思`), and imprint it onto a World Keystone to control that realm's time speed.
 */
class ChronoDialItem(properties: Properties) : Item(properties), IotaHolderItem {

    override fun readIotaTag(stack: ItemStack): CompoundTag =
        IotaType.serialize(DoubleIota(getCycleTicks(stack).toDouble()))

    override fun writeable(stack: ItemStack): Boolean = true

    override fun canWrite(stack: ItemStack, iota: Iota?): Boolean {
        if (iota == null) return true
        return iota is DoubleIota && iota.double.isFinite() && iota.double >= 0.0
    }

    override fun writeDatum(stack: ItemStack, iota: Iota?) {
        if (iota == null) {
            stack.removeTagKey(KEY_CYCLE_TICKS)
            return
        }
        if (iota is DoubleIota && iota.double.isFinite() && iota.double >= 0.0) {
            setCycleTicks(stack, normalizeCycleTicks(iota.double.roundToLong()))
        }
    }

    override fun appendHoverText(
        stack: ItemStack,
        level: Level?,
        tooltip: MutableList<Component>,
        flag: TooltipFlag,
    ) {
        val ticks = getCycleTicks(stack)
        tooltip.add(formatCycleLabel(ticks).withStyle(ChatFormatting.GOLD))
    }

    companion object {
        private const val KEY_CYCLE_TICKS = "DayCycleTicks"

        fun normalizeCycleTicks(raw: Long): Long =
            if (raw <= 0L) 0L else raw.coerceIn(RealmBlueprint.MIN_DAY_CYCLE_TICKS, RealmBlueprint.MAX_DAY_CYCLE_TICKS)

        fun getCycleTicks(stack: ItemStack): Long {
            val tag = stack.tag ?: return RealmBlueprint.DEFAULT_DAY_CYCLE_TICKS
            if (!tag.contains(KEY_CYCLE_TICKS)) return RealmBlueprint.DEFAULT_DAY_CYCLE_TICKS
            return normalizeCycleTicks(tag.getLong(KEY_CYCLE_TICKS))
        }

        fun setCycleTicks(stack: ItemStack, ticks: Long) {
            stack.orCreateTag.putLong(KEY_CYCLE_TICKS, normalizeCycleTicks(ticks))
        }

        fun formatCycleShort(ticks: Long): String {
            if (ticks <= 0L) return "0×"
            val mult = RealmBlueprint.DEFAULT_DAY_CYCLE_TICKS.toDouble() / ticks.toDouble()
            return when {
                kotlin.math.abs(mult - mult.roundToLong()) < 0.05 -> "${mult.roundToLong()}×"
                mult < 1.0 -> String.format(Locale.ROOT, "%.2g×", mult)
                else -> String.format(Locale.ROOT, "%.1f×", mult)
            }
        }

        fun formatCycleLabel(ticks: Long): net.minecraft.network.chat.MutableComponent = if (ticks <= 0L) {
            Component.translatable("miehex_revolution.chrono.frozen")
        } else {
            Component.translatable("miehex_revolution.chrono.period", ticks, formatCycleShort(ticks))
        }
    }
}
