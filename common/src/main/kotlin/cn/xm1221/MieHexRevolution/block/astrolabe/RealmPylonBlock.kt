package cn.xm1221.MieHexRevolution.block.astrolabe

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.LevelAccessor
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.SoundType
import net.minecraft.world.level.block.state.BlockBehaviour
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BooleanProperty
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape

/**
 * Corner conduit pillar for the Realm Astrolabe Sanctuary multiblock.
 * Automatically transitions into its crystal-capital upper form when stacked atop another [RealmPylonBlock].
 */
class RealmPylonBlock : Block(
    BlockBehaviour.Properties.of()
        .strength(3.5f, 600.0f)
        .sound(SoundType.DEEPSLATE_BRICKS)
        .requiresCorrectToolForDrops()
        .noOcclusion()
        .lightLevel { state -> if (state.getValue(UPPER)) 9 else 5 },
) {
    init {
        registerDefaultState(stateDefinition.any().setValue(UPPER, false))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(UPPER)
    }

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState {
        val below = context.level.getBlockState(context.clickedPos.below())
        return defaultBlockState().setValue(UPPER, below.`is`(this))
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun updateShape(
        state: BlockState,
        direction: Direction,
        neighborState: BlockState,
        level: LevelAccessor,
        pos: BlockPos,
        neighborPos: BlockPos,
    ): BlockState {
        if (direction == Direction.DOWN) {
            return state.setValue(UPPER, neighborState.`is`(this))
        }
        return super.updateShape(state, direction, neighborState, level, pos, neighborPos)
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun getShape(
        state: BlockState,
        level: BlockGetter,
        pos: BlockPos,
        context: CollisionContext,
    ): VoxelShape = if (state.getValue(UPPER)) UPPER_SHAPE else LOWER_SHAPE

    companion object {
        val UPPER: BooleanProperty = BooleanProperty.create("upper")

        private val LOWER_SHAPE: VoxelShape = Shapes.or(
            box(1.0, 0.0, 1.0, 15.0, 4.0, 15.0),
            box(3.0, 4.0, 3.0, 13.0, 16.0, 13.0),
        )

        private val UPPER_SHAPE: VoxelShape = Shapes.or(
            box(3.0, 0.0, 3.0, 13.0, 11.0, 13.0),
            box(2.0, 11.0, 2.0, 14.0, 14.0, 14.0),
            box(1.0, 14.0, 1.0, 15.0, 16.0, 15.0),
        )
    }
}
