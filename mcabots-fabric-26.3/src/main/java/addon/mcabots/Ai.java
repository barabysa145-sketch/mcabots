package addon.mcabots;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.function.Consumer;

/** Маленькая локальная нейросеть через Ollama (на этом же компьютере). */
final class Ai {
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    private static volatile boolean busy;

    private static final String RULES = "Ты житель деревни в игре Minecraft и комментируешь события. "
            + "Всё происходящее - игра. Отвечай одной осмысленной живой фразой на грамотном русском, до 15 слов. "
            + "Говори по делу: упоминай то, что именно произошло. Не выдумывай того, чего нет в событии, "
            + "не называй себя животным или предметом, не объясняй и не отказывайся.";

    private static final String[][] EXAMPLES = {
            {"Получено достижение: игрок приручил животное. Приручён зверь: cat", "О, собака? А, ой, это же кот!"},
            {"Убит житель Olaf. Убийца: Steve. Оружие: коса", "Ты что, бошкой тронулся?!"},
            {"Игрок Steve включил в проигрывателе пластинку «cat»", "О, знакомая мелодия! Сделай-ка погромче."},
            {"Игрок Steve заспавнил моба: creeper", "Крипер?! Убери его от моего дома!"}};

    private static JsonObject message(String role, String content) {
        JsonObject m = new JsonObject();
        m.addProperty("role", role);
        m.addProperty("content", content);
        return m;
    }

    static boolean busy() {
        return busy;
    }

    private static String model() {
        try {
            Path file = FabricLoader.getInstance().getConfigDir().resolve("mcabots-model.txt");
            if (Files.exists(file)) return Files.readString(file).trim();
        } catch (Exception ignored) {
        }
        return "gemma3:4b";
    }

    /** answer получает текст или null, если ИИ недоступен. Вызывается из другого потока. */
    static void ask(String system, String event, Consumer<String> answer) {
        busy = true;
        JsonObject options = new JsonObject();
        options.addProperty("num_predict", 60);
        options.addProperty("temperature", 0.7);
        JsonObject body = new JsonObject();
        body.addProperty("model", model());
        JsonArray messages = new JsonArray();
        messages.add(message("system", RULES + " " + system));
        for (String[] example : EXAMPLES) {
            messages.add(message("user", example[0]));
            messages.add(message("assistant", example[1]));
        }
        messages.add(message("user", event));
        body.add("messages", messages);
        body.addProperty("stream", false);
        body.addProperty("keep_alive", "30m");
        body.add("options", options);

        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:11434/api/chat"))
                .timeout(Duration.ofSeconds(60))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                .build();
        HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofString()).whenComplete((response, error) -> {
            String text = null;
            try {
                if (error == null && response.statusCode() == 200) {
                    text = JsonParser.parseString(response.body()).getAsJsonObject().getAsJsonObject("message").get("content").getAsString()
                            .replace('\n', ' ').replace("\"", "").replace("*", "").trim();
                    if (text.length() > 160) text = text.substring(0, 160) + "...";
                    if (text.isEmpty()) text = null;
                    else if (text.contains("не могу") || text.contains("не буду") || text.contains("безопасн")
                            || text.contains("неэтич") || text.contains("языковая модель")) text = "Чего тут творится?!";
                } else {
                    System.out.println("[mcabots] Ollama недоступна: " + (error != null ? error : response.body()));
                }
            } finally {
                busy = false;
                answer.accept(text);
            }
        });
    }
}
