package cn.xm1221.MieHexRevolution.registry

import cn.xm1221.MieHexRevolution.Miehex_revolution
import cn.xm1221.MieHexRevolution.menu.RealmAstrolabeMenu
import dev.architectury.registry.menu.MenuRegistry
import dev.architectury.registry.registries.DeferredRegister
import dev.architectury.registry.registries.RegistrySupplier
import net.minecraft.core.registries.Registries
import net.minecraft.world.inventory.MenuType

object Miehex_revolutionMenus {
    private val MENUS = DeferredRegister.create(Miehex_revolution.MODID, Registries.MENU)

    val REALM_ASTROLABE: RegistrySupplier<MenuType<RealmAstrolabeMenu>> =
        MENUS.register("realm_astrolabe") { MenuRegistry.ofExtended(::RealmAstrolabeMenu) }

    fun init() {
        MENUS.register()
    }
}
