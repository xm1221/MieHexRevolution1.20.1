package cn.xm1221.MieHexRevolution.casting.actions.ideawork

import at.petrak.hexcasting.api.casting.ParticleSpray
import at.petrak.hexcasting.api.casting.RenderedSpell
import at.petrak.hexcasting.api.casting.castables.SpellAction
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.getBlockPos
import at.petrak.hexcasting.api.casting.getIntBetween
import at.petrak.hexcasting.api.casting.getPositiveDouble
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.iota.NullIota
import at.petrak.hexcasting.api.casting.iota.Vec3Iota
import at.petrak.hexcasting.api.casting.mishaps.MishapBadOffhandItem
import at.petrak.hexcasting.api.casting.mishaps.MishapInvalidIota
import at.petrak.hexcasting.api.misc.MediaConstants
import cn.xm1221.MieHexRevolution.api.casting.iota.NoiseMapIota
import cn.xm1221.MieHexRevolution.api.casting.mishap.MishapRealmOperation
import cn.xm1221.MieHexRevolution.block.keystone.RealmKeystoneBlockEntity
import cn.xm1221.MieHexRevolution.config.Miehex_revolutionServerConfig
import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseChannel
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmBlueprint
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmSkyPreset
import cn.xm1221.MieHexRevolution.item.BiomeSpiritItem
import cn.xm1221.MieHexRevolution.item.BiomeSpiritMode
import net.minecraft.core.BlockPos
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.item.ItemStack
import net.minecraft.world.phys.Vec3
import kotlin.math.min
import kotlin.math.roundToLong

object OpRealmKeystoneOps {
    private val COST_CONFIG = (MediaConstants.DUST_UNIT * 0.25).toLong()

    private fun resolveKeystone(env: CastingEnvironment, pos: BlockPos): RealmKeystoneBlockEntity {
        env.assertPosInRange(pos)
        return env.world.getBlockEntity(pos) as? RealmKeystoneBlockEntity
            ?: throw MishapRealmOperation(MishapRealmOperation.Reason.NOT_KEYSTONE, "${pos.x},${pos.y},${pos.z}")
    }

    /** `[Vec(keystonePos), Num(slot 0..5), NoiseMap | Null] -> []` */
    object BindNoise : SpellAction {
        override val argc: Int get() = 3

