package cn.xm1221.MieHexRevolution.ideawork.tooltip

import at.petrak.hexcasting.api.item.IotaHolderItem
import at.petrak.hexcasting.common.lib.hex.HexIotaTypes
import cn.xm1221.MieHexRevolution.api.casting.iota.RealmIota
import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseMap
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmBlueprint
import cn.xm1221.MieHexRevolution.item.BiomeSpiritSpec
import net.minecraft.nbt.Tag
import net.minecraft.world.inventory.tooltip.TooltipComponent
import net.minecraft.world.item.ItemStack
import java.util.Optional

data class NoiseMapTooltipData(val map: NoiseMap) : TooltipComponent

data class RealmBlueprintTooltipData(val blueprint: RealmBlueprint) : TooltipComponent

data class BiomeSpiritTooltipData(val spec: BiomeSpiritSpec) : TooltipComponent

data class RealmTooltipData(val realm: RealmIota.Data) : TooltipComponent

/**
 * Inspects [IotaHolderItem] NBT tags (client-safe, no ServerLevel deserialization) and emits
 * rich preview [TooltipComponent]s for `NoiseMapIota`, `RealmBlueprintIota`, and `RealmIota`.
 */
object IotaTooltipExtractor {
    private const val TYPE_NOISE_MAP = "miehex_revolution:noise_map"
    private const val TYPE_REALM_BLUEPRINT = "miehex_revolution:realm_blueprint"
    private const val TYPE_REALM = "miehex_revolution:realm"

    @JvmStatic
    fun extract(stack: ItemStack): Optional<TooltipComponent> {
        val holder = stack.item as? IotaHolderItem ?: return Optional.empty()
        val rawTag = holder.readIotaTag(stack) ?: return Optional.empty()
        val typeId = rawTag.getString(HexIotaTypes.KEY_TYPE)
        if (!rawTag.contains(HexIotaTypes.KEY_DATA, Tag.TAG_COMPOUND.toInt())) {
            return Optional.empty()
        }
        val dataTag = rawTag.getCompound(HexIotaTypes.KEY_DATA)
        return when (typeId) {
            TYPE_NOISE_MAP -> NoiseMap.fromTag(dataTag)
                ?.let { Optional.of(NoiseMapTooltipData(it)) }
                ?: Optional.empty()
            TYPE_REALM_BLUEPRINT -> RealmBlueprint.fromTag(dataTag)
                ?.let { Optional.of(RealmBlueprintTooltipData(it)) }
                ?: Optional.empty()
            TYPE_REALM -> RealmIota.Data.fromTag(dataTag)
                ?.let { Optional.of(RealmTooltipData(it)) }
                ?: Optional.empty()
            else -> Optional.empty()
        }
    }
}
