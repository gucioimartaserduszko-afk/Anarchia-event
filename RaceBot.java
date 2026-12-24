package pl.boatspeed;

import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.entity.decoration.DisplayEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.entity.vehicle.AbstractBoatEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * Pełny automat wyścigów łodzi:
 * szukaj Mikołaja -> idź do niego (A*) -> kliknij prawym -> poczekalnia -> wsiadasz do łódki (AUTO jedzie sam)
 * -> koniec wyścigu (serwer wyrzuca do strefy) -> znowu do Mikołaja. Zlicza skarpety (item eventowy) i staje na limicie.
 */
public class RaceBot {
    public enum State { OFF, SEARCH, WALK, JOINING, LOBBY, RACING, END }

    public static boolean enabled = false;
    public static State state = State.OFF;
    public static String status = "wyłączony";
    public static String npcName = "wyscigi lodek,wyscig lodek,mikolaj"; // fragmenty nazw NPC/hologramu (po przecinku, małe litery bez ogonków)
    public static boolean npcSet = false;       // zapisana pozycja NPC (przycisk "Ustaw NPC")
    public static double npcX, npcY, npcZ;
    public static String webhookUrl = "";
    public static boolean webhookOn = true;
    private static boolean fullNotified = false;
    private static int walkTick = 0;
    public static String sockKey = "skarpet";   // fragment nazwy itemu eventowego
    public static int sockLimit = 500;
    public static int sockCollected = 0;
    public static int sockInEq = 0;
    public static int racesDone = 0;
    public static long bestRaceMs = 0;

    private static final String[] GUI_KEYWORDS = {"wyscig", "lodk", "lodz", "dolacz", "graj"};
    private static final int RADIUS = 60;

    private static Entity target;
    private static final List<BlockPos> path = new ArrayList<>();
    private static int pathIdx, repath, stuck, stuckStreak, arriveTicks, attempts, joinTicks, lobbyTicks;
    private static int notMounted, endTicks, guiTicks, guiCool, searchTicks, autoRestarts, restartCool, sockTick;
    private static int joinRetryTicks, joinRetryCount;
    public static double npcAimDy = 1.0;     // wysokość punktu celowania nad pozycją zapisanego NPC (klatka piersiowa)
    public static String npcEntName = "";    // nazwa zapisanego NPC (do odróżnienia od graczy w tłumie)
    private static int useTicks = 0;
    private static java.lang.reflect.Method textGetter;
    private static boolean textGetterTried = false;
    private static int lastSock = -1;
    private static boolean keysDown = false;
    private static Vec3d lastPos = Vec3d.ZERO, joinPos = Vec3d.ZERO, goalPos = Vec3d.ZERO;

    // ---------- sterowanie ----------

