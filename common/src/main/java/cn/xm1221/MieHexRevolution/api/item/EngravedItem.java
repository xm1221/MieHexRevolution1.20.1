package cn.xm1221.MieHexRevolution.api.item;

import at.petrak.hexcasting.api.casting.eval.vm.CastingImage;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * 刻印物品接口：任何实现该接口（或通过 Mixin 混入）的物品均可在合成台中使用
 * 写有 {@link cn.xm1221.MieHexRevolution.api.casting.iota.ImportsIota} 的结念绳进行刻印，
 * 将刻印集保存在物品 NBT（{@link EngravedItems#TAG_ENGRAVED_IMPORTS}）中，
 * 并在施法时自动适用，同时在渲染时叠层显示对应的结念绳/刻印纹饰。
 */
public interface EngravedItem {

    /**
     * 判断给定物品栈是否允许被刻印。
     */
    default boolean canEngrave(ItemStack stack) {
        return true;
    }

    /**
     * 当物品已被刻印时，是否允许使用新的结念绳再次合成以覆写刻印集。
     */
    default boolean canOverwriteEngraved(ItemStack stack) {
        return true;
    }

    /**
     * 返回物品被刻印后用于叠层渲染的独立模型 ID；返回 {@code null} 则不渲染叠层。
     */
    @Nullable
    default ResourceLocation getEngravedOverlayModel(ItemStack stack) {
        return EngravedItems.OVERLAY_GENERIC;
    }

    /**
     * 格式化被刻印后的物品名称。
     */
    default Component formatEngravedName(ItemStack stack, Component baseName) {
        return Component.translatable("miehex_revolution.engraved.name", baseName);
    }

    /**
     * 读取该物品当前绑定的 {@code ImportsIota} NBT；默认读取标准刻印标签
     * {@link EngravedItems#TAG_ENGRAVED_IMPORTS}。
     */
    @Nullable
    default CompoundTag getEngravedImportsTag(ItemStack stack) {
        return EngravedItems.getStoredImportsTag(stack);
    }

    /**
     * 将该物品储存的刻印集写入给定的 {@link CastingImage}，返回更新后的镜像。
     */
    default CastingImage applyEngravedImports(ItemStack stack, CastingImage image) {
        return EngravedItems.applyToImage(stack, image);
    }
}
