package cn.xm1221.MieHexRevolution.compat.cinematics

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.phys.Vec3
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Pure JSON choreography generator producing ImmersiveCinematics `0.4.0` (`objects` format)
 * scripts tailored to the MieHex:Revolution "开天" (Idea Realm) lifecycle.
 *
 * Intentionally keeps ZERO imports from `com.immersivecinematics.*` so it can always be safely
 * referenced, serialized, and unit-tested regardless of whether the optional mod is loaded.
 */
object KaitianCinematicScripts {

    private const val AUTHOR = "MieHex:Revolution"
    private val GSON: Gson = GsonBuilder().disableHtmlEscaping().create()

    /**
     * Act 1 — **开天 · 裂隙启幕** (`7.0s`, aligned with `RealmKeystoneBlockEntity.OPENING_DURATION_TICKS = 140`).
     *
     * Three seamlessly morphed camera beats synced to the Keystone opening sound cues:
     * - `0.00s..2.65s` (ticks 0..53): Measured push-in toward the resonating Keystone / Sanctum core,
     *   narrowing FOV (`70 -> 58`) as letterbox bars glide in.
     * - `2.65s..3.90s` (ticks 53..78): Spatial glass-fracture hit with `trauma` shake, subtle Dutch tilt,
     *   screen-blended pigment flash, and upward recoil.
     * - `3.90s..7.00s` (ticks 78..140): Sweeping ~150° ascending `catmull_rom` orbital arc revealing
     *   the unfurling dimensional rift (wider framing when the 5×5×4 Realm Sanctum is formed),
     *   settling calmly before `camera_handoff` returns smoothly to first-person.
     */
    fun buildGenesisScript(
        keystonePos: BlockPos,
        facing: Direction,
        casterPos: Vec3?,
        isSanctumFormed: Boolean,
        primaryRgb: Int,
        secondaryRgb: Int,
        dimensionId: ResourceLocation? = null,
    ): String {
        val cx = keystonePos.x + 0.5
        val cy = keystonePos.y + 0.5
        val cz = keystonePos.z + 0.5

        val baseAngle = resolveApproachAngle(cx, cz, facing, casterPos)
        // Keep orbit radii compact around the Keystone/Sanctum to avoid unnecessary chunk-center thrashing
        val startRadius = if (isSanctumFormed) 5.4 else 3.9
        val closeRadius = if (isSanctumFormed) 4.1 else 2.8
        val orbitRadius = if (isSanctumFormed) 5.8 else 4.3
        val endRadius = if (isSanctumFormed) 4.8 else 3.5

        val startY = cy + if (isSanctumFormed) 1.6 else 1.25
        val closeY = cy + if (isSanctumFormed) 2.0 else 1.60
        val apexY = cy + if (isSanctumFormed) 4.4 else 3.45
        val endY = cy + if (isSanctumFormed) 2.3 else 1.85

        val lookLowY = cy + 1.45
        val lookCoreY = cy + 2.05
        val lookHighY = cy + if (isSanctumFormed) 2.65 else 2.25

        val p0 = orbitPoint(cx, startY, cz, startRadius, baseAngle)
        val p1 = orbitPoint(cx, closeY, cz, closeRadius, baseAngle + 0.24)
        val p2 = orbitPoint(cx, closeY + 0.65, cz, closeRadius + 0.85, baseAngle + 0.44)
        val p3 = orbitPoint(cx, apexY, cz, orbitRadius, baseAngle + 1.85)
        val p4 = orbitPoint(cx, endY, cz, endRadius, baseAngle + 2.55)

        val orbitMid1 = orbitPoint(cx, (closeY + apexY) * 0.52, cz, orbitRadius * 0.96, baseAngle + 0.92)
        val orbitMid2 = orbitPoint(cx, apexY + 0.35, cz, orbitRadius * 1.04, baseAngle + 1.42)
        val settleMid = orbitPoint(cx, (apexY + endY) * 0.50, cz, (orbitRadius + endRadius) * 0.52, baseAngle + 2.24)

        val clipBuild = clip(
            id = "gen_build",
            startTime = 0.0,
            duration = 2.65,
            objects = obj {
                add("position_mode", valStr("absolute"))
                add("position.x", kf(0.0 to p0.x, 2.65 to p1.x))
                add("position.y", kf(0.0 to p0.y, 2.65 to p1.y))
                add("position.z", kf(0.0 to p0.z, 2.65 to p1.z))
                add("look_at", valStr("coordinate"))
                add("look_at_target_x", valNum(cx))
                add("look_at_target_y", kf(0.0 to lookLowY, 2.65 to lookCoreY))
                add("look_at_target_z", valNum(cz))
                add("fov", kf(0.0 to 70.0, 2.65 to 58.0))
                add("roll", kf(0.0 to 0.0, 2.65 to -1.2))
                add("cam_breath_enabled", valBool(true))
                add("cam_breath_type", valStr("perlin"))
                add("cam_breath_intensity", valNum(0.035))
                add("cam_breath_speed", valNum(0.85))
            },
        )

        val clipFracture = clip(
            id = "gen_fracture",
            startTime = 2.65,
            duration = 1.25,
            objects = obj {
                add("position_mode", valStr("absolute"))
                add("position.x", kf(0.0 to p1.x, 1.25 to p2.x))
                add("position.y", kf(0.0 to p1.y, 1.25 to p2.y))
                add("position.z", kf(0.0 to p1.z, 1.25 to p2.z))
                add("look_at", valStr("coordinate"))
                add("look_at_target_x", valNum(cx))
                add("look_at_target_y", kf(0.0 to lookCoreY, 1.25 to lookHighY))
                add("look_at_target_z", valNum(cz))
                add("fov", kf(0.0 to 58.0, 0.25 to 54.0, 1.25 to 66.0))
                add("roll", kf(0.0 to -1.2, 0.28 to -3.2, 0.85 to 1.8, 1.25 to 0.6))
                add("transition", valStr("morph"))
                add("transition_duration", valNum(0.18))
                add("cam_breath_enabled", valBool(true))
                add("cam_breath_type", valStr("trauma"))
                add("cam_breath_intensity", valNum(0.16))
                add("cam_breath_trauma", valNum(0.85))
                add("cam_breath_decay", valNum(1.2))
                add("cam_breath_speed", valNum(2.2))
            },
        )

        val clipOrbit = clip(
            id = "gen_orbit",
            startTime = 3.90,
            duration = 3.10,
            objects = obj {
                add("position_mode", valStr("absolute"))
                add("position.x", kf(0.0 to p2.x, 2.05 to p3.x, 3.10 to p4.x))
                add("position.y", kf(0.0 to p2.y, 2.05 to p3.y, 3.10 to p4.y))
                add("position.z", kf(0.0 to p2.z, 2.05 to p3.z, 3.10 to p4.z))
                add("look_at", valStr("coordinate"))
                add("look_at_target_x", valNum(cx))
                add("look_at_target_y", kf(0.0 to lookHighY, 2.05 to lookHighY, 3.10 to lookCoreY))
                add("look_at_target_z", valNum(cz))
                add("fov", kf(0.0 to 66.0, 1.60 to 78.0, 3.10 to 70.0))
                add("roll", kf(0.0 to 0.6, 1.40 to 2.0, 3.10 to 0.0))
                add("transition", valStr("morph"))
                add("transition_duration", valNum(0.28))
                add("cam_breath_enabled", valBool(true))
                add("cam_breath_type", valStr("perlin"))
                add("cam_breath_intensity", valNum(0.045))
                add("cam_breath_speed", valNum(0.65))
            },
        )

        val hexPrimary = toHexColor(mixWithWhite(primaryRgb, 0.35))

        // Lightweight full-screen flash right on the tick-53 fracture beat (no offscreen ADJUST FBO overhead)
        val flashTrack = track(
            "OVERLAY",
            clip(
                id = "gen_flash",
                startTime = 2.58,
                duration = 0.72,
                objects = obj {
                    add("layer_type", valStr("fade"))
                    add("color", valStr(hexPrimary))
                    add("mask_shape", valStr("full"))
                    add("blend_mode", valStr("screen"))
                    add("opacity", kf(0.0 to 0.0, 0.12 to 0.28, 0.72 to 0.0))
                    add("z_index", valInt(20))
                },
            ),
        )

        val paths = JsonArray().apply {
            add(catmullRomPath("p_gen_orbit", "gen_orbit", 0.0, 2.05, listOf(orbitMid1, orbitMid2), easeInOutTiming()))
            add(cubicArcPath("p_gen_settle", "gen_orbit", 2.05, 3.10, p3, settleMid, p4, easeOutTiming()))
        }

        return serializeScript(
            meta = buildMeta(
                id = if (isSanctumFormed) "mhr_kaitian_sanctum" else "mhr_kaitian_genesis",
                name = if (isSanctumFormed) "Kaitian Sanctum Genesis" else "Kaitian Rift Genesis",
                dimensionId = dimensionId,
                priority = 22,
                enterDuration = 0.40,
                exitDuration = 0.55,
            ),
            tracks = listOf(
                track("CAMERA", clipBuild, clipFracture, clipOrbit),
                letterboxTrack("gen_lb", 7.0, aspectRatio = 2.35, fadeIn = 0.55, fadeOut = 0.70),
                flashTrack,
            ),
            paths = paths,
        )
    }

