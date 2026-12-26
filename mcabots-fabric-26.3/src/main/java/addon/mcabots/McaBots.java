package addon.mcabots;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.*;

public class McaBots implements ModInitializer {
    /** Кто выбран первым ударом стержнем (ключ - UUID игрока). */
    private final Map<UUID, Entity> selected = new HashMap<>();
    /** Атакующий -> цель. */
    private final Map<Entity, Fight> fights = new HashMap<>();

    private static class Fight {
        final LivingEntity target;
        int cooldown;
        double fall;
        Fight(LivingEntity target) { this.target = target; }
    }

    private static boolean isMca(Entity e) {
        String id = BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString();
        return id.equals("mca:male_villager") || id.equals("mca:female_villager");
    }

    @Override
    public void onInitialize() {
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (!(player instanceof ServerPlayer sp) || !sp.getItemInHand(hand).is(Items.BLAZE_ROD))
                return InteractionResult.PASS;
            if (!isMca(entity) && !(entity instanceof ServerPlayer))
                return InteractionResult.PASS;

            Entity first = selected.get(sp.getUUID());
            // пара должна быть: бот + житель (в любом порядке)
            if (first == null || !first.isAlive() || first.level() != entity.level()
                    || isMca(first) == isMca(entity)) {
                selected.put(sp.getUUID(), entity);
                sp.sendSystemMessage(Component.literal("Атакующий: " + entity.getName().getString()
                        + ". Теперь ударь цель."));
            } else {
                selected.remove(sp.getUUID());
                fights.put(first, new Fight((LivingEntity) entity));
                sp.sendSystemMessage(Component.literal(first.getName().getString()
                        + " атакует " + entity.getName().getString()));
            }
            return InteractionResult.SUCCESS; // стержень не наносит урон
        });

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            var it = fights.entrySet().iterator();
            while (it.hasNext()) {
                var entry = it.next();
                Entity attacker = entry.getKey();
                Fight f = entry.getValue();
                if (!attacker.isAlive() || !f.target.isAlive() || attacker.level() != f.target.level()
                        || attacker.distanceTo(f.target) > 64) {
                    it.remove();
                    continue;
                }
                if (f.cooldown > 0) f.cooldown--;
                if (attacker instanceof ServerPlayer bot) tickBot(bot, f);
                else if (attacker instanceof Mob mob) tickVillager(mob, f);
            }
        });

        CommandRegistrationCallback.EVENT.register((dispatcher, registry, env) -> {
            dispatcher.register(Commands.literal("mcakit")
                    .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                    .then(Commands.argument("villagers", EntityArgument.entities())
                            .then(Commands.argument("bot", EntityArgument.player())
                                    .executes(this::giveKit))));
            dispatcher.register(Commands.literal("mcastop")
                    .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                    .executes(ctx -> {
                        fights.clear();
                        selected.clear();
                        ctx.getSource().sendSuccess(() -> Component.literal("Все бои остановлены"), false);
                        return 1;
                    }));
        });
    }

    private void tickBot(ServerPlayer bot, Fight f) {
        bot.lookAt(EntityAnchorArgument.Anchor.EYES, f.target.getEyePosition());
        Vec3 diff = f.target.position().subtract(bot.position());
        Vec3 flat = new Vec3(diff.x, 0, diff.z);
        Vec3 step = flat.length() > 2.5 ? flat.normalize().scale(0.26) : Vec3.ZERO;

        if (bot.onGround()) f.fall = (bot.horizontalCollision && step != Vec3.ZERO) ? 0.42 : -0.08;
        else f.fall = Math.max(f.fall - 0.08, -1.0);
        bot.setSprinting(step != Vec3.ZERO);
        bot.move(MoverType.SELF, new Vec3(step.x, f.fall, step.z));

        if (f.cooldown == 0 && bot.distanceTo(f.target) <= 3.2 && bot.hasLineOfSight(f.target)) {
            bot.attack(f.target);
            bot.swing(InteractionHand.MAIN_HAND);
            f.cooldown = 12;
        }
    }

    private void tickVillager(Mob mob, Fight f) {
        mob.getLookControl().setLookAt(f.target, 30, 30);
        mob.getNavigation().moveTo(f.target, 0.8);

        if (f.cooldown == 0 && mob.distanceTo(f.target) <= 2.5 && mob.hasLineOfSight(f.target)
                && mob.level() instanceof ServerLevel level) {
            double[] damage = {2.0};
            mob.getMainHandItem().forEachModifier(EquipmentSlot.MAINHAND, (attribute, modifier) -> {
                if (attribute.equals(Attributes.ATTACK_DAMAGE)) damage[0] += modifier.amount();
            });
            mob.swing(InteractionHand.MAIN_HAND);
            f.target.hurtServer(level, level.damageSources().mobAttack(mob), (float) damage[0]);
            f.cooldown = 20;
        }
    }

    private int giveKit(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer bot = EntityArgument.getPlayer(ctx, "bot");
        int count = 0;
        for (Entity e : EntityArgument.getEntities(ctx, "villagers")) {
            if (!isMca(e) || !(e instanceof Mob mob)) continue;
            for (EquipmentSlot slot : List.of(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
                    EquipmentSlot.FEET, EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND)) {
                mob.setItemSlot(slot, bot.getItemBySlot(slot).copy());
            }
            count++;
        }
        int total = count;
        ctx.getSource().sendSuccess(() -> Component.literal("Кит выдан жителям: " + total), true);
        return count;
    }
}
