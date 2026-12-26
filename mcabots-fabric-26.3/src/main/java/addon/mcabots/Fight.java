package addon.mcabots;

import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.phys.Vec3;

import java.util.Collections;
import java.util.List;

final class Fight {
    enum Style { SWORD, MACE, SPEAR_MACE, ELYTRA_MACE }

    final LivingEntity target;
    private int cooldown, special = 20, hop = 15, airTicks, pearl, potion = 40, ball, lunge, dash;
    private boolean air, climbing, wearsElytra;
    private double vy, peak;

    Fight(LivingEntity target) { this.target = target; }

    void stop(LivingEntity self) {
        if (self instanceof Mob mob) mob.setNoGravity(false);
        if (wearsElytra) {
            gliding(self, false);
            swapElytra(self, false);
        }
    }

    void tick(LivingEntity self, Style style) {
        if (cooldown > 0) cooldown--;
        if (special > 0) special--;
        if (hop > 0) hop--;
        if (pearl > 0) pearl--;
        if (potion > 0) potion--;
        if (ball > 0) ball--;
        if (lunge > 0) lunge--;

        self.lookAt(EntityAnchorArgument.Anchor.EYES, target.getEyePosition());
        Vec3 diff = target.position().subtract(self.position());
        Vec3 flat = new Vec3(diff.x, 0, diff.z);
        double dist = flat.length();

        if (air) {
            fly(self, flat, dist);
            return;
        }

        if (self instanceof Mob guard) shield(guard, dist);

        // предметы: жемчуг, зелья, снежки и яйца
        if (pearl == 0 && dist > 10 && use(self, "ender_pearl", target.position(), true)) {
            pearl = 100;
            if (self.onGround() && use(self, "wind_charge", self.position(), true)) special = 0;
        }
        else if (potion == 0 && throwPotion(self, dist)) potion = 80;
        else if (ball == 0 && dist > 5 && dist < 16) {
            if (use(self, "snowball", target.getEyePosition(), true)
                    || use(self, "egg", target.getEyePosition(), true)) ball = 30;
        }

        // атака булавой
        if (style != Style.SWORD && special == 0 && self.onGround()
                && dist < (style == Style.ELYTRA_MACE ? 24 : 6) && equip(self, "mace")) {
            takeOff(self, style);
            return;
        }

        boolean spear = style == Style.SPEAR_MACE && equip(self, "spear");
        if (!spear && !equip(self, "sword")) equip(self, "axe");
        double reach = spear ? 4.2 : 3.0;

        // рывок копьём
        if (spear && lunge == 0 && dist > 5 && dist < 12 && self.onGround()) {
            dash = 8;
            lunge = 60;
        }
        if (dash > 0) {
            dash--;
            move(self, new Vec3(flat.normalize().x * 0.9, 0, flat.normalize().z * 0.9));
            if (self.distanceTo(target) <= reach) {
                hit(self, 0);
                dash = 0;
                cooldown = 12;
            }
            return;
        }

        boolean jump = hop == 0 && dist < 5 && self.onGround();
        if (jump) hop = 20 + self.getRandom().nextInt(15);

        if (self instanceof ServerPlayer) {
            Vec3 step = dist > reach - 0.7 ? flat.normalize().scale(0.26) : Vec3.ZERO;
            if (self.onGround()) vy = jump || (self.horizontalCollision && step != Vec3.ZERO) ? 0.42 : -0.08;
            else vy = Math.max(vy - 0.08, -1.0);
            self.setSprinting(step != Vec3.ZERO);
            move(self, new Vec3(step.x, vy, step.z));
        } else if (self instanceof Mob mob) {
            mob.getNavigation().moveTo(target, 0.8);
            if (jump) mob.getJumpControl().jump();
        }

        if (cooldown == 0 && self.distanceTo(target) <= reach && self.hasLineOfSight(target)) {
            hit(self, 0);
            cooldown = 12;
        }
    }

    private void takeOff(LivingEntity self, Style style) {
        air = true;
        airTicks = 0;
        climbing = style == Style.ELYTRA_MACE && swapElytra(self, true);
        if (climbing) {
            if (self instanceof Mob) self.getItemBySlot(EquipmentSlot.CHEST).hurtAndBreak(1, self, EquipmentSlot.CHEST);
            gliding(self, true);
            use(self, "firework_rocket", self.position().add(0, 10, 0), false);
            vy = 0.7;
        } else {
            vy = use(self, "wind_charge", self.position(), true) ? 1.15 : 0.9;
        }
        equip(self, "mace");
        peak = self.getY();
        if (self instanceof Mob mob) {
            mob.getNavigation().stop();
            mob.setNoGravity(true);
        }
        move(self, new Vec3(0, vy, 0));
    }

