package addon.mcabots;

import net.minecraft.world.entity.Mob;

/** Мост для миксина. */
public final class Locks {
    public static boolean managed(Mob mob) {
        return !mob.level().isClientSide() && Inv.managed(mob);
    }

    public static boolean locked(Mob mob) {
        return !Inv.writing && managed(mob);
    }
}
