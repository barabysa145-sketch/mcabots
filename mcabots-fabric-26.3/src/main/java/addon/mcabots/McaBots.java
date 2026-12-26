package addon.mcabots;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.*;

public class McaBots implements ModInitializer {
    private final Map<UUID, Entity> selected = new HashMap<>();
    private final Map<LivingEntity, Fight> fights = new HashMap<>();
    private final Map<UUID, Fight.Style> styles = new HashMap<>();

    static boolean isMca(Entity e) {
        String id = BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString();
        return id.equals("mca:male_villager") || id.equals("mca:female_villager");
    }

    @Override
    public void onInitialize() {
        Inv.init();
        Chat.init();

        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (!(player instanceof ServerPlayer sp) || !sp.getItemInHand(hand).is(Items.BLAZE_ROD))
                return InteractionResult.PASS;
            if (!(entity instanceof LivingEntity living) || (!isMca(entity) && !(entity instanceof ServerPlayer)))
                return InteractionResult.PASS;

            Chat.watch(living);
            Entity first = selected.get(sp.getUUID());
            if (!(first instanceof LivingEntity attacker) || !first.isAlive() || first.level() != entity.level()
                    || isMca(first) == isMca(entity)) {
                selected.put(sp.getUUID(), entity);
                sp.sendSystemMessage(Component.literal("Атакующий: " + entity.getName().getString() + ". Теперь ударь цель."));
            } else {
                selected.remove(sp.getUUID());
                fights.put(attacker, new Fight(living));
                fights.put(living, new Fight(attacker));
                sp.sendSystemMessage(Component.literal(first.getName().getString() + " атакует " + entity.getName().getString()));
            }
            return InteractionResult.SUCCESS;
        });

        Chat.hits();
        Mca.init();

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            Brain.tick(server, fights);
            Inv.tick();
            var it = fights.entrySet().iterator();
            while (it.hasNext()) {
                var entry = it.next();
                LivingEntity attacker = entry.getKey();
                Fight f = entry.getValue();
                if (!attacker.isAlive() || !f.target.isAlive() || attacker.level() != f.target.level()
                        || attacker.distanceTo(f.target) > 64) {
                    f.stop(attacker);
                    it.remove();
                    continue;
                }
                Fight.Style style = styles.get(attacker.getUUID());
                f.tick(attacker, style != null ? style : Brain.best(attacker));
            }
            Mca.tick(server, fights.keySet());
            Chat.tick(server);
        });

        CommandRegistrationCallback.EVENT.register((dispatcher, registry, env) -> {
            var admin = Commands.<CommandSourceStack>hasPermission(Commands.LEVEL_GAMEMASTERS);

            dispatcher.register(Commands.literal("mcakit").requires(admin)
                    .then(Commands.argument("villagers", EntityArgument.entities())
                            .then(Commands.argument("bot", EntityArgument.player()).executes(ctx -> {
                                ServerPlayer bot = EntityArgument.getPlayer(ctx, "bot");
                                int count = 0;
                                for (Entity e : EntityArgument.getEntities(ctx, "villagers")) {
                                    if (!isMca(e) || !(e instanceof Mob mob)) continue;
                                    Inv.copyFrom(mob, bot);
                                    Chat.watch(mob);
                                    count++;
                                }
                                return done(ctx.getSource(), "Кит выдан жителям: " + count);
                            }))));

            dispatcher.register(Commands.literal("mcainv").requires(admin)
                    .then(Commands.argument("villager", EntityArgument.entity()).executes(ctx -> {
                        Entity e = EntityArgument.getEntity(ctx, "villager");
                        if (!isMca(e) || !(e instanceof Mob mob)) return done(ctx.getSource(), "Это не житель MCA");
                        Chat.watch(mob);
                        Inv.open(ctx.getSource().getPlayerOrException(), mob);
                        return 1;
                    })));

            dispatcher.register(Commands.literal("mcastyle").requires(admin)
                    .then(Commands.argument("who", EntityArgument.entities())
                            .then(Commands.argument("style", StringArgumentType.word())
                                    .suggests((ctx, builder) -> {
                                        for (var s : Fight.Style.values()) builder.suggest(s.name().toLowerCase(Locale.ROOT));
                                        return builder.buildFuture();
                                    })
                                    .executes(ctx -> setStyle(ctx.getSource(),
                                            EntityArgument.getEntities(ctx, "who"),
                                            StringArgumentType.getString(ctx, "style"))))));

            dispatcher.register(Commands.literal("mcastop").requires(admin).executes(ctx -> {
                fights.forEach((who, f) -> f.stop(who));
                fights.clear();
                selected.clear();
                return done(ctx.getSource(), "Все бои остановлены");
            }));
        });
    }

    private int setStyle(CommandSourceStack source, Collection<? extends Entity> who, String name)
            throws CommandSyntaxException {
        Fight.Style style;
        try {
            style = Fight.Style.valueOf(name.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            if (name.equals("auto")) {
                who.forEach(x -> styles.remove(x.getUUID()));
                return done(source, "Стиль выбирается сам");
            }
            return done(source, "Стили: auto, sword, mace, spear_mace, elytra_mace");
        }
        for (Entity e : who) {
            styles.put(e.getUUID(), style);
            if (e instanceof LivingEntity living) Chat.watch(living);
        }
        return done(source, "Стиль боя: " + name);
    }

    private static int done(CommandSourceStack source, String text) {
        source.sendSuccess(() -> Component.literal(text), false);
        return 1;
    }
}