    private void fly(LivingEntity self, Vec3 flat, double dist) {
        airTicks++;
        double speed = 0.35;
        if (climbing) {
            vy = 0.7;
            speed = 0.6;
            if (self.getY() > target.getY() + 12 || airTicks > 30 || self.verticalCollision) climbing = false;
        } else {
            vy = Math.max(vy - 0.1, -1.4);
        }
        Vec3 step = dist > 0.4 ? flat.normalize().scale(Math.min(speed, dist)) : Vec3.ZERO;
        move(self, new Vec3(step.x, vy, step.z));
        peak = Math.max(peak, self.getY());

        if (vy < 0 && self.distanceTo(target) <= 3.5) {
            gliding(self, false);
            stunSlam(self);
            equip(self, "mace");
            double fall = peak - self.getY();
            boolean burst = fall > 1.5 && level(self.getMainHandItem(), "wind_burst") > 0 && airTicks < 90;
            hit(self, fall);
            if (burst && target.isAlive()) {
                vy = 1.0;
                peak = self.getY();
            } else {
                land(self);
            }
        } else if ((self.onGround() && airTicks > 3) || airTicks > 120) {
            land(self);
        }
    }

    private void land(LivingEntity self) {
        air = false;
        special = 70;
        vy = 0;
        self.fallDistance = 0;
        stop(self);
    }

    private static void move(LivingEntity self, Vec3 delta) {
        self.fallDistance = 0;
        self.setDeltaMovement(Vec3.ZERO);
        self.move(MoverType.SELF, delta);
        self.fallDistance = 0;
    }

    private void hit(LivingEntity self, double fall) {
        if (self instanceof ServerPlayer bot) {
            bot.fallDistance = fall;
            bot.attack(target);
            bot.fallDistance = 0;
        } else if (self instanceof Mob mob && mob.level() instanceof ServerLevel level) {
            double[] damage = {2.0};
            mob.getMainHandItem().forEachModifier(EquipmentSlot.MAINHAND, (attribute, modifier) -> {
                if (attribute.equals(Attributes.ATTACK_DAMAGE)) damage[0] += modifier.amount();
            });
            ItemStack weapon = mob.getMainHandItem();
            int sharpness = level(weapon, "sharpness");
            if (sharpness > 0) damage[0] += 0.5 * sharpness + 0.5;
            if (fall > 1.5) damage[0] += Math.min(fall, 20) * (2 + 0.5 * level(weapon, "density"));
            else if (!mob.onGround() && mob.getDeltaMovement().y < 0) damage[0] *= 1.5;
            if (level(weapon, "fire_aspect") > 0) target.igniteForSeconds(4 * level(weapon, "fire_aspect"));
            mob.stopUsingItem();
            target.hurtServer(level, level.damageSources().mobAttack(mob), (float) damage[0]);
            weapon.hurtAndBreak(1, mob, EquipmentSlot.MAINHAND);
        }
    }

    /** Топором сбивает щит, следом идёт удар булавой. */
    private void stunSlam(LivingEntity self) {
        if (!target.isBlocking() || !equip(self, "axe")) return;
        ItemStack shield = target.getUseItem();
        hit(self, 0);
        if (target instanceof ServerPlayer player) player.getCooldowns().addCooldown(shield, 100);
        target.stopUsingItem();
    }

    /** Щит между ударами; тотем, когда мало здоровья. */
    private void shield(Mob mob, double dist) {
        List<ItemStack> items = Inv.get(mob);
        if (items == null) return;
        String wanted = mob.getHealth() <= 8 ? "totem_of_undying" : "shield";
        if (!is(items.get(40), wanted)) {
            for (int i = 0; i < 36; i++) {
                if (!is(items.get(i), wanted)) continue;
                Collections.swap(items, i, 40);
                Inv.set(mob, items);
                Inv.put(mob, EquipmentSlot.OFFHAND, items.get(40));
                break;
            }
        }
        if (is(mob.getOffhandItem(), "shield") && dist < 4.5 && cooldown > 2) {
            if (!mob.isUsingItem()) mob.startUsingItem(InteractionHand.OFF_HAND);
        } else if (mob.isUsingItem()) {
            mob.stopUsingItem();
        }
    }

    static int level(ItemStack stack, String enchantment) {
        for (var entry : stack.getEnchantments().entrySet()) {
            if (entry.getKey().getRegisteredName().equals("minecraft:" + enchantment)) return entry.getIntValue();
        }
        return 0;
    }

    private boolean throwPotion(LivingEntity self, double dist) {
        if (!equip(self, "splash_potion")) return false;
        PotionContents contents = self.getMainHandItem().get(DataComponents.POTION_CONTENTS);
        String name = contents == null || contents.potion().isEmpty() ? "" : contents.potion().get().getRegisteredName();
        boolean good = name.contains("healing") || name.contains("regeneration")
                || name.contains("strength") || name.contains("swiftness");
        if (good) {
            boolean heal = name.contains("healing") || name.contains("regeneration");
            if (heal && self.getHealth() > 10) return false;
            return use(self, "splash_potion", self.position(), true);
        }
        return dist < 9 && use(self, "splash_potion", target.position(), true);
    }

