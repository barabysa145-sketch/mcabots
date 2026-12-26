package addon.mcabots;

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

    static boolean busy() {
        return busy;
    }

    private static String model() {
        try {
            Path file = FabricLoader.getInstance().getConfigDir().resolve("mcabots-model.txt");
            if (Files.exists(file)) return Files.readString(file).trim();
        } catch (Exception ignored) {
        }
        return "gemma3:1b";
    }

    /** answer получает текст или null, если ИИ недоступен. Вызывается из другого потока. */
    static void ask(String system, String event, Consumer<String> answer) {
        busy = true;
        JsonObject options = new JsonObject();
        options.addProperty("num_predict", 60);
        options.addProperty("temperature", 0.9);
        JsonObject body = new JsonObject();
        body.addProperty("model", model());
        body.addProperty("system", system);
        body.addProperty("prompt", event);
        body.addProperty("stream", false);
        body.addProperty("keep_alive", "30m");
        body.add("options", options);

        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:11434/api/generate"))
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                .build();
        HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofString()).whenComplete((response, error) -> {
            String text = null;
            try {
                if (error == null && response.statusCode() == 200) {
                    text = JsonParser.parseString(response.body()).getAsJsonObject().get("response").getAsString()
                            .replace('\n', ' ').replace("\"", "").replace("*", "").trim();
                    if (text.length() > 160) text = text.substring(0, 160) + "...";
                    if (text.isEmpty()) text = null;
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
