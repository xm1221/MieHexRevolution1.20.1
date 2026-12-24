package cn.xm1221.MieHexRevolution.client

import cn.xm1221.MieHexRevolution.casting.sky.SkyTintZone
import cn.xm1221.MieHexRevolution.networking.msg.MsgClearSkyTintS2C
import cn.xm1221.MieHexRevolution.networking.msg.MsgSkyTintS2C
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.phys.Vec3
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

data class SkyTintSample(val color: Vec3, val weight: Double)

/**
 * 客户端染色区列表。
 *
 * - 区绑定到 [ClientLevel] 实例：换维度后清掉旧维度区。
 * - 若跨维传送瞬间 S2C 包比 `ClientboundRespawnPacket` 更早到达，暂存入 [pendingByDim]，
 *   等客户端切入对应维度时立即激活，避免首帧被清空。
 */
object MieHexRevolutionSkyTints {

    private const val MAX_ZONES = 32

    private val zones = CopyOnWriteArrayList<SkyTintZone>()
    private val pendingByDim = ConcurrentHashMap<ResourceLocation, MsgSkyTintS2C>()

    private var ownedLevel: ClientLevel? = null

    fun add(msg: MsgSkyTintS2C) {
        val level = Minecraft.getInstance().level
        if (level == null || level.dimension().location() != msg.dimension) {
            pendingByDim[msg.dimension] = msg
            return
        }
        bindLevel(level)
        insertZone(level, msg)
    }

    private fun insertZone(level: ClientLevel, msg: MsgSkyTintS2C) {
        val zone = SkyTintZone(
            center = msg.center,
            radius = msg.radius,
            color = msg.color,
            dimension = msg.dimension,
            expireTick = level.gameTime + msg.durationTicks,
            strength = msg.strength,
            paletteColors = msg.paletteColors,
        )
        zones.removeAll { it.sameAnchor(zone) }
        zones.add(zone)
        while (zones.size > MAX_ZONES) {
            zones.removeAt(0)
        }
    }

    fun clear(msg: MsgClearSkyTintS2C) {
        pendingByDim.remove(msg.dimension)
        val level = Minecraft.getInstance().level ?: return
        bindLevel(level)
        if (msg.radius <= 0.0) {
            zones.removeAll { it.dimension == msg.dimension }
        } else {
            zones.removeAll { it.dimension == msg.dimension && it.intersects(msg.center, msg.radius) }
        }
    }

    fun clearAll() {
        zones.clear()
        pendingByDim.clear()
        ownedLevel = null
    }

    /** 多个区重叠时取权重最大的那个，不做叠加混色。 */
    fun sample(level: ClientLevel, pos: Vec3): SkyTintSample? {
        bindLevel(level)
        val dimension = level.dimension().location()
        pendingByDim.remove(dimension)?.let { insertZone(level, it) }
        if (zones.isEmpty()) return null
        purge(level.gameTime)
        if (zones.isEmpty()) return null

        var bestColor: Vec3? = null
        var bestWeight = 0.0
        val gameTime = level.gameTime
        // 倒序：权重相同时后加入的胜出
        for (index in zones.indices.reversed()) {
            val zone = zones[index]
            if (zone.dimension != dimension) continue
            val weight = zone.effectiveWeightAt(pos)
            if (weight <= 0.0) continue
            if (weight > bestWeight) {
                bestWeight = weight
                bestColor = zone.colorAt(gameTime)
                if (weight >= 1.0) break
            }
        }
        val color = bestColor ?: return null
        return SkyTintSample(color, bestWeight)
    }

    private fun bindLevel(level: ClientLevel) {
        if (ownedLevel !== level) {
            zones.clear()
            ownedLevel = level
            pendingByDim.remove(level.dimension().location())?.let { insertZone(level, it) }
        }
    }

    private fun purge(gameTime: Long) {
        zones.removeAll { it.isExpired(gameTime) }
    }
}
