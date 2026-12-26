package cn.xm1221.MieHexRevolution.mixin;

import cn.xm1221.MieHexRevolution.ideawork.IdeaRealmRuntime;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Vanilla {@link PlayerList#sendLevelInfo} always sends the Overworld's {@code WorldBorder} on
 * login, respawn, and dimension travel. For finite Idea Realms, immediately override with the
 * realm's own {@link ServerLevel#getWorldBorder()} so the client renders and collides with the
 * finite chunk boundary, while returning to normal dimensions keeps the Overworld border intact.
 */
@Mixin(PlayerList.class)
public abstract class MixinPlayerListWorldBorder {

    @Inject(method = "sendLevelInfo", at = @At("TAIL"))
    private void miehex_revolution$syncIdeaRealmWorldBorder(
        ServerPlayer player,
        ServerLevel level,
        CallbackInfo ci
    ) {
        IdeaRealmRuntime.INSTANCE.syncRealmWorldBorderToPlayer(player, level);
    }
}
