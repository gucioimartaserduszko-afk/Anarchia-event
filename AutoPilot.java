package pl.boatspeed;

import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.vehicle.AbstractBoatEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * AUTO (legit): czytamy bloki wokół łódki, wyznaczamy środek drogi i JEDZIEMY NACISKAJĄC PRAWDZIWE KLAWISZE
 * (W/A/D/S) jak gracz. Prędkość i skręt wynikają z normalnej fizyki łódki, więc serwer nie widzi nielegalnych ruchów
 * (wcześniej ustawiana na sztywno prędkość była cofana na wodzie i szkle, gdzie łódka naturalnie jedzie wolniej).
 * Kierunki w płaszczyźnie XZ: kąt a, wektor = (cos a, sin a); yaw łódki = a - 90°.
 */
public class AutoPilot {
    public static boolean active = false;
    public static double curSpeed = 0;
    public static double maxTurnDeg = 14;   // (zachowane w zapisie ustawień; sterowanie idzie klawiszami)
    public static double pidP = 1.0;        // sterowanie PD: jak mocno reagować na błąd kierunku
    public static double pidD = 0.35;       // sterowanie PD: jak mocno tłumić na podstawie mierzonej prędkości skrętu
    public static double overtake = 0.9;    // o ile (bl.) zjechać w bok, gdy rywal jest tuż przed nami
    public static double cornerSlow = 0.45; // jak mocno zwalniać w zakrętach (0-1)
    public static double maxSpeed = 4.0;    // limit prędkości w b/tick (0-4); 4 = tyle, ile pozwala fizyka łódki
    public static int bumps = 0;            // ile razy uderzyliśmy w ścianę
    public static boolean autoPowerup = true; // sam używa zebranego power-upu (Shift), gdy coś masz

    /**
     * TRYB TURBO (eksperymentalny, domyślnie wyłączony): zamiast naciskać W/A/D, ustawia prędkość łódki
     * wprost, jak w starych wersjach moda. Jedzie szybciej niż pozwala fizyka W trzymanego ręcznie, ALE
     * to właśnie ten mechanizm powodował cofanie przez serwer (ruch wygląda na "nielegalny"), więc może
     * się powtórzyć - to kompromis prędkość/ryzyko, nie naprawiona wersja tamtego problemu.
     */
    public static boolean turbo = false;
    public static double turboAccel = 0.22; // jak szybko turbo dochodzi do zadanej prędkości (mniej = łagodniej, mniej odbić)
    private static int powerupCd = 0;
    public static double wallMargin = 0.85; // odstęp od ściany (bloki)
    public static double steerDead = 3.0;   // martwa strefa skrętu (stopnie) - większa = spokojniej
    public static boolean ignoreFloor = true; // nie sprawdzaj podłoża (woda/szkło/lód - liczą się tylko ściany)
    public static int grace = 0;            // wstrzymaj wykrywanie "utknięcia" (odliczanie przed startem)
    public static int launch = 0;           // ticki "jedź prosto" tuż po wejściu do łódki
    /** Wyznaczona trasa przed łódką (do rysowania linii). */
    public static final List<BoatSpeedMod.Frame> path = new ArrayList<>();

    private static final int STEPS = 24;
    private static final double STEP = 2.0;
    private static final double MAXR = 24.0;
    private static final double RAY_STEP = 0.5;

    private static final int R = 32, N = 2 * R + 1;
    private static final byte[] grid = new byte[N * N];
    private static ClientWorld world;
    private static int gx0, gz0, gy;
    private static int gcx, gcz, gAge = 999, gLastY = Integer.MIN_VALUE;
    private static double gby;

    private static double heading = 0, lastForwardHeading = 0;
    private static boolean hasForwardHeading = false;
    private static float lastYaw = 0;
    private static boolean ourBack = false, keysHeld = false;
    private static int rivalDisagree = 0;
    private static boolean lastHit = false;
    private static int stuck = 0, noRoad = 0, reverse = 0, recoveries = 0, calm = 0, logCool = 0;
    private static double lastTickX, lastTickZ;
    private static boolean hasLastTick = false;
    private static int teleportSettle = 0;

    private static void note(String s) {
        if (logCool == 0) {
            BoatSpeedMod.log("AUTO: " + s);
            logCool = 20;
        }
    }

    // ---------- start / stop ----------

