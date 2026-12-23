package cn.xm1221.MieHexRevolution.ideawork

import at.petrak.hexcasting.api.casting.iota.IotaType
import at.petrak.hexcasting.api.item.IotaHolderItem
import at.petrak.hexcasting.api.item.PigmentItem
import at.petrak.hexcasting.common.lib.hex.HexIotaTypes
import at.petrak.hexcasting.xplat.IXplatAbstractions
import cn.xm1221.MieHexRevolution.api.casting.iota.NoiseMapIota
import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseMap
import cn.xm1221.MieHexRevolution.pigment.PigmentColorExtractor
import net.minecraft.Util
import net.minecraft.nbt.CompoundTag
import net.minecraft.world.item.DyeItem
import net.minecraft.world.item.ItemStack

/**
 * Tag-only item inspection helpers safe to invoke on both client (UI / tooltips) and server.
 */
object RealmItemHelpers {

    fun extractNoiseMap(stack: ItemStack): NoiseMap? {
        if (stack.isEmpty) return null
        val tag = runCatching { IXplatAbstractions.INSTANCE.findDataHolder(stack)?.readIotaTag() }.getOrNull()
            ?: (stack.item as? IotaHolderItem)?.readIotaTag(stack)
            ?: return null
        if (IotaType.getTypeFromTag(tag) != NoiseMapIota.Type) return null
        val data = tag.get(HexIotaTypes.KEY_DATA) as? CompoundTag ?: return null
        return NoiseMap.fromTag(data)
    }

    fun extractSkyColorsRgb(stack: ItemStack): List<Int> {
        if (stack.isEmpty) return emptyList()
        val item = stack.item
        if (item is DyeItem) {
            return listOf(item.dyeColor.fireworkColor and 0xFFFFFF)
        }
        if (item is PigmentItem) {
            val colors = PigmentColorExtractor.extractColors(stack, Util.NIL_UUID)
            return colors.map { it and 0xFFFFFF }.distinct().take(8)
        }
        return emptyList()
    }

    fun extractSkyColorRgb(stack: ItemStack): Int? =
        extractSkyColorsRgb(stack).firstOrNull()
}