    /**
     * Act 2 — **初入新界 · 开天辟地** (`8.2s` terrain / `4.8s` void).
     *
     * Coordinated with `MsgRealmTransitionS2C`'s `1.55s` curtain opening and `FiniteRealmExpander`'s
     * radial column-by-column world materialization:
     * - Holds gently behind the arrival dais while the vertical spatial curtain parts (`0.0s..1.4s`).
     * - Soars upward along a wide 210° `catmull_rom` aerial spiral scaled to `chunkRadius` so the
     *   player watches terrain, oceans, and forests bloom outward beneath their feet in real time.
     * - Swoops smoothly back behind the arrival dais and hands control back via `camera_handoff`.
     */
    fun buildFirstEntryScript(
        landingPos: BlockPos,
        chunkRadius: Int,
        isVoidRealm: Boolean,
        primaryRgb: Int,
        secondaryRgb: Int,
        dimensionId: ResourceLocation? = null,
    ): String {
        val cx = landingPos.x + 0.5
        val cy = landingPos.y + 0.5
        val cz = landingPos.z + 0.5
        val clampedR = chunkRadius.coerceIn(0, 8)
        val totalDuration = if (isVoidRealm) 4.6 else 7.4

        // Return gate is placed at (8, padY, 7) facing SOUTH onto (8, padY, 8); keep orbit compact
        // near chunk (0, 0) so we showcase the rising terrain without thrashing ClientChunkCache.
        val startAngle = Math.toRadians(68.0)
        val orbitR = if (isVoidRealm) 6.0 else (7.0 + clampedR * 1.1).coerceIn(7.0, 12.0)
        val apexHeight = if (isVoidRealm) 5.8 else (9.5 + clampedR * 1.4).coerceIn(9.5, 16.5)

        val pStart = orbitPoint(cx, cy + 1.85, cz, 3.5, startAngle)
        val pRise = orbitPoint(cx, cy + apexHeight * 0.62, cz, orbitR * 0.78, startAngle + 0.95)
        val pApex = orbitPoint(cx, cy + apexHeight, cz, orbitR, startAngle + 2.35)
        val pReturn = orbitPoint(cx, cy + 2.15, cz, 3.8, startAngle + 3.45)

        val riseMid = orbitPoint(cx, cy + apexHeight * 0.34, cz, orbitR * 0.56, startAngle + 0.45)
        val sweepMid1 = orbitPoint(cx, cy + apexHeight * 0.92, cz, orbitR * 0.96, startAngle + 1.45)
        val sweepMid2 = orbitPoint(cx, cy + apexHeight * 1.04, cz, orbitR * 1.02, startAngle + 1.92)
        val descendMid = orbitPoint(cx, cy + apexHeight * 0.54, cz, orbitR * 0.66, startAngle + 2.95)

        val t1 = if (isVoidRealm) 1.15 else 1.40
        val t2 = if (isVoidRealm) 2.35 else 3.30
        val t3 = if (isVoidRealm) 3.50 else 5.85

        val camClip = clip(
            id = "entry_fly",
            startTime = 0.0,
            duration = totalDuration,
            objects = obj {
                add("position_mode", valStr("absolute"))
                add("position.x", kf(0.0 to pStart.x, t1 to pStart.x + 0.35, t2 to pRise.x, t3 to pApex.x, totalDuration to pReturn.x))
                add("position.y", kf(0.0 to pStart.y, t1 to pStart.y + 0.45, t2 to pRise.y, t3 to pApex.y, totalDuration to pReturn.y))
                add("position.z", kf(0.0 to pStart.z, t1 to pStart.z + 0.35, t2 to pRise.z, t3 to pApex.z, totalDuration to pReturn.z))
                add("look_at", valStr("coordinate"))
                add("look_at_target_x", valNum(cx))
                add("look_at_target_y", kf(0.0 to cy + 1.6, t2 to cy + 1.2, t3 to cy + 0.8, totalDuration to cy + 1.5))
                add("look_at_target_z", valNum(cz))
                add("fov", kf(0.0 to 74.0, t1 to 70.0, t3 to 82.0, totalDuration to 70.0))
                add("roll", kf(0.0 to 0.0, t2 to -1.6, t3 to 1.4, totalDuration to 0.0))
                add("cam_breath_enabled", valBool(true))
                add("cam_breath_type", valStr("perlin"))
                add("cam_breath_intensity", valNum(0.04))
                add("cam_breath_speed", valNum(0.55))
            },
        )

        val pHold = Vec3(pStart.x + 0.35, pStart.y + 0.45, pStart.z + 0.35)
        val paths = JsonArray().apply {
            add(cubicArcPath("p_entry_rise", "entry_fly", t1, t2, pHold, riseMid, pRise, easeInOutTiming()))
            add(catmullRomPath("p_entry_sweep", "entry_fly", t2, t3, listOf(sweepMid1, sweepMid2), easeInOutTiming()))
            add(cubicArcPath("p_entry_desc", "entry_fly", t3, totalDuration, pApex, descendMid, pReturn, easeOutTiming()))
        }

        return serializeScript(
            meta = buildMeta(
                id = "mhr_kaitian_first_entry",
                name = "Kaitian First Entry Showcase",
                dimensionId = dimensionId,
                priority = 20,
                enterDuration = 0.50,
                exitDuration = 0.65,
            ),
            tracks = listOf(
                track("CAMERA", camClip),
                letterboxTrack("entry_lb", totalDuration, aspectRatio = 2.35, fadeIn = 0.70, fadeOut = 0.75),
            ),
            paths = paths,
        )
    }

