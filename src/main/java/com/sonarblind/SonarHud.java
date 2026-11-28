package com.sonarblind;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Рисует чёрный экран, точки сонара, контуры существ и подсказки. */
public final class SonarHud {
    private static boolean errorLogged;
    private static int[] stamp = new int[0];
    private static int stampId;
    private static long frame;

    // параметры проекции текущего кадра
    private static double ex, ey, ez, lx, ly, lz, rx, rz, ux, uy, uz, invX, invY;
    private static int sw, sh;

    private SonarHud() {
    }

    public static void extract(GuiGraphicsExtractor g, DeltaTracker dt) {
        try {
            draw(g, dt);
        } catch (Throwable t) {
            if (!errorLogged) {
                errorLogged = true;
                SonarBlindClient.LOGGER.error("Sonar HUD failed", t);
            }
        }
    }

    /** Возвращает экранные координаты в sxy[0], sxy[1] или false, если точка вне экрана. */
    private static boolean project(double x, double y, double z, int[] sxy) {
        double dx = x - ex, dy = y - ey, dz = z - ez;
        double f = dx * lx + dy * ly + dz * lz;
        if (f < 0.1) {
            return false;
        }
        double nx = (dx * rx + dz * rz) / f * invX;
        if (nx < -1.0 || nx > 1.0) {
            return false;
        }
        double ny = (dx * ux + dy * uy + dz * uz) / f * invY;
        if (ny < -1.0 || ny > 1.0) {
            return false;
        }
        sxy[0] = (int) ((nx * 0.5 + 0.5) * sw);
        sxy[1] = (int) ((0.5 - ny * 0.5) * sh);
        return sxy[0] >= 0 && sxy[0] < sw && sxy[1] >= 0 && sxy[1] < sh;
    }

    private static void draw(GuiGraphicsExtractor g, DeltaTracker dt) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        PointCloud c = SonarClient.cloud;
        if (p == null || mc.level == null || c == null) {
            return;
        }
        sw = mc.getWindow().getGuiScaledWidth();
        sh = mc.getWindow().getGuiScaledHeight();
        if (SonarClient.darkness) {
            g.fill(0, 0, sw, sh, 0xFF000000);
        }

        float pt = dt.getGameTimeDeltaPartialTick(false);
        Vec3 eye = p.getEyePosition(pt);
        Vec3 look = p.getViewVector(pt);
        double yaw = Math.toRadians(p.getViewYRot(pt));
        ex = eye.x;
        ey = eye.y;
        ez = eye.z;
        lx = look.x;
        ly = look.y;
        lz = look.z;
        rx = -Math.cos(yaw);
        rz = -Math.sin(yaw);
        ux = -rz * ly;
        uy = rz * lx - rx * lz;
        uz = rx * ly;
        double tanH = Math.tan(Math.toRadians(mc.options.fov().get()) / 2.0);
        invX = 1.0 / (tanH * ((double) sw / (double) sh));
        invY = 1.0 / tanH;
        double now = SonarClient.tick + pt;
        int cap = SonarConfig.maxDrawnPoints;

        int cells = sw * sh;
        if (stamp.length != cells) {
            stamp = new int[cells];
            stampId = 0;
        }
        stampId++;
        final int id = stampId;
        final int[] st = stamp;
        int[] sxy = new int[2];

        int drawn = 0;
        int size = c.size;
        frame++;
        int start = size > 0 ? (int) ((frame * 7919L) % size) : 0;
        // Проход 0: руды, вода, лава. Проход 1: контуры блоков.
        for (int pass = 0; pass < 2 && drawn < cap; pass++) {
            boolean blocks = pass == 1;
            for (int n = 0; n < size && drawn < cap; n++) {
                int i = start + n;
                if (i >= size) {
                    i -= size;
                }
                if ((c.kind[i] == SonarClient.K_BLOCK) != blocks) {
                    continue;
                }
                double age = now - c.born[i];
                if (age < 0 || age >= c.life[i]) {
                    continue; // эхо ещё не дошло или точка устарела
                }
                if (!project(c.x[i], c.y[i], c.z[i], sxy)) {
                    continue;
                }
                int idx = sxy[1] * sw + sxy[0];
                if (st[idx] == id) {
                    continue;
                }
                double alpha = Math.min(1.0, (1.0 - age / c.life[i]) * 2.0);
                int a = (int) (alpha * 255.0);
                if (a < 10) {
                    continue;
                }
                st[idx] = id;
                int rgb = c.rgb[i] & 0xFFFFFF;
                if (age < 10) {
                    // свежая точка вспыхивает белым
                    double k = 1.0 - age / 10.0;
                    int r = (int) (((rgb >> 16) & 255) * (1 - k) + 255 * k);
                    int gg = (int) (((rgb >> 8) & 255) * (1 - k) + 255 * k);
                    int b = (int) ((rgb & 255) * (1 - k) + 255 * k);
                    rgb = (r << 16) | (gg << 8) | b;
                }
                double dx = c.x[i] - ex, dy = c.y[i] - ey, dz = c.z[i] - ez;
                double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
                int s = dist < 10 ? 2 : 1;
                if (c.kind[i] == SonarClient.K_ORE) {
                    s += 1;
                }
                g.fill(sxy[0], sxy[1], sxy[0] + s, sxy[1] + s, (a << 24) | rgb);
                drawn++;
            }
        }
        drawEntities(g, mc, pt, now, sxy);
        SonarClient.lastDrawn = drawn;

