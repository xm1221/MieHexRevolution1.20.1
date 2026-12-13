package cn.xm1221.MieHexRevolution.mixin;

import at.petrak.hexcasting.api.casting.eval.CastingEnvironment;
import at.petrak.hexcasting.api.casting.eval.env.PackagedItemCastEnv;
import at.petrak.hexcasting.api.casting.eval.vm.CastingVM;
import at.petrak.hexcasting.common.items.magic.ItemArtifact;
import at.petrak.hexcasting.common.items.magic.ItemCypher;
import at.petrak.hexcasting.common.items.magic.ItemPackagedHex;
import at.petrak.hexcasting.common.items.magic.ItemTrinket;
import cn.xm1221.MieHexRevolution.api.item.EngravedItem;
import cn.xm1221.MieHexRevolution.api.item.EngravedItems;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 为造物（密文、饰品、造物）接入 {@link EngravedItem} 接口：
 * 施法前将物品上刻印的 {@code ImportsIota} 预写入新建的 {@link CastingVM}。
 */
@Mixin(ItemPackagedHex.class)
public abstract class MixinItemPackagedHex implements EngravedItem {

    @Override
    public ResourceLocation getEngravedOverlayModel(ItemStack stack) {
        Object self = this;
        if (self instanceof ItemCypher) {
            return EngravedItems.OVERLAY_CYPHER;
        }
        if (self instanceof ItemTrinket) {
            return EngravedItems.OVERLAY_TRINKET;
        }
        if (self instanceof ItemArtifact) {
            return EngravedItems.OVERLAY_ARTIFACT;
        }
        return EngravedItems.OVERLAY_GENERIC;
    }

    @WrapOperation(
        method = "use",
        at = @At(
            value = "INVOKE",
            target = "Lat/petrak/hexcasting/api/casting/eval/vm/CastingVM;empty(Lat/petrak/hexcasting/api/casting/eval/CastingEnvironment;)Lat/petrak/hexcasting/api/casting/eval/vm/CastingVM;"
        )
    )
    private CastingVM miehex_revolution$applyEngravedPackagedImports(
        CastingEnvironment env,
        Operation<CastingVM> original
    ) {
        CastingVM vm = original.call(env);
        if (env instanceof PackagedItemCastEnv pkgEnv && pkgEnv.getCastingEntity() != null) {
            ItemStack stack = pkgEnv.getCastingEntity().getItemInHand(pkgEnv.getCastingHand());
            if (EngravedItems.isEngraved(stack)) {
                vm.setImage(this.applyEngravedImports(stack, vm.getImage()));
            }
        }
        return vm;
    }
}
