package pl.boatspeed;

import net.minecraft.client.MinecraftClient;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/** Powiadomienia na Discord przez webhook (adres wpisujesz w menu: Przedmioty -> Webhook). */
public class Webhook {
    private static final HttpClient CLIENT = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    /** Akceptujemy tylko prawdziwe adresy webhooków Discorda. */
    public static boolean valid(String url) {
        if (url == null) return false;
        String u = url.trim();
        return u.startsWith("https://discord.com/api/webhooks/")
                || u.startsWith("https://discordapp.com/api/webhooks/")
                || u.startsWith("https://ptb.discord.com/api/webhooks/")
                || u.startsWith("https://canary.discord.com/api/webhooks/");
    }

    private static String esc(String s) {
        StringBuilder b = new StringBuilder();
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"' -> b.append("\\\"");
                case '\\' -> b.append("\\\\");
                case '\n' -> b.append("\\n");
                case '\r' -> { }
                case '\t' -> b.append("\\t");
                default -> {
                    if (c < 0x20) b.append(' ');
                    else b.append(c);
                }
            }
        }
        return b.toString();
    }

    public static void send(String message) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!RaceBot.webhookOn || !valid(RaceBot.webhookUrl)) return;
        String who = mc.player != null ? mc.player.getName().getString() : "gracz";
        String json = "{\"content\":\"" + esc("**[shooters.mods | " + who + "]** " + message) + "\"}";
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(RaceBot.webhookUrl.trim()))
                    .header("Content-Type", "application/json")
                    .timeout(Duration.ofSeconds(10))
                    .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                    .build();
            CLIENT.sendAsync(req, HttpResponse.BodyHandlers.discarding()).whenComplete((r, e) -> {
                String res = e != null ? "Webhook: błąd wysyłania" : (r.statusCode() >= 300 ? "Webhook: odpowiedź HTTP " + r.statusCode() : "Webhook: wysłano");
                mc.execute(() -> BoatSpeedMod.log(res));
            });
        } catch (Exception e) {
            BoatSpeedMod.log("Webhook: błąd (" + e.getClass().getSimpleName() + ")");
        }
    }
}
