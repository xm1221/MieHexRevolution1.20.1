package cn.xm1221.MieHexRevolution.api.item

import at.petrak.hexcasting.api.casting.eval.vm.CastingImage
import at.petrak.hexcasting.api.casting.iota.IotaType
import at.petrak.hexcasting.api.item.IotaHolderItem
import at.petrak.hexcasting.common.items.storage.ItemThoughtKnot
import at.petrak.hexcasting.common.lib.hex.HexIotaTypes
import cn.xm1221.MieHexRevolution.Miehex_revolution
import cn.xm1221.MieHexRevolution.api.casting.iota.ImportsIota
import cn.xm1221.MieHexRevolution.networking.Miehex_revolutionNetworking
import cn.xm1221.MieHexRevolution.networking.msg.MsgSyncImportKeysS2C
import cn.xm1221.MieHexRevolution.util.importKeyString
import net.minecraft.ChatFormatting
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.Tag
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.ItemStack

/**
 * 刻印物品公共工具与 NBT 读写中枢。
 *
 * 注意：客户端提示与配方匹配等路径必须保持 tag-only（不得反序列化 Iota，
 * 以免实体/世界相关 Iota 在没有 ServerLevel 时崩溃）。
 */
object EngravedItems {

    @JvmField
    val TAG_ENGRAVED_IMPORTS: String = "${Miehex_revolution.MODID}:engraved_imports"

    @JvmField
    val USERDATA_IMPORTS_FROM_STAFF: String = "${Miehex_revolution.MODID}:imports_from_staff"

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
    val ALMIGHTY_STAFF_ID: ResourceLocation = ResourceLocation("almightly_staff", "all_in_one")

    @JvmStatic
    fun isAlmightyStaff(stack: ItemStack): Boolean =
        !stack.isEmpty &&
            stack.item is IotaHolderItem &&
            BuiltInRegistries.ITEM.getKey(stack.item) == ALMIGHTY_STAFF_ID

    @JvmStatic
    fun isValidImportsTag(tag: CompoundTag?): Boolean =
        tag != null && IotaType.getTypeFromTag(tag) === ImportsIota.Type

    @JvmStatic
    fun isEngravable(stack: ItemStack): Boolean {
        if (stack.isEmpty) return false
        val item = stack.item as? EngravedItem ?: return false
        return item.canEngrave(stack)
    }

    @JvmStatic
    fun getStoredImportsTag(stack: ItemStack): CompoundTag? {
        if (stack.isEmpty) return null
        val root = stack.tag ?: return null
        if (!root.contains(TAG_ENGRAVED_IMPORTS, Tag.TAG_COMPOUND.toInt())) return null
        val tag = root.getCompound(TAG_ENGRAVED_IMPORTS)
        return if (isValidImportsTag(tag)) tag else null
    }

    @JvmStatic
    fun getImportsTag(stack: ItemStack): CompoundTag? {
        if (stack.isEmpty) return null
        val item = stack.item
        if (item is EngravedItem) {
            val tag = item.getEngravedImportsTag(stack)
            return if (isValidImportsTag(tag)) tag else null
        }
        if (isAlmightyStaff(stack)) {
            val tag = (item as IotaHolderItem).readIotaTag(stack)
            return if (isValidImportsTag(tag)) tag else null
        }
        return null
    }

    @JvmStatic
    fun isEngraved(stack: ItemStack): Boolean = getImportsTag(stack) != null

    @JvmStatic
    fun canEngraveWith(target: ItemStack, importsTag: CompoundTag): Boolean {
        if (!isEngravable(target) || !isValidImportsTag(importsTag)) return false
        val engraved = target.item as EngravedItem
        return !isEngraved(target) || engraved.canOverwriteEngraved(target)
    }

    @JvmStatic
    fun setImportsTag(stack: ItemStack, importsTag: CompoundTag) {
        stack.orCreateTag.put(TAG_ENGRAVED_IMPORTS, importsTag.copy())
    }

    @JvmStatic
    fun clearImports(stack: ItemStack) {
        stack.removeTagKey(TAG_ENGRAVED_IMPORTS)
    }

    @JvmStatic
    fun extractImportsTagFromKnot(stack: ItemStack): CompoundTag? {
        if (stack.isEmpty) return null
        val knot = stack.item as? ItemThoughtKnot ?: return null
        val tag = knot.readIotaTag(stack) ?: return null
        return if (isValidImportsTag(tag)) tag else null
    }

    @JvmStatic
    fun applyToImage(stack: ItemStack, image: CastingImage): CastingImage {
        val tag = getImportsTag(stack) ?: return image
        val data = image.userData.copy()
        data.put("imports", tag.copy())
        return image.copy(userData = data)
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
    fun markStaffEngravedImports(image: CastingImage): CastingImage {
        val data = image.userData.copy()
        data.putBoolean(USERDATA_IMPORTS_FROM_STAFF, true)
        return image.copy(userData = data)
    }

    @JvmStatic
    fun clearStaffEngravedImports(image: CastingImage): CastingImage {
        if (!image.userData.getBoolean(USERDATA_IMPORTS_FROM_STAFF)) return image
        val data = image.userData.copy()
        data.remove("imports")
        data.remove(USERDATA_IMPORTS_FROM_STAFF)
        return image.copy(userData = data)
    }

    @JvmStatic
    fun syncKeysForImage(player: ServerPlayer, image: CastingImage) {
        val userData = image.userData
        val keys = if (userData.getBoolean("run_raw") || !userData.contains("imports", Tag.TAG_COMPOUND.toInt())) {
            emptyList()
        } else {
            val deserialized = IotaType.deserialize(userData.getCompound("imports"), player.serverLevel())
            if (deserialized is ImportsIota) {
                deserialized.imports.keys.map(::importKeyString)
            } else {
                emptyList()
            }
        }
        Miehex_revolutionNetworking.CHANNEL.sendToPlayer(player, MsgSyncImportKeysS2C(keys))
    }

    @JvmStatic
    fun readEntriesList(importsTag: CompoundTag): ListTag {
        val dataTag = importsTag.getCompound(HexIotaTypes.KEY_DATA)
        return dataTag.getList("entries", Tag.TAG_COMPOUND.toInt())
    }

    @JvmStatic
    fun buildTooltipLines(stack: ItemStack, lines: MutableList<Component>, showDetails: Boolean) {
        val importsTag = getImportsTag(stack) ?: return
        val entries = readEntriesList(importsTag)
        lines.add(
            Component.translatable("miehex_revolution.tooltip.engraved", IotaType.getDisplay(importsTag))
                .withStyle(ChatFormatting.GRAY),
        )
        val count = entries.size
        if (count <= 0) return
        if (showDetails) {
            val shown = minOf(count, ImportsIota.MAX_DISPLAY_ENTRIES)
            for (i in 0 until shown) {
                val entry = entries.getCompound(i)
                val line = Component.literal("  ")
                    .append(IotaType.getDisplay(entry.getCompound("pattern")))
                    .append(Component.literal(" → ").withStyle(ChatFormatting.DARK_GRAY))
                    .append(IotaType.getDisplay(entry.getCompound("value")))
                lines.add(line)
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
