package cn.xm1221.MieHexRevolution.compat.cinematics

import cn.xm1221.MieHexRevolution.config.Miehex_revolutionServerConfig
import dev.architectury.platform.Platform
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.phys.Vec3
import java.util.UUID

/**
 * Safe soft-dependency facade for ImmersiveCinematics (`immersive_cinematics`).
 *
 * Keeps zero references to `com.immersivecinematics.*` so the mod runs cleanly when
 * ImmersiveCinematics is not installed. When present and enabled via server config, dispatches
 * dynamically framed camera choreographies for the five major "开天" (Idea Realm) moments.
 */
object KaitianCinematicCompat {
    const val MOD_ID = "immersive_cinematics"
    private const val NEARBY_KEYSTONE_RADIUS_SQR = 24.0 * 24.0
    private const val MIN_BANISH_DURATION_TICKS = 70

    fun isAvailable(): Boolean =
        Miehex_revolutionServerConfig.config.enableImmersiveCinematics &&
            Platform.isModLoaded(MOD_ID)

    /** Act 1: Keystone / Realm Sanctum spatial rift opening (`OPENING_DURATION_TICKS = 140`). */
    fun playKeystoneGenesis(
        level: ServerLevel,
        keystonePos: BlockPos,
        facing: Direction,
        casterUuid: UUID?,
        isSanctumFormed: Boolean,
        primaryRgb: Int,
        secondaryRgb: Int,
    ): Int {
        if (!isAvailable()) return 0
        val center = Vec3.atCenterOf(keystonePos)
        val dimId = level.dimension().location()
        val viewers = collectKeystoneViewers(level, center, casterUuid)
        var sent = 0
        for (player in viewers) {
            val json = KaitianCinematicScripts.buildGenesisScript(
                keystonePos = keystonePos,
                facing = facing,
                casterPos = player.position(),
                isSanctumFormed = isSanctumFormed,
                primaryRgb = primaryRgb,
                secondaryRgb = secondaryRgb,
                dimensionId = dimId,
            )
            if (KaitianCinematicSender.sendToPlayer(player, json, "kaitian_genesis")) {
                sent++
            }
        }
        return sent
    }

    /** Act 2: First-entry aerial showcase synchronized with `FiniteRealmExpander` terrain bloom. */
    fun playFirstEntryShowcase(
        player: ServerPlayer,
        landingPos: BlockPos,
        chunkRadius: Int,
        isVoidRealm: Boolean,
        primaryRgb: Int,
        secondaryRgb: Int,
    ): Boolean {
        if (!isAvailable()) return false
        val json = KaitianCinematicScripts.buildFirstEntryScript(
            landingPos = landingPos,
            chunkRadius = chunkRadius,
            isVoidRealm = isVoidRealm,
            primaryRgb = primaryRgb,
            secondaryRgb = secondaryRgb,
            dimensionId = player.serverLevel().dimension().location(),
        )
        return KaitianCinematicSender.sendToPlayer(player, json, "kaitian_first_entry")
    }

    /** Act 3A: Keystone-side upward crane sweep when expanding an existing realm's outer chunk rings. */
    fun playKeystoneExpand(
        level: ServerLevel,
        keystonePos: BlockPos,
        facing: Direction,
        casterUuid: UUID?,
        isSanctumFormed: Boolean,
        primaryRgb: Int,
        secondaryRgb: Int,
    ): Int {
        if (!isAvailable()) return 0
        val center = Vec3.atCenterOf(keystonePos)
        val dimId = level.dimension().location()
        val viewers = collectKeystoneViewers(level, center, casterUuid)
        var sent = 0
        for (player in viewers) {
            val json = KaitianCinematicScripts.buildExpandKeystoneScript(
                keystonePos = keystonePos,
                facing = facing,
                casterPos = player.position(),
                isSanctumFormed = isSanctumFormed,
                primaryRgb = primaryRgb,
                secondaryRgb = secondaryRgb,
                dimensionId = dimId,
            )
            if (KaitianCinematicSender.sendToPlayer(player, json, "kaitian_expand_ks")) {
                sent++
            }
        }
        return sent
    }

    /** Act 3B: Realm-interior aerial pan toward the expanding WorldBorder and outer rings. */
    fun playInteriorExpand(
        realmLevel: ServerLevel,
        oldRadius: Int,
        newRadius: Int,
        primaryRgb: Int,
    ): Int {
        if (!isAvailable()) return 0
        val players = realmLevel.players().filter { !it.isSpectator && it.isAlive }
        if (players.isEmpty()) return 0
        val dimId = realmLevel.dimension().location()
        var sent = 0
        for (player in players) {
            val json = KaitianCinematicScripts.buildExpandInteriorScript(
                playerPos = player.position(),
                oldRadius = oldRadius,
                newRadius = newRadius,
                primaryRgb = primaryRgb,
                dimensionId = dimId,
            )
            if (KaitianCinematicSender.sendToPlayer(player, json, "kaitian_expand_in")) {
                sent++
            }
        }
        return sent
    }

