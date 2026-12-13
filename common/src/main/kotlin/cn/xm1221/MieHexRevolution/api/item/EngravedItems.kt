package cn.xm1221.MieHexRevolution.api.item

import at.petrak.hexcasting.api.casting.eval.vm.CastingImage
import at.petrak.hexcasting.api.casting.iota.PatternIota
import at.petrak.hexcasting.api.item.IotaHolderItem
import at.petrak.hexcasting.common.items.storage.ItemThoughtKnot
import cn.xm1221.MieHexRevolution.Miehex_revolution
import cn.xm1221.MieHexRevolution.api.casting.iota.ImportsIota
import cn.xm1221.MieHexRevolution.networking.msg.MsgSyncImportKeysS2C
import cn.xm1221.MieHexRevolution.registry.MieHexRevolutionDataComponents
import cn.xm1221.MieHexRevolution.util.importKeyString
import net.minecraft.ChatFormatting
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.ItemStack

/**
 * 刻印物品公共工具与 DataComponent 读写中枢。
 */
object EngravedItems {

    @JvmField
    val OVERLAY_STAFF: ResourceLocation = Miehex_revolution.id("item/overlay/engraved_staff")

    @JvmField
    val OVERLAY_CYPHER: ResourceLocation = Miehex_revolution.id("item/overlay/engraved_cypher")

    @JvmField
    val OVERLAY_TRINKET: ResourceLocation = Miehex_revolution.id("item/overlay/engraved_trinket")

    @JvmField
    val OVERLAY_ARTIFACT: ResourceLocation = Miehex_revolution.id("item/overlay/engraved_artifact")

    @JvmField
    val OVERLAY_GENERIC: ResourceLocation = Miehex_revolution.id("item/overlay/engraved_generic")

    @JvmField
    val ALMIGHTY_STAFF_ID: ResourceLocation = ResourceLocation.fromNamespaceAndPath("almightly_staff", "all_in_one")

    @JvmStatic
    fun isAlmightyStaff(stack: ItemStack): Boolean =
        !stack.isEmpty &&
            stack.item is IotaHolderItem &&
            BuiltInRegistries.ITEM.getKey(stack.item) == ALMIGHTY_STAFF_ID

    @JvmStatic
    fun isEngravable(stack: ItemStack): Boolean {
        if (stack.isEmpty) return false
        val item = stack.item as? EngravedItem ?: return false
        return item.canEngrave(stack)
    }

    @JvmStatic
    fun getStoredImports(stack: ItemStack): ImportsIota? {
        if (stack.isEmpty) return null
        return stack.get(MieHexRevolutionDataComponents.ENGRAVED_IMPORTS.get())
    }

    @JvmStatic
    fun getImports(stack: ItemStack): ImportsIota? {
        if (stack.isEmpty) return null
        val item = stack.item
        if (item is EngravedItem) {
            return item.getEngravedImports(stack)
        }
        if (isAlmightyStaff(stack)) {
            return (item as IotaHolderItem).readIota(stack) as? ImportsIota
        }
        return null
    }

    @JvmStatic
    fun isEngraved(stack: ItemStack): Boolean = getImports(stack) != null

    @JvmStatic
    fun canEngraveWith(target: ItemStack, imports: ImportsIota): Boolean {
        if (!isEngravable(target)) return false
        val engraved = target.item as EngravedItem
        return !isEngraved(target) || engraved.canOverwriteEngraved(target)
    }

    @JvmStatic
    fun setImports(stack: ItemStack, imports: ImportsIota) {
        stack.set(MieHexRevolutionDataComponents.ENGRAVED_IMPORTS.get(), imports)
    }

    @JvmStatic
    fun clearImports(stack: ItemStack) {
        stack.remove(MieHexRevolutionDataComponents.ENGRAVED_IMPORTS.get())
    }

    @JvmStatic
    fun extractImportsFromKnot(stack: ItemStack): ImportsIota? {
        if (stack.isEmpty) return null
        val knot = stack.item as? ItemThoughtKnot ?: return null
        return knot.readIota(stack) as? ImportsIota
    }

    @JvmStatic
    fun applyToImage(stack: ItemStack, image: CastingImage): CastingImage {
        val imports = getImports(stack) ?: return image
        return image.withComponent(ImportsIota.COMPONENT, imports)
    }

    @JvmStatic
    fun applyEngravedToImage(stack: ItemStack, image: CastingImage): CastingImage {
        val item = stack.item
        return if (item is EngravedItem) {
            item.applyEngravedImports(stack, image)
        } else {
            applyToImage(stack, image)
        }
    }

    @JvmStatic
    fun formatHoverName(stack: ItemStack, baseName: Component): Component {
        val item = stack.item
        return if (item is EngravedItem) {
            item.formatEngravedName(stack, baseName)
        } else {
            Component.translatable("miehex_revolution.engraved.name", baseName)
        }
    }

    @JvmStatic
    fun markStaffEngravedImports(image: CastingImage): CastingImage =
        image.withComponent(ImportsIota.STAFF_ENGRAVED_IMPORTS, true)

    @JvmStatic
    fun clearStaffEngravedImports(image: CastingImage): CastingImage {
        if (image.getComponent(ImportsIota.STAFF_ENGRAVED_IMPORTS) != true) return image
        return image.withoutComponent(ImportsIota.COMPONENT)
            .withoutComponent(ImportsIota.STAFF_ENGRAVED_IMPORTS)
    }

    @JvmStatic
    fun syncKeysForImage(player: ServerPlayer, image: CastingImage) {
        val keys = if (image.getComponent(ImportsIota.RAW_COMPONENT) == true) {
            emptyList()
        } else {
            image.getComponent(ImportsIota.COMPONENT)?.imports?.keys?.map(::importKeyString) ?: emptyList()
        }
        MsgSyncImportKeysS2C(keys).sendToPlayer(player)
    }

    @JvmStatic
    fun buildTooltipLines(stack: ItemStack, lines: MutableList<Component>, showDetails: Boolean) {
        val imports = getImports(stack) ?: return
        lines.add(
            Component.translatable("miehex_revolution.tooltip.engraved", imports.display())
                .withStyle(ChatFormatting.GRAY),
        )
        val count = imports.imports.size
        if (count <= 0) return
        if (showDetails) {
            val shown = minOf(count, ImportsIota.MAX_DISPLAY_ENTRIES)
            var index = 0
            for ((pattern, value) in imports.imports) {
                if (index >= shown) break
                val line = Component.literal("  ")
                    .append(PatternIota(pattern).display())
                    .append(Component.literal(" → ").withStyle(ChatFormatting.DARK_GRAY))
                    .append(value.display())
                lines.add(line)
                index++
            }
            if (count > shown) {
                lines.add(Component.literal("  …(+${count - shown})").withStyle(ChatFormatting.DARK_GRAY))
            }
        } else {
            lines.add(
                Component.translatable("miehex_revolution.tooltip.engraved.shift")
                    .withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC),
            )
        }
    }
}
