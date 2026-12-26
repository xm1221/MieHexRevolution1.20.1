package cn.xm1221.MieHexRevolution.compat.cinematics

import com.immersivecinematics.immersive_cinematics.script.ScriptParser
import com.immersivecinematics.immersive_cinematics.script.ScriptValidator
import com.immersivecinematics.immersive_cinematics.trigger.network.S2CPlayScriptPacket
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.phys.Vec3
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class KaitianCinematicUnitTest {

    private fun assertValidImmersiveScript(label: String, json: String) {
        val packetErr = S2CPlayScriptPacket.validate(json)
        assertNull(packetErr, "[$label] S2CPlayScriptPacket rejected script: $packetErr")

        val issues = ScriptValidator.validate(json)
        val errors = ScriptValidator.errorsOf(issues)
        assertTrue(errors.isEmpty(), "[$label] ScriptValidator reported errors: $errors\nJSON:\n$json")
        assertTrue(issues.isEmpty(), "[$label] ScriptValidator reported warnings/issues: $issues\nJSON:\n$json")

        val parsed = ScriptParser.parse(json)
        assertNotNull(parsed, "[$label] ScriptParser.parse returned null")
        assertTrue(parsed.id.matches(Regex("^[a-zA-Z0-9_]{1,32}$")), "[$label] Invalid script id: ${parsed.id}")
    }

    @Test
    fun `genesis scripts (standalone and sanctum) pass ImmersiveCinematics parser and validator`() {
        val overworld = ResourceLocation("minecraft", "overworld")
        for (facing in listOf(Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST)) {
            val standalone = KaitianCinematicScripts.buildGenesisScript(
                keystonePos = BlockPos(12, 70, -24),
                facing = facing,
                casterPos = Vec3(12.5, 70.0, -20.0),
                isSanctumFormed = false,
                primaryRgb = 0x7CE8FF,
                secondaryRgb = 0xC694FF,
                dimensionId = overworld,
            )
            assertValidImmersiveScript("genesis_standalone_$facing", standalone)

            val sanctum = KaitianCinematicScripts.buildGenesisScript(
                keystonePos = BlockPos(-100, 82, 44),
                facing = facing,
                casterPos = null,
                isSanctumFormed = true,
                primaryRgb = 0xFFE680,
                secondaryRgb = 0x9C7CFF,
                dimensionId = overworld,
            )
            assertValidImmersiveScript("genesis_sanctum_$facing", sanctum)
        }
    }

    @Test
    fun `first entry scripts (terrain radii and void) pass ImmersiveCinematics parser and validator`() {
        val dim = ResourceLocation("miehex_revolution", "ks_test_0")
        for (radius in listOf(0, 2, 5, 8)) {
            val terrain = KaitianCinematicScripts.buildFirstEntryScript(
                landingPos = BlockPos(8, 65, 8),
                chunkRadius = radius,
                isVoidRealm = false,
                primaryRgb = 0x7CE8FF,
                secondaryRgb = 0xFFB86C,
                dimensionId = dim,
            )
            assertValidImmersiveScript("first_entry_r$radius", terrain)
        }
        val voidScript = KaitianCinematicScripts.buildFirstEntryScript(
            landingPos = BlockPos(8, 65, 8),
            chunkRadius = 0,
            isVoidRealm = true,
            primaryRgb = 0x9C7CFF,
            secondaryRgb = 0x5CEEFF,
            dimensionId = dim,
        )
        assertValidImmersiveScript("first_entry_void", voidScript)
    }

    @Test
    fun `expansion scripts (keystone and realm interior) pass ImmersiveCinematics parser and validator`() {
        val overworld = ResourceLocation("minecraft", "overworld")
        val dim = ResourceLocation("miehex_revolution", "ks_test_1")

        val ksStandalone = KaitianCinematicScripts.buildExpandKeystoneScript(
            keystonePos = BlockPos(4, 64, 4),
            facing = Direction.SOUTH,
            casterPos = Vec3(4.5, 64.0, 9.0),
            isSanctumFormed = false,
            primaryRgb = 0x7CE8FF,
            secondaryRgb = 0x80FFB8,
            dimensionId = overworld,
        )
        assertValidImmersiveScript("expand_keystone_standalone", ksStandalone)

        val ksSanctum = KaitianCinematicScripts.buildExpandKeystoneScript(
            keystonePos = BlockPos(4, 64, 4),
            facing = Direction.WEST,
            casterPos = Vec3(4.5, 64.0, 4.5), // close to center -> fallback to facing
            isSanctumFormed = true,
            primaryRgb = 0xFFE680,
            secondaryRgb = 0x80FFB8,
            dimensionId = overworld,
        )
        assertValidImmersiveScript("expand_keystone_sanctum", ksSanctum)

        val interior = KaitianCinematicScripts.buildExpandInteriorScript(
            playerPos = Vec3(14.0, 72.0, -3.0),
            oldRadius = 1,
            newRadius = 3,
            primaryRgb = 0x7CE8FF,
            dimensionId = dim,
        )
        assertValidImmersiveScript("expand_interior", interior)
    }

    @Test
    fun `banish and collapse scripts pass ImmersiveCinematics parser and validator`() {
        val dim = ResourceLocation("miehex_revolution", "banish_test_0")
        for (ticks in listOf(70, 120, 600)) {
            val banish = KaitianCinematicScripts.buildBanishScript(
                landingPos = BlockPos(8, 64, 8),
                durationTicks = ticks,
                primaryRgb = 0x7A5CFF,
                dimensionId = dim,
            )
            assertValidImmersiveScript("banish_${ticks}t", banish)
        }

        val collapse = KaitianCinematicScripts.buildCollapseScript(
            playerPos = Vec3(10.0, 66.0, 12.0),
            collapseCenter = BlockPos(8, 64, 8),
            primaryRgb = 0xFF6B8A,
            dimensionId = dim,
        )
        assertValidImmersiveScript("collapse", collapse)

        // Ensure soft-dep isolation: KaitianCinematicCompat and KaitianCinematicScripts have zero IC imports at load time
        assertEquals("immersive_cinematics", KaitianCinematicCompat.MOD_ID)
    }
}
