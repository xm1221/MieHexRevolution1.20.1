package cn.xm1221.MieHexRevolution.registry

import at.petrak.hexcasting.api.casting.ActionRegistryEntry
import at.petrak.hexcasting.api.casting.castables.Action
import at.petrak.hexcasting.api.casting.math.HexDir
import at.petrak.hexcasting.api.casting.math.HexPattern
import at.petrak.hexcasting.common.lib.HexRegistries
import at.petrak.hexcasting.common.lib.hex.HexActions
import cn.xm1221.MieHexRevolution.casting.actions.ideawork.OpGenesisIsland
import cn.xm1221.MieHexRevolution.casting.actions.ideawork.OpGenesisNoise
import cn.xm1221.MieHexRevolution.casting.actions.ideawork.OpMaterializeVista
import cn.xm1221.MieHexRevolution.casting.actions.ideawork.OpNoiseAlgebra
import cn.xm1221.MieHexRevolution.casting.actions.ideawork.OpPreviewNoise
import cn.xm1221.MieHexRevolution.casting.actions.ideawork.OpRealmBanish
import cn.xm1221.MieHexRevolution.casting.actions.ideawork.OpRealmContract
import cn.xm1221.MieHexRevolution.casting.actions.ideawork.OpRealmCreate
import cn.xm1221.MieHexRevolution.casting.actions.ideawork.OpRealmCreateNoise
import cn.xm1221.MieHexRevolution.casting.actions.ideawork.OpRealmCurrent
import cn.xm1221.MieHexRevolution.casting.actions.ideawork.OpRealmDestroy
import cn.xm1221.MieHexRevolution.casting.actions.ideawork.OpRealmTeleport
import cn.xm1221.MieHexRevolution.casting.actions.imports.OpImportGet
import cn.xm1221.MieHexRevolution.casting.actions.imports.OpImportsBind
import cn.xm1221.MieHexRevolution.casting.actions.imports.OpImportsBindDirect
import cn.xm1221.MieHexRevolution.casting.actions.imports.OpImportsCreate
import cn.xm1221.MieHexRevolution.casting.actions.imports.OpImportsFromAkashic
import cn.xm1221.MieHexRevolution.casting.actions.imports.OpImportsFromList
import cn.xm1221.MieHexRevolution.casting.actions.imports.OpImportsMerge
import cn.xm1221.MieHexRevolution.casting.actions.imports.OpImportsToList
import cn.xm1221.MieHexRevolution.casting.actions.imports.OpRawPattern
import cn.xm1221.MieHexRevolution.casting.actions.spells.OpEntityInteract
import cn.xm1221.MieHexRevolution.casting.actions.spells.psy.OpEntityMoveStep
import cn.xm1221.MieHexRevolution.casting.actions.spells.psy.OpEntityMoveTo
import cn.xm1221.MieHexRevolution.casting.actions.spells.psy.OpEntityLastHurtGet
import cn.xm1221.MieHexRevolution.casting.actions.spells.psy.OpMobTargetGet
import cn.xm1221.MieHexRevolution.casting.actions.spells.psy.OpMobTargetSet
import cn.xm1221.MieHexRevolution.casting.actions.spells.OpUseBlock
import cn.xm1221.MieHexRevolution.casting.actions.spells.OpUseItemOn
import cn.xm1221.MieHexRevolution.casting.actions.spells.OpUseWithItemEntity
import cn.xm1221.MieHexRevolution.casting.actions.spells.OpWorldLoader
import cn.xm1221.MieHexRevolution.casting.actions.spells.circle.OpCircleLengthUsed
import cn.xm1221.MieHexRevolution.casting.actions.spells.idea.OpIdeaBlockSet
import cn.xm1221.MieHexRevolution.casting.actions.spells.idea.OpIdeaShardWrite
import cn.xm1221.MieHexRevolution.casting.actions.spells.item.OpItemDisguise
import cn.xm1221.MieHexRevolution.casting.actions.spells.sky.OpSkyTint
import cn.xm1221.MieHexRevolution.casting.actions.spells.sky.draws.OpCaptureVista
import cn.xm1221.MieHexRevolution.casting.actions.spells.sky.draws.OpEraseRender
import cn.xm1221.MieHexRevolution.casting.actions.spells.sky.draws.OpProjectVista
import cn.xm1221.MieHexRevolution.casting.actions.spells.sky.draws.OpRenderCurve
import cn.xm1221.MieHexRevolution.casting.actions.spells.sky.draws.OpRenderLine
import cn.xm1221.MieHexRevolution.casting.actions.spells.sky.draws.OpRenderParamCurve
import cn.xm1221.MieHexRevolution.casting.actions.spells.sky.draws.OpRenderParamSurface
import cn.xm1221.MieHexRevolution.casting.actions.spells.sky.draws.OpRenderParamSurfaceWindow
import cn.xm1221.MieHexRevolution.casting.actions.spells.sky.draws.OpRenderPlane
import cn.xm1221.MieHexRevolution.casting.actions.spells.sky.draws.OpRenderPlaneWindow
import cn.xm1221.MieHexRevolution.casting.actions.spells.sky.draws.OpRenderProbes
import cn.xm1221.MieHexRevolution.casting.actions.spells.sky.draws.OpRenderWindow
import cn.xm1221.MieHexRevolution.casting.actions.spells.monitor.OpMonitorGet
import cn.xm1221.MieHexRevolution.casting.actions.spells.monitor.OpMonitorSet
import cn.xm1221.MieHexRevolution.casting.actions.spells.psy.OpEntityRot
import cn.xm1221.MieHexRevolution.casting.actions.useful.OpPages
import cn.xm1221.MieHexRevolution.casting.actions.useful.envs.OpFaker
import cn.xm1221.MieHexRevolution.casting.actions.useful.hexextra.OpLLKLoop
import cn.xm1221.MieHexRevolution.casting.actions.useful.list.OpEvalInList
import cn.xm1221.MieHexRevolution.casting.actions.useful.list.OpIndexes