    /**
     * Act 3A — **界域拓张 · 基石共振** (`4.8s`, outside at the World Keystone / Sanctum).
     *
     * Low-to-high rising orbital crane around the expanding Keystone as `GENESIS_RIFT` and
     * `GENESIS_BLOOM` pulse outward, giving visual weight to unlocking new chunk rings.
     */
    fun buildExpandKeystoneScript(
        keystonePos: BlockPos,
        facing: Direction,
        casterPos: Vec3?,
        isSanctumFormed: Boolean,
        primaryRgb: Int,
        secondaryRgb: Int,
        dimensionId: ResourceLocation? = null,
    ): String {
        val cx = keystonePos.x + 0.5
        val cy = keystonePos.y + 0.5
        val cz = keystonePos.z + 0.5
        val baseAngle = resolveApproachAngle(cx, cz, facing, casterPos)

        val r0 = if (isSanctumFormed) 5.0 else 3.8
        val r1 = if (isSanctumFormed) 6.4 else 4.9
        val p0 = orbitPoint(cx, cy + 1.15, cz, r0, baseAngle)
        val pMid = orbitPoint(cx, cy + if (isSanctumFormed) 4.1 else 3.1, cz, r1, baseAngle + 1.05)
        val pEnd = orbitPoint(cx, cy + if (isSanctumFormed) 2.5 else 2.0, cz, r0 + 0.5, baseAngle + 2.0)

        val ctrl1 = orbitPoint(cx, cy + 2.5, cz, (r0 + r1) * 0.52, baseAngle + 0.50)
        val ctrl2 = orbitPoint(cx, cy + if (isSanctumFormed) 3.8 else 2.9, cz, r1 * 0.96, baseAngle + 1.58)

        val camClip = clip(
            id = "exp_ks",
            startTime = 0.0,
            duration = 4.8,
            objects = obj {
                add("position_mode", valStr("absolute"))
                add("position.x", kf(0.0 to p0.x, 2.55 to pMid.x, 4.8 to pEnd.x))
                add("position.y", kf(0.0 to p0.y, 2.55 to pMid.y, 4.8 to pEnd.y))
                add("position.z", kf(0.0 to p0.z, 2.55 to pMid.z, 4.8 to pEnd.z))
                add("look_at", valStr("coordinate"))
                add("look_at_target_x", valNum(cx))
                add("look_at_target_y", kf(0.0 to cy + 1.4, 2.55 to cy + 2.3, 4.8 to cy + 1.8))
                add("look_at_target_z", valNum(cz))
                add("fov", kf(0.0 to 65.0, 2.40 to 79.0, 4.8 to 70.0))
                add("roll", kf(0.0 to 0.0, 2.40 to 2.2, 4.8 to 0.0))
                add("cam_breath_enabled", valBool(true))
                add("cam_breath_type", valStr("perlin"))
                add("cam_breath_intensity", valNum(0.05))
                add("cam_breath_speed", valNum(0.9))
            },
        )

        val paths = JsonArray().apply {
            add(cubicArcPath("p_exp_rise", "exp_ks", 0.0, 2.55, p0, ctrl1, pMid, easeInOutTiming()))
            add(cubicArcPath("p_exp_settle", "exp_ks", 2.55, 4.8, pMid, ctrl2, pEnd, easeOutTiming()))
        }

        return serializeScript(
            meta = buildMeta(
                id = "mhr_kaitian_expand_ks",
                name = "Kaitian Keystone Expansion",
                dimensionId = dimensionId,
                priority = 18,
                enterDuration = 0.35,
                exitDuration = 0.50,
            ),
            tracks = listOf(
                track("CAMERA", camClip),
                letterboxTrack("exp_ks_lb", 4.8, aspectRatio = 2.25, fadeIn = 0.45, fadeOut = 0.55),
            ),
            paths = paths,
        )
    }

