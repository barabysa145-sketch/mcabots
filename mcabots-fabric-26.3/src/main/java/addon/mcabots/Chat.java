package addon.mcabots;

import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Items;

import java.util.*;

/** Простая "болталка": готовые фразы на события. */
public final class Chat {
    private static class State {
        int totems, quiet;
        boolean low;
    }

    private static final Map<LivingEntity, State> WATCHED = new HashMap<>();
    private static final Random RANDOM = new Random();
    private static String pending;
    private static ServerPlayer source;

    private static final String[] POP = {"Минус тотем!", "Эй, это был мой тотем!", "Фух, тотем спас", "Ещё один ушёл..."};
    private static final String[] LOW = {"Я почти всё...", "Помогите!", "Мне бы яблочко", "Хп на донышке"};
    private static final String[] ADVANCE = {"Ого, достижение!", "Красавчик!", "Поздравляю!", "А мне такое не дают"};
    private static final String[] TALK = {"Ага", "Интересно...", "Я всё слышу", "Согласен!", "Что-что?"};

    static void watch(LivingEntity e) {
        WATCHED.computeIfAbsent(e, k -> new State()).totems = totems(e);
    }

    static void init() {
        ServerMessageEvents.CHAT_MESSAGE.register((message, sender, params) -> {
            pending = "talk";
            source = sender;
        });
        ServerMessageEvents.GAME_MESSAGE.register((server, message, overlay) -> {
            if (message.getContents() instanceof TranslatableContents t
                    && t.getKey().startsWith("chat.type.advancement")) {
                pending = "advance";
                source = null;
            }
        });
        UseItemCallback.EVENT.register((player, level, hand) -> {
            String item = BuiltInRegistries.ITEM.getKey(player.getItemInHand(hand).getItem()).getPath();
            if (player instanceof ServerPlayer sp && THROWS.containsKey(item) && third(sp, item)) {
                pending = "throw:" + item;
                source = sp;
            }
            return InteractionResult.PASS;
        });
    }

    private static final Map<String, Integer> COUNTS = new HashMap<>();

    private static boolean third(Entity who, String item) {
        return COUNTS.merge(who.getUUID() + item, 1, Integer::sum) % 3 == 0;
    }

    /** Бросок бота или жителя. */
    static void thrown(LivingEntity e, String item) {
        if (THROWS.containsKey(item) && third(e, item) && e.level().getServer() != null)
            say(e.level().getServer(), e, WATCHED.computeIfAbsent(e, k -> new State()), OWN.get(item), true);
    }

    private static final Map<String, String[]> THROWS = Map.of(
            "ender_pearl", new String[]{"Опять жемчуг? Не убегай!", "Куда телепортнулся?"},
            "wind_charge", new String[]{"Ветер поднялся!", "Меня чуть не сдуло!"},
            "splash_potion", new String[]{"Что ты там разлил?", "Фу, ну и запах"},
            "lingering_potion", new String[]{"Не наступайте в это облако!"},
            "snowball", new String[]{"Снежки? Зима же!", "Эй, холодно!"},
            "egg", new String[]{"Это мой будущий омлет!", "Курица бы обиделась"},
            "trident", new String[]{"Осторожно с трезубцем!"},
            "firework_rocket", new String[]{"Салют!", "Ух ты, фейерверк"});

    private static final Map<String, String[]> OWN = Map.of(
            "ender_pearl", new String[]{"Я уже тут!"}, "wind_charge", new String[]{"Взлетаю!"},
            "splash_potion", new String[]{"Лови склянку!"}, "lingering_potion", new String[]{"Держи облачко!"},
            "snowball", new String[]{"Получай снежок!"}, "egg", new String[]{"Яичная атака!"},
            "trident", new String[]{"Трезубец пошёл!"}, "firework_rocket", new String[]{"Полетели!"});

