package cn.xm1221.MieHexRevolution.compat.cinematics

import cn.xm1221.MieHexRevolution.Miehex_revolution
import com.immersivecinematics.immersive_cinematics.trigger.network.S2CPlayScriptPacket
import net.minecraft.server.level.ServerPlayer

/**
 * Isolated ImmersiveCinematics bridge — the ONLY class in MieHex:Revolution that imports
 * `com.immersivecinematics.*`. Must only ever be touched after `Platform.isModLoaded("immersive_cinematics")`.
 */
internal object KaitianCinematicSender {

    fun sendToPlayer(player: ServerPlayer, scriptJson: String, label: String): Boolean {
        return runCatching {
            val ok = S2CPlayScriptPacket.send(player, scriptJson)
            if (!ok) {
                Miehex_revolution.LOGGER.debug(
                    "ImmersiveCinematics declined Kaitian script '{}' for {}",
                    label,
                    player.scoreboardName,
                )
            }
            ok
        }.onFailure { err ->
            Miehex_revolution.LOGGER.warn(
                "Failed to dispatch Kaitian cinematic '{}' to {}: {}",
                label,
                player.scoreboardName,
                err.message,
            )
        }.getOrDefault(false)
    }
}
