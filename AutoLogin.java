package pl.boatspeed;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;

/**
 * Auto-login TYLKO dla własnego konta: po wejściu na serwer wysyła Twoją własną komendę logowania
 * (np. "/login haslo" dla pluginów typu AuthMe). Hasło jest zapisywane wyłącznie lokalnie, na Twoim
 * komputerze (config/boatspeed-settings.properties) i NIGDY nie trafia do webhooka, licencji ani
 * nigdzie przez sieć - służy tylko do wpisania komendy w Twoim własnym czacie.
 * To narzędzie nie czyta i nie zapisuje haseł innych graczy - dotyczy wyłącznie konta, na którym
 * aktualnie jest uruchomiony klient.
 */
public class AutoLogin {
    public static boolean enabled = false;
    public static String password = "";
    public static String command = "/login {haslo}";

    private static ClientWorld lastWorld = null;
    private static int delay = 0, tries = 0;

    public static void tick(MinecraftClient mc) {
        ClientWorld w = mc.world;
        if (w != lastWorld) {
            lastWorld = w;
            delay = w != null ? 40 : 0; // 2 s po dołączeniu - serwer zdąży postawić gracza i otworzyć czat
            tries = 0;
        }
        if (!enabled || w == null || password.isEmpty() || delay < 0) return;
        if (delay > 0) {
            delay--;
            return;
        }
        if (mc.player == null) return;
        String cmd = command.replace("{haslo}", password);
        if (cmd.startsWith("/")) cmd = cmd.substring(1);
        mc.player.networkHandler.sendChatCommand(cmd);
        BoatSpeedMod.log("Auto-login: wysłano komendę logowania");
        tries++;
        delay = tries < 3 ? 60 : -1; // spróbuj maks. 3 razy (co 3 s), potem przestań
    }
}
