package cn.xm1221.MieHexRevolution.registry

import cn.xm1221.MieHexRevolution.Miehex_revolution
import cn.xm1221.MieHexRevolution.block.astrolabe.RealmPylonBlock
import cn.xm1221.MieHexRevolution.block.idea.*
import cn.xm1221.MieHexRevolution.block.keystone.RealmKeystoneBlock
import cn.xm1221.MieHexRevolution.item.BiomeSpiritItem
import cn.xm1221.MieHexRevolution.item.ChronoDialItem
import cn.xm1221.MieHexRevolution.item.InfiniteMatterItem
import cn.xm1221.MieHexRevolution.item.ItemCustomPigment
import cn.xm1221.MieHexRevolution.item.ItemIdeaShard
import dev.architectury.registry.registries.DeferredRegister
import dev.architectury.registry.registries.RegistrySupplier
import net.minecraft.core.registries.Registries
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.Item
import net.minecraft.world.item.Rarity
import net.minecraft.world.level.block.Block

object Miehex_revolutionBlocks {
    private val BLOCKS = DeferredRegister.create(Miehex_revolution.MODID, Registries.BLOCK)
    private val ITEMS = DeferredRegister.create(Miehex_revolution.MODID, Registries.ITEM)

    val IDEA_FULL: RegistrySupplier<IdeaFullBlock> = registerBlockItem("idea_full", ::IdeaFullBlock)
    val REALM_KEYSTONE: RegistrySupplier<RealmKeystoneBlock> = registerBlockItem("realm_keystone", ::RealmKeystoneBlock)
    val IDEA_SHARD: RegistrySupplier<ItemIdeaShard> = ITEMS.register("idea_shard") {
        ItemIdeaShard(Item.Properties().stacksTo(1).rarity(Rarity.UNCOMMON))
    }
    val CUSTOM_PIGMENT: RegistrySupplier<ItemCustomPigment> = ITEMS.register("custom_pigment") {
        ItemCustomPigment(Item.Properties().stacksTo(1))
    }
    val BIOME_SPIRIT: RegistrySupplier<BiomeSpiritItem> = ITEMS.register("biome_spirit") {
        BiomeSpiritItem(Item.Properties().stacksTo(16).rarity(Rarity.UNCOMMON))
    }
    val INFINITE_MATTER: RegistrySupplier<InfiniteMatterItem> = ITEMS.register("infinite_matter") {
        InfiniteMatterItem(Item.Properties().stacksTo(1).rarity(Rarity.EPIC))
    }
    val CHRONO_DIAL: RegistrySupplier<ChronoDialItem> = ITEMS.register("chrono_dial") {
        ChronoDialItem(Item.Properties().stacksTo(1).rarity(Rarity.UNCOMMON))
    }
    val REALM_PYLON: RegistrySupplier<RealmPylonBlock> = registerBlockItem("realm_pylon", ::RealmPylonBlock)

    fun init() {
        BLOCKS.register()
        ITEMS.register()
    }

    private fun <T : Block> registerBlockItem(name: String, factory: () -> T): RegistrySupplier<T> {
        val block = BLOCKS.register(name, factory)
        ITEMS.register(name) { BlockItem(block.get(), Item.Properties()) }
        return block
    }
}
