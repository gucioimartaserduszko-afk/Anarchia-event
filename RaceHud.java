package pl.boatspeed;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.vehicle.AbstractBoatEntity;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

import java.util.HashMap;
import java.util.Map;

/** Panel wyścigu w prawym górnym rogu: pozycja, okrążenie, czas, rekord, prędkość, rywale, skarpety. */
public class RaceHud {
    public static final int LAPS = 3;
    private static final Identifier FONT = Identifier.of("boatspeed", "ui");

    private static class Racer {
        double dist, lx, lz;
        int seen;
    }

    private static final Map<Integer, Racer> racers = new HashMap<>();
    private static int tickNo = 0;
    public static boolean racing = false;
    private static boolean moving = false, away = false, inContact = false;
    private static long startNanos = 0;
    private static double baseDist, lap1Len, myDist, startX, startZ, lastBx, lastBz, speedBs, lead = Double.NaN;
    /** Najbliższy rywal: odległość i jego pozycja względem nas (do wyprzedzania w AutoPilot). */
    public static double nearest = -1, nearestDx = 0, nearestDz = 0;
    /** Średni kierunek jazdy pobliskich rywali (do wykrycia, że jedziemy pod prąd). */
    public static int rivalCnt = 0;
    public static double rivalAng = Double.NaN;
    private static int lapsDone = 0, contacts = 0, rank = 1;

    public static void startRace(MinecraftClient mc) {
        racing = true;
        moving = false;
        away = false;
        inContact = false;
        lapsDone = 0;
        contacts = 0;
        lap1Len = 0;
        baseDist = 0;
    }

    public static void endRace() {
        if (racing && moving) {
            long ms = raceMs();
            if (ms > 20000 && lapsDone >= 2 && (RaceBot.bestRaceMs == 0 || ms < RaceBot.bestRaceMs)) {
                RaceBot.bestRaceMs = ms;
                BoatSpeedMod.saveSettings();
                BoatSpeedMod.log("Nowy rekord: " + fmt(ms));
            }
        }
        racing = false;
        moving = false;
    }

    private static long raceMs() {
        return moving ? (System.nanoTime() - startNanos) / 1_000_000L : 0;
    }

    public static void tick(MinecraftClient mc) {
        tickNo++;
        AbstractBoatEntity mine = mc.player.getVehicle() instanceof AbstractBoatEntity b ? b : null;
        if (!(racing || RaceBot.enabled || mine != null)) {
            if (!racers.isEmpty()) racers.clear();
            rivalCnt = 0;
            rivalAng = Double.NaN;
            return;
        }
        nearest = -1;
        double rsx = 0, rsz = 0;
        int rcnt = 0;
        for (Entity e : mc.world.getEntities()) {
            if (!(e instanceof AbstractBoatEntity boat)) continue;
            boolean hasPlayer = false;
            for (Entity pe : boat.getPassengerList()) {
                if (pe instanceof PlayerEntity) {
                    hasPlayer = true;
                    break;
                }
            }
            if (!hasPlayer) continue;
            Racer r = racers.get(boat.getId());
            if (r == null) {
                r = new Racer();
                r.lx = boat.getX();
                r.lz = boat.getZ();
                racers.put(boat.getId(), r);
            }
            double d = Math.hypot(boat.getX() - r.lx, boat.getZ() - r.lz);
            if (d < 6.0) r.dist += d;
            if (mine != null && boat != mine && d > 0.3 && d < 6.0 && boat.distanceTo(mine) < 70) {
                rsx += (boat.getX() - r.lx) / d;
                rsz += (boat.getZ() - r.lz) / d;
                rcnt++;
            }
            r.lx = boat.getX();
            r.lz = boat.getZ();
            r.seen = tickNo;
            if (mine != null && boat != mine) {
                double dd = boat.distanceTo(mine);
                if (nearest < 0 || dd < nearest) {
                    nearest = dd;
                    nearestDx = boat.getX() - mine.getX();
                    nearestDz = boat.getZ() - mine.getZ();
                }
            }
        }
        final int now = tickNo;
        racers.values().removeIf(r -> now - r.seen > 100);
        rivalCnt = rcnt;
        rivalAng = (rcnt >= 2 && Math.hypot(rsx, rsz) > 0.6 * rcnt) ? Math.atan2(rsz, rsx) : Double.NaN;

        if (mine == null) {
            speedBs *= 0.9;
            nearest = -1;
            return;
        }
        Racer me = racers.get(mine.getId());
        myDist = me != null ? me.dist : 0;
        int rk = 1;
        double bestOther = 0;
        for (Map.Entry<Integer, Racer> en : racers.entrySet()) {
            if (en.getKey() == mine.getId()) continue;
            if (en.getValue().dist > myDist) rk++;
            bestOther = Math.max(bestOther, en.getValue().dist);
        }
        rank = rk;
        lead = (rk == 1 && racers.size() > 1) ? myDist - bestOther : Double.NaN;

        double sp = Math.hypot(mine.getX() - lastBx, mine.getZ() - lastBz) * 20.0;
        if (sp < 200) speedBs += (sp - speedBs) * 0.3;
        lastBx = mine.getX();
        lastBz = mine.getZ();

        if (racing) {
            if (!moving && sp > 3.0) {
                moving = true;
                startNanos = System.nanoTime();
                baseDist = myDist;
                startX = mine.getX();
                startZ = mine.getZ();
                away = false;
            }
            if (moving) {
                double dd = Math.hypot(mine.getX() - startX, mine.getZ() - startZ);
                if (!away && dd > 40) {
                    away = true;
                } else if (away && dd < 14) {
                    lapsDone++;
                    away = false;
                    if (lapsDone == 1) lap1Len = myDist - baseDist;
                }
                if (nearest >= 0) {
                    if (!inContact && nearest < 1.9) {
                        inContact = true;
                        contacts++;
                    } else if (inContact && nearest > 2.8) {
                        inContact = false;
                    }
                }
            }
        }
    }

