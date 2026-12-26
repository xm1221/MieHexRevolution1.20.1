package cn.xm1221.MieHexRevolution.config

import dev.architectury.event.events.common.PlayerEvent
import me.shedaniel.autoconfig.AutoConfig
import me.shedaniel.autoconfig.ConfigData
import me.shedaniel.autoconfig.ConfigHolder
import me.shedaniel.autoconfig.annotation.Config
import me.shedaniel.autoconfig.annotation.ConfigEntry.Category
import me.shedaniel.autoconfig.annotation.ConfigEntry.Gui.Tooltip
import me.shedaniel.autoconfig.annotation.ConfigEntry.Gui.TransitiveObject
import me.shedaniel.autoconfig.serializer.PartitioningSerializer
import me.shedaniel.autoconfig.serializer.PartitioningSerializer.GlobalData
import me.shedaniel.autoconfig.serializer.Toml4jConfigSerializer
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.world.InteractionResult
import cn.xm1221.MieHexRevolution.Miehex_revolution
import cn.xm1221.MieHexRevolution.networking.msg.MsgSyncConfigS2C

object Miehex_revolutionServerConfig {
    @JvmStatic
    lateinit var holder: ConfigHolder<GlobalConfig>

    @JvmStatic
    val config get() = syncedServerConfig ?: holder.config.server

    // only used on the client
    private var syncedServerConfig: ServerConfig? = null

    fun init() {
        holder = AutoConfig.register(
            GlobalConfig::class.java,
            PartitioningSerializer.wrap(::Toml4jConfigSerializer),
        )

        // prevent this holder from saving the server config; that happens in the client config gui
        holder.registerSaveListener { _, _ -> InteractionResult.FAIL }
    }

    fun initServer() {
        PlayerEvent.PLAYER_JOIN.register { player ->
            MsgSyncConfigS2C(holder.config.server).sendToPlayer(player)
        }
    }

    fun onSyncConfig(serverConfig: ServerConfig?) {
        syncedServerConfig = serverConfig
    }

    @Config(name = Miehex_revolution.MODID)
    class GlobalConfig(
        @Category("server")
        @TransitiveObject
        val server: ServerConfig = ServerConfig(),
    ) : GlobalData()

    @Config(name = "server")
    class ServerConfig : ConfigData {
        @Tooltip
        var dummyServerConfigOption: Int = 64
            private set

        @Tooltip
        var maxPersistentRealmsPerPlayer: Int = 8
            private set

        @Tooltip
        var maxEphemeralRealmsPerPlayer: Int = 2
            private set

        @Tooltip
        var defaultEphemeralLifetimeTicks: Int = 20 * 60 * 10
            private set

        @Tooltip
        var maxFiniteGenesisRadius: Int = 48
            private set

        @Tooltip
        var enableInfiniteNoiseRealms: Boolean = true
            private set

        @Tooltip
        var maxKeystoneChunkRadius: Int = 4
            private set

        @Tooltip
        var keystoneTopBlocksPerChunk: Int = 64
            private set

        @Tooltip
        var keystoneUnderBlocksPerChunk: Int = 128
            private set

        @Tooltip
        var keystoneBaseStonePerChunk: Int = 128
            private set

        @Tooltip
        var keystoneMediaDustPerChunk: Int = 80
            private set

        @Tooltip
        var keystoneBaseIncubationTicks: Int = 200
            private set

        @Tooltip
        var keystoneIncubationTicksPerChunk: Int = 20
            private set

        @Tooltip
        var enableImmersiveCinematics: Boolean = false
            private set

        override fun validatePostLoad() {
            maxPersistentRealmsPerPlayer = maxPersistentRealmsPerPlayer.coerceAtLeast(1)
            maxEphemeralRealmsPerPlayer = maxEphemeralRealmsPerPlayer.coerceAtLeast(1)
            defaultEphemeralLifetimeTicks = defaultEphemeralLifetimeTicks.coerceAtLeast(100)
            maxFiniteGenesisRadius = maxFiniteGenesisRadius.coerceIn(8, 64)
            maxKeystoneChunkRadius = maxKeystoneChunkRadius.coerceIn(0, 8)
            keystoneTopBlocksPerChunk = keystoneTopBlocksPerChunk.coerceAtLeast(1)
            keystoneUnderBlocksPerChunk = keystoneUnderBlocksPerChunk.coerceAtLeast(1)
            keystoneBaseStonePerChunk = keystoneBaseStonePerChunk.coerceAtLeast(1)
            keystoneMediaDustPerChunk = keystoneMediaDustPerChunk.coerceAtLeast(1)
            keystoneBaseIncubationTicks = keystoneBaseIncubationTicks.coerceIn(20, 1200)
            keystoneIncubationTicksPerChunk = keystoneIncubationTicksPerChunk.coerceIn(0, 200)
        }

        fun encode(buf: FriendlyByteBuf) {
            buf.writeInt(dummyServerConfigOption)
            buf.writeVarInt(maxPersistentRealmsPerPlayer)
            buf.writeVarInt(maxEphemeralRealmsPerPlayer)
            buf.writeVarInt(defaultEphemeralLifetimeTicks)
            buf.writeVarInt(maxFiniteGenesisRadius)
            buf.writeBoolean(enableInfiniteNoiseRealms)
            buf.writeVarInt(maxKeystoneChunkRadius)
            buf.writeVarInt(keystoneTopBlocksPerChunk)
            buf.writeVarInt(keystoneUnderBlocksPerChunk)
            buf.writeVarInt(keystoneBaseStonePerChunk)
            buf.writeVarInt(keystoneMediaDustPerChunk)
            buf.writeVarInt(keystoneBaseIncubationTicks)
            buf.writeVarInt(keystoneIncubationTicksPerChunk)
            buf.writeBoolean(enableImmersiveCinematics)
        }

        fun decode(buf: FriendlyByteBuf): ServerConfig {
            dummyServerConfigOption = buf.readInt()
            maxPersistentRealmsPerPlayer = buf.readVarInt().coerceAtLeast(1)
            maxEphemeralRealmsPerPlayer = buf.readVarInt().coerceAtLeast(1)
            defaultEphemeralLifetimeTicks = buf.readVarInt().coerceAtLeast(100)
            maxFiniteGenesisRadius = buf.readVarInt().coerceIn(8, 64)
            enableInfiniteNoiseRealms = buf.readBoolean()
            maxKeystoneChunkRadius = buf.readVarInt().coerceIn(0, 8)
            keystoneTopBlocksPerChunk = buf.readVarInt().coerceAtLeast(1)
            keystoneUnderBlocksPerChunk = buf.readVarInt().coerceAtLeast(1)
            keystoneBaseStonePerChunk = buf.readVarInt().coerceAtLeast(1)
            keystoneMediaDustPerChunk = buf.readVarInt().coerceAtLeast(1)
            keystoneBaseIncubationTicks = buf.readVarInt().coerceIn(20, 1200)
            keystoneIncubationTicksPerChunk = buf.readVarInt().coerceIn(0, 200)
            enableImmersiveCinematics = buf.readBoolean()
            return this
        }
    }
}
