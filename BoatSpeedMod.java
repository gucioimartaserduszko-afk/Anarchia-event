package pl.boatspeed;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.client.util.InputUtil;
import net.minecraft.entity.vehicle.AbstractBoatEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.text.Text;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.glfw.GLFW;

import java.io.InputStream;
import java.io.OutputStream;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Properties;
import java.util.List;

public class BoatSpeedMod implements ClientModInitializer {
    public static final double MIN_SPEED = 0.1, MAX_SPEED = 4.0;
    private static final int MAX_FRAMES = 72000;      // ~1h nagrania
    private static final double MAX_DISTANCE = 40.0;  // max odległość od trasy na starcie Follow
    private static final double LOOP_GAP = 25.0;      // max przerwa koniec->start, żeby jechać w pętli

    // ustawienia (GUI)
    public static boolean speedEnabled = false;
    public static boolean ghostWalls = false;
    public static boolean showTrail = true;
    public static boolean recording = false;
    public static boolean following = false;
    public static double speed = 1.0; // bloki na tick (1.0 = 20 bloków/s)
    public static int lapTarget = 3;  // ile okrążeń robi Follow (0 = bez końca)

    record Frame(double x, double y, double z, float yaw) {}

    /** Zapisana trasa z nazwą. */
    public static class Cfg {
        public String name;
        public final List<Frame> frames;
        Cfg(String name, List<Frame> frames) { this.name = name; this.frames = frames; }
    }

    public static final List<Cfg> configs = new ArrayList<>();
    public static int activeCfg = -1;          // która trasa jest wybrana (-1 = brak)
    public static boolean pendingRename = false; // po nagraniu: menu od razu pyta o nazwę
    public static boolean showParticles = false;

    // ----- wygląd menu (zakładka Motywy) -----
    public static int uiAccent = 3;          // 0 Turkus, 1 Fiolet, 2 Czerwień, 3 Niebieski, 4 Pomarańcz, 5 Różowy
    public static double uiOpacity = 0.92;   // nieprzezroczystość panelu (1 = pełne krycie); w menu jako Przezroczystość
    public static boolean uiRounded = true;  // zaokrąglone rogi
    public static boolean uiLight = false;   // jasny motyw
    public static double uiScale = 1.15;     // wielkość menu
    public static boolean uiFont = true;     // własna czcionka (Poppins)  // fioletowe cząsteczki wzdłuż trasy (zapasowy ślad)
    private static Path cfgFile;
    private static Path setFile;
    public static final List<String> history = new ArrayList<>(); // dziennik zdarzeń (zakładka Historia)
    private static int tickCounter = 0;

    static final List<Frame> frames = new ArrayList<>();
    private static int prog = 0;          // nieprzycięty indeks klatki (rośnie z każdym okrążeniem)
    private static int wraps = 0;         // ile okrążeń już skończone
    private static boolean followInit = false;
    private static boolean loopTrack = false;
    private static long recordStartNanos = 0;

    // Follow: model łódki i diagnostyka
    private static double decay = 0.98;   // ile prędkości zostaje po ticku (lód ~0.98), mierzone w locie
    private static boolean hasLast = false;
    private static double lastX, lastZ, lastCx, lastCz;
    private static double dbgDev = 0, dbgSpeed = 0;
    private static int lostTicks = 0;
    private static AbstractBoatEntity lastBoat = null;

    private static KeyBinding openGui, openCfgGui, nextCfg, toggleSpeed, toggleRecord, toggleFollow, toggleAuto, toggleBot, toggleXmas;

    @Override
    public void onInitializeClient() {
        openGui = reg("key.boatspeed.gui", GLFW.GLFW_KEY_RIGHT_SHIFT);
        openCfgGui = reg("key.boatspeed.configs", GLFW.GLFW_KEY_UNKNOWN);
        nextCfg = reg("key.boatspeed.nextcfg", GLFW.GLFW_KEY_UNKNOWN);
        toggleSpeed = reg("key.boatspeed.speed", GLFW.GLFW_KEY_UNKNOWN);
        toggleRecord = reg("key.boatspeed.record", GLFW.GLFW_KEY_UNKNOWN);
        toggleFollow = reg("key.boatspeed.follow", GLFW.GLFW_KEY_UNKNOWN);
        toggleAuto = reg("key.boatspeed.auto", GLFW.GLFW_KEY_UNKNOWN);
        toggleBot = reg("key.boatspeed.bot", GLFW.GLFW_KEY_UNKNOWN);
        toggleXmas = reg("key.boatspeed.xmas", GLFW.GLFW_KEY_UNKNOWN);
        cfgFile = FabricLoader.getInstance().getConfigDir().resolve("boatspeed-configs.dat");
        setFile = FabricLoader.getInstance().getConfigDir().resolve("boatspeed-settings.properties");
        loadSettings();
        License.refreshRevocations();
        loadConfigs();
        if (!configs.isEmpty()) selectConfig(configs.size() - 1);
        ClientLifecycleEvents.CLIENT_STOPPING.register(c -> {
            if (recording) stopRecording(c);
            saveConfigs();
            saveSettings();
        });
        ClientTickEvents.END_CLIENT_TICK.register(BoatSpeedMod::tick);
        HudRenderCallback.EVENT.register(BoatSpeedMod::renderHud);
        WorldRenderEvents.AFTER_ENTITIES.register(TrailRenderer::render);
    }

