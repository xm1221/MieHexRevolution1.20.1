package cn.xm1221.MieHexRevolution.registry

import cn.xm1221.MieHexRevolution.Miehex_revolution
import cn.xm1221.MieHexRevolution.api.casting.iota.ImportsIota
import dev.architectury.registry.registries.DeferredRegister
import dev.architectury.registry.registries.RegistrySupplier
import net.minecraft.core.component.DataComponentType
import net.minecraft.core.registries.Registries

object MieHexRevolutionDataComponents {
    private val DATA_COMPONENTS = DeferredRegister.create(Miehex_revolution.MODID, Registries.DATA_COMPONENT_TYPE)

    @JvmField
    val ENGRAVED_IMPORTS: RegistrySupplier<DataComponentType<ImportsIota>> =
        DATA_COMPONENTS.register("engraved_imports") {
            DataComponentType.builder<ImportsIota>()
                .persistent(ImportsIota.CODEC)
                .networkSynchronized(ImportsIota.STREAM_CODEC)
                .build()
        }

    fun init() {
        DATA_COMPONENTS.register()
    }
}
