package cn.xm1221.MieHexRevolution.block.astrolabe

import at.petrak.hexcasting.api.mod.HexTags
import cn.xm1221.MieHexRevolution.block.keystone.KeystonePhase
import cn.xm1221.MieHexRevolution.registry.Miehex_revolutionBlockEntities
import dev.architectury.registry.menu.MenuRegistry
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.util.RandomSource
import net.minecraft.world.Containers
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.EntityBlock
import net.minecraft.world.level.block.HorizontalDirectionalBlock
import net.minecraft.world.level.block.Mirror
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.SoundType
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.entity.BlockEntityTicker
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockBehaviour
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.DirectionProperty
import net.minecraft.world.level.block.state.properties.IntegerProperty
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape

/**
 * Multiblock Realm Astrolabe controller block.
 * Forms a 5×5×4 Sanctuary with [RealmPylonBlock] corner spires and opens an interactive GUI
 * for slotting Noise Map Focuses, Sky Dyes/Pigments, Biome Spirits, and world materials.
 */
class RealmAstrolabeBlock : Block(
    BlockBehaviour.Properties.of()
        .strength(4.5f, 1200.0f)
        .sound(SoundType.AMETHYST)
        .requiresCorrectToolForDrops()
        .noOcclusion()
        .lightLevel { state -> state.getValue(LIGHT) },
), EntityBlock {

    init {
        registerDefaultState(
            stateDefinition.any()
                .setValue(LIGHT, KeystonePhase.CONFIGURING.lightLevel)
                .setValue(FACING, Direction.NORTH),
        )
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(LIGHT, FACING)
    }

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState =
        defaultBlockState().setValue(FACING, context.horizontalDirection.opposite)

    @Suppress("OVERRIDE_DEPRECATION")
    override fun rotate(state: BlockState, rotation: Rotation): BlockState =
        state.setValue(FACING, rotation.rotate(state.getValue(FACING)))

    @Suppress("OVERRIDE_DEPRECATION")
    override fun mirror(state: BlockState, mirror: Mirror): BlockState =
        @Suppress("DEPRECATION")
        state.rotate(mirror.getRotation(state.getValue(FACING)))

    @Suppress("OVERRIDE_DEPRECATION")
    override fun getShape(
        state: BlockState,
        level: BlockGetter,
        pos: BlockPos,
        context: CollisionContext,
    ): VoxelShape = SHAPE

    override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity =
        RealmAstrolabeBlockEntity(Miehex_revolutionBlockEntities.REALM_ASTROLABE_BE.get(), pos, state)

    override fun setPlacedBy(
        level: Level,
        pos: BlockPos,
        state: BlockState,
        placer: LivingEntity?,
        stack: ItemStack,
    ) {
        super.setPlacedBy(level, pos, state, placer, stack)
        if (!level.isClientSide) {
            val be = level.getBlockEntity(pos) as? RealmAstrolabeBlockEntity ?: return
            be.initializeOnPlace(placer?.uuid)
        }
    }

    override fun <T : BlockEntity> getTicker(
        level: Level,
        state: BlockState,
        type: BlockEntityType<T>,
    ): BlockEntityTicker<T>? {
        if (level.isClientSide) return null
        if (type != Miehex_revolutionBlockEntities.REALM_ASTROLABE_BE.get()) return null
        return BlockEntityTicker { lvl, pos, st, be ->
            (be as? RealmAstrolabeBlockEntity)?.serverTick(lvl, pos, st)
        }
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun use(
        state: BlockState,
        level: Level,
        pos: BlockPos,
        player: Player,
        hand: InteractionHand,
        hit: BlockHitResult,
    ): InteractionResult {
        val held = player.getItemInHand(hand)
        if (held.`is`(HexTags.Items.STAVES)) {
            return InteractionResult.PASS
        }
        if (hand == InteractionHand.OFF_HAND) {
            return InteractionResult.PASS
        }

        val be = level.getBlockEntity(pos) as? RealmAstrolabeBlockEntity ?: return InteractionResult.PASS

        if (player.isShiftKeyDown && held.isEmpty && !be.isStructureFormed) {
            if (level.isClientSide) {
                val shown = RealmSanctumStructure.toggleClientVisualize(pos)
                val key = if (shown) "miehex_revolution.astrolabe.guide_on" else "miehex_revolution.astrolabe.guide_off"
                player.displayClientMessage(Component.translatable(key).withStyle(ChatFormatting.AQUA), true)
                level.playSound(player, pos, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 0.7f, 1.2f)
                return InteractionResult.SUCCESS
            }
            return InteractionResult.CONSUME
        }

        if (!level.isClientSide) {
            val validation = be.revalidateStructure(sync = true)
            if (!validation.isFormed) {
                val partComp = validation.firstMissingName ?: Component.empty()
                player.displayClientMessage(
                    Component.translatable(
                        "miehex_revolution.astrolabe.incomplete",
                        validation.matchedStructuralCount,
                        validation.totalStructuralCount,
                        partComp,
                    ).withStyle(ChatFormatting.YELLOW),
                    true,
                )
            }

            if (player is ServerPlayer) {
                MenuRegistry.openExtendedMenu(player, be)
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide)
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onRemove(
        state: BlockState,
        level: Level,
        pos: BlockPos,
        newState: BlockState,
        movedByPiston: Boolean,
    ) {
        if (!state.`is`(newState.block)) {
            val be = level.getBlockEntity(pos) as? RealmAstrolabeBlockEntity
            if (be != null && !level.isClientSide) {
                Containers.dropContents(level, pos, be)
            }
        }
        super.onRemove(state, level, pos, newState, movedByPiston)
    }

    override fun animateTick(state: BlockState, level: Level, pos: BlockPos, random: RandomSource) {
        val be = level.getBlockEntity(pos) as? RealmAstrolabeBlockEntity ?: return
        if (!be.isStructureFormed) return

        if (random.nextInt(2) == 0) {
            val corner = RealmSanctumStructure.CORNER_CROWN_OFFSETS[random.nextInt(RealmSanctumStructure.CORNER_CROWN_OFFSETS.size)]
            val sx = pos.x + corner.x + 0.5
            val sy = pos.y + corner.y + 0.65
            val sz = pos.z + corner.z + 0.5
            level.addParticle(
                ParticleTypes.ENCHANT,
                pos.x + 0.5,
                pos.y + 2.35,
                pos.z + 0.5,
                (sx - (pos.x + 0.5)) * 0.45,
                sy - (pos.y + 2.35),
                (sz - (pos.z + 0.5)) * 0.45,
            )
        }

        if (be.hasOpenGate) {
            val cx = pos.x + 0.5
            val cy = pos.y + 2.45
            val cz = pos.z + 0.5
            val ox = (random.nextDouble() - 0.5) * 1.6
            val oy = (random.nextDouble() - 0.5) * 2.0
            val oz = (random.nextDouble() - 0.5) * 1.6
            if (random.nextInt(3) == 0) {
                level.addParticle(
                    ParticleTypes.END_ROD,
                    cx + ox,
                    cy + oy,
                    cz + oz,
                    (random.nextDouble() - 0.5) * 0.012,
                    0.016 + random.nextDouble() * 0.016,
                    (random.nextDouble() - 0.5) * 0.012,
                )
            }
            level.addParticle(
                ParticleTypes.REVERSE_PORTAL,
                cx + ox * 0.85,
                cy + oy * 0.85,
                cz + oz * 0.85,
                -ox * 0.04,
                -oy * 0.02 + 0.02,
                -oz * 0.04,
            )
        }
    }

    companion object {
        val LIGHT: IntegerProperty = IntegerProperty.create("light", 0, 15)
        val FACING: DirectionProperty = HorizontalDirectionalBlock.FACING

        private val SHAPE: VoxelShape = Shapes.or(
            box(0.0, 0.0, 0.0, 16.0, 4.0, 16.0),
            box(2.0, 4.0, 2.0, 14.0, 11.0, 14.0),
            box(1.0, 11.0, 1.0, 15.0, 15.0, 15.0),
            box(4.0, 15.0, 4.0, 12.0, 16.0, 12.0),
        )
    }
}