    /** Бросает предмет в точку aim. Боты используют его как игрок, жители запускают снаряд. */
    private boolean use(LivingEntity self, String item, Vec3 aim, boolean count) {
        if (!equip(self, item)) return false;
        double d = self.position().distanceTo(aim);
        self.lookAt(EntityAnchorArgument.Anchor.EYES, aim.add(0, 0.007 * d * d, 0));
        ItemStack stack = self.getMainHandItem();
        if (self instanceof ServerPlayer bot) {
            stack.use(bot.level(), bot, InteractionHand.MAIN_HAND);
        } else if (self.level() instanceof ServerLevel level) {
            if (!item.equals("firework_rocket") && !(item.equals("wind_charge") && aim.equals(self.position()))) {
                Entity thrown = BuiltInRegistries.ENTITY_TYPE
                        .getValue(Identifier.fromNamespaceAndPath("minecraft", item))
                        .create(level, EntitySpawnReason.TRIGGERED);
                if (!(thrown instanceof Projectile projectile)) return false;
                try {
                    projectile.getClass().getMethod("setItem", ItemStack.class).invoke(projectile, stack.copyWithCount(1));
                } catch (ReflectiveOperationException ignored) {
                }
                projectile.setOwner(self);
                projectile.setPos(self.getX(), self.getEyeY() - 0.1, self.getZ());
                Vec3 look = self.getLookAngle();
                projectile.shoot(look.x, look.y, look.z, item.endsWith("potion") ? 0.8F : 1.5F, 1.0F);
                level.addFreshEntity(projectile);
            }
            stack.shrink(1);
        }
        if (count) Chat.thrown(self, item);
        return true;
    }

    private static void gliding(LivingEntity self, boolean on) {
        try {
            var method = Entity.class.getDeclaredMethod("setSharedFlag", int.class, boolean.class);
            method.setAccessible(true);
            method.invoke(self, 7, on);
        } catch (ReflectiveOperationException ignored) {
        }
    }

    /** Надевает элитры вместо нагрудника (или возвращает нагрудник). */
    private boolean swapElytra(LivingEntity self, boolean on) {
        if (on == wearsElytra) return true;
        String wanted = on ? "elytra" : "chestplate";
        if (self instanceof ServerPlayer bot) {
            var inv = bot.getInventory();
            for (int i = 0; i < 36; i++) {
                if (!is(inv.getItem(i), wanted)) continue;
                ItemStack old = bot.getItemBySlot(EquipmentSlot.CHEST);
                bot.setItemSlot(EquipmentSlot.CHEST, inv.getItem(i));
                inv.setItem(i, old);
                wearsElytra = on;
                return true;
            }
        } else if (self instanceof Mob mob) {
            List<ItemStack> items = Inv.get(mob);
            for (int i = 0; items != null && i < 36; i++) {
                if (!is(items.get(i), wanted)) continue;
                Collections.swap(items, 37, i);
                Inv.set(mob, items);
                Inv.put(mob, EquipmentSlot.CHEST, items.get(37));
                wearsElytra = on;
                return true;
            }
        }
        if (!on) wearsElytra = false;
        return on && is(self.getItemBySlot(EquipmentSlot.CHEST), "elytra");
    }

    static boolean is(ItemStack stack, String kind) {
        if (stack.isEmpty()) return false;
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        boolean family = kind.equals("sword") || kind.equals("axe") || kind.equals("spear") || kind.equals("chestplate");
        return id.equals(kind) || (family && id.endsWith("_" + kind));
    }

    /** Берёт нужный предмет в руку. */
    static boolean equip(LivingEntity self, String kind) {
        if (is(self.getMainHandItem(), kind)) return true;
        if (self instanceof ServerPlayer bot) {
            var inv = bot.getInventory();
            int hand = inv.getSelectedSlot();
            for (int i = 0; i < 36; i++) {
                if (!is(inv.getItem(i), kind)) continue;
                ItemStack old = inv.getItem(hand);
                inv.setItem(hand, inv.getItem(i));
                inv.setItem(i, old);
                return true;
            }
        } else if (self instanceof Mob mob) {
            List<ItemStack> items = Inv.get(mob);
            for (int i = 0; items != null && i < 36; i++) {
                if (!is(items.get(i), kind)) continue;
                int slot = i;
                if (i > 8) {
                    // из рюкзака в хотбар: в пустой слот, иначе в соседний
                    slot = (Inv.selected(mob) + 1) % 9;
                    for (int h = 0; h < 9; h++) if (items.get(h).isEmpty()) { slot = h; break; }
                    Collections.swap(items, slot, i);
                    Inv.set(mob, items);
                }
                Inv.select(mob, slot);
                Inv.put(mob, EquipmentSlot.MAINHAND, items.get(slot));
                return true;
            }
        }
        return false;
    }
}
