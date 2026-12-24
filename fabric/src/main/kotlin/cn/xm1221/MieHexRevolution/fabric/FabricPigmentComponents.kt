package cn.xm1221.MieHexRevolution.fabric

import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.item.IotaHolderItem
import at.petrak.hexcasting.api.item.PigmentItem
import at.petrak.hexcasting.fabric.cc.HexCardinalComponents
import at.petrak.hexcasting.fabric.cc.adimpl.CCItemIotaHolder
import cn.xm1221.MieHexRevolution.ideawork.ClockIotaSupport
import cn.xm1221.MieHexRevolution.pigment.PigmentColorExtractor
import dev.onyxstudios.cca.api.v3.item.ItemComponentFactoryRegistry
import dev.onyxstudios.cca.api.v3.item.ItemComponentInitializer
import net.minecraft.nbt.CompoundTag
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.Items

class FabricPigmentComponents : ItemComponentInitializer {
    override fun registerItemComponentFactories(registry: ItemComponentFactoryRegistry) {
        registry.register(
            { it is PigmentItem && it !is IotaHolderItem },
            HexCardinalComponents.IOTA_HOLDER,
        ) { stack ->
            CCItemIotaHolder.Static(stack) { s ->
                PigmentColorExtractor.readColorIota(s, PigmentColorExtractor.currentCasterUuid())
            }
        }

        registry.register(
            Items.CLOCK,
            HexCardinalComponents.IOTA_HOLDER,
        ) { stack ->
            object : CCItemIotaHolder(stack) {
                override fun readIotaTag(): CompoundTag? = null
                override fun readIota(world: ServerLevel): Iota? = ClockIotaSupport.readClockCycleIota(world)
                override fun emptyIota(): Iota? = null
                override fun writeable(): Boolean = false
                override fun writeIota(iota: Iota?, simulate: Boolean): Boolean = false
            }
        }
    }
}
