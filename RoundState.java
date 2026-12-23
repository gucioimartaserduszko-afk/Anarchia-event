package pl.example.ktoukradl;

import net.minecraft.client.MinecraftClient;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.scoreboard.ScoreboardDisplaySlot;
import net.minecraft.scoreboard.ScoreboardEntry;
import net.minecraft.scoreboard.ScoreboardObjective;
import net.minecraft.scoreboard.Team;
import net.minecraft.sound.SoundEvents;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Stan rundy odczytany wylacznie z tekstow, ktore serwer i tak pokazuje graczowi. */
public final class RoundState {
    public enum Role {
        UNKNOWN("?", 0xFFAAAAAA),
        VILLAGER("Mieszkaniec", 0xFF55FF55),
        GRINCH("Grinch", 0xFF00AA00),
        DETECTIVE("Elf detektyw", 0xFF55FFFF);

        public final String label;
        public final int color;

        Role(String label, int color) {
            this.label = label;
            this.color = color;
        }
    }

    private static final Pattern GOLD = Pattern.compile("ZLOTO:\\s*(\\d+)\\s*/\\s*(\\d+)");
    private static final long ALERT_MS = 4000;

    public static Role role = Role.UNKNOWN;
    public static int gold = 0;
    public static int goldGoal = 10;
    private static long alertUntil = 0;

    private RoundState() {
    }

    /** Wielkie litery bez polskich znakow, zeby porownania byly odporne na czcionke. */
    private static String normalize(String text) {
        String upper = text.toUpperCase(Locale.ROOT).replace('Ł', 'L');
        return Normalizer.normalize(upper, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
    }

    public static void reset() {
        role = Role.UNKNOWN;
        gold = 0;
        goldGoal = 10;
        alertUntil = 0;
    }

    /** Tytuly, podtytuly i wiadomosci systemowe. */
    public static void onText(String raw) {
        String text = normalize(raw);
        if (text.contains("JESTES GRINCHEM")) {
            role = Role.GRINCH;
        } else if (text.contains("JESTES MIESZKANCEM")) {
            role = Role.VILLAGER;
        } else if (text.contains("JESTES ELFEM DETEKTYWEM")) {
            role = Role.DETECTIVE;
        }

        boolean bowDropped = text.contains("LUK")
                && (text.contains("PODNIES") || text.contains("WYPADL") || text.contains("LEZY"));
        if (bowDropped && Config.INSTANCE.bowAlert && !bowAlertActive()) {
            alertUntil = System.currentTimeMillis() + ALERT_MS;
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.player != null) {
                client.player.playSound(SoundEvents.BLOCK_NOTE_BLOCK_PLING.value(), 1.0f, 1.5f);
            }
        }
    }

    public static boolean bowAlertActive() {
        return System.currentTimeMillis() < alertUntil;
    }

    /** Panel boczny: rola, zloto i poczekalnia przed runda. */
    public static void readSidebar(MinecraftClient client) {
        if (client.world == null) {
            return;
        }
        Scoreboard scoreboard = client.world.getScoreboard();
        ScoreboardObjective objective = scoreboard.getObjectiveForSlot(ScoreboardDisplaySlot.SIDEBAR);
        if (objective == null) {
            return;
        }
        for (ScoreboardEntry entry : scoreboard.getScoreboardEntries(objective)) {
            Team team = scoreboard.getScoreHolderTeam(entry.owner());
            String line = normalize(Team.decorateName(team, entry.name()).getString());

            if (line.contains("START ZA") && line.matches(".*\\d+S.*")) {
                role = Role.UNKNOWN;
                gold = 0;
            }
            if (line.contains("ROLA:")) {
                if (line.contains("GRINCH")) {
                    role = Role.GRINCH;
                } else if (line.contains("MIESZKANIEC")) {
                    role = Role.VILLAGER;
                } else if (line.contains("DETEKTYW")) {
                    role = Role.DETECTIVE;
                }
            }
            Matcher matcher = GOLD.matcher(line);
            if (matcher.find()) {
                try {
                    gold = Integer.parseInt(matcher.group(1));
                    goldGoal = Integer.parseInt(matcher.group(2));
                } catch (NumberFormatException ignored) {
                    // nietypowo duza liczba na panelu - zostaje poprzednia wartosc
                }
            }
        }
    }
}