        override fun execute(args: List<Iota>, env: CastingEnvironment): SpellAction.Result {
            val pos = args.getBlockPos(0, argc)
            val be = resolveKeystone(env, pos)
            if (be.isCreated || be.isReturnGate) {
                throw MishapRealmOperation(MishapRealmOperation.Reason.KEYSTONE_LOCKED)
            }
            val slot = args.getIntBetween(1, 0, 5, argc)
            NoiseChannel.fromSlot(slot)
                ?: throw MishapInvalidIota.of(args[1], argc - 2, "int.between.0.5")
            val map = when (val third = args[2]) {
                is NullIota -> null
                is NoiseMapIota -> third.map
                else -> throw MishapInvalidIota.ofType(third, argc - 3, "noise_map_or_null")
            }
            val center = Vec3.atCenterOf(pos).add(0.0, 1.0, 0.0)
            return SpellAction.Result(
                effect = object : RenderedSpell {
                    override fun cast(env: CastingEnvironment) {
                        val current = env.world.getBlockEntity(pos) as? RealmKeystoneBlockEntity ?: return
                        if (current.bindNoiseChannel(slot, map)) {
                            env.world.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 0.8f, 1.25f)
                        }
                    }
                },
                cost = COST_CONFIG,
                particles = listOf(ParticleSpray.burst(center, 1.1, 14)),
            )
        }
    }

    /** `[Vec(keystonePos), Num(chunkRadius) | Null, Num(seaLevel) | Null, Num(sky 0..4) | Null] -> []` */
    object Configure : SpellAction {
        override val argc: Int get() = 4

        override fun execute(args: List<Iota>, env: CastingEnvironment): SpellAction.Result {
            val pos = args.getBlockPos(0, argc)
            val be = resolveKeystone(env, pos)
            if (be.isReturnGate) {
                throw MishapRealmOperation(MishapRealmOperation.Reason.KEYSTONE_LOCKED)
            }
            val maxR = Miehex_revolutionServerConfig.config.maxKeystoneChunkRadius.coerceIn(0, 8)
            val radius = if (args[1] is NullIota) null else args.getIntBetween(1, 0, maxR, argc)
            if (radius != null && be.isCreated && radius < be.builtRadius) {
                throw MishapRealmOperation(MishapRealmOperation.Reason.INVALID_RADIUS, "$radius < ${be.builtRadius}")
            }
            val seaLevel = if (args[2] is NullIota) null else args.getIntBetween(2, -64, 319, argc)
            val skyPreset = if (args[3] is NullIota) {
                null
            } else {
                val idx = args.getIntBetween(3, 0, 4, argc)
                RealmSkyPreset.fromIndex(idx)
                    ?: throw MishapInvalidIota.of(args[3], argc - 4, "int.between.0.4")
            }
            val center = Vec3.atCenterOf(pos).add(0.0, 1.0, 0.0)
            return SpellAction.Result(
                effect = object : RenderedSpell {
                    override fun cast(env: CastingEnvironment) {
                        val current = env.world.getBlockEntity(pos) as? RealmKeystoneBlockEntity ?: return
                        current.configure(radius, seaLevel, skyPreset)
                        env.world.playSound(null, pos, SoundEvents.BEACON_AMBIENT, SoundSource.BLOCKS, 0.7f, 1.35f)
                    }
                },
                cost = COST_CONFIG,
                particles = listOf(ParticleSpray.burst(center, 1.2, 16)),
            )
        }
    }

    /** `[Vec(keystonePos), Vec(T, M, C) | Null] -> []` (consumes 1 offhand [BiomeSpiritItem]) */
    object BindBiome : SpellAction {
        override val argc: Int get() = 2

        override fun execute(args: List<Iota>, env: CastingEnvironment): SpellAction.Result {
            val pos = args.getBlockPos(0, argc)
            val be = resolveKeystone(env, pos)
            if (be.isCreated || be.isReturnGate) {
                throw MishapRealmOperation(MishapRealmOperation.Reason.KEYSTONE_LOCKED)
            }
            val anchor = when (val second = args[1]) {
                is NullIota -> null
                is Vec3Iota -> Triple(second.vec3.x, second.vec3.y, second.vec3.z)
                else -> throw MishapInvalidIota.ofType(second, argc - 2, "vector_or_null")
            }
            val held = env.getHeldItemToOperateOn { !it.isEmpty && it.item is BiomeSpiritItem }
            if (held == null || held.stack.isEmpty || held.stack.item !is BiomeSpiritItem) {
                val offhand = env.getHeldItemToOperateOn { !it.isEmpty }?.stack ?: ItemStack.EMPTY
                throw MishapBadOffhandItem.of(offhand, "biome_spirit")
            }
            if (anchor != null && be.blueprint.biomes.count { it.climateAnchor != null } >= RealmBlueprint.MAX_BIOMES) {
                throw MishapRealmOperation(
                    MishapRealmOperation.Reason.BIOME_LIMIT_EXCEEDED,
                    RealmBlueprint.MAX_BIOMES.toString(),
                )
            }
            val rawSpec = BiomeSpiritItem.readSpec(held.stack)
            val normalized = if (rawSpec.mode == BiomeSpiritMode.BLANK) {
                rawSpec.upgradeToCustom(env.world.server.registryAccess())
            } else {
                rawSpec
            }
            val isDuplicate = if (anchor == null) {
                be.blueprint.isSingleBiome && be.blueprint.hasBiome(normalized)
            } else {
                be.blueprint.hasBiome(normalized)
            }
            if (isDuplicate) {
                throw MishapRealmOperation(
                    MishapRealmOperation.Reason.DUPLICATE_BIOME,
                    held.stack.hoverName.string,
                )
            }
            val center = Vec3.atCenterOf(pos).add(0.0, 1.1, 0.0)
            return SpellAction.Result(
                effect = object : RenderedSpell {
                    override fun cast(env: CastingEnvironment) {
                        val currentHeld = env.getHeldItemToOperateOn { !it.isEmpty && it.item is BiomeSpiritItem }
                            ?: throw MishapBadOffhandItem.of(ItemStack.EMPTY, "biome_spirit")
                        val currentBe = env.world.getBlockEntity(pos) as? RealmKeystoneBlockEntity ?: return
                        if (currentBe.sealBiomeSpirit(normalized, anchor)) {
                            currentHeld.stack.shrink(1)
                            env.world.playSound(null, pos, SoundEvents.ENCHANTMENT_TABLE_USE, SoundSource.BLOCKS, 0.9f, 1.15f)
                        }
                    }
                },
                cost = COST_CONFIG,
                particles = listOf(ParticleSpray.burst(center, 1.3, 18)),
            )
        }
    }

    /** `[Vec(keystonePos), Num(dustAmount)] -> []` (extracts up to remaining needed media into Keystone) */
    object InfuseMedia : SpellAction {
        override val argc: Int get() = 2

        override fun execute(args: List<Iota>, env: CastingEnvironment): SpellAction.Result {
            val pos = args.getBlockPos(0, argc)
            val be = resolveKeystone(env, pos)
            if (be.isReturnGate) {
                throw MishapRealmOperation(MishapRealmOperation.Reason.KEYSTONE_LOCKED)
            }
            val requestedDust = args.getPositiveDouble(1, argc).coerceAtMost(100_000.0)
            val requestedMedia = (requestedDust * MediaConstants.DUST_UNIT.toDouble()).roundToLong()
            val need = be.remainingMedia()
            val transfer = min(requestedMedia, need).coerceAtLeast(0L)
            val center = Vec3.atCenterOf(pos).add(0.0, 1.2, 0.0)

            return SpellAction.Result(
                effect = object : RenderedSpell {
                    override fun cast(env: CastingEnvironment) {
                        if (transfer <= 0L) return
                        val currentBe = env.world.getBlockEntity(pos) as? RealmKeystoneBlockEntity ?: return
                        currentBe.infuseMedia(transfer)
                        env.world.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 0.9f, 1.1f)
                    }
                },
                cost = transfer,
                particles = listOf(ParticleSpray.burst(center, 1.5, 22)),
            )
        }
    }
}