    public static void toggle() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (enabled) {
            disable(mc, "Full auto wyłączony");
            return;
        }
        if (sockCollected >= sockLimit) {
            BoatSpeedMod.msg(mc, "Limit skarpet osiągnięty (" + sockCollected + "/" + sockLimit + ") - zresetuj licznik w menu");
            return;
        }
        if (!License.require(mc)) return;
        enabled = true;
        resetWalk();
        state = State.SEARCH;
        status = "szukam NPC";
        BoatSpeedMod.msg(mc, "Full auto włączony");
    }

    private static void disable(MinecraftClient mc, String message) {
        enabled = false;
        state = State.OFF;
        status = "wyłączony";
        release(mc);
        releaseUse(mc);
        path.clear();
        if (message != null) BoatSpeedMod.msg(mc, message);
    }

    public static void onDisconnect() {
        if (enabled) {
            state = State.SEARCH;
            resetWalk();
        }
    }

    public static void resetCounters() {
        sockCollected = 0;
        racesDone = 0;
        BoatSpeedMod.saveSettings();
    }

    private static void resetWalk() {
        path.clear();
        pathIdx = 0;
        repath = 0;
        stuck = 0;
        stuckStreak = 0;
        arriveTicks = 0;
        attempts = 0;
        searchTicks = 0;
        target = null;
    }

    // ---------- klawisze ----------

    private static void keys(MinecraftClient mc, boolean fwd, boolean jump, boolean sprint) {
        mc.options.forwardKey.setPressed(fwd);
        mc.options.jumpKey.setPressed(jump);
        mc.options.sprintKey.setPressed(sprint);
        keysDown = true;
    }

    private static void release(MinecraftClient mc) {
        if (!keysDown) return;
        mc.options.forwardKey.setPressed(false);
        mc.options.jumpKey.setPressed(false);
        mc.options.sprintKey.setPressed(false);
        keysDown = false;
    }

    // ---------- tick ----------

    public static void tick(MinecraftClient mc) {
        if (mc.player == null || mc.world == null) return;
        updateSocks(mc);
        RaceHud.tick(mc);
        if (!enabled) return;
        if (useTicks > 0 && state != State.WALK) releaseUse(mc);

        boolean mounted = mc.player.getVehicle() instanceof AbstractBoatEntity;
        if (mounted && state != State.RACING) enterRacing(mc);

        switch (state) {
            case SEARCH -> doSearch(mc);
            case WALK -> doWalk(mc);
            case JOINING -> doJoining(mc, mounted);
            case LOBBY -> doLobby(mc);
            case RACING -> doRacing(mc, mounted);
            case END -> doEnd(mc);
            default -> {
            }
        }
    }

    // ---------- skarpety ----------

    static String norm(String s) {
        if (s == null) return "";
        String t = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        t = t.replace('ł', 'l').replace('Ł', 'L');
        return t.toLowerCase(Locale.ROOT);
    }

    private static void updateSocks(MinecraftClient mc) {
        if ((sockTick++ % 10) != 0) return;
        int c = 0;
        PlayerInventory inv = mc.player.getInventory();
        for (int i = 0; i < inv.size(); i++) {
            ItemStack s = inv.getStack(i);
            if (!s.isEmpty() && norm(s.getName().getString()).contains(sockKey)) c += s.getCount();
        }
        if (lastSock >= 0 && c > lastSock) {
            sockCollected += c - lastSock;
            BoatSpeedMod.saveSettings();
        }
        lastSock = c;
        sockInEq = c;

        boolean full = inv.getEmptySlot() == -1;
        if (enabled && full && !fullNotified) {
            fullNotified = true;
            BoatSpeedMod.log("Ekwipunek jest pełny");
            Webhook.send("Ekwipunek jest pełny. Skarpety: " + sockCollected + "/" + sockLimit + ", wyścigów: " + racesDone + ".");
        } else if (!full) {
            fullNotified = false;
        }
    }

    // ---------- stany ----------

    private static void doSearch(MinecraftClient mc) {
        if (handleGui(mc)) return;
        release(mc);
        target = findNpc(mc);
        if (target == null && !npcSet) {
            status = "szukam NPC (Wyścigi łódek)";
            if (++searchTicks % 200 == 1) BoatSpeedMod.log("Bot: nie widzę NPC \"Wyścigi łódek\" (użyj Ustaw NPC)");
            return;
        }
        searchTicks = 0;
        path.clear();
        pathIdx = 0;
        repath = 0;
        stuck = 0;
        walkTick = 0;
        state = State.WALK;
    }

    private static Vec3d goal() {
        return target != null ? target.getPos() : new Vec3d(npcX, npcY, npcZ);
    }

    private static void doWalk(MinecraftClient mc) {
        if (handleGui(mc)) {
            release(mc);
            return;
        }
        ClientPlayerEntity p = mc.player;
        if ((walkTick++ % 10) == 0) {
            Entity e = findNpc(mc);
            if (e != null) target = e;
        }
        if (target != null && target.isRemoved()) target = null;
        if (target == null && !npcSet) {
            state = State.SEARCH;
            return;
        }
        Vec3d center = target != null ? aimPoint(mc, target) : new Vec3d(npcX, npcY + npcAimDy, npcZ);
        double dist = p.getEyePos().distanceTo(center);
        status = String.format("idę do NPC (%.0f bl.)", dist);

        if (dist <= 2.8) {
            release(mc);
            if (target == null) {
                status = "czekam na NPC";
                return;
            }
            lookAt(p, center);
            if (++arriveTicks >= 4) doInteract(mc);
            return;
        }
        arriveTicks = 0;
        useTicks = 0;

        Vec3d pos = p.getPos();
        double moved = Math.hypot(pos.x - lastPos.x, pos.z - lastPos.z);
        lastPos = pos;
        if (moved < 0.02) stuck++;
        else stuck = 0;

        boolean needPath = path.isEmpty() || pathIdx >= path.size() || --repath <= 0
                || goal().squaredDistanceTo(goalPos) > 6.0;
        if (stuck > 25) {
            stuck = 0;
            needPath = true;
            if (++stuckStreak > 4) {
                BoatSpeedMod.log("Bot: utknąłem w drodze, szukam od nowa");
                stuckStreak = 0;
                release(mc);
                state = State.SEARCH;
                return;
            }
        }
        if (needPath) {
            buildPath(mc);
            repath = 60;
        }
        followPath(mc);
    }

    private static void doInteract(MinecraftClient mc) {
        if (target == null) {
            state = State.SEARCH;
            status = "szukam właściwego NPC";
            return;
        }
        if (!useClick(mc, target)) return; // klik trwa kilka ticków (przytrzymanie prawego przycisku)
        arriveTicks = 0;
        attempts++;
        BoatSpeedMod.log("Bot: prawy klik w NPC");
        joinPos = mc.player.getPos();
        joinTicks = 0;
        joinRetryTicks = 0;
        joinRetryCount = 0;
        state = State.JOINING;
        status = "wchodzę do wyścigu";
    }

    /**
     * Prawdziwy prawy przycisk myszy ("użyj", jak przy jedzeniu): gdy celownik jest na NPC, przytrzymujemy klawisz
     * użycia na 2 ticki, więc gra wysyła dokładnie takie pakiety jak przy ręcznym kliknięciu (bez ataku i bez machania mieczem).
     * Gdy celownik nie trafia (np. ktoś stoi przed NPC), wysyłamy bezpośrednio interakcję z NPC.
     */
    private static boolean useClick(MinecraftClient mc, Entity npc) {
        Entity click = isHologramLike(npc) ? livingUnder(mc, npc.getPos(), 0.9, 4.2) : npc;
        if (useTicks == 0) {
            boolean onTarget = false;
            if (click != null && mc.crosshairTarget instanceof EntityHitResult ehr) {
                Entity ce = ehr.getEntity();
                onTarget = ce == click || (ce instanceof LivingEntity && !(ce instanceof ArmorStandEntity)
                        && ce.squaredDistanceTo(click) < 1.0);
            }
            if (onTarget) {
                mc.options.useKey.setPressed(true);
                useTicks = 1;
                return false;
            }
            interact(mc, click != null ? click : npc);
            return true;
        }
        if (++useTicks >= 3) {
            releaseUse(mc);
            return true;
        }
        return false;
    }

    private static void releaseUse(MinecraftClient mc) {
        if (useTicks > 0) mc.options.useKey.setPressed(false);
        useTicks = 0;
    }

    private static void doJoining(MinecraftClient mc, boolean mounted) {
        joinTicks++;
        if (handleGui(mc)) return;
        status = "kliknięto NPC — czekam na teleport / łódkę";
        release(mc); // po interakcji nie chodź dalej; serwer może teleportować z opóźnieniem
        if (mounted) return;

        // Teleport do poczekalni/spawnu to potwierdzenie, że klik zadziałał.
        if (mc.player.getPos().distanceTo(joinPos) > 12.0) {
            state = State.LOBBY;
            lobbyTicks = 0;
            BoatSpeedMod.log("Bot: teleport po kliknięciu NPC — czekam na start łódki");
            return;
        }

        // Nie wracaj od razu do SEARCH po 5 s: NPC/serwer potrafią odpowiedzieć z opóźnieniem.
        // Ponawiaj standardowy prawy klik w NPC co ~4 s, stojąc w miejscu.
        if (++joinRetryTicks >= 80 && joinRetryCount < 6) {
            joinRetryTicks = 0;
            joinRetryCount++;
            Entity e = findNpc(mc);
            if (e != null && mc.player.getEyePos().distanceTo(aimPoint(mc, e)) <= 3.2) {
                lookAt(mc.player, aimPoint(mc, e));
                boolean ok = interact(mc, e);
                BoatSpeedMod.log("Bot: ponowny prawy klik NPC " + joinRetryCount + "/6" + (ok ? "" : " (brak potwierdzenia klienta)"));
            }
        }
        if (joinTicks > 1200) { // minuta bez teleportu/wejścia — dopiero wtedy ponów cykl
            BoatSpeedMod.log("Bot: brak reakcji serwera przez 60 s, ponawiam szukanie NPC");
            attempts = 0;
            state = State.SEARCH;
        }
    }

    private static void doLobby(MinecraftClient mc) {
        lobbyTicks++;
        status = "poczekalnia (" + (lobbyTicks / 20) + " s)";
        release(mc);
        if (handleGui(mc)) return;
        // wróciliśmy w okolice Mikołaja (np. wyścig zakończył się bez nas)
        if (lobbyTicks > 100 && lobbyTicks % 20 == 0 && mc.player.getPos().distanceTo(joinPos) < 20) {
            BoatSpeedMod.log("Bot: wróciłem do strefy");
            state = State.SEARCH;
            return;
        }
        if (lobbyTicks > 6000) state = State.SEARCH; // 5 minut bez startu
    }

    private static void enterRacing(MinecraftClient mc) {
        state = State.RACING;
        notMounted = 0;
        autoRestarts = 0;
        restartCool = 0;
        release(mc);
        path.clear();
        BoatSpeedMod.following = false;
        AutoPilot.begin(mc, false);
        AutoPilot.grace = 600; // odliczanie / start: nie panikuj, że łódka stoi
        AutoPilot.launch = 80; // na początku jedź prosto przed siebie
        RaceHud.startRace(mc);
        BoatSpeedMod.log("Bot: wyścig rozpoczęty");
    }

    private static void doRacing(MinecraftClient mc, boolean mounted) {
        if (mounted) {
            notMounted = 0;
            status = "wyścig";
            if (restartCool > 0) restartCool--;
            if (!AutoPilot.active && restartCool == 0) {
                if (++autoRestarts <= 40) {
                    AutoPilot.begin(mc, false);
                    AutoPilot.grace = 100;
                    BoatSpeedMod.log("Bot: AUTO wznowione");
                }
                restartCool = 40;
            }
        } else if (++notMounted > 60) {
            endRace(mc);
        }
    }

    private static void endRace(MinecraftClient mc) {
        AutoPilot.stop(mc, null);
        RaceHud.endRace();
        racesDone++;
        BoatSpeedMod.saveSettings();
        BoatSpeedMod.log("Bot: wyścig zakończony (#" + racesDone + ")");
        state = State.END;
        endTicks = 0;
        status = "wyścig zakończony";
    }

    private static void doEnd(MinecraftClient mc) {
        if (++endTicks <= 60) return;
        if (sockCollected >= sockLimit) {
            Webhook.send("Osiągnięto limit skarpet: " + sockCollected + "/" + sockLimit + ". Full auto wyłączony. Wyścigów: " + racesDone + ".");
            disable(mc, "Limit skarpet osiągnięty - Full auto wyłączony");
            return;
        }
        resetWalk();
        state = State.SEARCH;
    }

    // ---------- NPC ----------

    private static boolean isRealPlayer(MinecraftClient mc, Entity e) {
        return e instanceof PlayerEntity && mc.getNetworkHandler() != null
                && mc.getNetworkHandler().getPlayerListEntry(e.getUuid()) != null;
    }

    private static boolean nameMatches(String n) {
        for (String k : npcName.split(",")) {
            String kk = norm(k).trim();
            if (!kk.isEmpty() && n.contains(kk)) return true;
        }
        return false;
    }

    private static boolean isHologramLike(Entity e) {
        return e instanceof ArmorStandEntity || e instanceof DisplayEntity;
    }

    /** Tekst hologramu: nazwa armor standa albo treść Text Display (przez mapowania, bo getter jest prywatny). */
    private static String textOf(Entity e) {
        String n = norm(e.getName().getString());
        if (e.getCustomName() != null) n += " " + norm(e.getCustomName().getString());
        if (e instanceof DisplayEntity.TextDisplayEntity) {
            try {
                if (!textGetterTried) {
                    textGetterTried = true;
                    String mn = FabricLoader.getInstance().getMappingResolver().mapMethodName(
                            "intermediary", "net.minecraft.class_8123", "method_48915", "()Lnet/minecraft/class_2561;");
                    java.lang.reflect.Method m = DisplayEntity.TextDisplayEntity.class.getDeclaredMethod(mn);
                    m.setAccessible(true);
                    textGetter = m;
                }
                if (textGetter != null) {
                    Object o = textGetter.invoke(e);
                    if (o instanceof Text t) n += " " + norm(t.getString());
                }
            } catch (Throwable ignored) {
                // brak dostępu do tekstu - zostaje samo dopasowanie po nazwie / zapisanej pozycji
            }
        }
        return n;
    }

    /** Żywa istota (nie hologram) tuż pod punktem hologramu: NPC stoi pod napisem, a nie obok. */
    private static Entity livingUnder(MinecraftClient mc, Vec3d holo, double maxH, double maxBelow) {
        Entity best = null;
        double bs = Double.MAX_VALUE;
        for (Entity e : mc.world.getEntities()) {
            if (e == mc.player || e instanceof ArmorStandEntity || !(e instanceof LivingEntity)) continue;
            double h = Math.hypot(e.getX() - holo.x, e.getZ() - holo.z);
            double below = holo.y - e.getY();
            if (h > maxH || below < 0.3 || below > maxBelow) continue;
            double sc = h + (isRealPlayer(mc, e) ? 0.8 : 0.0);
            if (sc < bs) {
                bs = sc;
                best = e;
            }
        }
        return best;
    }

    /** Żywa istota (nie hologram) przy zapisanym punkcie; preferuje tę o zapisanej nazwie i nie-gracza z tab-listy. */
    private static Entity livingNear(MinecraftClient mc, Vec3d pos, double maxH) {
        Entity best = null;
        double bs = Double.MAX_VALUE;
        for (Entity e : mc.world.getEntities()) {
            if (e == mc.player || e instanceof ArmorStandEntity || !(e instanceof LivingEntity)) continue;
            double h = Math.hypot(e.getX() - pos.x, e.getZ() - pos.z);
            if (h > maxH || Math.abs(e.getY() - pos.y) > 2.5) continue;
            double sc = h + (isRealPlayer(mc, e) ? 0.8 : 0.0);
            if (!npcEntName.isEmpty() && npcEntName.equals(e.getName().getString())) sc -= 2.0;
            if (sc < bs) {
                bs = sc;
                best = e;
            }
        }
        return best;
    }

    /** Punkt celowania: klatka piersiowa NPC (nie hologram nad głową). */
    private static Vec3d aimPoint(MinecraftClient mc, Entity e) {
        if (isHologramLike(e) || e.getHeight() < 0.6f) {
            Entity under = livingUnder(mc, e.getPos(), 0.9, 4.2);
            if (under != null) e = under;
            else return new Vec3d(e.getX(), e.getY() - 1.2, e.getZ());
        }
        Box b = e.getBoundingBox();
        return new Vec3d((b.minX + b.maxX) / 2, b.minY + (b.maxY - b.minY) * 0.6, (b.minZ + b.maxZ) / 2);
    }

    private static Entity findNpc(MinecraftClient mc) {
        if (npcSet) { // zapisana pozycja: żywa istota tuż przy niej (nie hologram, nie dowolny obiekt)
            return livingNear(mc, new Vec3d(npcX, npcY, npcZ), 1.8);
        }
        Entity holo = null, direct = null;
        double hd = Double.MAX_VALUE, dd = Double.MAX_VALUE;
        for (Entity e : mc.world.getEntities()) {
            if (e == mc.player || !nameMatches(textOf(e))) continue;
            double d = e.squaredDistanceTo(mc.player);
            if (isHologramLike(e)) {
                if (d < hd) {
                    hd = d;
                    holo = e;
                }
            } else if (e instanceof LivingEntity && !isRealPlayer(mc, e) && d < dd) {
                dd = d;
                direct = e;
            }
        }
        if (direct != null) return direct;
        if (holo != null) {
            Entity npc = livingUnder(mc, holo.getPos(), 0.9, 4.2);
            return npc != null ? npc : holo;
        }
        return null;
    }

    /** Przycisk "Ustaw NPC": z celownika (promień), potem po napisie nad NPC, potem najbliższy w 6 blokach. */
    public static void setNpc(MinecraftClient mc) {
        if (mc.player == null || mc.world == null) return;
        Entity e = mc.targetedEntity;
        if (e == null || e == mc.player || e instanceof ArmorStandEntity || !(e instanceof LivingEntity)) e = null;
        if (e == null) { // promień z celownika przez hitboxy istot
            Vec3d eye = mc.player.getEyePos();
            Vec3d end = eye.add(mc.player.getRotationVec(1.0f).multiply(8.0));
            double bd = Double.MAX_VALUE;
            for (Entity c : mc.world.getEntities()) {
                if (c == mc.player || c instanceof ArmorStandEntity || !(c instanceof LivingEntity)) continue;
                java.util.Optional<Vec3d> hit = c.getBoundingBox().expand(0.25).raycast(eye, end);
                if (hit.isEmpty()) continue;
                double d = eye.distanceTo(hit.get()) + (isRealPlayer(mc, c) ? 1.5 : 0.0);
                if (d < bd) {
                    bd = d;
                    e = c;
                }
            }
        }
        if (e == null) { // po napisie nad NPC
            Entity f = null;
            double fd = Double.MAX_VALUE;
            for (Entity c : mc.world.getEntities()) {
                if (c == mc.player || !isHologramLike(c) || !nameMatches(textOf(c))) continue;
                double d = c.squaredDistanceTo(mc.player);
                if (d < fd) {
                    fd = d;
                    f = c;
                }
            }
            if (f != null) e = livingUnder(mc, f.getPos(), 0.9, 4.2);
        }
        if (e == null) { // najbliższy nie-gracz w 6 blokach
            double bd = 36.0;
            for (Entity c : mc.world.getEntities()) {
                if (c == mc.player || c instanceof ArmorStandEntity || !(c instanceof LivingEntity) || isRealPlayer(mc, c)) continue;
                double d = c.squaredDistanceTo(mc.player);
                if (d < bd) {
                    bd = d;
                    e = c;
                }
            }
        }
        if (e == null) {
            BoatSpeedMod.msg(mc, "Nie widzę NPC - stań przed nim i patrz na niego (celownik na NPC)");
            return;
        }
        Vec3d p = e.getPos();
        npcX = p.x;
        npcY = p.y;
        npcZ = p.z;
        npcAimDy = e.getHeight() * 0.6;
        npcEntName = e.getName().getString();
        npcSet = true;
        BoatSpeedMod.saveSettings();
        BoatSpeedMod.msg(mc, "NPC zapisany: " + npcEntName + " (" + (int) p.x + ", " + (int) p.y + ", " + (int) p.z + ")");
    }

    /** Ramka do podświetlenia NPC (rysowana w TrailRenderer), gdy bot idzie do niego. */
    public static Box highlight() {
        if (!enabled || !(state == State.SEARCH || state == State.WALK || state == State.JOINING)) return null;
        if (target != null && !target.isRemoved()) {
            Box hb = target.getBoundingBox();
            if (hb.getLengthY() < 0.6) hb = new Box(target.getX() - 0.4, target.getY() - 2.0, target.getZ() - 0.4,
                    target.getX() + 0.4, target.getY() - 0.1, target.getZ() + 0.4);
            return hb.expand(0.15);
        }
        if (npcSet) return new Box(npcX - 0.4, npcY, npcZ - 0.4, npcX + 0.4, npcY + 1.9, npcZ + 0.4);
        return null;
    }

    /** Linia od gracza do NPC (po wyznaczonej trasie). */
    public static List<BoatSpeedMod.Frame> walkLine(MinecraftClient mc) {
        List<BoatSpeedMod.Frame> l = new ArrayList<>();
        if (!enabled || state != State.WALK || mc.player == null) return l;
        Vec3d pp = mc.player.getPos();
        l.add(new BoatSpeedMod.Frame(pp.x, pp.y + 0.1, pp.z, 0f));
        for (int i = Math.max(0, pathIdx); i < path.size(); i++) {
            BlockPos b = path.get(i);
            l.add(new BoatSpeedMod.Frame(b.getX() + 0.5, b.getY() + 0.1, b.getZ() + 0.5, 0f));
        }
        Vec3d g = goal();
        l.add(new BoatSpeedMod.Frame(g.x, g.y + 0.1, g.z, 0f));
        return l;
    }

    /** Bezpośrednia interakcja z istotą (prawy klik), bez machania ręką jak przy ataku. */
    private static boolean interact(MinecraftClient mc, Entity e) {
        if (mc.player == null || mc.interactionManager == null || e == null || e.isRemoved()) return false;
        Vec3d hit = aimPoint(mc, e);
        lookAt(mc.player, hit);
        EntityHitResult hr = new EntityHitResult(e, hit);
        ActionResult r = mc.interactionManager.interactEntityAtLocation(mc.player, e, hr, Hand.MAIN_HAND);
        if (!r.isAccepted()) r = mc.interactionManager.interactEntity(mc.player, e, Hand.MAIN_HAND);
        return r.isAccepted();
    }

    /** Menu po kliknięciu w Mikołaja: klika pozycję pasującą do słów kluczowych (wyścig, łódki, dołącz...). */
    private static boolean handleGui(MinecraftClient mc) {
        ClientPlayerEntity p = mc.player;
        if (mc.currentScreen == null || p.currentScreenHandler == p.playerScreenHandler) {
            guiTicks = 0;
            return false;
        }
        ScreenHandler h = p.currentScreenHandler;
        guiTicks++;
        if (guiTicks < 8) return true;
        if (guiCool > 0) {
            guiCool--;
            return true;
        }
        for (Slot s : h.slots) {
            ItemStack st = s.getStack();
            if (st.isEmpty()) continue;
            String n = norm(st.getName().getString());
            for (String k : GUI_KEYWORDS) {
                if (n.contains(k)) {
                    mc.interactionManager.clickSlot(h.syncId, s.id, 0, SlotActionType.PICKUP, p);
                    BoatSpeedMod.log("Bot: kliknięto w menu \"" + st.getName().getString() + "\"");
                    guiCool = 40;
                    return true;
                }
            }
        }
        if (guiTicks > 120) {
            p.closeHandledScreen();
            BoatSpeedMod.log("Bot: menu bez pasującej pozycji - zamykam");
            guiTicks = 0;
        }
        return true;
    }

    // ---------- chodzenie (A*) ----------

    private static void lookAt(ClientPlayerEntity p, Vec3d c) {
        Vec3d e = p.getEyePos();
        double dx = c.x - e.x, dy = c.y - e.y, dz = c.z - e.z;
        double h = Math.hypot(dx, dz);
        p.setYaw((float) Math.toDegrees(Math.atan2(-dx, dz)));
        p.setPitch((float) -Math.toDegrees(Math.atan2(dy, h)));
    }

    private static boolean passable(ClientWorld w, int x, int y, int z) {
        BlockPos p = new BlockPos(x, y, z);
        BlockState st = w.getBlockState(p);
        return st.getCollisionShape(w, p).isEmpty() && st.getFluidState().isEmpty();
    }

    private static boolean solidFloor(ClientWorld w, int x, int y, int z) {
        BlockPos p = new BlockPos(x, y, z);
        return !w.getBlockState(p).getCollisionShape(w, p).isEmpty();
    }

    private static boolean standable(ClientWorld w, int x, int y, int z) {
        return passable(w, x, y, z) && passable(w, x, y + 1, z) && solidFloor(w, x, y - 1, z);
    }

    private static final class Node {
        final int x, y, z;
        double g, f;
        Node parent;
        boolean closed;

        Node(int x, int y, int z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }

    private static double h(Node n, Vec3d goal) {
        return Math.hypot(n.x + 0.5 - goal.x, n.z + 0.5 - goal.z) + 0.3 * Math.abs(n.y - goal.y);
    }

    /** Wysokość, na którą można wejść z węzła cur na (nx,nz): ten sam poziom, skok o 1 w górę lub zejście do 3 w dół. */
    private static int stepY(ClientWorld w, Node cur, int nx, int nz) {
        if (standable(w, nx, cur.y, nz)) return cur.y;
        if (passable(w, cur.x, cur.y + 2, cur.z) && standable(w, nx, cur.y + 1, nz)) return cur.y + 1;
        if (!passable(w, nx, cur.y + 1, nz)) return Integer.MIN_VALUE;
        for (int d = 1; d <= 3; d++) {
            int yy = cur.y - d;
            if (!passable(w, nx, yy + 1, nz)) break;
            if (standable(w, nx, yy, nz)) return yy;
        }
        return Integer.MIN_VALUE;
    }

    private static List<BlockPos> findPath(ClientWorld w, BlockPos s, Vec3d goal) {
        Map<Long, Node> all = new HashMap<>();
        PriorityQueue<Node> open = new PriorityQueue<>(Comparator.comparingDouble((Node n) -> n.f));
        Node sn = new Node(s.getX(), s.getY(), s.getZ());
        sn.f = h(sn, goal);
        all.put(BlockPos.asLong(sn.x, sn.y, sn.z), sn);
        open.add(sn);
        Node best = sn;
        double bestH = sn.f;
        int exp = 0;
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
        while (!open.isEmpty() && exp < 9000) {
            Node cur = open.poll();
            if (cur.closed) continue;
            cur.closed = true;
            exp++;
            double hc = h(cur, goal);
            if (hc < bestH) {
                bestH = hc;
                best = cur;
            }
            if (Math.hypot(cur.x + 0.5 - goal.x, cur.z + 0.5 - goal.z) <= 2.0 && Math.abs(cur.y - goal.y) <= 2.5) {
                best = cur;
                break;
            }
            for (int[] d : dirs) {
                int nx = cur.x + d[0], nz = cur.z + d[1];
                if (Math.abs(nx - s.getX()) > RADIUS || Math.abs(nz - s.getZ()) > RADIUS) continue;
                if (d[0] != 0 && d[1] != 0) { // ścięcie rogu tylko gdy oba sąsiednie pola są wolne
                    if (!passable(w, cur.x + d[0], cur.y, cur.z) || !passable(w, cur.x + d[0], cur.y + 1, cur.z)
                            || !passable(w, cur.x, cur.y, cur.z + d[1]) || !passable(w, cur.x, cur.y + 1, cur.z + d[1])) {
                        continue;
                    }
                }
                int ny = stepY(w, cur, nx, nz);
                if (ny == Integer.MIN_VALUE) continue;
                double cost = (d[0] != 0 && d[1] != 0 ? 1.414 : 1.0) + (ny > cur.y ? 0.6 : 0.0) + (ny < cur.y ? 0.2 * (cur.y - ny) : 0.0);
                long key = BlockPos.asLong(nx, ny, nz);
                Node nn = all.get(key);
                double ng = cur.g + cost;
                if (nn == null) {
                    nn = new Node(nx, ny, nz);
                    all.put(key, nn);
                } else if (nn.closed || ng >= nn.g) {
                    continue;
                }
                nn.g = ng;
                nn.f = ng + h(nn, goal);
                nn.parent = cur;
                open.add(nn);
            }
        }
        LinkedList<BlockPos> out = new LinkedList<>();
        for (Node n = best; n != null && n.parent != null; n = n.parent) out.addFirst(new BlockPos(n.x, n.y, n.z));
        return out;
    }

    private static void buildPath(MinecraftClient mc) {
        ClientWorld w = mc.world;
        ClientPlayerEntity p = mc.player;
        BlockPos start = p.getBlockPos();
        for (int dy : new int[]{0, -1, 1, -2}) {
            if (standable(w, start.getX(), start.getY() + dy, start.getZ())) {
                start = new BlockPos(start.getX(), start.getY() + dy, start.getZ());
                break;
            }
        }
        goalPos = goal();
        List<BlockPos> found = findPath(w, start, goalPos);
        path.clear();
        path.addAll(found);
        pathIdx = 0;
    }

    private static void followPath(MinecraftClient mc) {
        ClientPlayerEntity p = mc.player;
        double tx, tz, ty;
        if (!path.isEmpty() && pathIdx < path.size()) {
            // wyprzedzanie: jeśli następny węzeł jest bliżej, przeskocz obecny
            while (pathIdx + 1 < path.size()) {
                BlockPos a = path.get(pathIdx), b = path.get(pathIdx + 1);
                double da = Math.hypot(a.getX() + 0.5 - p.getX(), a.getZ() + 0.5 - p.getZ());
                double db = Math.hypot(b.getX() + 0.5 - p.getX(), b.getZ() + 0.5 - p.getZ());
                if (db < da && Math.abs(b.getY() - p.getY()) < 1.5) pathIdx++;
                else break;
            }
            BlockPos t = path.get(pathIdx);
            tx = t.getX() + 0.5;
            tz = t.getZ() + 0.5;
            ty = t.getY();
            if (Math.hypot(tx - p.getX(), tz - p.getZ()) < 0.4 && Math.abs(p.getY() - ty) < 1.5) pathIdx++;
        } else {
            Vec3d g = goal();
            tx = g.x;
            tz = g.z;
            ty = g.y;
        }
        double dx = tx - p.getX(), dz = tz - p.getZ();
        float want = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float cur = p.getYaw();
        float diff = MathHelper.wrapDegrees(want - cur);
        p.setYaw(cur + MathHelper.clamp(diff, -35f, 35f));
        p.setPitch(MathHelper.clamp(p.getPitch() * 0.8f, -30f, 30f));
        boolean facing = Math.abs(diff) < 60f;
        boolean jump = p.isOnGround() && (ty > p.getY() + 0.6 || p.horizontalCollision);
        keys(mc, facing, jump, facing && Math.hypot(dx, dz) > 3.0);
    }
}
