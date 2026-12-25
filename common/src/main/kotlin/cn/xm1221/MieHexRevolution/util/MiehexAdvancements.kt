package cn.xm1221.MieHexRevolution.util

import cn.xm1221.MieHexRevolution.Miehex_revolution
import net.minecraft.server.level.ServerPlayer

object MiehexAdvancements {
    fun grant(player: ServerPlayer?, path: String) {
        if (player == null) return
        val advancement = player.server.advancements.getAdvancement(Miehex_revolution.id(path)) ?: return
        val progress = player.advancements.getOrStartProgress(advancement)
        if (!progress.isDone) {
            for (criterion in progress.remainingCriteria) {
                player.advancements.award(advancement, criterion)
            }
        }
    }
}