        if (!SonarClient.hudOn) {
            return;
        }
        Font font = mc.font;
        Component dir = Component.translatable("hud.sonarblind.dir." + p.getDirection().getSerializedName());
        Component mode = Component.translatable(
                SonarClient.darkness ? "hud.sonarblind.mode.dark" : "hud.sonarblind.mode.normal");
        Component wave = SonarClient.cooldownLeft <= 0
                ? Component.translatable("hud.sonarblind.ready")
                : Component.literal(String.format("%.1fs", SonarClient.cooldownLeft / 20.0));
        g.text(font, Component.translatable("hud.sonarblind.line", dir, drawn, mode, wave),
                6, 6, 0xFFFFFFFF, true);
        int x = 6;
        x = legend(g, font, x, 18, "hud.sonarblind.legend.player", SonarClient.C_PLAYER);
        x = legend(g, font, x, 18, "hud.sonarblind.legend.hostile", SonarClient.C_HOSTILE);
        x = legend(g, font, x, 18, "hud.sonarblind.legend.creature", SonarClient.C_CREATURE);
        x = legend(g, font, x, 18, "hud.sonarblind.legend.ore", 0xFFD020);
        legend(g, font, x, 18, "hud.sonarblind.legend.item", SonarClient.C_ITEM);

        ItemStack held = p.getMainHandItem();
        if (!held.isEmpty()) {
            Component line = held.getHoverName().copy().append(Component.literal(" x" + held.getCount()));
            g.text(font, line, sw - font.width(line) - 6, sh - 14, 0xFFFFFFFF, true);
        }
    }

    private static void drawEntities(GuiGraphicsExtractor g, Minecraft mc, float pt, double now, int[] sxy) {
        for (var en : SonarClient.lit.int2ObjectEntrySet()) {
            SonarClient.Lit l = en.getValue();
            if (!l.visible) {
                continue;
            }
            Entity e = mc.level.getEntity(en.getIntKey());
            if (e == null) {
                continue;
            }
            double left = l.until - now;
            double age = now - l.from;
            int a = (int) (255 * Math.max(0.0, Math.min(1.0, left / 10.0)));
            if (a < 12) {
                continue;
            }
            int rgb = SonarClient.colorOf(e);
            if (age < 8) {
                double k = 1.0 - age / 8.0;
                int r = (int) (((rgb >> 16) & 255) * (1 - k) + 255 * k);
                int gg = (int) (((rgb >> 8) & 255) * (1 - k) + 255 * k);
                int b = (int) ((rgb & 255) * (1 - k) + 255 * k);
                rgb = (r << 16) | (gg << 8) | b;
            }
            int col = (a << 24) | rgb;
            Vec3 pos = e.getPosition(pt);
            Vec3 cur = e.position();
            AABB box = e.getBoundingBox().move(pos.x - cur.x, pos.y - cur.y, pos.z - cur.z);
            double[] xs = {box.minX, box.maxX};
            double[] ys = {box.minY, box.maxY};
            double[] zs = {box.minZ, box.maxZ};
            // 12 рёбер коробки, на каждом несколько точек
            for (int a1 = 0; a1 < 2; a1++) {
                for (int a2 = 0; a2 < 2; a2++) {
                    edge(g, col, sxy, box.minX, box.maxX, ys[a1], zs[a2], 0);
                    edge(g, col, sxy, xs[a1], xs[a1], box.minY, box.maxY, 1, zs[a2]);
                    edge(g, col, sxy, xs[a1], xs[a1], ys[a2], ys[a2], 2, box.minZ, box.maxZ);
                }
            }
            Vec3 c = box.getCenter();
            if (project(c.x, c.y, c.z, sxy)) {
                g.fill(sxy[0] - 1, sxy[1] - 1, sxy[0] + 2, sxy[1] + 2, col);
            }
        }
    }

    // ребро вдоль X: (x0..x1, y, z)
    private static void edge(GuiGraphicsExtractor g, int col, int[] sxy, double x0, double x1, double y, double z,
                             int mode) {
        int n = Math.max(2, (int) Math.ceil(Math.abs(x1 - x0) / 0.2));
        for (int i = 0; i <= n; i++) {
            double t = (double) i / n;
            dot(g, col, sxy, x0 + (x1 - x0) * t, y, z);
        }
    }

    // ребро вдоль Y: (x, y0..y1, z)
    private static void edge(GuiGraphicsExtractor g, int col, int[] sxy, double x, double x2, double y0, double y1,
                             int mode, double z) {
        int n = Math.max(2, (int) Math.ceil(Math.abs(y1 - y0) / 0.2));
        for (int i = 0; i <= n; i++) {
            double t = (double) i / n;
            dot(g, col, sxy, x, y0 + (y1 - y0) * t, z);
        }
    }

    // ребро вдоль Z: (x, y, z0..z1)
    private static void edge(GuiGraphicsExtractor g, int col, int[] sxy, double x, double x2, double y, double y2,
                             int mode, double z0, double z1) {
        int n = Math.max(2, (int) Math.ceil(Math.abs(z1 - z0) / 0.2));
        for (int i = 0; i <= n; i++) {
            double t = (double) i / n;
            dot(g, col, sxy, x, y, z0 + (z1 - z0) * t);
        }
    }

    private static void dot(GuiGraphicsExtractor g, int col, int[] sxy, double x, double y, double z) {
        if (project(x, y, z, sxy)) {
            g.fill(sxy[0], sxy[1], sxy[0] + 2, sxy[1] + 2, col);
        }
    }

    private static int legend(GuiGraphicsExtractor g, Font font, int x, int y, String key, int rgb) {
        Component text = Component.literal("■ ").append(Component.translatable(key));
        g.text(font, text, x, y, 0xFF000000 | rgb, true);
        return x + font.width(text) + 8;
    }
}
