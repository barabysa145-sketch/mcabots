package addon.mcabots;

import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.Style;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.world.item.Items;

import java.util.*;

/** События превращаются в текст, а реплику придумывает ИИ. */
public final class Chat {
    private static class State {
        int totems, quiet;
        boolean low;
    }

    private static final Map<LivingEntity, State> WATCHED = new HashMap<>();
    private static final Map<String, Integer> COUNTS = new HashMap<>();
    private static final Random RANDOM = new Random();
    private static final Set<String> THROWABLE = Set.of("ender_pearl", "wind_charge", "splash_potion",
            "lingering_potion", "snowball", "egg", "trident", "firework_rocket");

    static void watch(LivingEntity e) {
        WATCHED.computeIfAbsent(e, k -> new State()).totems = totems(e);
    }

    static void init() {
        ServerMessageEvents.CHAT_MESSAGE.register((message, sender, params) -> nearby(sender,
                "Игрок " + sender.getName().getString() + " написал в чат: " + message.signedContent()));
        ServerMessageEvents.GAME_MESSAGE.register((server, message, overlay) -> {
            if (message.getContents() instanceof TranslatableContents t
                    && t.getKey().startsWith("chat.type.advancement"))
                anyone(server, advancement(server, message));
        });
        ServerLivingEntityEvents.AFTER_DEATH.register((dead, source) -> {
            var server = dead.level().getServer();
            if (server == null || !(dead instanceof ServerPlayer || McaBots.isMca(dead))) return;
            String event = (McaBots.isMca(dead) ? "Убит житель " : "Убит игрок или бот ") + dead.getName().getString();
            if (source.getEntity() instanceof LivingEntity killer) {
                String weapon = BuiltInRegistries.ITEM.getKey(killer.getMainHandItem().getItem()).getPath();
                event += ". Убийца: " + killer.getName().getString() + ". Оружие: "
                        + (weapon.contains("scythe") || weapon.endsWith("_hoe") ? "коса" : weapon);
            }
            anyone(server, event + ". Сообщение игры: " + source.getLocalizedDeathMessage(dead).getString());
        });
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (!(player instanceof ServerPlayer sp)) return InteractionResult.PASS;
            String item = BuiltInRegistries.ITEM.getKey(sp.getItemInHand(hand).getItem()).getPath();
            if (item.startsWith("music_disc_") && level.getBlockState(hit.getBlockPos()).is(Blocks.JUKEBOX))
                nearby(sp, "Игрок " + sp.getName().getString() + " включил в проигрывателе пластинку «"
                        + item.substring("music_disc_".length()) + "»");
            else if (item.endsWith("_spawn_egg"))
                nearby(sp, "Игрок " + sp.getName().getString() + " заспавнил моба: "
                        + item.replace("_spawn_egg", ""));
            return InteractionResult.PASS;
        });
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (entity instanceof Enemy && entity.tickCount == 0) spawned = entity;
        });
        UseItemCallback.EVENT.register((player, level, hand) -> {
            String item = BuiltInRegistries.ITEM.getKey(player.getItemInHand(hand).getItem()).getPath();
            if (player instanceof ServerPlayer sp && THROWABLE.contains(item) && third(sp, item))
                nearby(sp, "Игрок " + sp.getName().getString() + " бросает предмет " + item);
            return InteractionResult.PASS;
        });
    }

    private static Entity spawned;
    private static int spawnQuiet;

    private static String advancement(MinecraftServer server, Component message) {
        List<String> hints = new ArrayList<>();
        message.visit((style, text) -> {
            if (style.getHoverEvent() instanceof HoverEvent.ShowText show) hints.add(show.value().getString());
            return Optional.empty();
        }, Style.EMPTY);
        String event = "Получено достижение: " + message.getString()
                + (hints.isEmpty() ? "" : ". Его смысл: " + hints.get(0).replace('\n', ' '));
        // для приручения выясняем, кто именно приручён
        if (event.contains("Best Friends Forever") || event.contains("tame")) {
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                var pets = p.level().getEntitiesOfClass(TamableAnimal.class, p.getBoundingBox().inflate(8),
                        a -> a.isTame() && a.getOwner() == p);
                if (!pets.isEmpty()) {
                    pets.sort(Comparator.comparingInt(a -> a.tickCount));
                    event += ". Приручён зверь: " + BuiltInRegistries.ENTITY_TYPE.getKey(pets.get(0).getType()).getPath();
                    break;
                }
            }
        }
        return event;
    }

    static void hits() {
        AttackEntityCallback.EVENT.register((player, level, hand, victim, hit) -> {
            if (!(player instanceof ServerPlayer sp) || !McaBots.isMca(victim)) return InteractionResult.PASS;
            List<LivingEntity> witnesses = new ArrayList<>(WATCHED.keySet().stream()
                    .filter(e -> e != victim && McaBots.isMca(e) && canTalk(e)
                            && e.level() == victim.level() && e.distanceTo(victim) < 12).toList());
            if (witnesses.isEmpty()) return InteractionResult.PASS;
            Collections.shuffle(witnesses);
            LivingEntity speaker = witnesses.get(0);
            String relation = null;
            for (LivingEntity e : witnesses) {
                relation = Mca.relation(e, victim);
                if (relation != null) {
                    speaker = e;
                    break;
                }
            }
            String who = "partner".equals(relation) ? "твоего партнёра (ты в ярости) "
                    : "child".equals(relation) ? "твоего ребёнка (ты в ярости) "
                    : relation != null ? "твоего родственника " : "жителя ";
            say(speaker, "Игрок " + sp.getName().getString() + " ударил " + who + victim.getName().getString(), false);
            return InteractionResult.PASS;
        });
    }

    private static boolean third(Entity who, String item) {
        return COUNTS.merge(who.getUUID() + item, 1, Integer::sum) % 3 == 0;
    }

    static void thrown(LivingEntity e, String item) {
        if (third(e, item)) say(e, "Ты сам только что бросил в бою предмет " + item, false);
    }

    public static void command(ServerPlayer player, String command) {
        String text = command.startsWith("/") ? command.substring(1) : command;
        String event = "Игрок " + player.getName().getString() + " выполнил команду /" + text;
        String[] p = text.split(" ");
        if (p.length > 3 && p[0].equals("effect") && p[1].equals("give")) {
            int level = 1;
            try {
                if (p.length > 5) level = Integer.parseInt(p[5]) + 1;
            } catch (NumberFormatException ignored) {
            }
            event += ". Это эффект " + p[3].replace("minecraft:", "") + " уровня " + level
                    + (p.length > 4 ? " на " + p[4] + " секунд" : "") + " для цели " + p[2];
        }
        nearby(player, event);
    }

    private static boolean canTalk(LivingEntity e) {
        if (!e.isAlive() || e.isRemoved()) return false;
        if (!McaBots.isMca(e)) return true;
        String age = Mca.age(e);
        return !age.equals("BABY") && !age.equals("TODDLER");
    }

    /** Отвечает ближайший к игроку. */
    private static void nearby(ServerPlayer player, String event) {
        WATCHED.keySet().stream()
                .filter(e -> e != player && canTalk(e) && e.level() == player.level() && e.distanceTo(player) < 32)
                .min(Comparator.comparingDouble(e -> e.distanceTo(player)))
                .ifPresent(e -> say(e, event, true));
    }

    private static void anyone(MinecraftServer server, String event) {
        List<LivingEntity> speakers = WATCHED.keySet().stream()
                .filter(e -> canTalk(e) && server.getPlayerList().getPlayers().stream()
                        .anyMatch(p -> p != e && p.level() == e.level() && p.distanceTo(e) < 32))
                .toList();
        if (!speakers.isEmpty()) say(speakers.get(RANDOM.nextInt(speakers.size())), event, true);
    }

    static void tick(MinecraftServer server) {
        WATCHED.keySet().removeIf(e -> e.isRemoved() || !e.isAlive());
        if (spawnQuiet > 0) spawnQuiet--;
        if (spawned != null) {
            Entity mob = spawned;
            spawned = null;
            if (spawnQuiet == 0) {
                WATCHED.keySet().stream()
                        .filter(e -> canTalk(e) && e.level() == mob.level() && e.distanceTo(mob) < 16)
                        .findFirst().ifPresent(e -> {
                            spawnQuiet = 1200;
                            say(e, "Рядом с тобой появился враждебный моб: "
                                    + BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).getPath(), false);
                        });
            }
        }
        for (var entry : WATCHED.entrySet()) {
            LivingEntity e = entry.getKey();
            State s = entry.getValue();
            if (s.quiet > 0) s.quiet--;
            int now = totems(e);
            if (now < s.totems && e.getHealth() <= 4) say(e, "У тебя только что сработал и пропал тотем бессмертия", true);
            s.totems = now;
            boolean low = e.getHealth() <= 6;
            if (low && !s.low) say(e, "Ты ранен и почти умираешь", false);
            s.low = low;
        }
    }

    private static int totems(LivingEntity e) {
        int n = 0;
        if (e.getMainHandItem().is(Items.TOTEM_OF_UNDYING)) n += e.getMainHandItem().getCount();
        if (e.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) n += e.getOffhandItem().getCount();
        return n;
    }

    private static String persona(LivingEntity e) {
        String text = "Твоё имя " + e.getName().getString() + ". ";
        if (McaBots.isMca(e)) text += "Возраст: " + Mca.age(e) + ", профессия: " + Mca.profession(e) + ". ";
        return text;
    }

    private static void say(LivingEntity e, String event, boolean important) {
        State s = WATCHED.get(e);
        MinecraftServer server = e.level().getServer();
        if (s == null || server == null || !canTalk(e) || Ai.busy() || (s.quiet > 0 && !important)) return;
        s.quiet = 160;
        String name = e.getName().getString();
        Ai.ask(persona(e), event, answer -> server.execute(() -> {
            String line = answer != null ? answer : "Ого... (ИИ не отвечает, запусти Ollama)";
            server.getPlayerList().broadcastSystemMessage(Component.literal("<" + name + "> " + line), false);
        }));
    }
}