    /** Czy to klawisz otwierający menu (żeby tym samym klawiszem je zamykać). */
    public static boolean isOpenGuiKey(int keyCode, int scanCode) {
        return openGui != null && openGui.matchesKey(keyCode, scanCode);
    }

    /** Numer wersji moda (pokazywany w menu, żeby od razu widać, czy gra używa nowego jara). */
    public static String version() {
        try {
            return FabricLoader.getInstance().getModContainer("boatspeed")
                    .map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("?");
        } catch (Exception e) {
            return "?";
        }
    }

    private static KeyBinding reg(String name, int key) {
        return KeyBindingHelper.registerKeyBinding(
                new KeyBinding(name, InputUtil.Type.KEYSYM, key, "category.boatspeed"));
    }

    // ---------- API dla GUI ----------

    public static int frameCount() { return frames.size(); }

    public static long recordingElapsedMs() {
        return (System.nanoTime() - recordStartNanos) / 1_000_000L;
    }

    public static String fmt(long ms) {
        long m = ms / 60000;
        long s = (ms / 1000) % 60;
        long r = ms % 1000;
        return String.format("%d:%02d.%03d", m, s, r);
    }

    private static AbstractBoatEntity currentBoat(MinecraftClient mc) {
        if (mc.player != null && mc.player.getVehicle() instanceof AbstractBoatEntity b) return b;
        return null;
    }