    /**
     * Act 3B — **界域拓张 · 四极延展** (`5.6s`, for players standing inside an expanding Idea Realm).
     *
     * Elevates cleanly above the player while turning outward toward the expanding green `WorldBorder`
     * and the newly materializing outer chunk ring (`oldRadius -> newRadius`).
     */
    fun buildExpandInteriorScript(
        playerPos: Vec3,
        oldRadius: Int,
        newRadius: Int,
        primaryRgb: Int,
        dimensionId: ResourceLocation? = null,
    ): String {
        val realmCenterX = 8.0
        val realmCenterZ = 8.0
        val dx = playerPos.x - realmCenterX
        val dz = playerPos.z - realmCenterZ
        val outwardAngle = if (hypot(dx, dz) > 1.5) atan2(dz, dx) else Math.toRadians(35.0)

        val oldEdgeDist = (oldRadius.coerceAtLeast(0) + 0.5) * 16.0
        val newEdgeDist = (newRadius.coerceAtLeast(1) + 0.5) * 16.0

        val lookOldX = realmCenterX + cos(outwardAngle) * oldEdgeDist
        val lookOldZ = realmCenterZ + sin(outwardAngle) * oldEdgeDist
        val lookNewX = realmCenterX + cos(outwardAngle + 0.48) * newEdgeDist
        val lookNewZ = realmCenterZ + sin(outwardAngle + 0.48) * newEdgeDist

        val p0 = Vec3(playerPos.x - cos(outwardAngle) * 2.4, playerPos.y + 2.2, playerPos.z - sin(outwardAngle) * 2.4)
        val p1 = Vec3(playerPos.x - cos(outwardAngle + 0.35) * 5.2, playerPos.y + 11.5, playerPos.z - sin(outwardAngle + 0.35) * 5.2)
        val p2 = Vec3(playerPos.x - cos(outwardAngle + 0.65) * 3.0, playerPos.y + 3.2, playerPos.z - sin(outwardAngle + 0.65) * 3.0)

        val midLift = Vec3((p0.x + p1.x) * 0.5, playerPos.y + 7.8, (p0.z + p1.z) * 0.5)
        val midDesc = Vec3((p1.x + p2.x) * 0.5, playerPos.y + 8.6, (p1.z + p2.z) * 0.5)

        val camClip = clip(
            id = "exp_in",
            startTime = 0.0,
            duration = 5.6,
            objects = obj {
                add("position_mode", valStr("absolute"))
                add("position.x", kf(0.0 to p0.x, 3.15 to p1.x, 5.6 to p2.x))
                add("position.y", kf(0.0 to p0.y, 3.15 to p1.y, 5.6 to p2.y))
                add("position.z", kf(0.0 to p0.z, 3.15 to p1.z, 5.6 to p2.z))
                add("look_at", valStr("coordinate"))
                add("look_at_target_x", kf(0.0 to lookOldX, 3.60 to lookNewX, 5.6 to lookNewX))
                add("look_at_target_y", kf(0.0 to playerPos.y + 1.5, 3.15 to playerPos.y + 0.5, 5.6 to playerPos.y + 1.5))
                add("look_at_target_z", kf(0.0 to lookOldZ, 3.60 to lookNewZ, 5.6 to lookNewZ))
                add("fov", kf(0.0 to 70.0, 2.90 to 84.0, 5.6 to 70.0))
                add("cam_breath_enabled", valBool(true))
                add("cam_breath_type", valStr("perlin"))
                add("cam_breath_intensity", valNum(0.045))
                add("cam_breath_speed", valNum(0.60))
            },
        )

        val paths = JsonArray().apply {
            add(cubicArcPath("p_exp_in_up", "exp_in", 0.0, 3.15, p0, midLift, p1, easeInOutTiming()))
            add(cubicArcPath("p_exp_in_dn", "exp_in", 3.15, 5.6, p1, midDesc, p2, easeOutTiming()))
        }

        return serializeScript(
            meta = buildMeta(
                id = "mhr_kaitian_expand_in",
                name = "Kaitian Horizon Expansion",
                dimensionId = dimensionId,
                priority = 18,
                enterDuration = 0.40,
                exitDuration = 0.55,
            ),
            tracks = listOf(
                track("CAMERA", camClip),
                letterboxTrack("exp_in_lb", 5.6, aspectRatio = 2.35, fadeIn = 0.50, fadeOut = 0.65),
            ),
            paths = paths,
        )
    }