    private static final Map<String, String> COMMANDS = Map.ofEntries(
            Map.entry("gamemode", "Режим меняешь? Жулик!"), Map.entry("give", "А мне тоже выдай!"),
            Map.entry("tp", "Прыг-скок по миру"), Map.entry("teleport", "Прыг-скок по миру"),
            Map.entry("time", "Ты управляешь временем?!"), Map.entry("weather", "Погодой командуешь?"),
            Map.entry("kill", "Э-э, только не меня!"), Map.entry("summon", "Кого ты там призвал?"),
            Map.entry("effect", "Что за магия?"), Map.entry("difficulty", "Стало как-то иначе..."),
            Map.entry("clear", "Мои вещи не трогай!"), Map.entry("enchant", "Блестит!"),
            Map.entry("xp", "Опыт из воздуха?"), Map.entry("experience", "Опыт из воздуха?"),
            Map.entry("locate", "Заблудился?"), Map.entry("setblock", "Это тут было?"),
            Map.entry("fill", "Стройка века!"), Map.entry("gamerule", "Новые правила?"),
            Map.entry("vexbot", "Опять эти боты..."), Map.entry("mcakit", "Обновочки!"),
            Map.entry("mcainv", "Не ройся в карманах!"), Map.entry("mcastyle", "Буду драться по-новому!"),
            Map.entry("mcastop", "Фух, перемирие"));

    public static void command(ServerPlayer player, String command) {
        String name = command.startsWith("/") ? command.substring(1) : command;
        name = name.split(" ")[0];
        LivingEntity speaker = null;
        for (LivingEntity e : WATCHED.keySet()) {
            if (e != player && e.isAlive() && e.level() == player.level() && e.distanceTo(player) < 32
                    && (speaker == null || e.distanceTo(player) < speaker.distanceTo(player))) speaker = e;
        }
        if (speaker != null && player.level().getServer() != null)
            say(player.level().getServer(), speaker, WATCHED.get(speaker),
                    new String[]{COMMANDS.getOrDefault(name, "Что ещё за команда " + name + "?")}, true);
    }

    private static final Map<String, String[]> AGE = Map.of(
            "BABY", new String[]{"Уа-а-а!", "Агу?!"},
            "TODDLER", new String[]{"Ай! Нельзя бить!", "Мама, там дерутся!"},
            "CHILD", new String[]{"Так нечестно!", "Я всё расскажу взрослым!"},
            "TEEN", new String[]{"Ты вообще нормальный?", "Жесть, отстань от него!"});

    private static final Map<String, String[]> JOB = Map.ofEntries(
            Map.entry("none", new String[]{"Эй, перестань!", "Заняться нечем?"}),
            Map.entry("armorer", new String[]{"Ему бы мою броню!"}),
            Map.entry("butcher", new String[]{"Руби мясо, а не соседей!"}),
            Map.entry("cartographer", new String[]{"Я отмечу это место на карте как опасное"}),
            Map.entry("cleric", new String[]{"Побойся небес!"}),
            Map.entry("farmer", new String[]{"Иди лучше грядки прополи!"}),
            Map.entry("fisherman", new String[]{"Всю рыбу распугаешь своей дракой!"}),
            Map.entry("fletcher", new String[]{"У меня стрелы наготове!"}),
            Map.entry("leatherworker", new String[]{"С тебя бы самого шкуру спустить!"}),
            Map.entry("librarian", new String[]{"Тише! И никакого насилия", "Это противоречит всем книгам"}),
            Map.entry("mason", new String[]{"Замурую тебя в стену!"}),
            Map.entry("nitwit", new String[]{"Ого, бум! А ещё можешь?"}),
            Map.entry("shepherd", new String[]{"Даже мои овцы добрее тебя"}),
            Map.entry("toolsmith", new String[]{"Инструменты не для этого!"}),
            Map.entry("weaponsmith", new String[]{"Плохо бьёшь и плохим оружием"}),
            Map.entry("guard", new String[]{"Стоять! Это нарушение порядка!", "Ещё удар, и пеняй на себя"}),
            Map.entry("archer", new String[]{"Ты у меня на прицеле!"}),
            Map.entry("warrior", new String[]{"Дерись с равным!"}),
            Map.entry("outlaw", new String[]{"Бьёшь без меня?"}),
            Map.entry("pillager", new String[]{"Хо-хо, добавь ещё!"}),
            Map.entry("miner", new String[]{"Киркой бы тебя!"}),
            Map.entry("baker", new String[]{"Булочек ты больше не получишь!"}),
            Map.entry("adventurer", new String[]{"Я видел всякое, но это подло"}),
            Map.entry("mercenary", new String[]{"Заплати, и я отвернусь"}),
            Map.entry("cultist", new String[]{"Тьма всё запомнит..."}));

