package cn.xm1221.MieHexRevolution.registry

import at.petrak.hexcasting.api.casting.iota.IotaType
import at.petrak.hexcasting.common.lib.HexRegistries
import at.petrak.hexcasting.common.lib.hex.HexIotaTypes
import cn.xm1221.MieHexRevolution.api.casting.iota.ImportsIota
import cn.xm1221.MieHexRevolution.api.casting.iota.NoiseMapIota
import cn.xm1221.MieHexRevolution.api.casting.iota.RealmBlueprintIota
import cn.xm1221.MieHexRevolution.api.casting.iota.RealmIota
import cn.xm1221.MieHexRevolution.api.casting.iota.RenderIota
import cn.xm1221.MieHexRevolution.api.casting.iota.VistaIota

object MieHexRevolutionIotas:Miehex_revolutionRegistrar<IotaType<*>>(
    HexRegistries.IOTA_TYPE,
    { HexIotaTypes.REGISTRY}
) {
    val IMPORTS = make("imports", ImportsIota.Type)
    val RENDER = make("render", RenderIota.Type)
    val VISTA = make("vista", VistaIota.Type)
    val REALM = make("realm", RealmIota.Type)
    val NOISE_MAP = make("noise_map", NoiseMapIota.Type)
    val REALM_BLUEPRINT = make("realm_blueprint", RealmBlueprintIota.Type)

    private fun make(name:String,type: IotaType<*>)=register(name){
        type
    }


}