    /**
     * Act 4 — **虚空之拥 · 领域放逐** (`1.8s..2.5s`, automatically clamped to banishment duration).
     *
     * Tight, unsettling vertigo orbit around the floating ephemeral void platform:
     * Dutch-angle roll, snappy wide-to-narrow FOV pull, cold desaturated grading, and brief trauma tremor.
     */
    fun buildBanishScript(
        landingPos: BlockPos,
        durationTicks: Int,
        primaryRgb: Int,
        dimensionId: ResourceLocation? = null,
    ): String {
        val maxSec = ((durationTicks - 25).coerceAtLeast(36) / 20.0)
        val total = maxSec.coerceIn(1.8, 2.5)
        val midT = total * 0.48

        val cx = landingPos.x + 0.5
        val cy = landingPos.y + 1.0
        val cz = landingPos.z + 0.5

        val p0 = orbitPoint(cx, cy + 3.6, cz, 6.2, Math.toRadians(25.0))
        val p1 = orbitPoint(cx, cy + 1.4, cz, 3.6, Math.toRadians(132.0))
        val p2 = orbitPoint(cx, cy + 1.7, cz, 4.1, Math.toRadians(195.0))
        val midCtrl = orbitPoint(cx, cy + 2.8, cz, 5.2, Math.toRadians(82.0))

        val camClip = clip(
            id = "banish_cam",
            startTime = 0.0,
            duration = total,
            objects = obj {
                add("position_mode", valStr("absolute"))
                add("position.x", kf(0.0 to p0.x, midT to p1.x, total to p2.x))
                add("position.y", kf(0.0 to p0.y, midT to p1.y, total to p2.y))
                add("position.z", kf(0.0 to p0.z, midT to p1.z, total to p2.z))
                add("look_at", valStr("coordinate"))
                add("look_at_target_x", valNum(cx))
                add("look_at_target_y", valNum(cy + 0.35))
                add("look_at_target_z", valNum(cz))
                add("fov", kf(0.0 to 88.0, midT to 57.0, total to 72.0))
                add("roll", kf(0.0 to -8.5, midT to 3.8, total to 0.0))
                add("cam_breath_enabled", valBool(true))
                add("cam_breath_type", valStr("trauma"))
                add("cam_breath_intensity", valNum(0.11))
                add("cam_breath_trauma", valNum(0.75))
                add("cam_breath_decay", valNum(1.4))
                add("cam_breath_speed", valNum(2.0))
            },
        )

        val tintTrack = track(
            "OVERLAY",
            clip(
                id = "banish_tint",
                startTime = 0.0,
                duration = total,
                objects = obj {
                    add("layer_type", valStr("fade"))
                    add("color", valStr(toHexColor(primaryRgb)))
                    add("mask_shape", valStr("full"))
                    add("blend_mode", valStr("multiply"))
                    add("opacity", kf(0.0 to 0.28, midT to 0.16, total to 0.0))
                    add("z_index", valInt(15))
                },
            ),
        )

        val paths = JsonArray().apply {
            add(cubicArcPath("p_banish_snap", "banish_cam", 0.0, midT, p0, midCtrl, p1, easeOutTiming()))
        }

        return serializeScript(
            meta = buildMeta(
                id = "mhr_kaitian_banish",
                name = "Kaitian Void Banishment",
                dimensionId = dimensionId,
                priority = 24,
                enterDuration = 0.18,
                exitDuration = 0.30,
            ),
            tracks = listOf(
                track("CAMERA", camClip),
                letterboxTrack("banish_lb", total, aspectRatio = 2.40, fadeIn = 0.18, fadeOut = 0.30),
                tintTrack,
            ),
            paths = paths,
        )
    }

