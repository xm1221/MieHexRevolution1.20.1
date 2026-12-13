package cn.xm1221.MieHexRevolution.util;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class HexMonitorRecords {
    public static final Map<ServerPlayer, Entity> CAMERAS = new ConcurrentHashMap<>();
    public static final Map<Entity, ServerPlayer> CASTERS = new ConcurrentHashMap<>();

    public static void set(ServerPlayer caster, Entity monitor) {
        if (caster == null || monitor == null) return;
        Entity prev = CAMERAS.put(caster, monitor);
        if (prev != null && prev != monitor) {
            CASTERS.remove(prev, caster);
        }
        CASTERS.put(monitor, caster);
    }

    public static void clearPlayer(ServerPlayer player) {
        if (player == null) return;
        Entity prev = CAMERAS.remove(player);
        if (prev != null) {
            CASTERS.remove(prev, player);
        }
        CASTERS.remove(player);
        CAMERAS.entrySet().removeIf(entry -> entry.getValue() == player);
    }

    public static void clearAll() {
        CAMERAS.clear();
        CASTERS.clear();
    }
}
