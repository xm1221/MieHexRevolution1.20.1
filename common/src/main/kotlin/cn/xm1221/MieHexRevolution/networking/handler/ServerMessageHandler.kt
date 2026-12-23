package cn.xm1221.MieHexRevolution.networking.handler

import cn.xm1221.MieHexRevolution.block.astrolabe.RealmAstrolabeBlockEntity
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmSkyPreset
import cn.xm1221.MieHexRevolution.networking.msg.Miehex_revolutionMessageC2S
import cn.xm1221.MieHexRevolution.networking.msg.MsgAstrolabeActionC2S
import dev.architectury.networking.NetworkManager.PacketContext
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.phys.Vec3

fun Miehex_revolutionMessageC2S.applyOnServer(ctx: PacketContext) = ctx.queue {
    when (this) {
        is MsgAstrolabeActionC2S -> {
            val player = ctx.player as? ServerPlayer ?: return@queue
            val level = player.serverLevel()
            if (player.distanceToSqr(Vec3.atCenterOf(pos)) > 64.0) return@queue
            if (!level.isLoaded(pos)) return@queue
            val be = level.getBlockEntity(pos) as? RealmAstrolabeBlockEntity ?: return@queue
            when (action) {
                MsgAstrolabeActionC2S.Action.SET_RADIUS -> be.setTargetRadius(intArg)
                MsgAstrolabeActionC2S.Action.SET_SEA_LEVEL -> be.setSeaLevel(intArg)
                MsgAstrolabeActionC2S.Action.SET_SKY_PRESET -> {
                    val preset = if (intArg < 0) null else RealmSkyPreset.fromIndex(intArg)
                    be.setSkyPreset(preset)
                }
                MsgAstrolabeActionC2S.Action.TRIGGER_GENESIS -> be.triggerGenesisFromGui(player)
            }
        }
    }
}
