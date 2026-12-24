package cn.xm1221.MieHexRevolution.networking.msg

import cn.xm1221.MieHexRevolution.ideawork.noise.NoisePaintLayer
import net.minecraft.core.BlockPos
import net.minecraft.network.FriendlyByteBuf

/**
 * C2S packet syncing a player's painted [NoisePaintLayer] delta grid for one noise channel slot
 * on a [cn.xm1221.MieHexRevolution.block.keystone.RealmKeystoneBlockEntity].
 *
 * Passing an empty [deltas] array clears all painted strokes on that channel while preserving
 * the underlying hand-crafted procedural [cn.xm1221.MieHexRevolution.ideawork.noise.NoiseMap].
 */
class MsgKeystonePaintC2S(
    val pos: BlockPos,
    val slot: Int,
    val gridSize: Int,
    val minBlock: Int,
    val spanBlocks: Int,
    val deltas: ByteArray,
) : Miehex_revolutionMessageC2S {

    companion object : Miehex_revolutionMessageCompanion<MsgKeystonePaintC2S> {
        private const val MAX_GRID_BYTES = 64 * 64
        override val type = MsgKeystonePaintC2S::class.java

        override fun decode(buf: FriendlyByteBuf): MsgKeystonePaintC2S {
            val pos = buf.readBlockPos()
            val slot = buf.readVarInt()
            val gridSize = buf.readVarInt()
            val minBlock = buf.readVarInt()
            val spanBlocks = buf.readVarInt()
            val deltas = buf.readByteArray(MAX_GRID_BYTES)
            return MsgKeystonePaintC2S(pos, slot, gridSize, minBlock, spanBlocks, deltas)
        }

        override fun MsgKeystonePaintC2S.encode(buf: FriendlyByteBuf) {
            buf.writeBlockPos(pos)
            buf.writeVarInt(slot)
            buf.writeVarInt(gridSize)
            buf.writeVarInt(minBlock)
            buf.writeVarInt(spanBlocks)
            buf.writeByteArray(if (deltas.size <= MAX_GRID_BYTES) deltas else ByteArray(0))
        }

        fun clear(pos: BlockPos, slot: Int): MsgKeystonePaintC2S =
            MsgKeystonePaintC2S(pos, slot, NoisePaintLayer.DEFAULT_GRID_SIZE, 0, 16, ByteArray(0))
    }
}
