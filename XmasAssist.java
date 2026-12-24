package pl.boatspeed;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.hud.InGameHud;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.text.Text;
import net.minecraft.util.math.Vec3d;

import java.lang.reflect.Field;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Pomoc do minigry "Kto ukradł święta?" - TYLKO rzeczy, które nie dotyczą walki z innym graczem:
 * - pokazuje Twoją własną rolę (to, co i tak serwer Ci już pokazał napisem na ekranie),
 * - podświetla leżące złoto i liczy je do celu (10),
 * - zapisuje NPC wejścia do gry i pokazuje Ci kierunek/odległość do niego, bez automatycznego chodzenia.
 * Świadomie NIE pokazuje, kto jest Grinchem, i NIE pomaga celować w innego gracza - to by psuło
 * sens gry (Grinch ma być ukryty) i było nieuczciwe wobec innych graczy.
 */
public class XmasAssist {
    public static boolean enabled = false;
    public static boolean showRole = true;
    public static boolean highlightGold = true;
    public static boolean npcSet = false;
    public static double npcX, npcY, npcZ;
    public static String npcName = "kto ukradl swieta";
    public static String goldKey = "zloto";

    public static String role = "";      // np. "Mieszkaniec", "Grinch", "Elf detektyw" - z napisu na ekranie
    public static int goldSeen = 0;
    public static int goldGoal = 10;

    private static Field titleField, subtitleField;
    private static boolean fieldsTried = false;
    private static String lastTitleText = "";

    private static String norm(String s) {
        if (s == null) return "";
        String t = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return t.toLowerCase(Locale.ROOT);
    }

    public static void tick(MinecraftClient mc) {
        if (!enabled || mc.player == null || mc.world == null) return;
        if (showRole) readRoleFromTitle(mc);
        if (highlightGold) countGold(mc);
    }

    /**
     * Rola jest i tak pokazywana Tobie przez serwer wielkim napisem na środku ekranu ("title"/"subtitle") -
     * tu tylko odczytujemy ten sam tekst, żeby pokazać go też w małym GUI. Pola title/subtitle w InGameHud
     * są prywatne, więc sięgamy po nie refleksją (mapowanie nazw przez Fabric Loader, bez Mixinów).
     */
    private static void readRoleFromTitle(MinecraftClient mc) {
        try {
            if (!fieldsTried) {
                fieldsTried = true;
                var mr = FabricLoader.getInstance().getMappingResolver();
                String tf = mr.mapFieldName("intermediary", "net.minecraft.class_329", "field_2016", "Lnet/minecraft/class_2561;");
                String sf = mr.mapFieldName("intermediary", "net.minecraft.class_329", "field_2039", "Lnet/minecraft/class_2561;");
                titleField = InGameHud.class.getDeclaredField(tf);
                titleField.setAccessible(true);
                subtitleField = InGameHud.class.getDeclaredField(sf);
                subtitleField.setAccessible(true);
            }
            if (titleField == null) return;
            Object t = titleField.get(mc.inGameHud);
            Object st = subtitleField.get(mc.inGameHud);
            String combined = norm((t instanceof Text tt ? tt.getString() : "") + " " + (st instanceof Text ts ? ts.getString() : ""));
            if (combined.isBlank() || combined.equals(lastTitleText)) return;
            lastTitleText = combined;
            if (combined.contains("jestes mieszkancem")) setRole("Mieszkaniec");
            else if (combined.contains("jestes grinchem")) setRole("Grinch");
            else if (combined.contains("jestes elfem detektywem") || combined.contains("elfem detektywem")) setRole("Elf detektyw");
        } catch (Throwable ignored) {
            // inna wersja gry / inne nazwy pól - rola po prostu się nie pokaże, reszta mody działa dalej
        }
    }

    private static void setRole(String r) {
        if (r.equals(role)) return;
        role = r;
        goldSeen = 0;
        BoatSpeedMod.log("Kto ukradł święta: Twoja rola - " + r);
    }

    private static void countGold(MinecraftClient mc) {
        int c = 0;
        final double rangeSq = 24.0 * 24.0;
        for (Entity e : mc.world.getEntities()) {
            if (e instanceof ItemEntity ie
                    && norm(ie.getStack().getName().getString()).contains(goldKey)
                    && ie.squaredDistanceTo(mc.player) <= rangeSq) {
                c++;
            }
        }
        // Liczba obiektów złota w promieniu 24 bloków, a nie serwerowy postęp zadania.
        goldSeen = c;
    }

    /** Ramki wokół leżącego złota w zasięgu widzenia (do narysowania przez TrailRenderer). */
    public static List<net.minecraft.util.math.Box> goldBoxes(MinecraftClient mc) {
        List<net.minecraft.util.math.Box> out = new ArrayList<>();
        if (!enabled || !highlightGold || mc.world == null) return out;
        for (Entity e : mc.world.getEntities()) {
            if (e instanceof ItemEntity ie && norm(ie.getStack().getName().getString()).contains(goldKey)) {
                out.add(ie.getBoundingBox().expand(0.25));
            }
        }
        return out;
    }

    /** Przycisk "Zapisz NPC": z celownika, inaczej najbliższa nie-gracz istota lub hologram z pasującym napisem. */
    public static void setNpc(MinecraftClient mc) {
        if (mc.player == null || mc.world == null) return;
        Entity e = mc.targetedEntity;
        if (e == null || e == mc.player) e = null;
        if (e == null) {
            double bd = Double.MAX_VALUE;
            for (Entity c : mc.world.getEntities()) {
                if (c == mc.player) continue;
                String n = norm(c.getName().getString());
                if (c.getCustomName() != null) n += " " + norm(c.getCustomName().getString());
                if (!n.contains(npcName)) continue;
                double d = c.squaredDistanceTo(mc.player);
                if (d < bd) {
                    bd = d;
                    e = c;
                }
            }
        }
        if (e == null) {
            BoatSpeedMod.msg(mc, "Nie widzę NPC \"Kto ukradł święta?\" - stań przy nim i patrz na niego");
            return;
        }
        Vec3d p = e.getPos();
        npcX = p.x;
        npcY = p.y;
        npcZ = p.z;
        npcSet = true;
        BoatSpeedMod.saveSettings();
        BoatSpeedMod.msg(mc, "NPC zapisany (" + (int) p.x + ", " + (int) p.y + ", " + (int) p.z + ")");
    }

    /** Kierunek i odległość do zapisanego NPC, do strzałki w małym GUI. */
    public static String directionText(MinecraftClient mc) {
        if (!npcSet || mc.player == null) return "Brak zapisanego NPC";
        double dx = npcX - mc.player.getX(), dz = npcZ - mc.player.getZ();
        double dist = Math.hypot(dx, dz);
        double rel = Math.toDegrees(Math.atan2(-dx, dz)) - mc.player.getYaw();
        while (rel > 180) rel -= 360;
        while (rel < -180) rel += 360;
        String dir;
        if (Math.abs(rel) < 20) dir = "przed Tobą";
        else if (Math.abs(rel) > 160) dir = "za Tobą";
        else dir = rel > 0 ? "w prawo" : "w lewo";
        return String.format("%.0f bl. (%s)", dist, dir);
    }
}