    /**
     * Act 5 — **天倾 · 界域崩塌** (`2.30s` clip + `0.12s` enter + `0.18s` exit = `2.60s` total,
     * completing cleanly inside the dying realm right before `OpRealmDestroy`'s 64-tick (`3.20s`) evacuation).
     *
     * Escalating pull-back & upward tilt away from the collapsing realm core, ramping `trauma` shake,
     * clamping letterbox bars, and surging into a blinding whiteout flash right before the dimension shatters.
     */
    fun buildCollapseScript(
        playerPos: Vec3,
        collapseCenter: BlockPos,
        primaryRgb: Int,
        dimensionId: ResourceLocation? = null,
    ): String {
        val total = 2.30
        val cx = collapseCenter.x + 0.5
        val cy = collapseCenter.y + 1.5
        val cz = collapseCenter.z + 0.5

        val dx = playerPos.x - cx
        val dz = playerPos.z - cz
        val awayAngle = if (hypot(dx, dz) > 1.2) atan2(dz, dx) else Math.toRadians(40.0)

        val p0 = Vec3(playerPos.x, playerPos.y + 1.65, playerPos.z)
        val p1 = Vec3(
            playerPos.x + cos(awayAngle) * 3.8,
            playerPos.y + 4.8,
            playerPos.z + sin(awayAngle) * 3.8,
        )
        val p2 = Vec3(
            playerPos.x + cos(awayAngle + 0.20) * 8.5,
            playerPos.y + 10.5,
            playerPos.z + sin(awayAngle + 0.20) * 8.5,
        )

        val camClip = clip(
            id = "col_cam",
            startTime = 0.0,
            duration = total,
            objects = obj {
                add("position_mode", valStr("absolute"))
                add("position.x", kf(0.0 to p0.x, 1.15 to p1.x, total to p2.x))
                add("position.y", kf(0.0 to p0.y, 1.15 to p1.y, total to p2.y))
                add("position.z", kf(0.0 to p0.z, 1.15 to p1.z, total to p2.z))
                add("look_at", valStr("coordinate"))
                add("look_at_target_x", valNum(cx))
                add("look_at_target_y", kf(0.0 to cy, total to cy + 3.2))
                add("look_at_target_z", valNum(cz))
                add("fov", kf(0.0 to 72.0, 1.35 to 90.0, total to 104.0))
                add("roll", kf(0.0 to 0.0, 1.00 to -4.8, 1.75 to 7.2, total to 9.5))
                add("cam_breath_enabled", valBool(true))
                add("cam_breath_type", valStr("trauma"))
                add("cam_breath_intensity", valNum(0.24))
                add("cam_breath_trauma", valNum(1.0))
                add("cam_breath_decay", valNum(0.22))
                add("cam_breath_speed", valNum(3.0))
            },
        )

        val whiteoutTrack = track(
            "OVERLAY",
            clip(
                id = "col_flash",
                startTime = 1.35,
                duration = 0.95,
                objects = obj {
                    add("layer_type", valStr("fade"))
                    add("color", valStr(toHexColor(mixWithWhite(primaryRgb, 0.78))))
                    add("mask_shape", valStr("full"))
                    add("blend_mode", valStr("screen"))
                    add("opacity", kf(0.0 to 0.0, 0.60 to 0.62, 0.95 to 0.94))
                    add("z_index", valInt(30))
                },
            ),
        )

        val lbTrack = track(
            "LETTERBOX",
            clip(
                id = "col_lb",
                startTime = 0.0,
                duration = total,
                objects = obj {
                    add("aspect_ratio", kf(0.0 to 2.05, total to 2.85))
                    add("opacity", kf(0.0 to 0.0, 0.25 to 0.92, total to 0.98))
                },
            ),
        )

        return serializeScript(
            meta = buildMeta(
                id = "mhr_kaitian_collapse",
                name = "Kaitian Heavenfall Collapse",
                dimensionId = dimensionId,
                priority = 28,
                enterDuration = 0.12,
                exitDuration = 0.18,
            ),
            tracks = listOf(
                track("CAMERA", camClip),
                lbTrack,
                whiteoutTrack,
            ),
            paths = null,
        )
    }

