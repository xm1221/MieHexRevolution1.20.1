package cn.xm1221.MieHexRevolution.casting.actions.spells

import at.petrak.hexcasting.api.casting.RenderedSpell
import at.petrak.hexcasting.api.casting.castables.SpellAction
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.getBlockPos
import at.petrak.hexcasting.api.casting.getIntBetween
import at.petrak.hexcasting.api.casting.iota.Iota
import dev.architectury.event.events.common.LifecycleEvent
import dev.architectury.event.events.common.TickEvent
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.TicketType
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.Level
import java.util.Comparator
import java.util.concurrent.ConcurrentHashMap

class OpWorldLoader {

    companion object {
        private const val MAX_LOAD_TICKS = 20 * 60 * 60
        private const val TICKET_LEVEL = 3

        private val CHUNK_TICKET: TicketType<ChunkPos> =
            TicketType.create("miehex_revolution_loader", Comparator.comparingLong(ChunkPos::toLong))

        private val activeTickets = ConcurrentHashMap<ResourceKey<Level>, ConcurrentHashMap<ChunkPos, Long>>()
        private var initialized = false

        @JvmStatic
        fun init() {
            if (initialized) return
            initialized = true
            TickEvent.SERVER_LEVEL_POST.register { level ->
                tickLevel(level)
            }
            LifecycleEvent.SERVER_STOPPING.register {
                activeTickets.clear()
            }
        }

        private fun tickLevel(level: ServerLevel) {
            val tickets = activeTickets[level.dimension()] ?: return
            if (tickets.isEmpty()) return
            val now = level.gameTime
            val iterator = tickets.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                if (now >= entry.value) {
                    val chunk = entry.key
                    iterator.remove()
                    level.chunkSource.removeRegionTicket(CHUNK_TICKET, chunk, TICKET_LEVEL, chunk)
                }
            }
        }

        private fun addOrExtendTicket(level: ServerLevel, chunk: ChunkPos, durationTicks: Int) {
            val tickets = activeTickets.computeIfAbsent(level.dimension()) { ConcurrentHashMap() }
            val newExpire = level.gameTime + durationTicks
            var addedNew = false
            tickets.compute(chunk) { _, prev ->
                if (prev == null) {
                    addedNew = true
                    newExpire
                } else {
                    maxOf(prev, newExpire)
                }
            }
            if (addedNew) {
                level.chunkSource.addRegionTicket(CHUNK_TICKET, chunk, TICKET_LEVEL, chunk)
            }
        }
    }

    object Load : SpellAction {
        override val argc: Int
            get() = 2

        override fun execute(
            args: List<Iota>,
            env: CastingEnvironment,
        ): SpellAction.Result {
            val pos = args.getBlockPos(0, argc)
            env.assertPosInRange(pos)
            val time = args.getIntBetween(1, 1, MAX_LOAD_TICKS, argc)
            val chunk = ChunkPos(pos)
            return SpellAction.Result(
                effect = object : RenderedSpell {
                    override fun cast(env: CastingEnvironment) {
                        addOrExtendTicket(env.world, chunk, time)
                    }
                },
                cost = time.toLong(),
                particles = listOf(),
            )
        }
    }
}