    public static void toggle() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (active) {
            stop(mc, "AUTO wyłączony");
            return;
        }
        begin(mc, true);
    }

    public static boolean begin(MinecraftClient mc, boolean announce) {
        if (!License.require(mc)) return false;
        AbstractBoatEntity boat = null;
        if (mc.player != null && mc.player.getVehicle() instanceof AbstractBoatEntity b) boat = b;
        if (boat == null) {
            if (announce) BoatSpeedMod.msg(mc, "Najpierw wsiądź do łódki");
            return false;
        }
        if (BoatSpeedMod.recording) BoatSpeedMod.toggleRecord();
        BoatSpeedMod.following = false;
        lastYaw = boat.getYaw();
        bumps = 0;
        rivalDisagree = 0;
        lastHit = false;
        lastForwardHeading = Math.toRadians(boat.getYaw()) + Math.PI / 2;
        hasForwardHeading = true;
        stuck = 0;
        noRoad = 0;
        reverse = 0;
        recoveries = 0;
        calm = 0;
        path.clear();
        active = true;
        if (announce) BoatSpeedMod.msg(mc, "AUTO włączony (S = hamulec i wyłączenie)");
        return true;
    }

    public static void stop(MinecraftClient mc, String message) {
        active = false;
        path.clear();
        curSpeed = 0;
        releaseKeys(mc);
        if (message != null) BoatSpeedMod.msg(mc, message);
    }

    private static void apply(MinecraftClient mc, boolean f, boolean b, boolean l, boolean r) {
        mc.options.forwardKey.setPressed(f);
        mc.options.backKey.setPressed(b);
        mc.options.leftKey.setPressed(l);
        mc.options.rightKey.setPressed(r);
        ourBack = b;
        keysHeld = true;
    }

    private static void releaseKeys(MinecraftClient mc) {
        if (!keysHeld) return;
        mc.options.forwardKey.setPressed(false);
        mc.options.backKey.setPressed(false);
        mc.options.leftKey.setPressed(false);
        mc.options.rightKey.setPressed(false);
        ourBack = false;
        keysHeld = false;
    }

    // ---------- czytanie świata (siatka) ----------

    /** Siatka jest używana ponownie przez kilka ticków; przebudowa gdy łódka odjedzie. Poziom stabilny (bez skakania na wodzie). */
    private static void beginGrid(ClientWorld w, double bx, double by, double bz) {
        int ix = (int) Math.floor(bx), iz = (int) Math.floor(bz);
        int yy = (int) Math.floor(by + 0.5);
        gby = by;
        if (world != w || Math.abs(ix - gcx) > 8 || Math.abs(iz - gcz) > 8 || yy != gLastY || ++gAge > 40) {
            world = w;
            gcx = ix;
            gcz = iz;
            gx0 = ix - R;
            gz0 = iz - R;
            gy = yy;
            gLastY = yy;
            gAge = 0;
            Arrays.fill(grid, (byte) 0);
        }
    }

    private static boolean computeBlocked(int ix, int iz) {
        BlockPos p = new BlockPos(ix, gy, iz);
        BlockState st = world.getBlockState(p);
        VoxelShape sh = st.getCollisionShape(world, p);
        if (!sh.isEmpty()) {
            double top = gy + sh.getMax(Direction.Axis.Y);
            if (top > gby + 0.06) return true; // ściana
        }
        if (ignoreFloor) return false;
        BlockPos f1 = new BlockPos(ix, gy - 1, iz);
        BlockState s1 = world.getBlockState(f1);
        if (!s1.getCollisionShape(world, f1).isEmpty() || !s1.getFluidState().isEmpty()) return false;
        BlockPos f2 = new BlockPos(ix, gy - 2, iz);
        BlockState s2 = world.getBlockState(f2);
        return s2.getCollisionShape(world, f2).isEmpty() && s2.getFluidState().isEmpty();
    }

    private static boolean cellBlocked(int ix, int iz) {
        int ci = ix - gx0, cj = iz - gz0;
        if (ci < 0 || cj < 0 || ci >= N || cj >= N) return true;
        int idx = ci * N + cj;
        byte g = grid[idx];
        if (g == 0) {
            g = computeBlocked(ix, iz) ? (byte) 2 : (byte) 1;
            grid[idx] = g;
        }
        return g == 2;
    }

    static boolean pointFree(double x, double z, double m) {
        int ix = (int) Math.floor(x), iz = (int) Math.floor(z);
        if (cellBlocked(ix, iz)) return false;
        double fx = x - ix, fz = z - iz;
        boolean l = fx < m, r = 1 - fx < m, d = fz < m, u = 1 - fz < m;
        if (l && cellBlocked(ix - 1, iz)) return false;
        if (r && cellBlocked(ix + 1, iz)) return false;
        if (d && cellBlocked(ix, iz - 1)) return false;
        if (u && cellBlocked(ix, iz + 1)) return false;
        if (l && d && cellBlocked(ix - 1, iz - 1)) return false;
        if (r && d && cellBlocked(ix + 1, iz - 1)) return false;
        if (l && u && cellBlocked(ix - 1, iz + 1)) return false;
        if (r && u && cellBlocked(ix + 1, iz + 1)) return false;
        return true;
    }

    static double ray(double x, double z, double ang, double max, double m) {
        double dx = Math.cos(ang), dz = Math.sin(ang);
        for (double d = RAY_STEP; d <= max; d += RAY_STEP) {
            if (!pointFree(x + dx * d, z + dz * d, m)) return d - RAY_STEP;
        }
        return max;
    }

    static double wrap(double a) {
        while (a > Math.PI) a -= 2 * Math.PI;
        while (a < -Math.PI) a += 2 * Math.PI;
        return a;
    }

    static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    // ---------- wyznaczanie trasy ----------

    private static void plan(double bx, double by, double bz, double a0, double m) {
        List<RacingLine.Slice> slices = RacingLine.scan(bx, bz, a0, m, STEPS, STEP, MAXR);
        double[] off = RacingLine.relax(slices, 0.55, 5);
        path.clear();
        path.add(new BoatSpeedMod.Frame(bx, by, bz, 0f));
        path.addAll(RacingLine.toPath(slices, off, by));
    }

    private static double bestOpenDirection(double bx, double bz, double m) {
        double best = -1, bestAng = heading;
        for (int i = 0; i < 24; i++) {
            double ang = i * (Math.PI * 2 / 24);
            double clear = ray(bx, bz, ang, 12.0, m);
            double score = clear - Math.abs(wrap(ang - heading)) * 0.8;
            if (score > best) {
                best = score;
                bestAng = ang;
            }
        }
        return bestAng;
    }

    // ---------- jazda (klawiszami) ----------

    public static void tick(MinecraftClient mc, AbstractBoatEntity boat) {
        if (!ourBack && mc.options.backKey.isPressed()) { // gracz sam wcisnął S
            stop(mc, "AUTO wyłączony (hamulec)");
            return;
        }
        ClientWorld w = mc.world;
        if (w == null) return;
        if (logCool > 0) logCool--;
        if (grace > 0) grace--;
        double bx = boat.getX(), by = boat.getY(), bz = boat.getZ();

        // Teleportacja (serwer "cofnął" łódkę, bo wyglądała na zbyt szybką/przez ścianę): skok pozycji
        // dużo większy niż to, co mogliśmy przejechać przy obecnej prędkości. Po takim skoku na chwilę
        // nie ufamy pomiarom (yaw, offset trasy) i jedziemy spokojnie prosto, aż się ustabilizuje.
        if (hasLastTick) {
            double jump = Math.hypot(bx - lastTickX, bz - lastTickZ);
            double expected = Math.max(curSpeed, 0.2) * 1.6 + 0.6;
            if (jump > expected && jump > 1.2) {
                teleportSettle = 15;
                note("cofnięcie przez serwer, stabilizuję kurs");
            }
        }
        lastTickX = bx;
        lastTickZ = bz;
        hasLastTick = true;
        if (teleportSettle > 0) teleportSettle--;

        beginGrid(w, bx, by, bz);

        float yaw = boat.getYaw();
        double boatHeading = Math.toRadians(yaw) + Math.PI / 2;
        Vec3d vel = boat.getVelocity();
        double v = Math.hypot(vel.x, vel.z);
        curSpeed = v;

        // Po odbiciu od ściany serwer czasem obraca łódkę/jej yaw o dużą wartość.
        // Przy małej prędkości nie przyjmuj nagłego obrotu jako nowego kierunku jazdy:
        // zachowaj poprzedni kurs i wróć do niego sterowaniem do przodu (bez S/reverse).
        if (!hasForwardHeading) {
            lastForwardHeading = boatHeading;
            hasForwardHeading = true;
        }
        if (v > 0.10) {
            double velocityHeading = Math.atan2(vel.z, vel.x);
            // do kursu trasy wliczamy tylko ruch "do przodu" (zgodny z yaw) i nie odwrotny do dotychczasowego kursu
            if (Math.abs(wrap(velocityHeading - boatHeading)) < Math.toRadians(75)
                    && Math.abs(wrap(velocityHeading - lastForwardHeading)) < Math.toRadians(100)) {
                lastForwardHeading += clamp(wrap(velocityHeading - lastForwardHeading), -Math.toRadians(4), Math.toRadians(4));
            }
        }
        // kierunek toru wg innych łódek: jeśli rywale jadą w przeciwną stronę niż nasz kurs, to jedziemy pod prąd
        if (RaceHud.rivalCnt >= 2 && !Double.isNaN(RaceHud.rivalAng)) {
            if (Math.abs(wrap(RaceHud.rivalAng - lastForwardHeading)) > Math.toRadians(110)) {
                if (++rivalDisagree > 20) {
                    lastForwardHeading = RaceHud.rivalAng;
                    rivalDisagree = 0;
                    note("kierunek toru wg rywali, zawracam");
                }
            } else {
                rivalDisagree = 0;
            }
        } else {
            rivalDisagree = 0;
        }
        boolean hit = boat.horizontalCollision;
        if (hit && !lastHit) {
            bumps++;
            note("uderzenie w ścianę (" + bumps + ")");
        }
        lastHit = hit;
        double yawJump = Math.abs(wrap(boatHeading - lastForwardHeading));
        boolean wrongWay = yawJump > Math.toRadians(100); // łódka obrócona tyłem do trasy po uderzeniu
        if (wrongWay) note("łódka tyłem do trasy, zawracam");
        heading = (wrongWay || (v < 0.08 && yawJump > Math.toRadians(48))) ? lastForwardHeading : boatHeading;

        // trasę planujemy z kierunku faktycznego ruchu (łódka na lodzie dryfuje, yaw to nie kierunek jazdy)
        double planHeading = heading;
        if (v > 0.35) {
            double vh = Math.atan2(vel.z, vel.x);
            if (Math.abs(wrap(vh - heading)) < Math.toRadians(70)) planHeading = vh;
        }

        // im szybciej, tym większy zapas od ściany (przy uderzeniach w ostatnim czasie - jeszcze większy, dopóki się nie uspokoi)
        double bumpPad = Math.min(0.6, bumps * 0.06);
        double m = clamp(wallMargin + 0.30 + v * 0.55 + bumpPad, 1.2, 3.0);
        plan(bx, by, bz, planHeading, m);
        if (path.size() < 4) plan(bx, by, bz, planHeading, m * 0.6);
        if (path.size() < 4) plan(bx, by, bz, planHeading, m * 0.45);
        int n = path.size();

        double target = maxSpeed;      // tu: maksymalna prędkość, reszta to fizyka łódki
        double ang = heading;
        double ahead = ray(bx, bz, planHeading, MAXR, m);

        if (RaceHud.nearest >= 0 && RaceHud.nearest < 5.0 && RaceHud.nearestDx * Math.cos(planHeading)
                + RaceHud.nearestDz * Math.sin(planHeading) > RaceHud.nearest * 0.5) {
            double side = (-RaceHud.nearestDx * Math.sin(planHeading) + RaceHud.nearestDz * Math.cos(planHeading)) >= 0 ? -1 : 1;
            for (int i = 0; i < n && i < path.size(); i++) {
                BoatSpeedMod.Frame f = path.get(i);
                double w2 = overtake * Math.max(0, 1.0 - i / (double) Math.max(1, n));
                path.set(i, new BoatSpeedMod.Frame(f.x() + side * w2 * -Math.sin(planHeading),
                        f.y(), f.z() + side * w2 * Math.cos(planHeading), f.yaw()));
            }
        }

        if (n >= 3) {
            noRoad = 0;
            // "Pure-W": W trzymane niemal cały czas - prędkość w zakręcie ogranicza sama fizyka
            // (wektor prędkości nie nadąża od razu za skrętem), a NIE sztuczne, wczesne puszczanie gazu.
            // Patrzymy krócej, tylko żeby trafnie skręcać, nie po to, żeby zwalniać z wyprzedzeniem.
            double look = clamp(v * 3.0 + 2.0, 2.0, 8.0);
            int idx = (int) clamp(Math.round(look / STEP), 1, n - 1);
            BoatSpeedMod.Frame t = path.get(idx);
            ang = Math.atan2(t.z() - bz, t.x() - bx);

            // Hamuj tylko tuż przed realną ścianą, nie przed samym zakrętem.
            if (ahead < 4.5) target = Math.min(target, 0.22 * ahead + 0.15);
        } else {
            target = Math.min(target, 0.5);      // brak drogi: jedź prosto powoli, nie rzucaj się
            if (grace == 0 && ++noRoad > 40) {
                note("ciasny odcinek, szukam otwartego kierunku (bez cofania)");
                ang = bestOpenDirection(bx, bz, m * 0.75);
                target = Math.min(target, 0.22);
                noRoad = 0;
                recoveries = Math.min(recoveries + 1, 6);
            }
        }

        // start wyścigu: jedź prosto przed siebie (żeby nie ruszyć do tyłu przez zły kierunek z planera)
        if (launch > 0) {
            launch--;
            if (ahead < 8.0) launch = 0;
            else ang = heading;
        }

        boolean fwd, back = false;
        if (reverse > 0) reverse = 0; // recovery wyłącznie do przodu
        fwd = true;

        // sterowanie klawiszami A/D z przewidywaniem (łódka na lodzie długo się kręci po puszczeniu klawisza)
        if (v > 0.4 && launch == 0) {
            double velAng = Math.atan2(vel.z, vel.x);
            if (Math.abs(wrap(velAng - heading)) < Math.toRadians(70)) {
                ang += clamp(1.4 * wrap(ang - velAng), -Math.toRadians(50), Math.toRadians(50));
            }
        }
        double want = Math.toDegrees(ang) - 90.0;
        float err = MathHelper.wrapDegrees((float) (want - yaw));
        float rate = MathHelper.wrapDegrees(yaw - lastYaw);
        lastYaw = yaw;
        double pred = pidP * err - pidD * rate; // PD: proporcjonalnie do błędu, tłumione mierzoną prędkością skrętu
        double dz2 = clamp(steerDead * (1.0 - 0.4 * Math.min(1.0, v)), steerDead * 0.5, steerDead); // przy większej prędkości mniejsza martwa strefa - szybsza korekta
        boolean left = pred < -dz2, right = pred > dz2;
        // Nie używamy cofania: unikamy gwałtownych zmian kierunku i reverse.
        if (fwd) fwd = v < target && Math.abs(err) < 110f; // Pure-W: gaz prawie zawsze, nawet w umiarkowanym skręcie

        // utknięcie: gaz wciśnięty, a łódka stoi
        if (!back && fwd && v < 0.03 && grace == 0 && launch == 0) {
            if (++stuck > 30) {
                stuck = 0;
                note("łódka zwalnia przy przeszkodzie, korekta do przodu");
                ang = bestOpenDirection(bx, bz, m * 0.7);
                stuck = 0;
                target = Math.min(target, 0.18);
                recoveries = Math.min(recoveries + 1, 6);
            }
        } else {
            stuck = 0;
            if (v > 0.3 && ++calm > 100) {
                calm = 0;
                recoveries = 0;
            }
        }

        // Awaryjne odciążenie skrętu przy ścianie: kieruj ku większej wolnej przestrzeni,
        // ale nie odwracaj ruchu. Powolne przejście ogranicza odbijanie na ciasnych zakrętach.
        if (ahead < 3.6 && n < 4) {
            ang = bestOpenDirection(bx, bz, m * 0.75);
            float safeErr = MathHelper.wrapDegrees((float) (Math.toDegrees(ang) - 90.0 - yaw));
            left = safeErr < -steerDead;
            right = safeErr > steerDead;
            fwd = v < Math.min(target, 0.16);
        }
        if (teleportSettle > 0) {
            target = Math.min(target, 0.3);
        }
        if (turbo) {
            // ta sama trasa i ten sam cel prędkości (target) co w trybie legit, tylko inna metoda jazdy
            double vx = vel.x + clamp(Math.cos(ang) * target - vel.x, -turboAccel, turboAccel);
            double vz = vel.z + clamp(Math.sin(ang) * target - vel.z, -turboAccel, turboAccel);
            double vy = BoatSpeedMod.ghostWalls ? 0.0 : vel.y;
            boat.setVelocity(vx, vy, vz);
            boat.setYaw((float) (Math.toDegrees(ang) - 90.0));
            boat.setInputs(false, false, false, false);
        } else {
            apply(mc, fwd, back, left, right);
        }
        if (autoPowerup) {
            if (powerupCd > 0) powerupCd--;
            boolean usePowerup = powerupCd == 0 && Math.abs(err) < 25f && v > 0.3;
            mc.options.sneakKey.setPressed(usePowerup);
            if (usePowerup) powerupCd = 10; // 0,5 s - tyle starcza na wysłanie "użyj power-upu", bez trzymania Shift bez przerwy
        }
    }
}