    // === Geometry & Color Helpers ===

    private fun resolveApproachAngle(
        cx: Double,
        cz: Double,
        facing: Direction,
        casterPos: Vec3?,
    ): Double {
        if (casterPos != null) {
            val dx = casterPos.x - cx
            val dz = casterPos.z - cz
            if (hypot(dx, dz) >= 1.5) {
                return atan2(dz, dx)
            }
        }
        return atan2(facing.stepZ.toDouble(), facing.stepX.toDouble())
    }

    private fun orbitPoint(cx: Double, y: Double, cz: Double, radius: Double, angleRad: Double): Vec3 =
        Vec3(cx + cos(angleRad) * radius, y, cz + sin(angleRad) * radius)

    private fun pigmentGainTint(rgb: Int, strength: Double): Triple<Double, Double, Double> {
        val r = ((rgb ushr 16) and 0xFF) / 255.0
        val g = ((rgb ushr 8) and 0xFF) / 255.0
        val b = (rgb and 0xFF) / 255.0
        val mean = (r + g + b) / 3.0
        return Triple(
            round3((r - mean) * strength),
            round3((g - mean) * strength),
            round3((b - mean) * strength),
        )
    }

    private fun mixWithWhite(rgb: Int, ratio: Double): Int {
        val clamped = ratio.coerceIn(0.0, 1.0)
        val r = (((rgb ushr 16) and 0xFF) * (1.0 - clamped) + 255.0 * clamped).toInt().coerceIn(0, 255)
        val g = (((rgb ushr 8) and 0xFF) * (1.0 - clamped) + 255.0 * clamped).toInt().coerceIn(0, 255)
        val b = ((rgb and 0xFF) * (1.0 - clamped) + 255.0 * clamped).toInt().coerceIn(0, 255)
        return (r shl 16) or (g shl 8) or b
    }

    private fun toHexColor(rgb: Int): String = String.format("#%06X", rgb and 0xFFFFFF)

    private fun round3(v: Double): Double = kotlin.math.round(v * 1000.0) / 1000.0

    // === JSON Builders (ImmersiveCinematics 0.4.0 objects schema) ===

    private fun serializeScript(
        meta: JsonObject,
        tracks: List<JsonObject>,
        paths: JsonArray?,
    ): String {
        val root = JsonObject()
        root.add("meta", meta)
        val timeline = JsonObject()
        val trackArr = JsonArray()
        for (t in tracks) trackArr.add(t)
        timeline.add("tracks", trackArr)
        root.add("timeline", timeline)
        if (paths != null && paths.size() > 0) {
            root.add("paths", paths)
        }
        return GSON.toJson(root)
    }

    private fun buildMeta(
        id: String,
        name: String,
        dimensionId: ResourceLocation?,
        priority: Int,
        enterDuration: Double,
        exitDuration: Double,
    ): JsonObject = obj {
        addProperty("id", id)
        addProperty("name", name)
        addProperty("author", AUTHOR)
        if (dimensionId != null) {
            addProperty("dimension", dimensionId.toString())
        }
        addProperty("listener", "player")
        addProperty("priority", priority)
        addProperty("block_keyboard", true)
        addProperty("block_mouse", true)
        addProperty("block_mob_ai", false)
        addProperty("pause_when_game_paused", true)
        addProperty("skippable", true)
        addProperty("interruptible", true)
        addProperty("play_mode", "interruptible")
        add(
            "screen_layers",
            obj {
                addProperty("hud.skip_prompt", true)
                addProperty("player_model", true)
            },
        )
        add(
            "camera_handoff",
            obj {
                add(
                    "enter",
                    obj {
                        addProperty("enabled", true)
                        addProperty("duration", round3(enterDuration))
                    },
                )
                add(
                    "exit",
                    obj {
                        addProperty("enabled", true)
                        addProperty("duration", round3(exitDuration))
                    },
                )
            },
        )
    }

    private fun track(type: String, vararg clips: JsonObject): JsonObject = obj {
        addProperty("type", type)
        val arr = JsonArray()
        for (c in clips) arr.add(c)
        add("clips", arr)
    }