    /** Act 4: Short vertigo intro when a player is banished into an ephemeral void pocket realm. */
    fun playVoidBanish(
        player: ServerPlayer,
        landingPos: BlockPos,
        durationTicks: Int,
        primaryRgb: Int,
    ): Boolean {
        if (!isAvailable() || durationTicks < MIN_BANISH_DURATION_TICKS) return false
        val json = KaitianCinematicScripts.buildBanishScript(
            landingPos = landingPos,
            durationTicks = durationTicks,
            primaryRgb = primaryRgb,
            dimensionId = player.serverLevel().dimension().location(),
        )
        return KaitianCinematicSender.sendToPlayer(player, json, "kaitian_banish")
    }

    /** Act 5: Heavenfall (`OpRealmDestroy`) 2.1s collapse countdown for players inside the dying realm. */
    fun playRealmCollapse(
        realmLevel: ServerLevel,
        collapseCenter: BlockPos,
        primaryRgb: Int,
    ): Int {
        if (!isAvailable()) return 0
        val players = realmLevel.players().filter { it.isAlive }
        if (players.isEmpty()) return 0
        val dimId = realmLevel.dimension().location()
        var sent = 0
        for (player in players) {
            val json = KaitianCinematicScripts.buildCollapseScript(
                playerPos = player.position(),
                collapseCenter = collapseCenter,
                primaryRgb = primaryRgb,
                dimensionId = dimId,
            )
            if (KaitianCinematicSender.sendToPlayer(player, json, "kaitian_collapse")) {
                sent++
            }
        }
        return sent
    }

    /** Direct preview hook for `/mhr cinematic <scene>`. */
    fun playPreviewScene(player: ServerPlayer, scene: String): Boolean {
        if (!Platform.isModLoaded(MOD_ID)) return false
        val level = player.serverLevel()
        val dimId: ResourceLocation = level.dimension().location()
        val pos = player.blockPosition()
        val facing = player.direction.opposite
        val anchor = pos.relative(player.direction, 4)

        val json = when (scene.lowercase()) {
            "genesis" -> KaitianCinematicScripts.buildGenesisScript(
                keystonePos = anchor,
                facing = facing,
                casterPos = player.position(),
                isSanctumFormed = false,
                primaryRgb = 0x7CE8FF,
                secondaryRgb = 0xC694FF,
                dimensionId = dimId,
            )
            "sanctum" -> KaitianCinematicScripts.buildGenesisScript(
                keystonePos = anchor,
                facing = facing,
                casterPos = player.position(),
                isSanctumFormed = true,
                primaryRgb = 0xFFE680,
                secondaryRgb = 0x9C7CFF,
                dimensionId = dimId,
            )
            "first_entry" -> KaitianCinematicScripts.buildFirstEntryScript(
                landingPos = pos,
                chunkRadius = 2,
                isVoidRealm = false,
                primaryRgb = 0x7CE8FF,
                secondaryRgb = 0xFFB86C,
                dimensionId = dimId,
            )
            "first_entry_void" -> KaitianCinematicScripts.buildFirstEntryScript(
                landingPos = pos,
                chunkRadius = 0,
                isVoidRealm = true,
                primaryRgb = 0x9C7CFF,
                secondaryRgb = 0x5CEEFF,
                dimensionId = dimId,
            )
            "expand" -> KaitianCinematicScripts.buildExpandKeystoneScript(
                keystonePos = anchor,
                facing = facing,
                casterPos = player.position(),
                isSanctumFormed = false,
                primaryRgb = 0x7CE8FF,
                secondaryRgb = 0x80FFB8,
                dimensionId = dimId,
            )
            "expand_interior" -> KaitianCinematicScripts.buildExpandInteriorScript(
                playerPos = player.position(),
                oldRadius = 1,
                newRadius = 3,
                primaryRgb = 0x7CE8FF,
                dimensionId = dimId,
            )
            "banish" -> KaitianCinematicScripts.buildBanishScript(
                landingPos = pos,
                durationTicks = 120,
                primaryRgb = 0x7A5CFF,
                dimensionId = dimId,
            )
            "collapse" -> KaitianCinematicScripts.buildCollapseScript(
                playerPos = player.position(),
                collapseCenter = anchor,
                primaryRgb = 0xFF6B8A,
                dimensionId = dimId,
            )
            else -> return false
        }
        return KaitianCinematicSender.sendToPlayer(player, json, "preview_$scene")
    }

    private fun collectKeystoneViewers(
        level: ServerLevel,
        center: Vec3,
        casterUuid: UUID?,
    ): List<ServerPlayer> {
        val result = ArrayList<ServerPlayer>()
        for (player in level.players()) {
            if (!player.isAlive || player.isSpectator) continue
            val isCaster = casterUuid != null && player.uuid == casterUuid
            if (isCaster || player.distanceToSqr(center) <= NEARBY_KEYSTONE_RADIUS_SQR) {
                result.add(player)
            }
        }
        return result
    }
}