object Miehex_revolutionActions : Miehex_revolutionRegistrar<ActionRegistryEntry>(
    HexRegistries.ACTION,
    { HexActions.REGISTRY },
) {
    val PAGE = make("page", HexDir.WEST,"qqadad", OpPages())
    val LOAD = make("loader/time", HexDir.NORTH_EAST,"aawewewaqweedeewqawewe", OpWorldLoader.Load)
    val USE_BLOCK = make("use", HexDir.NORTH_EAST,"deewqqa", OpUseBlock())
    val USE_ITEM_ON = make("use_on",HexDir.NORTH_EAST,"aqqweed", OpUseItemOn())
    val USE_ON_WITH = make("use_on/with", HexDir.WEST,"daqqqeeeda", OpUseWithItemEntity())
    val CAMERA_SET = make("monitor/set", HexDir.NORTH_EAST,"wqqqqwqedwwde", OpMonitorSet())
    val CAMERA_GET = make("monitor/get",HexDir.NORTH_EAST,"qwawqwaqewdwewd", OpMonitorGet())
    val IDEA_SET = make("idea/set", HexDir.EAST,"wqaqqqqqeawqwqwqwqwqw", OpIdeaBlockSet())
    val EVAL_IN = make("eval_in", HexDir.SOUTH_EAST,"wdwewawqwqw", OpEvalInList())
    val INDEXES = make("indexes", HexDir.EAST,"qqqqqdeee", OpIndexes())

    val ENTITY_MOVE= make("entity/move",HexDir.EAST,"deeedawedeeee", OpEntityMoveTo())
    val ENTITY_MOVE_STEP = make("entity/step",HexDir.SOUTH_WEST,"qqqqaqwqaawdd", OpEntityMoveStep())
    val ENTITY_LAST_HURT = make("entity/lasthurt",HexDir.EAST,"wadwdqdwd", OpEntityLastHurtGet())
    val MOB_TARGET_GET = make("entity/target/get",HexDir.EAST,"qqqaqww", OpMobTargetGet())
    val MOB_TARGET_SET = make("entity/target/set",HexDir.EAST,"addqaqwawqeawa", OpMobTargetSet())
    val ENTITY_ROT = make("entity/rot",HexDir.SOUTH_EAST,"qqqqaqwdwd", OpEntityRot())
    val ENTITY_IN = make("interact", HexDir.SOUTH_WEST,"dwqqwqwqwaweaqqqqedwqqwqwqwaqeeedqaedwqqwqwqwaweaqqqq",
        OpEntityInteract())

    val IDEA_WRITE = make("idea_shard/write", HexDir.EAST,"waqqqq", OpIdeaShardWrite())

    val CIRCLE_USED = make("circle/used",HexDir.SOUTH_EAST,"qdeqqaqqedq", OpCircleLengthUsed())

    val CHANGE_ENV = make("changeenv",HexDir.EAST,"edwaq", OpFaker())

    val IMPORTS_CREATE = make("imports/create", HexDir.WEST, "qqaedwaqdee", OpImportsCreate())
    val IMPORTS_BIND = make("imports/bind", HexDir.NORTH_EAST, "aqdeeqqaed", OpImportsBind())
    val IMPORTS_BIND_DIRECT = make("imports/bind_direct", HexDir.SOUTH_EAST, "aqdeeqawqqeqqwqqeq", OpImportsBindDirect())
    val RAW_PATTERN = make("raw/pattern", HexDir.WEST, "wqqqwaqe", OpRawPattern())
    val IMPORTS_GET = make("imports/get",HexDir.NORTH_EAST,"daddwaqq", OpImportGet())
    val IMPORTS_MERGE = make("imports/merge", HexDir.NORTH_WEST, "aqawwaawwaqa", OpImportsMerge()) 
    val IMPORTS_FROM_A = make("imports/from_a",HexDir.EAST,"eeeweeeeedewqaq", OpImportsFromAkashic())
    val IMPORTS_TO_LIST = make("imports/to_list", HexDir.WEST, "qqqqwde", OpImportsToList())
    val IMPORTS_FROM_LIST = make("imports/from_list", HexDir.EAST, "eeeewaq", OpImportsFromList())

    val LLKLOOP = make("llk_loop",HexDir.NORTH_WEST,"qaweedwaqqwde", OpLLKLoop())

    val SKY_TINT = make("sky/tint", HexDir.EAST, "edqqwedeeaww", OpSkyTint.Cast)
    val SKY_TINT_AT = make("sky/tint_at", HexDir.EAST, "eweqaqeawe", OpSkyTint.CastAt)
    val SKY_TINT_CLEAR = make("sky/tint/clear", HexDir.WEST, "qwddwqedweqeeweeqewd", OpSkyTint.Clear)

    val ITEM_DISGUISE = make("item/disguise", HexDir.NORTH_WEST, "wwqawqw", OpItemDisguise.Target)
    val ITEM_DISGUISE_SELF = make("item/disguise/self", HexDir.NORTH_EAST, "wewdeww", OpItemDisguise.Self)
    val ITEM_DISGUISE_CLEAR = make("item/disguise/clear", HexDir.WEST, "qaawae", OpItemDisguise.Clear)

    val RENDER_LINE = make("render_line", HexDir.EAST, "wedwewde", OpRenderLine())
    val RENDER_CURVE = make("render_curve", HexDir.EAST, "wedwewdew", OpRenderCurve())
    val RENDER_PLANE = make("render_plane", HexDir.EAST, "wedwewdee", OpRenderPlane())
    val RENDER_PARAM_CURVE = make("render_param_curve", HexDir.EAST, "wedwewdeeq", OpRenderParamCurve())
    val RENDER_PARAM_SURFACE = make("render_param_surface", HexDir.EAST, "wedwewdeee", OpRenderParamSurface())
    val CAPTURE_VISTA = make("capture_vista", HexDir.EAST, "wedwewqaa", OpCaptureVista())
    val PROJECT_VISTA = make("project_vista", HexDir.EAST, "wedwewqaaw", OpProjectVista())
    val RENDER_WINDOW = make("render_window", HexDir.EAST, "wedwewqae", OpRenderWindow())
    val RENDER_PLANE_WINDOW = make("render_plane_window", HexDir.EAST, "wedwewqaee", OpRenderPlaneWindow())
    val RENDER_PARAM_SURFACE_WINDOW = make("render_param_surface_window", HexDir.EAST, "wedwewqaed", OpRenderParamSurfaceWindow())
    val RENDER_POS = make("render_pos", HexDir.EAST, "wedwewqa", OpRenderProbes.Pos)
    val RENDER_TTL = make("render_ttl", HexDir.EAST, "wedwewqaw", OpRenderProbes.Ttl)
    val RENDER_NEARBY = make("render_nearby", HexDir.EAST, "wedwewqad", OpRenderProbes.Nearby)
    val RENDER_MINE = make("render_mine", HexDir.EAST, "wedwewqaq", OpRenderProbes.Mine)
    val ERASE_RENDER = make("erase_render", HexDir.EAST, "wedwewda", OpEraseRender.Single)
    val ERASE_ALL_RENDER = make("erase_all_render", HexDir.EAST, "wedwewdaa", OpEraseRender.All)

    // IdeaWork Realms & Genesis
    val REALM_CREATE = make("realm/create", HexDir.NORTH_EAST, "qeqewwqw", OpRealmCreate())
    val REALM_CREATE_NOISE = make("realm/create_noise", HexDir.NORTH_EAST, "qeqewwqe", OpRealmCreateNoise())
    val REALM_TELEPORT = make("realm/teleport", HexDir.NORTH_EAST, "qeqeww", OpRealmTeleport())
    val REALM_BANISH = make("realm/banish", HexDir.NORTH_EAST, "qeqewew", OpRealmBanish())
    val REALM_DESTROY = make("realm/destroy", HexDir.NORTH_EAST, "qeqewq", OpRealmDestroy())
    val REALM_CONTRACT = make("realm/contract", HexDir.NORTH_EAST, "qeqewe", OpRealmContract())
    val REALM_CURRENT = make("realm/current", HexDir.NORTH_EAST, "qeqewwe", OpRealmCurrent())
    val REALM_GENESIS_ISLAND = make("realm/genesis_island", HexDir.NORTH_EAST, "qeqewqw", OpGenesisIsland())
    val REALM_MATERIALIZE_VISTA = make("realm/materialize_vista", HexDir.NORTH_EAST, "qeqewqe", OpMaterializeVista())
    val REALM_GENESIS_NOISE = make("realm/genesis_noise", HexDir.NORTH_EAST, "qeqeweq", OpGenesisNoise())
    val REALM_PREVIEW_NOISE = make("realm/preview_noise", HexDir.NORTH_EAST, "qeqewee", OpPreviewNoise())

    // Noise Field Algebra
    val NOISE_CONST = make("noise/const", HexDir.SOUTH_EAST, "eqeqw", OpNoiseAlgebra.Const)
    val NOISE_Y_GRAD = make("noise/y_grad", HexDir.SOUTH_EAST, "eqeqww", OpNoiseAlgebra.YGrad)
    val NOISE_SIMPLEX2D = make("noise/simplex2d", HexDir.SOUTH_EAST, "eqeqwq", OpNoiseAlgebra.Simplex2D)
    val NOISE_SIMPLEX3D = make("noise/simplex3d", HexDir.SOUTH_EAST, "eqeqwe", OpNoiseAlgebra.Simplex3D)
    val NOISE_SPHERE = make("noise/sphere", HexDir.SOUTH_EAST, "eqeqwww", OpNoiseAlgebra.Sphere)
    val NOISE_TORUS = make("noise/torus", HexDir.SOUTH_EAST, "eqeqwwq", OpNoiseAlgebra.Torus)
    val NOISE_ADD = make("noise/add", HexDir.SOUTH_EAST, "eqeqwwe", OpNoiseAlgebra.Add)
    val NOISE_MUL = make("noise/mul", HexDir.SOUTH_EAST, "eqeqwqw", OpNoiseAlgebra.Mul)
    val NOISE_SCALE = make("noise/scale", HexDir.SOUTH_EAST, "eqeqwqe", OpNoiseAlgebra.Scale)
    val NOISE_BIAS = make("noise/bias", HexDir.SOUTH_EAST, "eqeqwew", OpNoiseAlgebra.Bias)
    val NOISE_MIN = make("noise/min", HexDir.SOUTH_EAST, "eqeqweq", OpNoiseAlgebra.Min)
    val NOISE_MAX = make("noise/max", HexDir.SOUTH_EAST, "eqeqwee", OpNoiseAlgebra.Max)
    val NOISE_CLAMP = make("noise/clamp", HexDir.SOUTH_EAST, "eqeqwwqw", OpNoiseAlgebra.Clamp)
    val NOISE_WARP = make("noise/warp", HexDir.SOUTH_EAST, "eqeqwwew", OpNoiseAlgebra.Warp)

    private fun make(name: String, startDir: HexDir, signature: String, action: Action) =
        make(name, startDir, signature) { action }

    private fun make(name: String, startDir: HexDir, signature: String, getAction: () -> Action) = register(name) {
        ActionRegistryEntry(HexPattern.fromAngles(signature, startDir), getAction())
    }
}
