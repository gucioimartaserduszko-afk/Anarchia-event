package pl.boatspeed;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;
import java.util.function.Supplier;

/** Menu shooters.mods: okno z lewym paskiem (Przedmioty / Ustawienia / Historia / Configi / Motywy). */
public class ShootersScreen extends Screen {
    private static final Identifier FONT = Identifier.of("boatspeed", "ui");
    private static final int[] ACCENTS = {0xFF1FC8A5, 0xFFB08CFF, 0xFFFF5A3C, 0xFF3B82F6, 0xFFFF8C1A, 0xFFFF4D8D};
    private static final String[] ACC_NAMES = {"Turkus", "Fiolet", "Czerwień", "Niebieski", "Pomarańcz", "Różowy"};

    private static final int SW = 100, HH = 38, LW = 146, ROW = 28;
    private static final String[] NAV = {"Przedmioty", "Ustawienia", "Historia", "Configi", "Motywy", "Licencja"};
    private static final String[] FEAT = {"Full auto", "Webhook", "AUTO", "Boat Speed", "Noclip", "Trail", "Follow", "Kto ukradł święta?", "Nagrywanie"};
    private static final String[] DESC = {
            "Sam idzie do NPC Wyścigi łódek, jedzie 3 okrążenia i tak w kółko.",
            "Powiadomienia Discord: pełny ekwipunek i limit skarpet.",
            "Czyta ściany i jedzie środkiem drogi, naciskając klawisze jak gracz.",
            "Stała prędkość po przytrzymaniu W.",
            "Łódka przelatuje przez ściany.",
            "Cienka linia pokazuje trasę (nagraną albo z AUTO).",
            "Jedzie w pętli po trasie wybranej w Configach.",
            "Pokazuje Twoją rolę, podświetla złoto i wskazuje kierunek do zapisanego NPC gry.",
            "Nagrywa trasę, którą jedziesz (trafia do Configów)."};

    // kolory motywu (ustawiane w applyTheme)
    private int cBg, cSide, cLine, cBorder, cCard, cCardH, cSel, cText, cDim, cHi, cBtn, cTrack;
    private int cSwOff, cSwOffIn, cSwKnobOff, cInput, cNavH, cFaint, cBtnHi, cOnBtnHi, cGreen, cRed, acc;

    private int lw, lh, x0, y0, W, H;
    private int page = 0, feat = 0;
    private int featScroll = 0, cfgScroll = 0, histScroll = 0;
    private int renameIdx = -1;
    private String renameBuf = "";
    private Card dragCard = null;
    private boolean webEdit = false;
    private int editWhich = 1; // 1 = webhook, 2 = kod licencji, 3 = hasło auto-login
    private boolean showPass = false;
    private String webBuf = "";
    private int cardH = 44, cardGap = 6;

    public ShootersScreen() {
        this(0);
    }

    /** @param startPage 0 Przedmioty, 1 Ustawienia, 2 Historia, 3 Configi, 4 Motywy */
    public ShootersScreen(int startPage) {
        super(Text.literal("shooters.mods"));
        this.page = startPage;
    }