    private static final Map<String, String[]> FAMILY = Map.of(
            "partner", new String[]{"Не смей трогать мою любовь!", "Убери руки от моей половинки!", "Бей меня, а не партнёра!"},
            "child", new String[]{"ЭТО МОЙ РЕБЁНОК!", "Только тронь моё дитя ещё раз!", "Беги ко мне, малыш!"},
            "relative", new String[]{"Это моя семья!", "Отстань от моей родни!"});

    static void hits() {
        AttackEntityCallback.EVENT.register((player, level, hand, victim, hit) -> {
            if (!(player instanceof ServerPlayer sp) || !McaBots.isMca(victim) || sp.level().getServer() == null)
                return InteractionResult.PASS;
            List<LivingEntity> witnesses = new ArrayList<>(WATCHED.keySet().stream()
                    .filter(e -> e != victim && e.isAlive() && McaBots.isMca(e)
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
            String[] lines = relation != null ? FAMILY.get(relation)
                    : AGE.getOrDefault(Mca.age(speaker), JOB.getOrDefault(Mca.profession(speaker), JOB.get("none")));
            State state = WATCHED.get(speaker);
            if (state.quiet < 120) {
                state.quiet = 0;
                say(sp.level().getServer(), speaker, state, lines, false);
            }
            return InteractionResult.PASS;
        });
    }

    static void tick(MinecraftServer server) {
        WATCHED.keySet().removeIf(e -> e.isRemoved() || !e.isAlive());
        List<LivingEntity> near = new ArrayList<>();
        for (var entry : WATCHED.entrySet()) {
            LivingEntity e = entry.getKey();
            State s = entry.getValue();
            if (s.quiet > 0) s.quiet--;

            int now = totems(e);
            if (now < s.totems && e.getHealth() <= 4) say(server, e, s, POP, true);
            s.totems = now;

            boolean low = e.getHealth() <= 6;
            if (low && !s.low) say(server, e, s, LOW, false);
            s.low = low;

            if ((s.quiet == 0 || (pending != null && pending.startsWith("throw:"))) && e != source && (source == null
                    || (source.level() == e.level() && source.distanceTo(e) < 16))) near.add(e);
        }
        if (pending != null && !near.isEmpty() && (pending.startsWith("throw:") || RANDOM.nextInt(3) > 0)) {
            LivingEntity e = near.get(RANDOM.nextInt(near.size()));
            String[] lines = pending.startsWith("throw:") ? THROWS.get(pending.substring(6))
                    : pending.equals("advance") ? ADVANCE : TALK;
            say(server, e, WATCHED.get(e), lines, pending.startsWith("throw:"));
        }
        pending = null;
        source = null;
    }

    private static int totems(LivingEntity e) {
        int n = 0;
        if (e.getMainHandItem().is(Items.TOTEM_OF_UNDYING)) n += e.getMainHandItem().getCount();
        if (e.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) n += e.getOffhandItem().getCount();
        return n;
    }

    private static void say(MinecraftServer server, LivingEntity e, State s, String[] lines, boolean important) {
        if (s.quiet > 0 && !important) return;
        s.quiet = 160;
        String line = lines[RANDOM.nextInt(lines.length)];
        if (e instanceof net.minecraft.world.entity.Mob mob && McaBots.isMca(mob)) line = Brain.style(mob, line);
        server.getPlayerList().broadcastSystemMessage(
                Component.literal("<" + e.getName().getString() + "> " + line), false);
    }
}