    private fun clip(
        id: String,
        startTime: Double,
        duration: Double,
        objects: JsonObject,
    ): JsonObject = obj {
        addProperty("id", id)
        addProperty("start_time", round3(startTime))
        addProperty("duration", round3(duration))
        add("objects", objects)
    }

    private fun letterboxTrack(
        clipId: String,
        duration: Double,
        aspectRatio: Double,
        fadeIn: Double,
        fadeOut: Double,
    ): JsonObject {
        val fadeOutStart = (duration - fadeOut).coerceAtLeast(fadeIn + 0.05)
        return track(
            "LETTERBOX",
            clip(
                id = clipId,
                startTime = 0.0,
                duration = duration,
                objects = obj {
                    add("aspect_ratio", valNum(aspectRatio))
                    add(
                        "opacity",
                        kf(
                            0.0 to 0.0,
                            fadeIn to 0.92,
                            fadeOutStart to 0.92,
                            duration to 0.0,
                        ),
                    )
                },
            ),
        )
    }

    /**
     * Exact quadratic-to-cubic Bézier degree elevation from `(start, mid, end)`:
     * `c1 = start + 2/3 * (mid - start)`, `c2 = end + 2/3 * (mid - end)`.
     * Satisfies ImmersiveCinematics's strict 2-interior-control-point cubic Bézier contract.
     */
    private fun cubicArcPath(
        id: String,
        clipId: String,
        from: Double,
        to: Double,
        start: Vec3,
        mid: Vec3,
        end: Vec3,
        timing: JsonObject,
    ): JsonObject {
        val c1 = Vec3(
            start.x + (mid.x - start.x) * (2.0 / 3.0),
            start.y + (mid.y - start.y) * (2.0 / 3.0),
            start.z + (mid.z - start.z) * (2.0 / 3.0),
        )
        val c2 = Vec3(
            end.x + (mid.x - end.x) * (2.0 / 3.0),
            end.y + (mid.y - end.y) * (2.0 / 3.0),
            end.z + (mid.z - end.z) * (2.0 / 3.0),
        )
        return obj {
            addProperty("id", id)
            addProperty("clip", clipId)
            addProperty("from", round3(from))
            addProperty("to", round3(to))
            add("axes", axesXyz())
            add(
                "geometry",
                obj {
                    addProperty("type", "bezier")
                    add("control_points", pointList(listOf(c1, c2)))
                },
            )
            add("timing", timing)
        }
    }

    private fun catmullRomPath(
        id: String,
        clipId: String,
        from: Double,
        to: Double,
        points: List<Vec3>,
        timing: JsonObject,
    ): JsonObject = obj {
        addProperty("id", id)
        addProperty("clip", clipId)
        addProperty("from", round3(from))
        addProperty("to", round3(to))
        add("axes", axesXyz())
        add(
            "geometry",
            obj {
                addProperty("type", "catmull_rom")
                addProperty("parameterization", "centripetal")
                add("points", pointList(points))
            },
        )
        add("timing", timing)
    }

    private fun axesXyz(): JsonArray = JsonArray().apply {
        add("x")
        add("y")
        add("z")
    }

    private fun pointList(points: List<Vec3>): JsonArray = JsonArray().apply {
        for (p in points) {
            add(
                obj {
                    addProperty("x", round3(p.x))
                    addProperty("y", round3(p.y))
                    addProperty("z", round3(p.z))
                },
            )
        }
    }

    private fun easeInOutTiming(): JsonObject = timingKeyframes(
        0.0 to 0.0,
        0.20 to 0.11,
        0.50 to 0.50,
        0.80 to 0.89,
        1.0 to 1.0,
    )

    private fun easeOutTiming(): JsonObject = timingKeyframes(
        0.0 to 0.0,
        0.25 to 0.42,
        0.55 to 0.78,
        0.80 to 0.94,
        1.0 to 1.0,
    )

    private fun timingKeyframes(vararg pairs: Pair<Double, Double>): JsonObject = obj {
        addProperty("type", "keyframes")
        val pts = JsonArray()
        for ((t, s) in pairs) {
            pts.add(
                obj {
                    addProperty("t", round3(t))
                    addProperty("s", round3(s))
                },
            )
        }
        add("points", pts)
    }

    private fun kf(vararg pairs: Pair<Double, Double>): JsonObject = obj {
        val arr = JsonArray()
        for ((t, v) in pairs) {
            arr.add(
                obj {
                    addProperty("time", round3(t))
                    addProperty("value", round3(v))
                },
            )
        }
        add("keyframes", arr)
    }

    private fun valStr(v: String): JsonObject = obj { addProperty("value", v) }
    private fun valNum(v: Double): JsonObject = obj { addProperty("value", round3(v)) }
    private fun valInt(v: Int): JsonObject = obj { addProperty("value", v) }
    private fun valBool(v: Boolean): JsonObject = obj { addProperty("value", v) }

    private inline fun obj(block: JsonObject.() -> Unit): JsonObject = JsonObject().apply(block)
}
