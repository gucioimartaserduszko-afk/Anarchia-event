package pl.boatspeed;

import java.util.ArrayList;
import java.util.List;

/**
 * Wyznaczanie toru wyścigowego (nie tylko środka trasy): tor jest tym, co naprawdę pozwala jechać
 * szybciej bez uderzeń w ściany - prostszą linią przez zakręty, zamiast sztywnego trzymania się środka.
 * Działa w dwóch krokach:
 * 1) scan(): idąc do przodu od łódki, w każdym punkcie mierzymy, jak daleko jest ściana po lewej
 *    i po prawej (Slice = "plasterek" trasy: środek, kierunek, szerokość w lewo/prawo).
 * 2) racingLine(): przesuwa punkty w bok w granicach tej szerokości tak, żeby tor był jak najbardziej
 *    płynny (mniej gwałtownych zakrętów) - to właśnie ścina zakręty i unika szarpania kierownicą.
 */
public class RacingLine {

    public record Slice(double cx, double cz, double tx, double tz, double rx, double rz,
                        double leftW, double rightW) {
    }

    /** Idzie od (x0,z0) w kierunku heading0, mierząc szerokość trasy co AutoPilot.STEP bloków. */
    static List<Slice> scan(double x0, double z0, double heading0, double margin, int steps, double stepLen,
                            double maxRay) {
        List<Slice> out = new ArrayList<>();
        double x = x0, z = z0, a = heading0;
        double fan = Math.toRadians(6);
        for (int s = 0; s < steps; s++) {
            double bestScore = -1e9, bestAng = a;
            for (int k = -5; k <= 5; k++) {
                double ang = a + k * fan;
                double clear = AutoPilot.ray(x, z, ang, maxRay, margin);
                double sideL = AutoPilot.ray(x, z, ang + Math.PI / 2, 3.5, margin * 0.72);
                double sideR = AutoPilot.ray(x, z, ang - Math.PI / 2, 3.5, margin * 0.72);
                double score = clear + Math.min(sideL, sideR) * 0.35 - Math.abs(k) * 0.95;
                if (score > bestScore) {
                    bestScore = score;
                    bestAng = ang;
                }
            }
            a = a + 0.6 * (bestAng - a);
            double tx = Math.cos(a), tz = Math.sin(a);
            double rx = Math.cos(a - Math.PI / 2), rz = Math.sin(a - Math.PI / 2); // "prawo" patrząc w kierunku jazdy
            double leftW = AutoPilot.ray(x, z, a + Math.PI / 2, 6.0, margin);
            double rightW = AutoPilot.ray(x, z, a - Math.PI / 2, 6.0, margin);
            out.add(new Slice(x, z, tx, tz, rx, rz, leftW, rightW));

            double off = 0;
            if (leftW < 6.0 || rightW < 6.0) off = AutoPilot.clamp((leftW - rightW) * 0.5, -1.0, 1.0) * 0.6;
            double nx = x + tx * stepLen - rx * off;
            double nz = z + tz * stepLen - rz * off;
            if (!AutoPilot.pointFree(nx, nz, margin)) break;
            x = nx;
            z = nz;
        }
        return out;
    }

    /**
     * Wygładza tor: kilka razy przesuwa każdy punkt w stronę średniej sąsiadów (to ścina zakręty),
     * trzymając go w bezpiecznym pasie trasy (nie bliżej ściany niż `edgeMargin`).
     */
    static double[] relax(List<Slice> slices, double edgeMargin, int passes) {
        int n = slices.size();
        double[] off = new double[n]; // dodatnie = w prawo (wzdłuż rx,rz)
        if (n < 3) return off;
        double[] lo = new double[n], hi = new double[n];
        for (int i = 0; i < n; i++) {
            Slice s = slices.get(i);
            lo[i] = -Math.max(0, s.leftW() - edgeMargin);
            hi[i] = Math.max(0, s.rightW() - edgeMargin);
        }
        for (int p = 0; p < passes; p++) {
            double[] next = off.clone();
            for (int i = 1; i < n - 1; i++) {
                double target = (off[i - 1] + off[i + 1]) / 2.0;
                next[i] = off[i] + (target - off[i]) * 0.5;
                next[i] = Math.max(lo[i], Math.min(hi[i], next[i]));
            }
            off = next;
        }
        return off;
    }

    /** Buduje finalny tor (lista klatek) z plasterków trasy i wyliczonych przesunięć w bok. */
    static List<BoatSpeedMod.Frame> toPath(List<Slice> slices, double[] off, double by) {
        List<BoatSpeedMod.Frame> out = new ArrayList<>(slices.size());
        for (int i = 0; i < slices.size(); i++) {
            Slice s = slices.get(i);
            out.add(new BoatSpeedMod.Frame(s.cx() + s.rx() * off[i], by, s.cz() + s.rz() * off[i], 0f));
        }
        return out;
    }
}
