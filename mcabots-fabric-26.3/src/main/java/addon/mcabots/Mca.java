package addon.mcabots;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;

import java.util.*;
import java.util.stream.Stream;

/** Доступ к данным MCA Reborn по именам методов, плюс глаза и поводок детей. */
final class Mca {
    private static final Set<Mob> VILLAGERS = new HashSet<>();
    private static int ticks;

    static void init() {
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (entity instanceof Mob mob && McaBots.isMca(mob)) {
                VILLAGERS.add(mob);
                mob.setCustomNameVisible(false);
                Chat.watch(mob);
            }
        });
    }

    static Object call(Object o, String name) {
        try {
            return o == null ? null : o.getClass().getMethod(name).invoke(o);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    private static void set(Object o, String name, Class<?> type, Object value) {
        try {
            o.getClass().getMethod(name, type).invoke(o, value);
        } catch (ReflectiveOperationException ignored) {
        }
    }

    static String age(Entity e) {
        return String.valueOf(call(e, "getAgeState"));
    }

    static String profession(Entity e) {
        Object id = call(e, "getProfessionId");
        String s = String.valueOf(id);
        return s.substring(s.indexOf(':') + 1);
    }

    private static Object family(Entity e) {
        return call(call(e, "getRelationships"), "getFamilyEntry");
    }

    private static List<Object> list(Object entry, String method) {
        return call(entry, method) instanceof Stream<?> s ? new ArrayList<>(s.toList()) : List.of();
    }

    /** Кем victim приходится witness: partner, child, relative или null. */
    static String relation(Entity witness, Entity victim) {
        Object entry = family(witness);
        UUID id = victim.getUUID();
        if (call(entry, "activePartner") instanceof Optional<?> p && p.isPresent() && p.get().equals(id))
            return "partner";
        if (list(entry, "streamChildren").contains(id)) return "child";
        if (list(entry, "streamParents").contains(id)) return "relative";
        if (call(entry, "siblings") instanceof Set<?> s && s.contains(id)) return "relative";
        return null;
    }

    static void tick(MinecraftServer server, Set<LivingEntity> fighting) {
        if (++ticks % 20 != 0) return;
        var board = server.getScoreboard();
        for (var team : new ArrayList<>(board.getPlayerTeams())) {
            if (team.getName().startsWith("mw") && team.getName().length() == 15) board.removePlayerTeam(team);
        }
        VILLAGERS.removeIf(mob -> mob.isRemoved() || !mob.isAlive());
        for (Mob mob : VILLAGERS) {
            eyes(mob);
            String age = age(mob);
            if ((age.equals("TODDLER") || age.equals("CHILD")) && !fighting.contains(mob)) leash(mob);
        }
    }

    /** Все жители получают глаза "Глаза: 3" обычной высоты. Цвет не трогаем. */
    private static void eyes(Mob mob) {
        String gender = String.valueOf(call(call(mob, "getGenetics"), "getGender"));
        Identifier eye = Identifier.fromNamespaceAndPath("mca",
                "skins/face/normal/" + (gender.equals("FEMALE") ? "female" : "male") + "/0.png");
        set(mob, "setEyeTexture", Identifier.class, eye);
        set(mob, "setEyeHeightOffset", int.class, 0);
    }

    private static void leash(Mob child) {
        if (!(child.level() instanceof ServerLevel level)) return;
        Entity nearest = null;
        for (Object id : list(family(child), "streamParents")) {
            Entity parent = id instanceof UUID uuid ? level.getEntity(uuid) : null;
            if (parent != null && (nearest == null || child.distanceTo(parent) < child.distanceTo(nearest)))
                nearest = parent;
        }
        if (nearest == null) return;
        double distance = child.distanceTo(nearest);
        if (distance > 24) child.teleportTo(nearest.getX(), nearest.getY(), nearest.getZ());
        else if (distance > 12) child.getNavigation().moveTo(nearest, 0.8);
    }
}
