package cn.xm1221.MieHexRevolution.casting.env

import at.petrak.hexcasting.api.HexAPI
import at.petrak.hexcasting.api.casting.eval.MishapEnvironment
import at.petrak.hexcasting.api.casting.eval.env.PlayerBasedCastEnv
import at.petrak.hexcasting.api.casting.eval.env.PlayerBasedMishapEnv
import at.petrak.hexcasting.api.casting.iota.EntityIota
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.iota.Vec3Iota
import at.petrak.hexcasting.api.pigment.FrozenPigment
import at.petrak.hexcasting.api.utils.getLong
import at.petrak.hexcasting.api.utils.putLong
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.phys.Vec3

class IdeaCastingEnv(
    caster: ServerPlayer,
    world: ServerLevel,
    val item: ItemStack,
    val data: Iota,
    hand: InteractionHand,
) : PlayerBasedCastEnv(caster, hand) {
    val TAG_MEDIA: String = "hexcasting:media"
    val TAG_MAX_MEDIA: String = "hexcasting:start_media"

    override fun getCastingEntity(): LivingEntity? = caster

    override fun getMishapEnvironment(): MishapEnvironment? =
        caster?.let(::PlayerBasedMishapEnv)

    override fun mishapSprayPos(): Vec3? = caster?.position()

    override fun extractMediaEnvironment(cost: Long, simulate: Boolean): Long {
        if (caster != null && caster.isCreative) return 0
        val available = item.getLong(TAG_MEDIA)
        val extracted = minOf(cost, available)
        if (!simulate && extracted > 0) {
            item.putLong(TAG_MEDIA, available - extracted)
        }
        return cost - extracted
    }

    override fun isVecInRangeEnvironment(vec: Vec3?): Boolean {
        if (vec == null) return false
        if (data is Vec3Iota && isInSameBlock(data.vec3, vec)) {
            return true
        } else if (data is EntityIota &&
            (isInSameBlock(data.entity.position(), vec) || isInSameBlock(data.entity.eyePosition, vec))
        ) {
            return true
        }
        return super.isVecInRangeEnvironment(vec)
    }

    override fun getCastingHand(): InteractionHand = castingHand

    override fun getPigment(): FrozenPigment {
        val player = caster ?: return FrozenPigment.DEFAULT.get()
        return HexAPI.instance().getColorizer(player) ?: FrozenPigment.DEFAULT.get()
    }

    fun isInSameBlock(vec1: Vec3, vec2: Vec3): Boolean =
        BlockPos.containing(vec1) == BlockPos.containing(vec2)
}