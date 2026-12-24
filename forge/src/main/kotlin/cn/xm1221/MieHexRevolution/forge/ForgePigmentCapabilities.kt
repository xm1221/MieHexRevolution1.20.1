package cn.xm1221.MieHexRevolution.forge

import at.petrak.hexcasting.api.addldata.ADIotaHolder
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.item.IotaHolderItem
import at.petrak.hexcasting.api.item.PigmentItem
import at.petrak.hexcasting.forge.cap.ForgeCapabilityHandler
import at.petrak.hexcasting.forge.cap.HexCapabilities
import at.petrak.hexcasting.forge.cap.adimpl.CapStaticIotaHolder
import cn.xm1221.MieHexRevolution.Miehex_revolution
import cn.xm1221.MieHexRevolution.ideawork.ClockIotaSupport
import cn.xm1221.MieHexRevolution.pigment.PigmentColorExtractor
import net.minecraft.nbt.CompoundTag
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraftforge.event.AttachCapabilitiesEvent

object ForgePigmentCapabilities {
    private val CAP_ID = Miehex_revolution.id("pigment_iota")
    private val CLOCK_CAP_ID = Miehex_revolution.id("clock_iota")

    fun attachItemCaps(event: AttachCapabilitiesEvent<ItemStack>) {
        val stack = event.`object`
        val item = stack.item
        if (item is PigmentItem && item !is IotaHolderItem) {
            event.addCapability(
                CAP_ID,
                ForgeCapabilityHandler.provide(stack, HexCapabilities.IOTA) {
                    CapStaticIotaHolder(
                        { s -> PigmentColorExtractor.readColorIota(s, PigmentColorExtractor.currentCasterUuid()) },
                        stack,
                    )
                },
            )
        } else if (item == Items.CLOCK) {
            event.addCapability(
                CLOCK_CAP_ID,
                ForgeCapabilityHandler.provide(stack, HexCapabilities.IOTA) {
                    object : ADIotaHolder {
                        override fun readIotaTag(): CompoundTag? = null
                        override fun readIota(world: ServerLevel): Iota? = ClockIotaSupport.readClockCycleIota(world)
                        override fun emptyIota(): Iota? = null
                        override fun writeable(): Boolean = false
                        override fun writeIota(iota: Iota?, simulate: Boolean): Boolean = false
                    }
                },
            )
        }
    }
}