    // ---------- rysowanie ----------

    static String fmt(long ms) {
        long cs = (ms / 10) % 100, s = (ms / 1000) % 60, m = ms / 60000;
        return String.format("%02d:%02d.%02d", m, s, cs);
    }

    private static Text tx(String s) {
        return BoatSpeedMod.uiFont ? Text.literal(s).setStyle(Style.EMPTY.withFont(FONT)) : Text.literal(s);
    }

    private static void text(DrawContext c, MinecraftClient mc, String s, int x, int y, int color) {
        c.drawText(mc.textRenderer, tx(s), x, y, color, false);
    }

    private static void textR(DrawContext c, MinecraftClient mc, String s, int right, int y, int color) {
        text(c, mc, s, right - mc.textRenderer.getWidth(tx(s)), y, color);
    }

    private static void rr(DrawContext c, int x, int y, int w, int h, int r, int color) {
        if (!BoatSpeedMod.uiRounded) r = 0;
        r = Math.min(r, Math.min(w, h) / 2);
        if (r <= 0) {
            c.fill(x, y, x + w, y + h, color);
            return;
        }
        c.fill(x, y + r, x + w, y + h - r, color);
        for (int i = 0; i < r; i++) {
            double dy = r - i - 0.5;
            int inset = r - (int) Math.round(Math.sqrt(r * r - dy * dy));
            c.fill(x + inset, y + i, x + w - inset, y + i + 1, color);
            c.fill(x + inset, y + h - 1 - i, x + w - inset, y + h - i, color);
        }
    }

    private static void row(DrawContext c, MinecraftClient mc, int x, int w, int y, String label, String value, int vc) {
        text(c, mc, label, x + 10, y, 0xFFE6EDF7);
        textR(c, mc, value, x + w - 10, y, vc);
    }