    @Override
    protected void init() {
        applyTheme();
        layout();
        if (BoatSpeedMod.pendingRename && !BoatSpeedMod.configs.isEmpty()) {
            BoatSpeedMod.pendingRename = false;
            page = 3;
            renameIdx = BoatSpeedMod.configs.size() - 1;
            renameBuf = "";
            cfgScroll = Math.max(0, renameIdx - listRows() + 1);
        }
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    @Override
    public void removed() {
        BoatSpeedMod.saveSettings();
        super.removed();
    }

    // ---------- motyw, skala, układ ----------

    private int alpha(int rgb, double a) {
        return ((int) Math.round(Math.max(0, Math.min(1, a)) * 255) << 24) | (rgb & 0xFFFFFF);
    }

    private void applyTheme() {
        acc = ACCENTS[Math.max(0, Math.min(5, BoatSpeedMod.uiAccent))];
        double op = BoatSpeedMod.uiOpacity;
        if (!BoatSpeedMod.uiLight) {
            cBg = alpha(0x0B0B0B, op);
            cSide = alpha(0x080808, op);
            cLine = 0xFF1C1C1C; cBorder = 0xFF2A2A2A;
            cCard = alpha(0x141414, op); cCardH = alpha(0x1B1B1B, op); cSel = alpha(0x232323, op);
            cText = 0xFFEDEDED; cDim = 0xFF8A8A8A; cHi = 0xFFFFFFFF;
            cBtn = alpha(0x222222, op); cTrack = 0xFF2A2A2A;
            cSwOff = 0xFF3A3A3A; cSwOffIn = 0xFF151515; cSwKnobOff = 0xFF7A7A7A;
            cInput = alpha(0x0A0A0A, op); cNavH = alpha(0x121212, op); cFaint = 0xFF6A6A6A;
            cBtnHi = 0xFFEDEDED; cOnBtnHi = 0xFF111111;
            cGreen = 0xFF4ADE80; cRed = 0xFFFF6B6B;
        } else {
            cBg = alpha(0xF6F7F9, op);
            cSide = alpha(0xECEEF2, op);
            cLine = 0xFFD9DCE3; cBorder = 0xFFCBD0D8;
            cCard = alpha(0xFFFFFF, op); cCardH = alpha(0xF0F2F6, op); cSel = alpha(0xE3E7EF, op);
            cText = 0xFF1F2430; cDim = 0xFF6B7280; cHi = 0xFF0B0F1A;
            cBtn = alpha(0xE3E6EC, op); cTrack = 0xFFD3D8E0;
            cSwOff = 0xFFC5CAD3; cSwOffIn = 0xFFFFFFFF; cSwKnobOff = 0xFF9AA1AE;
            cInput = alpha(0xFFFFFF, op); cNavH = alpha(0xE4E7EE, op); cFaint = 0xFF8A919E;
            cBtnHi = 0xFF1F2430; cOnBtnHi = 0xFFFFFFFF;
            cGreen = 0xFF16A34A; cRed = 0xFFDC2626;
        }
    }

    private double sc() {
        return BoatSpeedMod.uiScale;
    }

    private void layout() {
        double s = sc();
        lw = (int) (width / s);
        lh = (int) (height / s);
        W = Math.min(440, lw - 12);
        H = Math.min(280, lh - 12);
        x0 = (lw - W) / 2;
        y0 = (lh - H) / 2;
    }

    private int cx() { return x0 + SW + 1; }
    private int cw() { return W - SW - 1; }
    private int cy() { return y0 + HH; }
    private int ch() { return H - HH; }
    private int listRows() { return Math.max(1, (ch() - 36 - 22) / (ROW + 2)); }

    private static boolean in(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    // ---------- tekst (własna czcionka) ----------

    private Text tx(String s) {
        return BoatSpeedMod.uiFont ? Text.literal(s).setStyle(Style.EMPTY.withFont(FONT)) : Text.literal(s);
    }

    private int tw(String s) {
        return textRenderer.getWidth(tx(s));
    }

    private void text(DrawContext c, String s, int x, int y, int color) {
        c.drawText(textRenderer, tx(s), x, y, color, false);
    }

    private void textR(DrawContext c, String s, int right, int y, int color) {
        text(c, s, right - tw(s), y, color);
    }

    private void textC(DrawContext c, String s, int cxx, int y, int color) {
        text(c, s, cxx - tw(s) / 2, y, color);
    }

    private String fit(String s, int w) {
        if (tw(s) <= w) return s;
        String t = s;
        while (t.length() > 1 && tw(t + "..") > w) t = t.substring(0, t.length() - 1);
        return t + "..";
    }

    // ---------- rysowanie podstawowe ----------

    private void rr(DrawContext c, int x, int y, int w, int h, int r, int color) {
        if (w <= 0 || h <= 0) return;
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

    private void bordered(DrawContext c, int x, int y, int w, int h, int r, int fill, int border) {
        rr(c, x, y, w, h, r, border);
        rr(c, x + 1, y + 1, w - 2, h - 2, Math.max(0, r - 1), fill);
    }

    private void drawSwitch(DrawContext c, int x, int y, boolean on) {
        if (on) {
            rr(c, x, y, 28, 14, 7, acc);
            rr(c, x + 15, y + 2, 10, 10, 5, 0xFFFFFFFF);
        } else {
            rr(c, x, y, 28, 14, 7, cSwOff);
            rr(c, x + 1, y + 1, 26, 12, 6, cSwOffIn);
            rr(c, x + 3, y + 3, 8, 8, 4, cSwKnobOff);
        }
    }

    private void drawX(DrawContext c, int cxx, int cy, int color) {
        for (int i = -3; i <= 3; i++) {
            c.fill(cxx + i, cy + i, cxx + i + 2, cy + i + 1, color);
            c.fill(cxx + i, cy - i, cxx + i + 2, cy - i + 1, color);
        }
    }

    private void drawPlay(DrawContext c, int cxx, int cy, int color) {
        for (int k = 0; k < 5; k++) {
            int half = 4 - k;
            c.fill(cxx - 2 + k, cy - half, cxx - 1 + k, cy + half + 1, color);
        }
    }

    private void drawStop(DrawContext c, int cxx, int cy, int color) {
        c.fill(cxx - 3, cy - 3, cxx + 4, cy + 4, color);
    }

    private void drawPencil(DrawContext c, int cxx, int cy, int color) {
        for (int i = 0; i <= 6; i++) {
            c.fill(cxx - 4 + i, cy + 3 - i, cxx - 2 + i, cy + 4 - i, color);
        }
        c.fill(cxx + 2, cy - 5, cxx + 5, cy - 2, 0xFFFF8FB0);
        c.fill(cxx - 5, cy + 4, cxx - 3, cy + 5, cDim);
    }

    private void iconBox(DrawContext c, int x, int y, int col) {
        c.fill(x, y, x + 9, y + 1, col);
        c.fill(x, y + 8, x + 9, y + 9, col);
        c.fill(x, y, x + 1, y + 9, col);
        c.fill(x + 8, y, x + 9, y + 9, col);
        c.fill(x + 1, y + 3, x + 8, y + 4, col);
    }

    private void iconGear(DrawContext c, int x, int y, int col) {
        c.fill(x, y + 1, x + 9, y + 2, col);
        c.fill(x, y + 4, x + 9, y + 5, col);
        c.fill(x, y + 7, x + 9, y + 8, col);
        c.fill(x + 5, y, x + 7, y + 3, col);
        c.fill(x + 2, y + 3, x + 4, y + 6, col);
        c.fill(x + 6, y + 6, x + 8, y + 9, col);
    }

    private void iconClock(DrawContext c, int x, int y, int col) {
        int cxx = x + 4, cy = y + 4;
        for (int a = 0; a < 360; a += 20) {
            int px = cxx + (int) Math.round(4.2 * Math.cos(Math.toRadians(a)));
            int py = cy + (int) Math.round(4.2 * Math.sin(Math.toRadians(a)));
            c.fill(px, py, px + 1, py + 1, col);
        }
        c.fill(cxx, cy - 3, cxx + 1, cy + 1, col);
        c.fill(cxx, cy, cxx + 3, cy + 1, col);
    }

    private void iconFolder(DrawContext c, int x, int y, int col) {
        c.fill(x, y + 1, x + 4, y + 2, col);
        c.fill(x, y + 2, x + 9, y + 3, col);
        c.fill(x, y + 8, x + 9, y + 9, col);
        c.fill(x, y + 2, x + 1, y + 9, col);
        c.fill(x + 8, y + 2, x + 9, y + 9, col);
    }

    private void iconKey(DrawContext c, int x, int y, int col) {
        c.fill(x, y + 1, x + 5, y + 2, col);
        c.fill(x, y + 5, x + 5, y + 6, col);
        c.fill(x, y + 1, x + 1, y + 6, col);
        c.fill(x + 4, y + 1, x + 5, y + 6, col);
        c.fill(x + 5, y + 3, x + 9, y + 4, col);
        c.fill(x + 7, y + 4, x + 8, y + 6, col);
    }

    private void iconTheme(DrawContext c, int x, int y, int col) {
        c.fill(x, y, x + 4, y + 4, col);
        c.fill(x + 5, y, x + 9, y + 4, col);
        c.fill(x, y + 5, x + 4, y + 9, col);
        c.fill(x + 5, y + 5, x + 9, y + 9, acc);
    }

    // ---------- model kart (przełączniki, suwaki...) ----------

    private static class Card {
        String label;
        int kind; // 0 przełącznik, 1 suwak, 2 stepper, 3 info
        Supplier<String> sub = () -> "";
        BooleanSupplier getB;
        Consumer<Boolean> setB;
        DoubleSupplier getD;
        DoubleConsumer setD;
        double min, max, step;
        Supplier<String> valText = () -> "";
        Runnable inc, dec;
        int x, y, w, h;
    }

    private static Card toggle(String label, Supplier<String> sub, BooleanSupplier g, Consumer<Boolean> s) {
        Card k = new Card();
        k.label = label;
        k.kind = 0;
        k.sub = sub;
        k.getB = g;
        k.setB = s;
        return k;
    }

    private static Card slider(String label, DoubleSupplier g, DoubleConsumer s, double min, double max, double step,
                               Supplier<String> txt) {
        Card k = new Card();
        k.label = label;
        k.kind = 1;
        k.getD = g;
        k.setD = s;
        k.min = min;
        k.max = max;
        k.step = step;
        k.valText = txt;
        return k;
    }

    private static Card stepper(String label, Supplier<String> txt, Runnable dec, Runnable inc) {
        Card k = new Card();
        k.label = label;
        k.kind = 2;
        k.valText = txt;
        k.dec = dec;
        k.inc = inc;
        return k;
    }

    private static Card info(String label, Supplier<String> txt) {
        Card k = new Card();
        k.label = label;
        k.kind = 3;
        k.valText = txt;
        return k;
    }

    private static Card speedSlider() {
        return slider("Prędkość", () -> BoatSpeedMod.speed, v -> BoatSpeedMod.speed = v,
                BoatSpeedMod.MIN_SPEED, BoatSpeedMod.MAX_SPEED, 0.05,
                () -> String.format("%.2f b/tick", BoatSpeedMod.speed));
    }

    private static Card lapsStepper() {
        return stepper("Okrążenia",
                () -> BoatSpeedMod.lapTarget == 0 ? "∞" : String.valueOf(BoatSpeedMod.lapTarget),
                () -> BoatSpeedMod.lapTarget = Math.max(0, BoatSpeedMod.lapTarget - 1),
                () -> BoatSpeedMod.lapTarget = Math.min(99, BoatSpeedMod.lapTarget + 1));
    }

    private static Card trailToggle() {
        return toggle("Linia trasy", () -> "cienka linia", () -> BoatSpeedMod.showTrail, v -> BoatSpeedMod.showTrail = v);
    }

    private static String activeName() {
        int a = BoatSpeedMod.activeCfg;
        if (a >= 0 && a < BoatSpeedMod.configs.size()) return BoatSpeedMod.configs.get(a).name;
        return "brak trasy";
    }

    private List<Card> cards() {
        cardH = 44;
        cardGap = 6;
        List<Card> l = new ArrayList<>();
        if (page == 0) {
            switch (feat) {
                case 0 -> {
                    l.add(toggle("Full auto", () -> RaceBot.enabled ? RaceBot.status : "do NPC i w kółko",
                            () -> RaceBot.enabled, v -> { if (v != RaceBot.enabled) RaceBot.toggle(); }));
                    l.add(slider("Prędkość (b/tick)", () -> AutoPilot.maxSpeed, v -> AutoPilot.maxSpeed = v, 0, 4, 0.1,
                            () -> AutoPilot.maxSpeed >= 3.95 ? "bez limitu" : String.format("%.1f", AutoPilot.maxSpeed)));
                    l.add(stepper("Limit skarpet", () -> String.valueOf(RaceBot.sockLimit),
                            () -> RaceBot.sockLimit = Math.max(50, RaceBot.sockLimit - 50),
                            () -> RaceBot.sockLimit = Math.min(5000, RaceBot.sockLimit + 50)));
                    l.add(info("Skarpety i wyścigi", () -> RaceBot.sockCollected + " / " + RaceBot.sockLimit
                            + "  (EQ " + RaceBot.sockInEq + ")  wyścigi " + RaceBot.racesDone));
                    l.add(toggle("Ustaw NPC", () -> RaceBot.npcSet ? "zapisany" : "stań przy NPC i kliknij",
                            () -> false, v -> RaceBot.setNpc(net.minecraft.client.MinecraftClient.getInstance())));
                    l.add(toggle("Reset licznika", () -> "zeruje skarpety i wyścigi", () -> false,
                            v -> RaceBot.resetCounters()));
                }
                case 1 -> {
                    l.add(toggle("Powiadomienia", () -> Webhook.valid(RaceBot.webhookUrl) ? "włączone" : "brak adresu",
                            () -> RaceBot.webhookOn, v -> RaceBot.webhookOn = v));
                    l.add(toggle("Wyślij test", () -> "sprawdź webhook", () -> false,
                            v -> {
                                if (Webhook.valid(RaceBot.webhookUrl)) Webhook.send("Test: webhook działa.");
                                else BoatSpeedMod.log("Webhook: wpisz poprawny adres");
                            }));
                }
                case 2 -> {
                    l.add(toggle("Włączony", () -> AutoPilot.active ? "jedzie sam" : "S = hamulec",
                            () -> AutoPilot.active, v -> { if (v != AutoPilot.active) AutoPilot.toggle(); }));
                    l.add(slider("Prędkość (b/tick)", () -> AutoPilot.maxSpeed, v -> AutoPilot.maxSpeed = v, 0, 4, 0.1,
                            () -> AutoPilot.maxSpeed >= 3.95 ? "bez limitu" : String.format("%.1f", AutoPilot.maxSpeed)));
                    l.add(slider("Martwa strefa skrętu", () -> AutoPilot.steerDead, v -> AutoPilot.steerDead = v, 1, 10, 1,
                            () -> String.format("%.0f°", AutoPilot.steerDead)));
                    l.add(slider("Czułość sterowania (P)", () -> AutoPilot.pidP, v -> AutoPilot.pidP = v, 0.3, 2.0, 0.05,
                            () -> String.format("%.2f", AutoPilot.pidP)));
                    l.add(slider("Tłumienie sterowania (D)", () -> AutoPilot.pidD, v -> AutoPilot.pidD = v, 0, 1.0, 0.05,
                            () -> String.format("%.2f", AutoPilot.pidD)));
                    l.add(slider("Wyprzedzanie (bl.)", () -> AutoPilot.overtake, v -> AutoPilot.overtake = v, 0, 2.0, 0.1,
                            () -> String.format("%.1f", AutoPilot.overtake)));
                    l.add(slider("Zwalnianie w zakrętach", () -> AutoPilot.cornerSlow, v -> AutoPilot.cornerSlow = v,
                            0, 1, 0.05, () -> String.format("%.0f%%", AutoPilot.cornerSlow * 100)));
                    l.add(slider("Odstęp od ściany", () -> AutoPilot.wallMargin, v -> AutoPilot.wallMargin = v,
                            0.5, 1.6, 0.05, () -> String.format("%.2f bl.", AutoPilot.wallMargin)));
                    l.add(toggle("Sprawdzaj podłoże", () -> "wyłącz na wodzie/szkle", () -> !AutoPilot.ignoreFloor,
                            v -> AutoPilot.ignoreFloor = !v));
                    l.add(toggle("Tryb turbo (eksperymentalny)", () -> AutoPilot.turbo
                                    ? "jedzie szybciej, ryzyko cofania" : "wyłączony - legit, bez ryzyka",
                            () -> AutoPilot.turbo, v -> AutoPilot.turbo = v));
                    l.add(slider("Rozpędzanie turbo", () -> AutoPilot.turboAccel, v -> AutoPilot.turboAccel = v,
                            0.05, 0.4, 0.01, () -> String.format("%.2f", AutoPilot.turboAccel)));
                }
                case 3 -> {
                    l.add(toggle("Włączony", () -> "przytrzymaj W", () -> BoatSpeedMod.speedEnabled,
                            v -> BoatSpeedMod.speedEnabled = v));
                    l.add(speedSlider());
                }
                case 4 -> l.add(toggle("Włączony", () -> "przez ściany", () -> BoatSpeedMod.ghostWalls,
                        v -> BoatSpeedMod.ghostWalls = v));
                case 5 -> {
                    l.add(trailToggle());
                    l.add(toggle("Cząsteczki", () -> "zapasowy ślad", () -> BoatSpeedMod.showParticles,
                            v -> BoatSpeedMod.showParticles = v));
                }
                case 6 -> {
                    l.add(toggle("Włączony", ShootersScreen::activeName, () -> BoatSpeedMod.following,
                            v -> { if (v != BoatSpeedMod.following) BoatSpeedMod.toggleFollow(); }));
                    l.add(lapsStepper());
                    l.add(info("Trasa", () -> BoatSpeedMod.frameCount() > 0
                            ? BoatSpeedMod.fmt(BoatSpeedMod.frameCount() * 50L) : "brak nagrania"));
                }
                case 7 -> {
                    l.add(toggle("Włączony", () -> XmasAssist.role.isEmpty() ? "pomoc bez walki"
                                    : "Twoja rola: " + XmasAssist.role,
                            () -> XmasAssist.enabled, v -> XmasAssist.enabled = v));
                    l.add(toggle("Pokaż rolę", () -> "", () -> XmasAssist.showRole, v -> XmasAssist.showRole = v));
                    l.add(toggle("Podświetl złoto", () -> XmasAssist.goldSeen + " w pobliżu",
                            () -> XmasAssist.highlightGold, v -> XmasAssist.highlightGold = v));
                    l.add(toggle("Ustaw NPC", () -> XmasAssist.npcSet ? "zapisany" : "stań przy NPC i kliknij",
                            () -> false, v -> XmasAssist.setNpc(net.minecraft.client.MinecraftClient.getInstance())));
                    l.add(info("Kierunek do NPC", () -> XmasAssist.directionText(net.minecraft.client.MinecraftClient.getInstance())));
                }
                default -> {
                    l.add(toggle("Nagrywanie", () -> BoatSpeedMod.recording
                                    ? BoatSpeedMod.fmt(BoatSpeedMod.recordingElapsedMs()) : "gotowe",
                            () -> BoatSpeedMod.recording, v -> { if (v != BoatSpeedMod.recording) BoatSpeedMod.toggleRecord(); }));
                    l.add(info("Zapis", () -> "po stopie w Configach"));
                }
            }
        } else if (page == 1) {
            l.add(speedSlider());
            l.add(lapsStepper());
            l.add(toggle("Noclip", () -> "przez ściany", () -> BoatSpeedMod.ghostWalls, v -> BoatSpeedMod.ghostWalls = v));
            l.add(trailToggle());
            l.add(toggle("Cząsteczki", () -> "zapasowy ślad", () -> BoatSpeedMod.showParticles,
                    v -> BoatSpeedMod.showParticles = v));
        } else if (page == 4) {
            cardH = 34;
            cardGap = 4;
            l.add(slider("Przezroczystość panelu", () -> 1.0 - BoatSpeedMod.uiOpacity,
                    v -> BoatSpeedMod.uiOpacity = 1.0 - v, 0.0, 0.8, 0.01,
                    () -> String.format("%.0f%%", (1.0 - BoatSpeedMod.uiOpacity) * 100)));
            l.add(stepper("Wielkość menu", () -> String.format("%.0f%%", BoatSpeedMod.uiScale * 100),
                    () -> BoatSpeedMod.uiScale = Math.max(70, Math.round(BoatSpeedMod.uiScale * 100) - 5) / 100.0,
                    () -> BoatSpeedMod.uiScale = Math.min(160, Math.round(BoatSpeedMod.uiScale * 100) + 5) / 100.0));
            l.add(toggle("Zaokrąglone rogi", () -> "", () -> BoatSpeedMod.uiRounded, v -> BoatSpeedMod.uiRounded = v));
            l.add(toggle("Jasny motyw", () -> "", () -> BoatSpeedMod.uiLight, v -> BoatSpeedMod.uiLight = v));
            l.add(toggle("Własna czcionka", () -> "", () -> BoatSpeedMod.uiFont, v -> BoatSpeedMod.uiFont = v));
        }
        int gx = cardsX(), gy = cardsY(), gw = cardsW(), cwid = (gw - cardGap) / 2;
        for (int i = 0; i < l.size(); i++) {
            Card k = l.get(i);
            k.x = gx + (i % 2) * (cwid + cardGap);
            k.y = gy + (i / 2) * (cardH + cardGap);
            k.w = cwid;
            k.h = cardH;
        }
        return l;
    }

    private int cardsX() { return page == 0 ? cx() + LW + 14 : cx() + 8; }
    private int cardsW() { return page == 0 ? cw() - LW - 22 : cw() - 16; }
    private int cardsY() { return page == 0 ? (feat == 1 ? cy() + 112 : cy() + 40) : (page == 4 ? cy() + 100 : cy() + 36); }

    private void drawCard(DrawContext c, Card k, int mx, int my) {
        rr(c, k.x, k.y, k.w, k.h, 5, in(mx, my, k.x, k.y, k.w, k.h) ? cCardH : cCard);
        boolean tall = k.h >= 40;
        switch (k.kind) {
            case 0 -> {
                String sub = k.sub.get();
                if (sub.isEmpty()) text(c, k.label, k.x + 9, k.y + (k.h - 9) / 2, cText);
                else {
                    text(c, k.label, k.x + 9, k.y + 8, cText);
                    text(c, fit(sub, k.w - 56), k.x + 9, k.y + 24, cDim);
                }
                drawSwitch(c, k.x + k.w - 9 - 28, k.y + (k.h - 14) / 2, k.getB.getAsBoolean());
            }
            case 1 -> {
                text(c, fit(k.label, k.w - 80), k.x + 9, k.y + (tall ? 8 : 5), cText);
                textR(c, k.valText.get(), k.x + k.w - 9, k.y + (tall ? 8 : 5), cDim);
                int tx0 = k.x + 10, tw0 = k.w - 20, ty = k.y + k.h - (tall ? 13 : 10);
                double t = (k.getD.getAsDouble() - k.min) / (k.max - k.min);
                t = Math.max(0, Math.min(1, t));
                int fill = (int) (tw0 * t);
                rr(c, tx0, ty, tw0, 3, 1, cTrack);
                rr(c, tx0, ty, Math.max(fill, 2), 3, 1, acc);
                rr(c, tx0 + fill - 4, ty - 3, 8, 9, 4, cHi);
            }
            case 2 -> {
                text(c, k.label, k.x + 9, k.y + (k.h - 9) / 2, cText);
                int plusX = k.x + k.w - 9 - 16, minusX = plusX - 16 - 36, by = k.y + (k.h - 16) / 2;
                rr(c, minusX, by, 16, 16, 4, cBtn);
                rr(c, plusX, by, 16, 16, 4, cBtn);
                textC(c, "-", minusX + 8, by + 4, cText);
                textC(c, "+", plusX + 8, by + 4, cText);
                textC(c, k.valText.get(), (minusX + 16 + plusX) / 2, by + 4, cText);
            }
            default -> {
                text(c, k.label, k.x + 9, k.y + 8, cText);
                text(c, fit(k.valText.get(), k.w - 18), k.x + 9, k.y + 24, cDim);
            }
        }
    }

    /** @return true gdy kliknięcie dotyczyło karty */
    private boolean clickCard(Card k, double mx, double my) {
        if (!in(mx, my, k.x, k.y, k.w, k.h)) return false;
        switch (k.kind) {
            case 0 -> {
                boolean wasAuto = AutoPilot.active, wasFollow = BoatSpeedMod.following, wasRec = BoatSpeedMod.recording, wasBot = RaceBot.enabled;
                k.setB.accept(!k.getB.getAsBoolean());
                if ((AutoPilot.active && !wasAuto) || (BoatSpeedMod.following && !wasFollow)
                        || (BoatSpeedMod.recording && !wasRec) || (RaceBot.enabled && !wasBot)) close(); // od razu jedziemy
            }
            case 1 -> {
                dragCard = k;
                setSlider(k, mx);
            }
            case 2 -> {
                int plusX = k.x + k.w - 9 - 16, minusX = plusX - 16 - 36, by = k.y + (k.h - 16) / 2;
                if (in(mx, my, minusX, by, 16, 16)) k.dec.run();
                else if (in(mx, my, plusX, by, 16, 16)) k.inc.run();
            }
            default -> {
            }
        }
        return true;
    }

    private void setSlider(Card k, double mx) {
        double t = (mx - (k.x + 10)) / (k.w - 20);
        t = Math.max(0, Math.min(1, t));
        double v = k.min + (k.max - k.min) * t;
        v = Math.round(v / k.step) * k.step;
        k.setD.accept(Math.max(k.min, Math.min(k.max, v)));
    }

    // ---------- status ----------

    private boolean running() {
        return AutoPilot.active || BoatSpeedMod.following || BoatSpeedMod.recording || RaceBot.enabled;
    }

    private String statusLine() {
        if (RaceBot.enabled) return "Bot: " + RaceBot.status;
        if (AutoPilot.active) return String.format("AUTO jedzie  %.2f b/tick", AutoPilot.curSpeed);
        if (BoatSpeedMod.following) return "Follow  " + activeName();
        if (BoatSpeedMod.recording) return "Nagrywanie  " + BoatSpeedMod.fmt(BoatSpeedMod.recordingElapsedMs());
        return "Zatrzymane";
    }

    private void stopAll() {
        if (RaceBot.enabled) RaceBot.toggle();
        if (AutoPilot.active) AutoPilot.toggle();
        if (BoatSpeedMod.following) BoatSpeedMod.toggleFollow();
        if (BoatSpeedMod.recording) BoatSpeedMod.toggleRecord();
    }

    // ---------- render ----------

    @Override
    public void render(DrawContext c, int mxRaw, int myRaw, float delta) {
        applyTheme();
        layout();
        double dim = BoatSpeedMod.uiOpacity; // im bardziej przezroczysty panel, tym mniej przyciemniamy tło
        c.fillGradient(0, 0, width, height, ((int) (0x70 * dim)) << 24, ((int) (0x90 * dim)) << 24);

        float s = (float) sc();
        MatrixStack ms = c.getMatrices();
        ms.push();
        ms.scale(s, s, 1f);
        int mx = (int) (mxRaw / s), my = (int) (myRaw / s);

        bordered(c, x0 - 1, y0 - 1, W + 2, H + 2, 9, cBg, cBorder);
        rr(c, x0, y0 + HH, SW, H - HH, 0, cSide);
        c.fill(x0 + SW, y0 + HH, x0 + SW + 1, y0 + H - 1, cLine);
        c.fill(x0 + 1, y0 + HH, x0 + W - 1, y0 + HH + 1, cLine);

        renderHeader(c, mx, my);
        renderSidebar(c, mx, my);

        switch (page) {
            case 0 -> renderItems(c, mx, my);
            case 1 -> renderSettings(c, mx, my);
            case 2 -> renderHistory(c, mx, my);
            case 3 -> renderConfigs(c, mx, my);
            case 4 -> renderThemes(c, mx, my);
            default -> renderLicense(c, mx, my);
        }

        int fy = y0 + H - 15;
        text(c, statusLine(), cx() + 8, fy, running() ? cGreen : cDim);
        String right = page == 3
                ? (renameIdx >= 0 ? "Enter = zapisz   Esc = anuluj" : "Klik = wybierz   zielony = jedź")
                : "Zmiany zapisują się automatycznie";
        textR(c, right, x0 + W - 10, fy, cFaint);

        ms.pop();
    }

    private void renderHeader(DrawContext c, int mx, int my) {
        rr(c, x0 + 10, y0 + 10, 18, 18, 5, acc);
        textC(c, "S", x0 + 19, y0 + 15, 0xFFFFFFFF);
        text(c, "shooters.mods", x0 + 34, y0 + 8, cHi);
        text(c, "łódka  v" + BoatSpeedMod.version(), x0 + 34, y0 + 20, cDim);

        int closeX = x0 + W - 10 - 24, by = y0 + 7;
        rr(c, closeX, by, 24, 24, 6, in(mx, my, closeX, by, 24, 24) ? cSel : cCard);
        drawX(c, closeX + 12, by + 12, cText);

        int startX = closeX - 6 - 66;
        boolean run = running();
        rr(c, startX, by, 66, 24, 6, cBtnHi);
        if (run) drawStop(c, startX + 14, by + 12, cOnBtnHi);
        else drawPlay(c, startX + 14, by + 12, cOnBtnHi);
        text(c, run ? "Stop" : "Start", startX + 26, by + 7, cOnBtnHi);

        int pillW = 136, pillX = startX - 6 - pillW;
        if (pillX > x0 + 132) {
            rr(c, pillX, by, pillW, 24, 6, cCard);
            rr(c, pillX + 8, by + 10, 4, 4, 2, run ? cGreen : cFaint);
            int a = BoatSpeedMod.activeCfg;
            String l1 = AutoPilot.active ? "AUTO" : (a >= 0 && a < BoatSpeedMod.configs.size()
                    ? BoatSpeedMod.configs.get(a).name : "Łódka");
            text(c, fit(l1, pillW - 26), pillX + 18, by + 2, cText);
            text(c, fit(statusLine(), pillW - 26), pillX + 18, by + 13, cDim);
        }
    }

    private void renderSidebar(DrawContext c, int mx, int my) {
        text(c, "ŁÓDKA", x0 + 13, y0 + HH + 9, cFaint);
        for (int i = 0; i < NAV.length; i++) {
            int ix = x0 + 6, iy = y0 + HH + 24 + i * 27, iw = SW - 12;
            boolean sel = i == page;
            if (sel) {
                rr(c, ix, iy, iw, 25, 6, cSel);
                c.fill(ix, iy + 6, ix + 2, iy + 19, acc);
            } else if (in(mx, my, ix, iy, iw, 25)) {
                rr(c, ix, iy, iw, 25, 6, cNavH);
            }
            int col = sel ? cHi : cDim;
            switch (i) {
                case 0 -> iconBox(c, ix + 8, iy + 8, col);
                case 1 -> iconGear(c, ix + 8, iy + 8, col);
                case 2 -> iconClock(c, ix + 8, iy + 8, col);
                case 3 -> iconFolder(c, ix + 8, iy + 8, col);
                case 4 -> iconTheme(c, ix + 8, iy + 8, col);
                default -> iconKey(c, ix + 8, iy + 8, col);
            }
            text(c, NAV[i], ix + 23, iy + 8, col);
        }
    }

    // --- Przedmioty ---

    private boolean featOn(int i) {
        return switch (i) {
            case 0 -> RaceBot.enabled;
            case 1 -> RaceBot.webhookOn && Webhook.valid(RaceBot.webhookUrl);
            case 2 -> AutoPilot.active;
            case 3 -> BoatSpeedMod.speedEnabled;
            case 4 -> BoatSpeedMod.ghostWalls;
            case 5 -> BoatSpeedMod.showTrail;
            case 6 -> BoatSpeedMod.following;
            case 7 -> XmasAssist.enabled;
            default -> BoatSpeedMod.recording;
        };
    }

    private String featSub(int i) {
        return switch (i) {
            case 0 -> RaceBot.enabled ? RaceBot.status : "do NPC i w kółko";
            case 1 -> Webhook.valid(RaceBot.webhookUrl) ? (RaceBot.webhookOn ? "włączony" : "wyłączony") : "wklej adres";
            case 2 -> AutoPilot.active ? "jedzie sam" : "sam wyznacza trasę";
            case 3 -> String.format("%.2f b/tick", BoatSpeedMod.speed);
            case 4 -> "przez ściany";
            case 5 -> "cienka linia trasy";
            case 6 -> BoatSpeedMod.following ? "jedzie po trasie" : activeName();
            case 7 -> XmasAssist.role.isEmpty() ? "pomoc bez walki" : "rola: " + XmasAssist.role;
            default -> BoatSpeedMod.recording ? BoatSpeedMod.fmt(BoatSpeedMod.recordingElapsedMs()) : "nagraj trasę";
        };
    }

    private void renderItems(DrawContext c, int mx, int my) {
        int lx = cx() + 8, ly = cy() + 8;
        text(c, "Przedmioty", lx, ly, cHi);
        text(c, FEAT.length + " funkcji", lx, ly + 12, cDim);

        int rows = listRows();
        featScroll = Math.max(0, Math.min(featScroll, Math.max(0, FEAT.length - rows)));
        for (int r = 0; r < rows; r++) {
            int i = featScroll + r;
            if (i >= FEAT.length) break;
            int ry = cy() + 36 + r * (ROW + 2), rw = LW;
            boolean sel = i == feat, on = featOn(i);
            rr(c, lx, ry, rw, ROW, 5, sel ? cSel : (in(mx, my, lx, ry, rw, ROW) ? cCardH : cCard));
            if (sel) c.fill(lx, ry + 6, lx + 2, ry + ROW - 6, acc);
            rr(c, lx + 6, ry + 5, 18, 18, 5, on ? acc : cBtn);
            textC(c, FEAT[i].substring(0, 1), lx + 15, ry + 10, on ? 0xFFFFFFFF : cDim);
            text(c, fit(featSub(i), rw - 52), lx + 30, ry + 3, cDim);
            text(c, FEAT[i], lx + 30, ry + 14, cHi);
            if (on) rr(c, lx + rw - 10, ry + 12, 4, 4, 2, cGreen);
        }

        int px = cardsX(), pw = cardsW();
        text(c, FEAT[feat], px, cy() + 8, cHi);
        text(c, fit(DESC[feat], pw), px, cy() + 21, cDim);
        if (feat == 1) renderWebhook(c, mx, my);
        for (Card k : cards()) drawCard(c, k, mx, my);
    }

    // --- Webhook ---

    private int webX() { return cardsX(); }
    private int webY() { return cy() + 40; }
    private int webW() { return cardsW(); }

    private void renderWebhook(DrawContext c, int mx, int my) {
        int x = webX(), y = webY(), w = webW();
        boolean ok = Webhook.valid(webEdit ? webBuf : RaceBot.webhookUrl);
        bordered(c, x, y, w, 28, 6, cInput, webEdit ? acc : cLine);
        String val = webEdit ? webBuf : RaceBot.webhookUrl;
        if (val.isEmpty()) {
            text(c, "Kliknij i wklej adres webhooka (Ctrl+V)", x + 9, y + 10, cDim);
        } else {
            String shown = val;
            while (shown.length() > 1 && tw(shown) > w - 22) shown = shown.substring(1);
            if (shown.length() < val.length()) shown = ".." + shown.substring(Math.min(2, shown.length()));
            text(c, shown, x + 9, y + 10, ok ? cText : cRed);
            if (webEdit && (System.currentTimeMillis() / 500) % 2 == 0) {
                int cxp = x + 9 + tw(shown);
                c.fill(cxp, y + 7, cxp + 1, y + 21, cHi);
            }
        }
        String hint = webEdit ? "Enter = zapisz   Esc = anuluj   Ctrl+Backspace = wyczyść"
                : (ok ? "Adres poprawny." : "Adres webhooka z Discorda (Ustawienia kanału > Integracje).");
        text(c, fit(hint, w), x, y + 33, ok && !webEdit ? cGreen : cDim);
        text(c, fit("Powiadamia, gdy ekwipunek jest pełny oraz gdy zbierzesz maksimum skarpet", w), x, y + 47, cDim);
        text(c, fit("(" + RaceBot.sockLimit + ") i Full auto sam się wyłączy.", w), x, y + 59, cDim);
    }

    private void commitWeb() {
        if (webEdit && editWhich == 3) {
            AutoLogin.password = webBuf;
            BoatSpeedMod.saveSettings();
        } else if (webEdit && editWhich == 2) {
            License.setCode(webBuf);
        } else if (webEdit) {
            RaceBot.webhookUrl = webBuf.trim();
            BoatSpeedMod.saveSettings();
            if (!RaceBot.webhookUrl.isEmpty() && !Webhook.valid(RaceBot.webhookUrl)) BoatSpeedMod.log("Webhook: to nie jest adres webhooka Discorda");
        }
        webEdit = false;
    }

    // --- Licencja ---

    private int licX() { return cx() + 8; }
    private int licW() { return cw() - 16; }
    private int licBoxY() { return cy() + 130; }

    private void renderLicense(DrawContext c, int mx, int my) {
        int x = licX(), w = licW();
        boolean valid = License.isValid();
        text(c, "Licencja", x, cy() + 8, cHi);
        text(c, fit(License.statusText(), w), x, cy() + 20, !License.protectionOn() ? cDim : (valid ? cGreen : cRed));

        rr(c, x, cy() + 38, w, 72, 6, cCard);
        text(c, "Konto", x + 10, cy() + 46, cDim);
        text(c, fit(License.accountName(), w - 120), x + 10, cy() + 58, cText);
        text(c, "ID konta (to wyślij właścicielowi moda)", x + 10, cy() + 74, cDim);
        text(c, fit(License.accountId().isEmpty() ? "niedostępne (konto offline)" : License.accountId(), w - 120), x + 10, cy() + 86, cText);
        int bx = x + w - 92, by = cy() + 84;
        rr(c, bx, by, 82, 18, 5, in(mx, my, bx, by, 82, 18) ? cSel : cBtn);
        textC(c, "Kopiuj ID", bx + 41, by + 4, cText);

        text(c, "Kod licencji", x, cy() + 118, cDim);
        int y = licBoxY();
        bordered(c, x, y, w, 28, 6, cInput, (webEdit && editWhich == 2) ? acc : cLine);
        String val = (webEdit && editWhich == 2) ? webBuf : License.code;
        if (val.isEmpty()) {
            text(c, "Kliknij i wklej kod licencji (Ctrl+V)", x + 9, y + 10, cDim);
        } else {
            String shown = val;
            while (shown.length() > 1 && tw(shown) > w - 22) shown = shown.substring(1);
            if (shown.length() < val.length()) shown = ".." + shown.substring(Math.min(2, shown.length()));
            text(c, shown, x + 9, y + 10, cText);
            if (webEdit && editWhich == 2 && (System.currentTimeMillis() / 500) % 2 == 0) {
                int cxp = x + 9 + tw(shown);
                c.fill(cxp, y + 7, cxp + 1, y + 21, cHi);
            }
        }
        String hint = webEdit && editWhich == 2 ? "Enter = zapisz   Esc = anuluj   Ctrl+Backspace = wyczyść" : "Kod zapisuje się po Enter.";
        text(c, fit(hint, w), x, y + 33, cDim);
        text(c, fit("Licencja jest przypisana do jednego konta Minecraft. Aby ją dostać,", w), x, y + 50, cDim);
        text(c, fit("kliknij Kopiuj ID i wyślij swoje ID właścicielowi moda.", w), x, y + 62, cDim);
        renderAutoLogin(c, mx, my);
    }

    private int alY() { return licBoxY() + 70; }

    private void renderAutoLogin(DrawContext c, int mx, int my) {
        int x = licX(), w = licW(), y = alY();
        rr(c, x, y, w, 22, 5, cLine);
        text(c, "Auto-login (tylko Twoje konto, zostaje lokalnie)", x + 8, y + 7, cDim);

        int ty = y + 30;
        rr(c, x, ty, w, 28, 6, cCard);
        text(c, "Włączony", x + 9, ty + 9, cText);
        drawSwitch(c, x + w - 9 - 28, ty + 7, AutoLogin.enabled);

        int py2 = ty + 36;
        bordered(c, x, py2, w - 36, 28, 6, cInput, (webEdit && editWhich == 3) ? acc : cLine);
        String val = (webEdit && editWhich == 3) ? webBuf : AutoLogin.password;
        String shown = showPass || (webEdit && editWhich == 3) ? val : "*".repeat(val.length());
        if (val.isEmpty()) {
            text(c, "Hasło do /login (nigdzie nie wysyłane)", x + 9, py2 + 10, cDim);
        } else {
            while (tw(shown) > w - 50) shown = shown.substring(1);
            text(c, shown, x + 9, py2 + 10, cText);
            if (webEdit && editWhich == 3 && (System.currentTimeMillis() / 500) % 2 == 0) {
                int cxp = x + 9 + tw(shown);
                c.fill(cxp, py2 + 7, cxp + 1, py2 + 21, cHi);
            }
        }
        int ex = x + w - 32;
        rr(c, ex, py2, 32, 28, 6, in(mx, my, ex, py2, 32, 28) ? cSel : cBtn);
        textC(c, showPass ? "ukr" : "pokaż", ex + 16, py2 + 10, cText);
        text(c, "Wysyła raz, kilka sekund po wejściu na serwer. Hasło zapisuje się tylko", x, py2 + 36, cDim);
        text(c, "w Twoim config/boatspeed-settings.properties - nie w licencji ani webhooku.", x, py2 + 48, cDim);
    }

    private boolean clickAutoLogin(double mx, double my) {
        int x = licX(), w = licW(), y = alY();
        int ty = y + 30;
        if (in(mx, my, x, ty, w, 28)) {
            AutoLogin.enabled = !AutoLogin.enabled;
            BoatSpeedMod.saveSettings();
            return true;
        }
        int py2 = ty + 36, ex = x + w - 32;
        if (in(mx, my, ex, py2, 32, 28)) {
            showPass = !showPass;
            return true;
        }
        if (in(mx, my, x, py2, w - 36, 28)) {
            if (!webEdit) {
                webEdit = true;
                editWhich = 3;
                webBuf = AutoLogin.password;
            }
            return true;
        }
        return false;
    }

    private boolean clickLicense(double mx, double my) {
        int x = licX(), w = licW();
        if (clickAutoLogin(mx, my)) return true;
        if (in(mx, my, x + w - 92, cy() + 84, 82, 18)) {
            if (client != null) client.keyboard.setClipboard(License.accountId());
            BoatSpeedMod.log("Skopiowano ID konta");
            return true;
        }
        if (in(mx, my, x, licBoxY(), w, 28)) {
            if (!webEdit) {
                webEdit = true;
                editWhich = 2;
                webBuf = License.code;
            }
            return true;
        }
        return false;
    }

    // --- Ustawienia ---

    private void renderSettings(DrawContext c, int mx, int my) {
        text(c, "Ustawienia", cx() + 8, cy() + 8, cHi);
        text(c, "ogólne", cx() + 8, cy() + 20, cDim);
        for (Card k : cards()) drawCard(c, k, mx, my);
    }

    // --- Motywy ---

    private int swatchW() { return (cw() - 16 - 2 * 4) / 3; }

    private void renderThemes(DrawContext c, int mx, int my) {
        text(c, "Motywy", cx() + 8, cy() + 8, cHi);
        text(c, "Kolor akcentu", cx() + 8, cy() + 22, cDim);
        int sw = swatchW();
        for (int i = 0; i < ACCENTS.length; i++) {
            int sx = cx() + 8 + (i % 3) * (sw + 4), sy = cy() + 36 + (i / 3) * 26;
            boolean sel = i == BoatSpeedMod.uiAccent;
            boolean hov = in(mx, my, sx, sy, sw, 22);
            if (sel) bordered(c, sx, sy, sw, 22, 5, cCard, ACCENTS[i]);
            else rr(c, sx, sy, sw, 22, 5, hov ? cCardH : cCard);
            rr(c, sx + 6, sy + 5, 12, 12, 3, ACCENTS[i]);
            text(c, ACC_NAMES[i], sx + 24, sy + 6, cText);
        }
        for (Card k : cards()) drawCard(c, k, mx, my);
    }

    private boolean clickThemes(double mx, double my) {
        int sw = swatchW();
        for (int i = 0; i < ACCENTS.length; i++) {
            int sx = cx() + 8 + (i % 3) * (sw + 4), sy = cy() + 36 + (i / 3) * 26;
            if (in(mx, my, sx, sy, sw, 22)) {
                BoatSpeedMod.uiAccent = i;
                return true;
            }
        }
        for (Card k : cards()) if (clickCard(k, mx, my)) return true;
        return false;
    }

    // --- Historia ---

    private void renderHistory(DrawContext c, int mx, int my) {
        text(c, "Historia", cx() + 8, cy() + 8, cHi);
        text(c, BoatSpeedMod.history.size() + " wpisów", cx() + 8, cy() + 20, cDim);
        int bw = 62, bx = cx() + cw() - 8 - bw, by = cy() + 8;
        rr(c, bx, by, bw, 18, 5, in(mx, my, bx, by, bw, 18) ? cSel : cBtn);
        textC(c, "Wyczyść", bx + bw / 2, by + 4, cText);

        int rows = Math.max(1, (ch() - 36 - 22) / 13);
        List<String> h = BoatSpeedMod.history;
        histScroll = Math.max(0, Math.min(histScroll, Math.max(0, h.size() - rows)));
        if (h.isEmpty()) text(c, "Brak zdarzeń", cx() + 8, cy() + 40, cDim);
        for (int r = 0; r < rows; r++) {
            int i = histScroll + r;
            if (i >= h.size()) break;
            text(c, fit(h.get(i), cw() - 20), cx() + 10, cy() + 38 + r * 13, r == 0 && histScroll == 0 ? cText : cDim);
        }
    }

    // --- Configi ---

    private void renderConfigs(DrawContext c, int mx, int my) {
        List<BoatSpeedMod.Cfg> list = BoatSpeedMod.configs;
        text(c, "Configi", cx() + 8, cy() + 8, cHi);
        text(c, list.size() + " tras", cx() + 8, cy() + 20, cDim);
        int bw = 80, bx = cx() + cw() - 8 - bw, by = cy() + 8;
        boolean rec = BoatSpeedMod.recording;
        rr(c, bx, by, bw, 18, 5, in(mx, my, bx, by, bw, 18) ? cSel : cBtn);
        if (rec) drawStop(c, bx + 12, by + 9, cRed);
        textC(c, rec ? "Stop" : "+ Nagraj", bx + bw / 2 + (rec ? 6 : 0), by + 4, cText);

        int rows = listRows();
        cfgScroll = Math.max(0, Math.min(cfgScroll, Math.max(0, list.size() - rows)));
        if (list.isEmpty()) {
            text(c, "Brak zapisanych tras", cx() + 8, cy() + 42, cDim);
            text(c, "Kliknij \"+ Nagraj\" i przejedź trasę.", cx() + 8, cy() + 55, cDim);
        }
        for (int r = 0; r < rows; r++) {
            int i = cfgScroll + r;
            if (i >= list.size()) break;
            int rx = cx() + 8, ry = cy() + 36 + r * (ROW + 2), rw = cw() - 16;
            boolean active = i == BoatSpeedMod.activeCfg;
            if (i == renameIdx) {
                bordered(c, rx, ry, rw, ROW, 5, cInput, acc);
                boolean blink = (System.currentTimeMillis() / 500) % 2 == 0;
                if (renameBuf.isEmpty()) {
                    text(c, fit(list.get(i).name, rw - 20), rx + 8, ry + 9, cDim);
                    if (blink) c.fill(rx + 7, ry + 6, rx + 8, ry + ROW - 6, cHi);
                } else {
                    String shown = fit(renameBuf, rw - 20);
                    text(c, shown, rx + 8, ry + 9, cHi);
                    if (blink) {
                        int cxp = rx + 8 + tw(shown);
                        c.fill(cxp, ry + 6, cxp + 1, ry + ROW - 6, cHi);
                    }
                }
                continue;
            }
            boolean hover = in(mx, my, rx, ry, rw, ROW);
            rr(c, rx, ry, rw, ROW, 5, active ? cSel : (hover ? cCardH : cCard));
            if (active) c.fill(rx, ry + 6, rx + 2, ry + ROW - 6, acc);
            String tm = BoatSpeedMod.fmt(list.get(i).frames.size() * 50L);
            int icons = 3 * 20 + 4;
            text(c, fit(list.get(i).name, rw - icons - 70), rx + 9, ry + 9, active ? cHi : cText);
            textR(c, tm, rx + rw - icons - 4, ry + 9, cDim);
            int xx = rx + rw - 22, px2 = xx - 20, gx = px2 - 20, by2 = ry + 5;
            drawPlay(c, gx + 9, by2 + 9, in(mx, my, gx, by2, 18, 18) ? cHi : cGreen);
            drawPencil(c, px2 + 9, by2 + 9, in(mx, my, px2, by2, 18, 18) ? cHi : cDim);
            drawX(c, xx + 9, by2 + 9, in(mx, my, xx, by2, 18, 18) ? cRed : cDim);
        }
    }

    private void commitRename() {
        if (renameIdx >= 0) BoatSpeedMod.renameConfig(renameIdx, renameBuf);
        renameIdx = -1;
        renameBuf = "";
    }

    // ---------- kliknięcia ----------

    @Override
    public boolean mouseClicked(double mxRaw, double myRaw, int button) {
        if (button != 0) return super.mouseClicked(mxRaw, myRaw, button);
        layout();
        double mx = mxRaw / sc(), my = myRaw / sc();
        if (webEdit && !((page == 0 && feat == 1 && in(mx, my, webX(), webY(), webW(), 28))
                || (page == 5 && in(mx, my, licX(), licBoxY(), licW(), 28))
                || (page == 5 && in(mx, my, licX(), alY() + 66, licW() - 36, 28)))) commitWeb();

        if (renameIdx >= 0) {
            int r = renameIdx - cfgScroll;
            int rx = cx() + 8, ry = cy() + 36 + r * (ROW + 2), rw = cw() - 16;
            if (page != 3 || !in(mx, my, rx, ry, rw, ROW)) commitRename();
            else return true;
        }

        int closeX = x0 + W - 10 - 24, by = y0 + 7;
        if (in(mx, my, closeX, by, 24, 24)) {
            close();
            return true;
        }
        int startX = closeX - 6 - 66;
        if (in(mx, my, startX, by, 66, 24)) {
            if (running()) {
                stopAll();
            } else {
                AutoPilot.toggle();
                if (AutoPilot.active) close();
            }
            return true;
        }

        for (int i = 0; i < NAV.length; i++) {
            int ix = x0 + 6, iy = y0 + HH + 24 + i * 27, iw = SW - 12;
            if (in(mx, my, ix, iy, iw, 25)) {
                page = i;
                return true;
            }
        }

        switch (page) {
            case 0 -> {
                int lx = cx() + 8;
                int rows = listRows();
                for (int r = 0; r < rows; r++) {
                    int i = featScroll + r;
                    if (i >= FEAT.length) break;
                    int ry = cy() + 36 + r * (ROW + 2);
                    if (in(mx, my, lx, ry, LW, ROW)) {
                        feat = i;
                        return true;
                    }
                }
                if (feat == 1 && in(mx, my, webX(), webY(), webW(), 28)) {
                    if (!webEdit) {
                        webEdit = true;
                        editWhich = 1;
                        webBuf = RaceBot.webhookUrl;
                    }
                    return true;
                }
                for (Card k : cards()) if (clickCard(k, mx, my)) return true;
            }
            case 1 -> {
                for (Card k : cards()) if (clickCard(k, mx, my)) return true;
            }
            case 2 -> {
                int bw = 62, bx = cx() + cw() - 8 - bw, bty = cy() + 8;
                if (in(mx, my, bx, bty, bw, 18)) {
                    BoatSpeedMod.history.clear();
                    return true;
                }
            }
            case 3 -> {
                if (clickConfigs(mx, my)) return true;
            }
            case 4 -> {
                if (clickThemes(mx, my)) return true;
            }
            default -> {
                if (clickLicense(mx, my)) return true;
            }
        }
        return super.mouseClicked(mxRaw, myRaw, button);
    }

    private boolean clickConfigs(double mx, double my) {
        List<BoatSpeedMod.Cfg> list = BoatSpeedMod.configs;
        int bw = 80, bx = cx() + cw() - 8 - bw, bty = cy() + 8;
        if (in(mx, my, bx, bty, bw, 18)) {
            BoatSpeedMod.toggleRecord();
            if (BoatSpeedMod.recording) close();
            return true;
        }
        int rows = listRows();
        for (int r = 0; r < rows; r++) {
            int i = cfgScroll + r;
            if (i >= list.size()) break;
            int rx = cx() + 8, ry = cy() + 36 + r * (ROW + 2), rw = cw() - 16;
            if (!in(mx, my, rx, ry, rw, ROW)) continue;
            int xx = rx + rw - 22, px2 = xx - 20, gx = px2 - 20, by2 = ry + 5;
            if (in(mx, my, gx, by2, 18, 18)) {
                BoatSpeedMod.selectConfig(i);
                BoatSpeedMod.toggleFollow();
                if (BoatSpeedMod.following) close();
            } else if (in(mx, my, px2, by2, 18, 18)) {
                renameIdx = i;
                renameBuf = list.get(i).name;
            } else if (in(mx, my, xx, by2, 18, 18)) {
                BoatSpeedMod.deleteConfig(i);
            } else {
                BoatSpeedMod.selectConfig(i);
            }
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(double mxRaw, double myRaw, int button, double dx, double dy) {
        if (dragCard != null) {
            setSlider(dragCard, mxRaw / sc());
            return true;
        }
        return super.mouseDragged(mxRaw, myRaw, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        dragCard = null;
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double horizontal, double vertical) {
        int d = (int) -Math.signum(vertical);
        switch (page) {
            case 0 -> featScroll += d;
            case 2 -> histScroll += d;
            case 3 -> cfgScroll += d;
            default -> {
                return super.mouseScrolled(mx, my, horizontal, vertical);
            }
        }
        return true;
    }

    @Override
    public boolean charTyped(char chr, int modifiers) {
        if (webEdit) {
            int max = editWhich == 3 ? 64 : 400;
            if (chr >= 32 && chr != 127 && webBuf.length() < max) webBuf += chr;
            return true;
        }
        if (renameIdx >= 0) {
            if (chr >= 32 && chr != 127 && renameBuf.length() < 24) renameBuf += chr;
            return true;
        }
        return super.charTyped(chr, modifiers);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (webEdit) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                webEdit = false;
            } else if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                commitWeb();
            } else if (keyCode == GLFW.GLFW_KEY_BACKSPACE) {
                if (hasControlDown()) webBuf = "";
                else if (!webBuf.isEmpty()) webBuf = webBuf.substring(0, webBuf.length() - 1);
            } else if (keyCode == GLFW.GLFW_KEY_V && hasControlDown() && client != null) {
                String clip = client.keyboard.getClipboard();
                if (clip != null) {
                    clip = clip.replaceAll("[\\r\\n\\t ]", "");
                    webBuf = (webBuf + clip);
                    if (webBuf.length() > 400) webBuf = webBuf.substring(0, 400);
                }
            }
            return true;
        }
        if (renameIdx >= 0) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                renameIdx = -1;
                renameBuf = "";
            } else if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                commitRename();
            } else if (keyCode == GLFW.GLFW_KEY_BACKSPACE && !renameBuf.isEmpty()) {
                renameBuf = renameBuf.substring(0, renameBuf.length() - 1);
            }
            return true; // podczas pisania nic innego nie zamyka menu
        }
        if (BoatSpeedMod.isOpenGuiKey(keyCode, scanCode)) {
            close();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }
}
