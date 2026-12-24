package pl.boatspeed;

import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;

import java.util.List;

/**
 * Rysuje fioletowy ślad trasy (na żywo przy nagrywaniu i jako trasa Follow).
 * W 1.21.4 własne wywołania GL w AFTER_TRANSLUCENT nie dostają macierzy kamery, więc rysujemy tak jak encje:
 * przez VertexConsumerProvider z kontekstu (zdarzenie AFTER_ENTITIES), ze współrzędnymi względem kamery.
 */
public class TrailRenderer {
    private static final double RANGE2 = 160.0 * 160.0;

    public static void render(WorldRenderContext ctx) {
        MinecraftClient mc = MinecraftClient.getInstance();
        List<BoatSpeedMod.Frame> frames = BoatSpeedMod.frames;
        List<BoatSpeedMod.Frame> auto = AutoPilot.path;
        Box hb = RaceBot.highlight();
        List<BoatSpeedMod.Frame> wl = RaceBot.walkLine(mc);
        List<Box> gold = XmasAssist.goldBoxes(mc);
        boolean trail = BoatSpeedMod.showTrail && (frames.size() >= 2 || auto.size() >= 2);
        if (!trail && hb == null && wl.size() < 2 && gold.isEmpty()) return;
        VertexConsumerProvider consumers = ctx.consumers();
        if (consumers == null) return;
        MatrixStack ms = ctx.matrixStack();
        Matrix4f m = ms != null ? ms.peek().getPositionMatrix() : new Matrix4f();
        Vec3d cam = ctx.camera().getPos();

        VertexConsumer vc = consumers.getBuffer(RenderLayer.getDebugQuads());
        if (BoatSpeedMod.showTrail) {
            line(vc, m, cam, frames, 110, 210, 255);   // nagrana trasa (Follow) - cienka jasna linia
            line(vc, m, cam, auto, 120, 255, 235);     // trasa wyznaczana na żywo przez AUTO
        }
        line(vc, m, cam, wl, 255, 210, 60);            // linia do NPC (Full auto idzie do Wyścigów łódek)
        if (hb != null) box(vc, m, cam, hb, 255, 210, 60);
        for (Box g : gold) box(vc, m, cam, g, 255, 221, 0);
    }

    private static void quad(VertexConsumer b, Matrix4f m, float x1, float y1, float z1, float x2, float y2, float z2,
                             float x3, float y3, float z3, float x4, float y4, float z4, int r, int g, int bl, int a) {
        b.vertex(m, x1, y1, z1).color(r, g, bl, a);
        b.vertex(m, x2, y2, z2).color(r, g, bl, a);
        b.vertex(m, x3, y3, z3).color(r, g, bl, a);
        b.vertex(m, x4, y4, z4).color(r, g, bl, a);
    }

    private static void edge(VertexConsumer b, Matrix4f m, float x1, float y1, float z1, float x2, float y2, float z2,
                             int r, int g, int bl) {
        float d = 0.03f;
        quad(b, m, x1 - d, y1, z1, x1 + d, y1, z1, x2 + d, y2, z2, x2 - d, y2, z2, r, g, bl, 255);
        quad(b, m, x1, y1, z1 - d, x1, y1, z1 + d, x2, y2, z2 + d, x2, y2, z2 - d, r, g, bl, 255);
    }

    /** Półprzezroczysty sześcian z wyraźnymi krawędziami wokół NPC. */
    private static void box(VertexConsumer b, Matrix4f m, Vec3d cam, Box bx, int r, int g, int bl) {
        float x1 = (float) (bx.minX - cam.x), x2 = (float) (bx.maxX - cam.x);
        float y1 = (float) (bx.minY - cam.y), y2 = (float) (bx.maxY - cam.y);
        float z1 = (float) (bx.minZ - cam.z), z2 = (float) (bx.maxZ - cam.z);
        int a = 60;
        quad(b, m, x1, y1, z1, x2, y1, z1, x2, y1, z2, x1, y1, z2, r, g, bl, a);
        quad(b, m, x1, y2, z1, x2, y2, z1, x2, y2, z2, x1, y2, z2, r, g, bl, a);
        quad(b, m, x1, y1, z1, x2, y1, z1, x2, y2, z1, x1, y2, z1, r, g, bl, a);
        quad(b, m, x1, y1, z2, x2, y1, z2, x2, y2, z2, x1, y2, z2, r, g, bl, a);
        quad(b, m, x1, y1, z1, x1, y1, z2, x1, y2, z2, x1, y2, z1, r, g, bl, a);
        quad(b, m, x2, y1, z1, x2, y1, z2, x2, y2, z2, x2, y2, z1, r, g, bl, a);
        // krawędzie
        edge(b, m, x1, y1, z1, x2, y1, z1, r, g, bl);
        edge(b, m, x1, y1, z2, x2, y1, z2, r, g, bl);
        edge(b, m, x1, y2, z1, x2, y2, z1, r, g, bl);
        edge(b, m, x1, y2, z2, x2, y2, z2, r, g, bl);
        edge(b, m, x1, y1, z1, x1, y1, z2, r, g, bl);
        edge(b, m, x2, y1, z1, x2, y1, z2, r, g, bl);
        edge(b, m, x1, y2, z1, x1, y2, z2, r, g, bl);
        edge(b, m, x2, y2, z1, x2, y2, z2, r, g, bl);
        edge(b, m, x1, y1, z1, x1, y2, z1, r, g, bl);
        edge(b, m, x2, y1, z1, x2, y2, z1, r, g, bl);
        edge(b, m, x1, y1, z2, x1, y2, z2, r, g, bl);
        edge(b, m, x2, y1, z2, x2, y2, z2, r, g, bl);
    }

    private static void line(VertexConsumer vc, Matrix4f m, Vec3d cam, List<BoatSpeedMod.Frame> pts,
                             int r, int g, int b) {
        int n = pts.size();
        for (int i = 0; i < n - 1; i++) {
            BoatSpeedMod.Frame a = pts.get(i);
            BoatSpeedMod.Frame f = pts.get(i + 1);
            double dx = a.x() - cam.x, dz = a.z() - cam.z;
            if (dx * dx + dz * dz > RANGE2) continue;
            ribbon(vc, m, cam, a, f, 0.06, 0.12, r, g, b, 255);
        }
    }

    private static void ribbon(VertexConsumer b, Matrix4f m, Vec3d cam,
                               BoatSpeedMod.Frame a, BoatSpeedMod.Frame f,
                               double half, double yo, int r, int g, int bl, int al) {
        double dx = f.x() - a.x(), dz = f.z() - a.z();
        double len = Math.hypot(dx, dz);
        if (len < 1e-4 || len > 12.0) return;
        double px = -dz / len * half, pz = dx / len * half;

        float ax = (float) (a.x() - cam.x), ay = (float) (a.y() + yo - cam.y), az = (float) (a.z() - cam.z);
        float fx = (float) (f.x() - cam.x), fy = (float) (f.y() + yo - cam.y), fz = (float) (f.z() - cam.z);
        float ox = (float) px, oz = (float) pz;

        b.vertex(m, ax + ox, ay, az + oz).color(r, g, bl, al);
        b.vertex(m, ax - ox, ay, az - oz).color(r, g, bl, al);
        b.vertex(m, fx - ox, fy, fz - oz).color(r, g, bl, al);
        b.vertex(m, fx + ox, fy, fz + oz).color(r, g, bl, al);
    }
}