    public static void render(DrawContext c, MinecraftClient mc) {
        if (mc.player == null || mc.options.hudHidden) return;
        if (!(racing || RaceBot.enabled)) return;

        final int W = 158, H = 214;
        int x = mc.getWindow().getScaledWidth() - W - 8, y = 8;
        rr(c, x - 1, y - 1, W + 2, H + 2, 6, 0xFF1E2A3A);
        rr(c, x, y, W, H, 6, 0xE60E1420);

        long ms = raceMs();
        int lap = Math.min(LAPS, lapsDone + 1);
        int n = Math.max(1, racers.size());

        // plakietka pozycji + okrążenie
        rr(c, x + 8, y + 7, 62, 14, 4, 0xFF15483F);
        text(c, mc, "POZ. " + Math.min(rank, n) + "/" + n, x + 13, y + 9, 0xFF4ADE80);
        textR(c, mc, "OKR. " + lap + "/" + LAPS, x + W - 10, y + 9, 0xFFE6EDF7);

        // czas
        c.getMatrices().push();
        c.getMatrices().translate((float) (x + 10), (float) (y + 26), 0f);
        c.getMatrices().scale(1.5f, 1.5f, 1f);
        text(c, mc, fmt(ms), 0, 0, 0xFFFFFFFF);
        c.getMatrices().pop();
        textR(c, mc, "CZAS", x + W - 10, y + 32, 0xFF8FA3BF);

        int ry = y + 50;
        row(c, mc, x, W, ry, "Rekord", RaceBot.bestRaceMs > 0 ? fmt(RaceBot.bestRaceMs) : "—", 0xFFE6EDF7);
        String diff = "—";
        int dc = 0xFF8FA3BF;
        if (RaceBot.bestRaceMs > 0 && lap1Len > 0 && moving) {
            double frac = Math.min(1.0, (myDist - baseDist) / (lap1Len * LAPS));
            double d = (ms - RaceBot.bestRaceMs * frac) / 1000.0;
            diff = String.format("%+.2f s", d);
            dc = d > 0 ? 0xFFFF6B6B : 0xFF4ADE80;
        }
        row(c, mc, x, W, ry + 13, "Do rekordu", diff, dc);
        row(c, mc, x, W, ry + 26, "Prędkość", String.format("%.1f bl/s", speedBs), 0xFFE6EDF7);
        double sf = Math.max(0, Math.min(1, speedBs / (BoatSpeedMod.MAX_SPEED * 20.0)));
        c.fill(x + 10, ry + 40, x + W - 10, ry + 43, 0xFF223044);
        c.fill(x + 10, ry + 40, x + 10 + (int) ((W - 20) * sf), ry + 43, 0xFF3EE6D0);

        c.fill(x + 8, ry + 49, x + W - 8, ry + 50, 0xFF1E2A3A);
        row(c, mc, x, W, ry + 55, "Najbliższy", nearest >= 0 ? String.format("%.1f bl", nearest) : "—", 0xFFE6EDF7);
        row(c, mc, x, W, ry + 68, "Przewaga", Double.isNaN(lead) ? "—" : String.format("+%.1f bl", lead), 0xFF4ADE80);
        row(c, mc, x, W, ry + 81, "Kontakty", String.valueOf(contacts), 0xFFE6EDF7);

        c.fill(x + 8, ry + 96, x + W - 8, ry + 97, 0xFF1E2A3A);
        text(c, mc, "Skarpety", x + 10, ry + 102, 0xFFFFFFFF);
        textR(c, mc, RaceBot.sockCollected + " / " + RaceBot.sockLimit, x + W - 10, ry + 102, 0xFFFFB454);
        double kf = RaceBot.sockLimit > 0 ? Math.max(0, Math.min(1, RaceBot.sockCollected / (double) RaceBot.sockLimit)) : 0;
        c.fill(x + 10, ry + 115, x + W - 10, ry + 118, 0xFF223044);
        c.fill(x + 10, ry + 115, x + 10 + (int) ((W - 20) * kf), ry + 118, 0xFFFFB454);
        row(c, mc, x, W, ry + 123, "W EQ", String.valueOf(RaceBot.sockInEq), 0xFFE6EDF7);
        row(c, mc, x, W, ry + 136, "Do limitu", String.valueOf(Math.max(0, RaceBot.sockLimit - RaceBot.sockCollected)), 0xFFE6EDF7);

        if (RaceBot.enabled) text(c, mc, "Bot: " + RaceBot.status, x + 10, ry + 153, 0xFF8FA3BF);
    }
}
