package cn.xm1221.MieHexRevolution.casting.actions.ideawork

import at.petrak.hexcasting.api.casting.ParticleSpray
import at.petrak.hexcasting.api.casting.RenderedSpell
import at.petrak.hexcasting.api.casting.castables.ConstMediaAction
import at.petrak.hexcasting.api.casting.castables.SpellAction
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.eval.vm.CastingImage
import at.petrak.hexcasting.api.casting.getIntBetween
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.iota.NullIota
import at.petrak.hexcasting.api.casting.iota.Vec3Iota
import at.petrak.hexcasting.api.casting.mishaps.MishapBadOffhandItem
import at.petrak.hexcasting.api.casting.mishaps.MishapInvalidIota
import at.petrak.hexcasting.api.misc.MediaConstants
import cn.xm1221.MieHexRevolution.api.casting.iota.NoiseMapIota
import cn.xm1221.MieHexRevolution.api.casting.iota.RealmBlueprintIota
import cn.xm1221.MieHexRevolution.api.casting.mishap.MishapRealmOperation
import cn.xm1221.MieHexRevolution.casting.actions.ideawork.RealmActionSupport.getRealmBlueprint
import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseChannel
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmBlueprint
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmSkyPreset
import cn.xm1221.MieHexRevolution.item.BiomeSpiritItem
import cn.xm1221.MieHexRevolution.item.BiomeSpiritMode
import net.minecraft.world.phys.Vec3

object OpRealmBlueprintOps {
    private val COST_LOW = (MediaConstants.DUST_UNIT * 0.05).toLong()
    private val COST_BIND = (MediaConstants.DUST_UNIT * 0.1).toLong()

    /** `[] -> [RealmBlueprint]` */
    object Empty : ConstMediaAction {
        override val argc: Int get() = 0
        override val mediaCost: Long get() = COST_LOW

        override fun execute(args: List<Iota>, env: CastingEnvironment): List<Iota> =
            listOf(RealmBlueprintIota(RealmBlueprint()))
    }

    /** `[RealmBlueprint, Num(slot 0..5), NoiseMap | Null] -> [RealmBlueprint]` */
    object BindSlot : ConstMediaAction {
        override val argc: Int get() = 3
        override val mediaCost: Long get() = COST_BIND

        override fun execute(args: List<Iota>, env: CastingEnvironment): List<Iota> {
            val bp = args.getRealmBlueprint(0, argc).blueprint
            val slot = args.getIntBetween(1, 0, 5, argc)
            val channel = NoiseChannel.fromSlot(slot)
                ?: throw MishapInvalidIota.of(args[1], argc - 2, "int.between.0.5")
            val third = args[2]
            val map = when (third) {
                is NullIota -> null
                is NoiseMapIota -> third.map
                else -> throw MishapInvalidIota.ofType(third, argc - 3, "noise_map_or_null")
            }
            return listOf(RealmBlueprintIota(bp.withChannel(channel, map)))
        }
    }

    /** `[RealmBlueprint, Num(seaLevel -64..319)] -> [RealmBlueprint]` */
    object SetSeaLevel : ConstMediaAction {
        override val argc: Int get() = 2
        override val mediaCost: Long get() = COST_LOW

        override fun execute(args: List<Iota>, env: CastingEnvironment): List<Iota> {
            val bp = args.getRealmBlueprint(0, argc).blueprint
            val level = args.getIntBetween(1, -64, 319, argc)
            return listOf(RealmBlueprintIota(bp.withSeaLevel(level)))
        }
    }

    /** `[RealmBlueprint, Num(sky 0..4) | Null] -> [RealmBlueprint]` */
    object SetSky : ConstMediaAction {
        override val argc: Int get() = 2
        override val mediaCost: Long get() = COST_LOW

        override fun execute(args: List<Iota>, env: CastingEnvironment): List<Iota> {
            val bp = args.getRealmBlueprint(0, argc).blueprint
            val preset = when (args[1]) {
                is NullIota -> null
                else -> {
                    val idx = args.getIntBetween(1, 0, 4, argc)
                    RealmSkyPreset.fromIndex(idx)
                        ?: throw MishapInvalidIota.of(args[1], argc - 2, "int.between.0.4")
                }
            }
            return listOf(RealmBlueprintIota(bp.withSkyPreset(preset)))
        }
    }

    /** `[RealmBlueprint, Vec(T, M, C) | Null] -> [RealmBlueprint]` (consumes 1 offhand [BiomeSpiritItem]) */
    object BindBiome : SpellAction {
        override val argc: Int get() = 2

        override fun execute(args: List<Iota>, env: CastingEnvironment): SpellAction.Result {
            val bp = args.getRealmBlueprint(0, argc).blueprint
            val anchor: Vec3? = when (val second = args[1]) {
                is NullIota -> null
                is Vec3Iota -> second.vec3
                else -> throw MishapInvalidIota.ofType(second, argc - 2, "vector_or_null")
            }

            val held = env.getHeldItemToOperateOn { !it.isEmpty && it.item is BiomeSpiritItem }
            if (held == null || held.stack.isEmpty || held.stack.item !is BiomeSpiritItem) {
                val offhand = env.getHeldItemToOperateOn { !it.isEmpty }?.stack
                    ?: net.minecraft.world.item.ItemStack.EMPTY
                throw MishapBadOffhandItem.of(offhand, "biome_spirit")
            }

            if (anchor != null && bp.biomes.count { it.climateAnchor != null } >= RealmBlueprint.MAX_BIOMES) {
                throw MishapRealmOperation(
                    MishapRealmOperation.Reason.BIOME_LIMIT_EXCEEDED,
                    RealmBlueprint.MAX_BIOMES.toString(),
                )
            }

            val center = env.castingEntity?.position() ?: Vec3.atCenterOf(env.world.sharedSpawnPos)
            val rawSpec = BiomeSpiritItem.readSpec(held.stack)
            val normalizedSpec = if (rawSpec.mode == BiomeSpiritMode.BLANK) {
                rawSpec.upgradeToCustom(env.world.server.registryAccess())
            } else {
                rawSpec
            }

            return SpellAction.Result(
                effect = object : RenderedSpell {
                    override fun cast(env: CastingEnvironment) {}

                    override fun cast(env: CastingEnvironment, image: CastingImage): CastingImage {
                        val currentHeld = env.getHeldItemToOperateOn { !it.isEmpty && it.item is BiomeSpiritItem }
                        if (currentHeld == null || currentHeld.stack.isEmpty) {
                            throw MishapBadOffhandItem.of(net.minecraft.world.item.ItemStack.EMPTY, "biome_spirit")
                        }
                        currentHeld.stack.shrink(1)
                        val updated = if (anchor == null) {
                            bp.withSingleBiome(normalizedSpec)
                        } else {
                            bp.withClimateBiome(normalizedSpec, anchor.x, anchor.y, anchor.z)
                        }
                        return image.copy(stack = image.stack + RealmBlueprintIota(updated))
                    }
                },
                cost = COST_BIND,
                particles = listOf(ParticleSpray.burst(center, 1.0, 12)),
            )
        }
    }
}