    public static void toggleRecord() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!recording) {
            AutoPilot.stop(MinecraftClient.getInstance(), null);
            if (currentBoat(mc) == null) {
                msg(mc, "Najpierw wsiądź do łódki");
                return;
            }
            frames.clear();
            activeCfg = -1;
            following = false;
            recording = true;
            recordStartNanos = System.nanoTime();
            msg(mc, "Nagrywanie... jedź trasę");
        } else {
            stopRecording(mc);
        }
    }

    /** Kończy nagrywanie i zapisuje trasę jako nowy config. */
    private static void stopRecording(MinecraftClient mc) {
        if (!recording) return;
        recording = false;
        List<Frame> cleaned = cleanFrames(frames);
        frames.clear();
        frames.addAll(cleaned);
        if (frames.size() >= 10) {
            int num = configs.size() + 1;
            String nm = "Trasa " + num;
            while (nameTaken(nm)) nm = "Trasa " + (++num);
            configs.add(new Cfg(nm, new ArrayList<>(frames)));
            activeCfg = configs.size() - 1;
            pendingRename = true;
            saveConfigs();
            msg(mc, "Nagrano " + fmt(frames.size() * 50L) + " - zapisano jako \"" + nm + "\" (Prawy Shift = nazwa)");
        } else {
            msg(mc, "Nagranie za krótkie");
        }
    }

    /**
     * Usuwa z nagrania "cofnięcia": gdy serwer odbije łódkę od ściany, pozycja skacze do tyłu o kilka bloków.
     * Odtwarzane 1:1 dawało to cofanie się w Follow. Pomijamy klatki, aż trasa znów pojedzie do przodu.
     */
    static List<Frame> cleanFrames(List<Frame> in) {
        List<Frame> out = new ArrayList<>();
        int n = in.size();
        int i = 0;
        while (i < n) {
            Frame f = in.get(i);
            if (out.size() >= 2) {
                Frame a = out.get(out.size() - 2), b = out.get(out.size() - 1);
                double hx = b.x() - a.x(), hz = b.z() - a.z();
                double hl = Math.hypot(hx, hz);
                double dx = f.x() - b.x(), dz = f.z() - b.z();
                double dl = Math.hypot(dx, dz);
                if (hl > 0.25 && dl > 0.25 && (hx * dx + hz * dz) / (hl * dl) < -0.5) {
                    int found = -1;
                    for (int j = i + 1; j < Math.min(n, i + 80); j++) {
                        Frame g = in.get(j);
                        double gx = g.x() - b.x(), gz = g.z() - b.z();
                        if (gx * hx + gz * hz > 0 && Math.hypot(gx, gz) > 0.25) { found = j; break; }
                    }
                    if (found > 0) { i = found; continue; }
                }
            }
            out.add(f);
            i++;
        }
        return out;
    }

    private static boolean nameTaken(String nm) {
        for (Cfg c : configs) if (c.name.equals(nm)) return true;
        return false;
    }

    // ---------- configi (zapis na dysku) ----------

    private static void loadConfigs() {
        try {
            if (cfgFile == null || !Files.exists(cfgFile)) return;
            try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(cfgFile)))) {
                if (in.readInt() != 1) return;
                int cnt = in.readInt();
                for (int i = 0; i < cnt; i++) {
                    String name = in.readUTF();
                    int n = in.readInt();
                    List<Frame> l = new ArrayList<>(n);
                    for (int k = 0; k < n; k++) {
                        l.add(new Frame(in.readDouble(), in.readDouble(), in.readDouble(), in.readFloat()));
                    }
                    configs.add(new Cfg(name, cleanFrames(l)));
                }
            }
        } catch (Exception ignored) {
        }
    }

    public static void saveConfigs() {
        try {
            if (cfgFile == null) return;
            Files.createDirectories(cfgFile.getParent());
            Path tmp = cfgFile.resolveSibling(cfgFile.getFileName() + ".tmp");
            try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(tmp)))) {
                out.writeInt(1);
                out.writeInt(configs.size());
                for (Cfg c : configs) {
                    out.writeUTF(c.name);
                    out.writeInt(c.frames.size());
                    for (Frame f : c.frames) {
                        out.writeDouble(f.x());
                        out.writeDouble(f.y());
                        out.writeDouble(f.z());
                        out.writeFloat(f.yaw());
                    }
                }
            }
            Files.move(tmp, cfgFile, StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception ignored) {
        }
    }

    /** Skrót klawiszowy: przełącza na następną zapisaną trasę (bez otwierania menu). */
    private static void cycleConfig(MinecraftClient mc) {
        if (configs.isEmpty()) {
            msg(mc, "Brak zapisanych tras");
            return;
        }
        selectConfig((activeCfg + 1) % configs.size());
        if (activeCfg >= 0 && activeCfg < configs.size()) {
            msg(mc, "Trasa: " + configs.get(activeCfg).name + " (" + (activeCfg + 1) + "/" + configs.size() + ")");
        }
    }

    public static void selectConfig(int i) {
        if (recording || i < 0 || i >= configs.size()) return;
        following = false;
        frames.clear();
        frames.addAll(configs.get(i).frames);
        activeCfg = i;
    }

    public static void deleteConfig(int i) {
        if (i < 0 || i >= configs.size()) return;
        configs.remove(i);
        if (activeCfg == i) {
            activeCfg = -1;
            following = false;
            if (!recording) frames.clear();
        } else if (activeCfg > i) {
            activeCfg--;
        }
        saveConfigs();
    }

    public static void renameConfig(int i, String name) {
        if (i < 0 || i >= configs.size() || name == null || name.isBlank()) return;
        configs.get(i).name = name.trim();
        saveConfigs();
    }

    public static void toggleFollow() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (following) {
            following = false;
            msg(mc, "Follow wyłączony");
            return;
        }
        if (currentBoat(mc) == null) {
            msg(mc, "Najpierw wsiądź do łódki");
            return;
        }
        if (!License.require(mc)) return;
        AutoPilot.stop(MinecraftClient.getInstance(), null);
        if (recording) {
            stopRecording(mc);
        }
        if (frames.size() < 10) {
            msg(mc, "Brak nagrania - najpierw Record");
            return;
        }
        followInit = true;
        wraps = 0;
        prog = 0;
        hasLast = false;
        lostTicks = 0;
        decay = 0.98;
        following = true;
    }

    public static void msg(MinecraftClient mc, String s) {
        if (mc.player != null) mc.player.sendMessage(Text.literal("[BoatSpeed] " + s), true);
        log(s);
    }

    public static void log(String s) {
        String t = java.time.LocalTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss"));
        history.add(0, t + "  " + s);
        while (history.size() > 100) history.remove(history.size() - 1);
    }

    // ---------- ustawienia (zapis na dysku) ----------

    private static double num(Properties p, String k, double def) {
        try { return Double.parseDouble(p.getProperty(k, String.valueOf(def))); } catch (Exception e) { return def; }
    }

    public static void loadSettings() {
        try {
            if (setFile == null || !Files.exists(setFile)) return;
            Properties p = new Properties();
            try (InputStream in = Files.newInputStream(setFile)) { p.load(in); }
            speed = Math.max(MIN_SPEED, Math.min(MAX_SPEED, num(p, "speed", speed)));
            lapTarget = (int) Math.max(0, Math.min(99, num(p, "lapTarget", lapTarget)));
            showTrail = Boolean.parseBoolean(p.getProperty("showTrail", String.valueOf(showTrail)));
            showParticles = Boolean.parseBoolean(p.getProperty("showParticles", String.valueOf(showParticles)));
            AutoPilot.maxTurnDeg = Math.max(6, Math.min(30, num(p, "autoTurn", AutoPilot.maxTurnDeg)));
            AutoPilot.wallMargin = Math.max(0.5, Math.min(1.6, num(p, "autoMargin", AutoPilot.wallMargin)));
            uiAccent = (int) Math.max(0, Math.min(5, num(p, "uiAccent", uiAccent)));
            uiOpacity = Math.max(0.2, Math.min(1.0, num(p, "uiOpacity", uiOpacity)));
            uiScale = Math.max(0.7, Math.min(1.6, num(p, "uiScale", uiScale)));
            uiRounded = Boolean.parseBoolean(p.getProperty("uiRounded", String.valueOf(uiRounded)));
            uiLight = Boolean.parseBoolean(p.getProperty("uiLight", String.valueOf(uiLight)));
            uiFont = Boolean.parseBoolean(p.getProperty("uiFont", String.valueOf(uiFont)));
            RaceBot.sockLimit = (int) Math.max(10, Math.min(100000, num(p, "sockLimit", RaceBot.sockLimit)));
            RaceBot.sockCollected = (int) Math.max(0, num(p, "sockCollected", RaceBot.sockCollected));
            RaceBot.racesDone = (int) Math.max(0, num(p, "racesDone", RaceBot.racesDone));
            RaceBot.bestRaceMs = (long) Math.max(0, num(p, "bestRaceMs", RaceBot.bestRaceMs));
            RaceBot.npcName = p.getProperty("npcKeys", RaceBot.npcName).trim().toLowerCase();
            RaceBot.npcSet = Boolean.parseBoolean(p.getProperty("npcSet", "false"));
            RaceBot.npcAimDy = num(p, "npcAimDy", 1.0);
            RaceBot.npcEntName = p.getProperty("npcEntName", "");
            RaceBot.npcX = num(p, "npcX", 0);
            RaceBot.npcY = num(p, "npcY", 0);
            RaceBot.npcZ = num(p, "npcZ", 0);
            RaceBot.webhookUrl = p.getProperty("webhookUrl", "").trim();
            RaceBot.webhookOn = Boolean.parseBoolean(p.getProperty("webhookOn", "true"));
            License.code = p.getProperty("licenseCode", "").trim();
            AutoLogin.enabled = Boolean.parseBoolean(p.getProperty("autoLoginOn", "false"));
            AutoLogin.password = p.getProperty("autoLoginPass", "");
            AutoLogin.command = p.getProperty("autoLoginCmd", AutoLogin.command);
            AutoPilot.turbo = Boolean.parseBoolean(p.getProperty("autoTurbo", "false"));
            AutoPilot.turboAccel = Math.max(0.05, Math.min(0.4, num(p, "autoTurboAccel", AutoPilot.turboAccel)));
            AutoPilot.pidP = Math.max(0.3, Math.min(2.0, num(p, "autoPidP", AutoPilot.pidP)));
            AutoPilot.pidD = Math.max(0, Math.min(1.0, num(p, "autoPidD", AutoPilot.pidD)));
            AutoPilot.overtake = Math.max(0, Math.min(2.0, num(p, "autoOvertake", AutoPilot.overtake)));
            XmasAssist.enabled = Boolean.parseBoolean(p.getProperty("xmasOn", "false"));
            XmasAssist.showRole = Boolean.parseBoolean(p.getProperty("xmasRole", "true"));
            XmasAssist.highlightGold = Boolean.parseBoolean(p.getProperty("xmasGold", "true"));
            XmasAssist.npcSet = Boolean.parseBoolean(p.getProperty("xmasNpcSet", "false"));
            XmasAssist.npcX = num(p, "xmasNpcX", 0);
            XmasAssist.npcY = num(p, "xmasNpcY", 0);
            XmasAssist.npcZ = num(p, "xmasNpcZ", 0);
            AutoPilot.maxSpeed = Math.max(0, Math.min(4, num(p, "autoMaxSpeed", AutoPilot.maxSpeed)));
            AutoPilot.steerDead = Math.max(1, Math.min(10, num(p, "steerDead", AutoPilot.steerDead)));
            AutoPilot.ignoreFloor = Boolean.parseBoolean(p.getProperty("ignoreFloor", "true"));
            RaceBot.sockKey = p.getProperty("sockKey", RaceBot.sockKey).trim().toLowerCase();
            AutoPilot.cornerSlow = Math.max(0, Math.min(1, num(p, "autoSlow", AutoPilot.cornerSlow)));
        } catch (Exception ignored) {
        }
    }

    public static void saveSettings() {
        try {
            if (setFile == null) return;
            Files.createDirectories(setFile.getParent());
            Properties p = new Properties();
            p.setProperty("speed", String.valueOf(speed));
            p.setProperty("lapTarget", String.valueOf(lapTarget));
            p.setProperty("showTrail", String.valueOf(showTrail));
            p.setProperty("showParticles", String.valueOf(showParticles));
            p.setProperty("autoTurn", String.valueOf(AutoPilot.maxTurnDeg));
            p.setProperty("autoMargin", String.valueOf(AutoPilot.wallMargin));
            p.setProperty("uiAccent", String.valueOf(uiAccent));
            p.setProperty("uiOpacity", String.valueOf(uiOpacity));
            p.setProperty("uiScale", String.valueOf(uiScale));
            p.setProperty("uiRounded", String.valueOf(uiRounded));
            p.setProperty("uiLight", String.valueOf(uiLight));
            p.setProperty("uiFont", String.valueOf(uiFont));
            p.setProperty("sockLimit", String.valueOf(RaceBot.sockLimit));
            p.setProperty("sockCollected", String.valueOf(RaceBot.sockCollected));
            p.setProperty("racesDone", String.valueOf(RaceBot.racesDone));
            p.setProperty("bestRaceMs", String.valueOf(RaceBot.bestRaceMs));
            p.setProperty("npcKeys", RaceBot.npcName);
            p.setProperty("npcSet", String.valueOf(RaceBot.npcSet));
            p.setProperty("npcAimDy", String.valueOf(RaceBot.npcAimDy));
            p.setProperty("npcEntName", RaceBot.npcEntName);
            p.setProperty("npcX", String.valueOf(RaceBot.npcX));
            p.setProperty("npcY", String.valueOf(RaceBot.npcY));
            p.setProperty("npcZ", String.valueOf(RaceBot.npcZ));
            p.setProperty("webhookUrl", RaceBot.webhookUrl);
            p.setProperty("webhookOn", String.valueOf(RaceBot.webhookOn));
            p.setProperty("licenseCode", License.code);
            p.setProperty("autoLoginOn", String.valueOf(AutoLogin.enabled));
            p.setProperty("autoLoginPass", AutoLogin.password);
            p.setProperty("autoLoginCmd", AutoLogin.command);
            p.setProperty("autoTurbo", String.valueOf(AutoPilot.turbo));
            p.setProperty("autoTurboAccel", String.valueOf(AutoPilot.turboAccel));
            p.setProperty("autoPidP", String.valueOf(AutoPilot.pidP));
            p.setProperty("autoPidD", String.valueOf(AutoPilot.pidD));
            p.setProperty("autoOvertake", String.valueOf(AutoPilot.overtake));
            p.setProperty("xmasOn", String.valueOf(XmasAssist.enabled));
            p.setProperty("xmasRole", String.valueOf(XmasAssist.showRole));
            p.setProperty("xmasGold", String.valueOf(XmasAssist.highlightGold));
            p.setProperty("xmasNpcSet", String.valueOf(XmasAssist.npcSet));
            p.setProperty("xmasNpcX", String.valueOf(XmasAssist.npcX));
            p.setProperty("xmasNpcY", String.valueOf(XmasAssist.npcY));
            p.setProperty("xmasNpcZ", String.valueOf(XmasAssist.npcZ));
            p.setProperty("autoMaxSpeed", String.valueOf(AutoPilot.maxSpeed));
            p.setProperty("steerDead", String.valueOf(AutoPilot.steerDead));
            p.setProperty("ignoreFloor", String.valueOf(AutoPilot.ignoreFloor));
            p.setProperty("sockKey", RaceBot.sockKey);
            p.setProperty("autoSlow", String.valueOf(AutoPilot.cornerSlow));
            try (OutputStream out = Files.newOutputStream(setFile)) { p.store(out, "shooters.mods boat"); }
        } catch (Exception ignored) {
        }
    }

    private static void release(AbstractBoatEntity b) {
        if (b != null) {
            b.noClip = false;
            b.setNoGravity(false);
        }
    }

    // ---------- HUD: licznik nad hotbarem ----------

    private static void renderHud(DrawContext ctx, RenderTickCounter tc) {
        RaceHud.render(ctx, MinecraftClient.getInstance());
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.options.hudHidden) return;

        // Xmas Assist: lokalny licznik znalezionych obiektów złota w pobliżu.
        if (XmasAssist.enabled && XmasAssist.highlightGold) {
            String goldText = "Złoto w pobliżu: " + XmasAssist.goldSeen;
            int gx = 8;
            int gy = mc.getWindow().getScaledHeight() - 42;
            int gw = mc.textRenderer.getWidth(goldText);
            ctx.fill(gx - 4, gy - 3, gx + gw + 4, gy + 11, 0xB0201800);
            ctx.drawTextWithShadow(mc.textRenderer, goldText, gx, gy, 0xFFFFD83D);
        }

        String text;
        int color;
        if (recording) {
            text = "REC  " + fmt(recordingElapsedMs());
            color = 0xFFFF5C84;
        } else if (following) {
            int n = Math.max(1, frames.size());
            int lap = lapTarget > 0 ? Math.min(wraps + 1, lapTarget) : wraps + 1;
            String laps = lapTarget > 0 ? lap + "/" + lapTarget : lap + "/∞";
            text = "Okrążenie " + laps + "   "
                    + fmt(Math.floorMod(prog, n) * 50L) + " / " + fmt(n * 50L);
            color = 0xFFD9A6FF;
        } else if (AutoPilot.active) {
            text = String.format("AUTO  %.2f b/tick", AutoPilot.curSpeed);
            color = 0xFF9CFFC2;
        } else {
            return;
        }
        int w = mc.textRenderer.getWidth(text);
        int cx = mc.getWindow().getScaledWidth() / 2;
        int y = mc.getWindow().getScaledHeight() - 75;
        ctx.fill(cx - w / 2 - 6, y - 3, cx + w / 2 + 6, y + 11, 0xB0150B26);
        ctx.fill(cx - w / 2 - 6, y + 11, cx + w / 2 + 6, y + 12, 0xFF9D4EDD);
        ctx.drawCenteredTextWithShadow(mc.textRenderer, text, cx, y, color);
        if (following) {
            String dbg = String.format("odch %.2f | v %.2f", dbgDev, dbgSpeed);
            ctx.drawCenteredTextWithShadow(mc.textRenderer, dbg, cx, y - 14, 0xFFB0A0D0);
        }
    }

    // ---------- logika ----------

    private static void tick(MinecraftClient mc) {
        while (openGui.wasPressed()) mc.setScreen(new ShootersScreen(0));
        while (openCfgGui.wasPressed()) mc.setScreen(new ShootersScreen(3));
        while (nextCfg.wasPressed()) cycleConfig(mc);
        while (toggleSpeed.wasPressed()) {
            speedEnabled = !speedEnabled;
            msg(mc, "Boat Speed: " + (speedEnabled ? "ON" : "OFF"));
        }
        while (toggleRecord.wasPressed()) toggleRecord();
        while (toggleFollow.wasPressed()) toggleFollow();
        while (toggleAuto.wasPressed()) AutoPilot.toggle();
        while (toggleBot.wasPressed()) RaceBot.toggle();
        while (toggleXmas.wasPressed()) XmasAssist.enabled = !XmasAssist.enabled;

        if (mc.player == null) {
            if (recording) stopRecording(mc);
            following = false;
            AutoPilot.stop(MinecraftClient.getInstance(), null);
            RaceBot.onDisconnect();
            return;
        }
        AutoLogin.tick(mc);
        XmasAssist.tick(mc);
        if (showTrail && showParticles && mc.world != null && (tickCounter++ & 1) == 0) spawnTrailParticles(mc);
        RaceBot.tick(mc);
        AbstractBoatEntity boat = currentBoat(mc);

        if (boat != lastBoat) {
            release(lastBoat);
            lastBoat = boat;
        }
        if (boat == null) {
            stopRecording(mc);
            following = false;
            AutoPilot.stop(mc, null);
            return;
        }

        boat.noClip = ghostWalls;
        boat.setNoGravity(ghostWalls);

        if (AutoPilot.active) {
            following = false;
            AutoPilot.tick(mc, boat);
            return;
        }

        if (following) {
            follow(mc, boat);
            return;
        }

        Vec3d vel = boat.getVelocity();
        double vy = ghostWalls ? 0.0 : vel.y;
        if (!(speedEnabled && mc.options.forwardKey.isPressed())) {
            mHasCmd = false;
            blkXTicks = 0;
            blkZTicks = 0;
        }
        if (speedEnabled) {
            if (mc.options.forwardKey.isPressed()) {
                double yaw = Math.toRadians(boat.getYaw());
                double dxv = -Math.sin(yaw) * speed, dzv = Math.cos(yaw) * speed;
                if (mHasCmd && !ghostWalls) {
                    if (Math.abs(mLastCx) > 0.1 && Math.abs(vel.x) < 0.2 * Math.abs(mLastCx)) {
                        blkXTicks = 10;
                        blkXSign = mLastCx > 0 ? 1 : -1;
                    }
                    if (Math.abs(mLastCz) > 0.1 && Math.abs(vel.z) < 0.2 * Math.abs(mLastCz)) {
                        blkZTicks = 10;
                        blkZSign = mLastCz > 0 ? 1 : -1;
                    }
                }
                if (blkXTicks > 0) { blkXTicks--; if (dxv * blkXSign > 0) dxv = 0; }
                if (blkZTicks > 0) { blkZTicks--; if (dzv * blkZSign > 0) dzv = 0; }
                boat.setVelocity(dxv, vy, dzv);
                mLastCx = dxv;
                mLastCz = dzv;
                mHasCmd = true;
            } else if (mc.options.backKey.isPressed()) {
                boat.setVelocity(vel.x * 0.5, vy, vel.z * 0.5);
            } else if (ghostWalls) {
                boat.setVelocity(vel.x, 0.0, vel.z);
            }
        } else if (ghostWalls) {
            boat.setVelocity(vel.x, 0.0, vel.z);
        }

        if (recording && frames.size() < MAX_FRAMES) {
            frames.add(new Frame(boat.getX(), boat.getY(), boat.getZ(), boat.getYaw()));
        }
    }

    // ---------- ściany (tylko ręczna jazda z Boat Speed) ----------
    // Gdy łódka uderzy w ścianę, silnik gry zeruje jej prędkość w tamtą stronę, a my co tick ustawialiśmy
    // pełną prędkość od nowa (wpychanie w ścianę = trzęsienie). Teraz wykrywamy zablokowaną oś
    // i przez chwilę nie dodajemy prędkości w stronę ściany (jazda w drugą stronę jest wolna).
    private static boolean mHasCmd = false;
    private static double mLastCx, mLastCz;
    private static int blkXTicks = 0, blkZTicks = 0, blkXSign = 0, blkZSign = 0;

    /** Zapasowy ślad: fioletowe cząsteczki co kilka klatek trasy w pobliżu gracza. */
    private static void spawnTrailParticles(MinecraftClient mc) {
        int n = frames.size();
        if (n < 2) return;
        double px = mc.player.getX(), pz = mc.player.getZ();
        int c = 0;
        for (int i = 0; i < n && c < 40; i += 4) {
            Frame f = frames.get(i);
            double dx = f.x() - px, dz = f.z() - pz;
            if (dx * dx + dz * dz < 2500.0) {
                mc.world.addParticle(ParticleTypes.WITCH, f.x(), f.y() + 0.3, f.z(), 0, 0, 0);
                c++;
            }
        }
    }

    private static double dist2(Frame f, double x, double y, double z) {
        double dx = f.x() - x, dy = f.y() - y, dz = f.z() - z;
        return dx * dx + dy * dy + dz * dz;
    }

    private static void finishFollow(MinecraftClient mc, AbstractBoatEntity boat, String message) {
        following = false;
        boat.setInputs(false, false, false, false);
        msg(mc, message);
    }

    private static Frame frameAt(int k, int n) {
        if (loopTrack) return frames.get(Math.floorMod(k, n));
        return frames.get(Math.max(0, Math.min(n - 1, k)));
    }

    /**
     * Jazda 1:1 po nagranej linii. Co tick:
     * 1) znajdujemy najbliższą nagraną klatkę (blisko poprzedniej - to jest "gdzie jestem na trasie"),
     * 2) ustawiamy prędkość tak, żeby po tym ticku łódka wylądowała DOKŁADNIE w następnej klatce
     *    (uwzględniamy tarcie lodu, które mierzymy na bieżąco).
     * Dzięki temu łódka jedzie dokładnie po fioletowej linii, w tym samym tempie co nagranie,
     * a każde zboczenie (poślizg, lag) jest korygowane od razu, więc nie ścina zakrętów.
     */
    private static void follow(MinecraftClient mc, AbstractBoatEntity boat) {
        int n = frames.size();
        if (n < 10) {
            following = false;
            return;
        }
        double bx = boat.getX(), by = boat.getY(), bz = boat.getZ();

        if (followInit) {
            int best = 0;
            double bestD = Double.MAX_VALUE;
            for (int i = 0; i < n; i++) {
                double d = dist2(frames.get(i), bx, by, bz);
                if (d < bestD) { bestD = d; best = i; }
            }
            followInit = false;
            if (bestD > MAX_DISTANCE * MAX_DISTANCE) {
                following = false;
                msg(mc, "Jesteś za daleko od nagranej trasy");
                return;
            }
            Frame f0 = frames.get(0), fl = frames.get(n - 1);
            loopTrack = Math.hypot(f0.x() - fl.x(), f0.z() - fl.z()) <= LOOP_GAP;
            prog = best;
            wraps = 0;
            lostTicks = 0;
            decay = 0.98;
            hasLast = false;
            String laps = lapTarget > 0 ? String.valueOf(lapTarget) : "bez końca";
            msg(mc, loopTrack ? "Follow: okrążenia " + laps
                    : "Follow: jedno przejechanie trasy (start i koniec są daleko od siebie)");
        }

        // kalibracja tarcia: ile z zadanej prędkości faktycznie przejechaliśmy
        if (hasLast) {
            double cm = lastCx * lastCx + lastCz * lastCz;
            if (cm > 0.04) {
                double r = ((bx - lastX) * lastCx + (bz - lastZ) * lastCz) / cm;
                if (r > 0.85 && r < 1.0) decay += 0.2 * (r - decay);
            }
        }

        // gdzie jesteśmy na trasie? (najbliższa klatka w oknie wokół poprzedniej; przy remisie - późniejsza)
        int lo = prog - 8, hi = prog + 40;
        if (!loopTrack) {
            lo = Math.max(0, lo);
            hi = Math.min(n - 1, hi);
        }
        int near = Math.max(lo, Math.min(hi, prog));
        double nd = Double.MAX_VALUE;
        for (int k = lo; k <= hi; k++) {
            double d = dist2(frameAt(k, n), bx, by, bz);
            if (d <= nd) { nd = d; near = k; }
        }
        prog = near;

        if (loopTrack) {
            wraps = Math.max(0, Math.floorDiv(prog, n));
            if (lapTarget > 0 && wraps >= lapTarget) {
                finishFollow(mc, boat, "Ukończono " + lapTarget + "/" + lapTarget + " okrążeń");
                return;
            }
        } else if (prog >= n - 2) {
            finishFollow(mc, boat, "Koniec trasy");
            return;
        }

        Frame cur = frameAt(prog, n);
        Frame nx = frameAt(prog + 1, n);

        dbgDev = Math.hypot(bx - cur.x(), bz - cur.z());
        if (dbgDev > 10.0) {
            if (++lostTicks > 40) {
                finishFollow(mc, boat, "Zgubiłem trasę - Follow wyłączony");
                return;
            }
        } else {
            lostTicks = 0;
        }

        // celujemy 2 klatki w przód i pokonujemy połowę drogi: na trasie daje to dokładnie prędkość nagrania,
        // a błędy pozycji są wygładzane (bez szarpania)
        Frame nx2 = frameAt(prog + 2, n);
        double dx = (nx2.x() - bx) * 0.5;
        double dz = (nx2.z() - bz) * 0.5;
        double rs = Math.hypot(nx.x() - cur.x(), nx.z() - cur.z()); // nagrana prędkość (bloki/tick)
        double h = Math.hypot(dx, dz);
        double allowed = Math.min(Math.max(rs * 2.0, 0.6), 6.0);
        if (h > allowed) {
            dx = dx / h * allowed;
            dz = dz / h * allowed;
        }
        dbgSpeed = Math.hypot(dx, dz);

        double vx = dx / decay;
        double vz = dz / decay;
        double vy = ghostWalls ? (nx.y() - by) : boat.getVelocity().y;

        lastX = bx; lastZ = bz; lastCx = vx; lastCz = vz;
        hasLast = true;
        boat.setVelocity(vx, vy, vz);
        boat.setYaw(nx.yaw());
        boat.setInputs(false, false, false, false);
    }
}
