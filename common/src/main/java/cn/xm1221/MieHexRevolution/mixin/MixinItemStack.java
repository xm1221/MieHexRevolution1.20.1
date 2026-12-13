package cn.xm1221.MieHexRevolution.mixin;

import at.petrak.hexcasting.api.casting.eval.vm.CastingImage;
import at.petrak.hexcasting.api.casting.eval.vm.CastingVM;
import at.petrak.hexcasting.api.mod.HexTags;
import at.petrak.hexcasting.common.items.ItemStaff;
import at.petrak.hexcasting.xplat.IXplatAbstractions;
import cn.xm1221.MieHexRevolution.api.item.EngravedItems;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 统一处理刻印物品的默认名称前缀，以及任意法杖（含 {@link ItemStaff} 及其子类、
 * 带有 {@code hexcasting:staves} 标签的万法之杖等）打开施法界面时的刻印集同步/退出。
 */
@Mixin(ItemStack.class)
public abstract class MixinItemStack {

    @Inject(method = "getHoverName", at = @At("RETURN"), cancellable = true)
    private void miehex_revolution$formatEngravedHoverName(CallbackInfoReturnable<Component> cir) {
        ItemStack self = (ItemStack) (Object) this;
        if (!self.has(DataComponents.CUSTOM_NAME) && EngravedItems.isEngraved(self)) {
            cir.setReturnValue(EngravedItems.formatHoverName(self, cir.getReturnValue()));
        }
    }

    @Inject(method = "use", at = @At("RETURN"))
    private void miehex_revolution$handleStaffEngravedImports(
        Level world, Player player, InteractionHand hand,
        CallbackInfoReturnable<InteractionResultHolder<ItemStack>> cir
    ) {
        if (world.isClientSide || !(player instanceof ServerPlayer serverPlayer)) {
            return;
        }
        if (!cir.getReturnValue().getResult().consumesAction()) {
            return;
        }
        ItemStack self = (ItemStack) (Object) this;
        if (!(self.getItem() instanceof ItemStaff) && !self.is(HexTags.Items.STAVES)) {
            return;
        }
        CastingVM vm = IXplatAbstractions.INSTANCE.getStaffcastVM(serverPlayer, hand);
        if (EngravedItems.isEngraved(self)) {
            CastingImage updated = EngravedItems.markStaffEngravedImports(
                EngravedItems.applyEngravedToImage(self, vm.getImage())
            );
            IXplatAbstractions.INSTANCE.setStaffcastImage(serverPlayer, updated);
            EngravedItems.syncKeysForImage(serverPlayer, updated);
        } else {
            CastingImage current = vm.getImage();
            CastingImage cleared = EngravedItems.clearStaffEngravedImports(current);
            if (cleared != current) {
                IXplatAbstractions.INSTANCE.setStaffcastImage(serverPlayer, cleared);
            }
            EngravedItems.syncKeysForImage(serverPlayer, cleared);
        }
    }
}
