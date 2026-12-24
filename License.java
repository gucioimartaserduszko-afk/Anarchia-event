package pl.boatspeed;

import net.minecraft.client.MinecraftClient;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Licencja przypisana do jednego konta Minecraft (UUID). Kod wystawiasz w panelu license-admin.html.
 * Gdy PUBLIC_KEY_B64 jest puste, ochrona jest wyłączona i mod działa dla wszystkich (wersja deweloperska).
 */
public final class License {
    /** Wklej tu klucz publiczny z panelu license-admin.html (Base64, jedna linia, w cudzysłowie). */
    private static final String PUBLIC_KEY_B64 = "";
    /** Opcjonalnie: adres pliku tekstowego z listą odwołanych ID licencji (po jednym w linii), np. raw na GitHubie. */
    private static final String REVOKE_URL = "";

    public static String code = "";
    private static boolean checked = false, ok = false;
    private static String reason = "", owner = "";
    private static long expiry = 0;
    private static volatile Set<String> revoked = Set.of();
    private static long lastWarnMs = 0;
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    public static boolean protectionOn() {
        return !PUBLIC_KEY_B64.isBlank();
    }

    public static boolean isValid() {
        if (!protectionOn()) return true;
        if (!checked) verify();
        return ok;
    }

    public static String accountId() {
        try {
            UUID u = MinecraftClient.getInstance().getSession().getUuidOrNull();
            return u == null ? "" : u.toString();
        } catch (Exception e) {
            return "";
        }
    }

    public static String accountName() {
        try {
            return MinecraftClient.getInstance().getSession().getUsername();
        } catch (Exception e) {
            return "";
        }
    }

    public static void setCode(String c) {
        code = c == null ? "" : c.trim();
        verify();
        BoatSpeedMod.saveSettings();
    }

    public static void verify() {
        checked = true;
        ok = false;
        owner = "";
        expiry = 0;
        reason = "";
        if (!protectionOn()) return;
        LicenseCore.Result r = LicenseCore.check(code, PUBLIC_KEY_B64, accountId(),
                LocalDate.now(ZoneOffset.UTC).toEpochDay(), revoked);
        ok = r.ok;
        reason = r.reason;
        owner = r.nick;
        expiry = r.expiryDay;
        if (ok) BoatSpeedMod.log("Licencja aktywna: " + owner);
    }

    public static String statusText() {
        if (!protectionOn()) return "Ochrona licencji wyłączona (wersja deweloperska)";
        if (isValid()) {
            return "Aktywna dla " + owner + (expiry == 0 ? " (bez limitu)" : " do " + LocalDate.ofEpochDay(expiry));
        }
        return "Brak licencji" + (code.isBlank() ? "" : ": " + reason);
    }

    /** Wywołaj przed uruchomieniem funkcji z licencją. */
    public static boolean require(MinecraftClient mc) {
        if (isValid()) return true;
        long now = System.currentTimeMillis();
        if (now - lastWarnMs > 3000) {
            lastWarnMs = now;
            BoatSpeedMod.msg(mc, "Brak licencji: " + (code.isBlank() ? "wpisz kod w menu (zakładka Licencja)" : reason));
        }
        return false;
    }

    /** Pobiera listę odwołanych licencji (jeśli ustawiono REVOKE_URL) i sprawdza licencję jeszcze raz. */
    public static void refreshRevocations() {
        if (REVOKE_URL.isBlank() || !protectionOn()) return;
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(REVOKE_URL)).timeout(Duration.ofSeconds(10)).GET().build();
            HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofString()).thenAccept(r -> {
                if (r.statusCode() != 200) return;
                Set<String> s = new HashSet<>();
                for (String line : r.body().split("\\R")) {
                    String t = line.trim().toLowerCase();
                    if (!t.isEmpty() && !t.startsWith("#")) s.add(t);
                }
                MinecraftClient.getInstance().execute(() -> {
                    revoked = s;
                    verify();
                });
            });
        } catch (Exception ignored) {
            // brak internetu: licencja działa dalej według lokalnej weryfikacji
        }
    }
}
