package com.sonarblind;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/** Настройки. Файл: config/sonarblind.properties (создаётся при первом запуске). */
public final class SonarConfig {
    public static double bigRange = 60.0;
    public static int bigRays = 6000;
    public static double bigSpeed = 3.0;
    public static int bigCooldownTicks = 30;
    public static double smallRange = 20.0;
    public static int smallRays = 900;
    public static double smallSpeed = 2.5;
    public static int smallCooldownTicks = 8;
    public static boolean hearing = true;
    public static double hearingRange = 30.0;
    public static boolean needLineOfSight = true;
    public static boolean ownSounds = false;
    public static double soundRangeScale = 1.0;
    public static int raysPerTick = 600;
    public static int losPerTick = 150;
    public static double edgeWidth = 0.07;
    public static int pointLifetimeSeconds = 14;
    public static boolean trackMoving = true;
    public static double trackRange = 32.0;
    public static int entityLitTicks = 40;
    public static int maxPoints = 60000;
    public static int maxDrawnPoints = 5000;
    public static int verifyPerTick = 80;
    public static int maxWaves = 24;
    public static boolean pingSound = true;
    public static boolean showHud = true;
    public static boolean startDark = true;

    private SonarConfig() {
    }

    public static void load() {
        Path file = FabricLoader.getInstance().getConfigDir().resolve("sonarblind.properties");
        Properties p = new Properties();
        if (Files.exists(file)) {
            try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                p.load(r);
            } catch (IOException e) {
                SonarBlindClient.LOGGER.warn("Cannot read config, using defaults", e);
            }
        }
        Properties o = new Properties();
        bigRange = d(p, o, "bigRange", bigRange, 10, 128);
        bigRays = i(p, o, "bigRays", bigRays, 500, 30000);
        bigSpeed = d(p, o, "bigSpeedBlocksPerTick", bigSpeed, 0.5, 30);
        bigCooldownTicks = i(p, o, "bigCooldownTicks", bigCooldownTicks, 0, 1200);
        smallRange = d(p, o, "smallRange", smallRange, 5, 64);
        smallRays = i(p, o, "smallRays", smallRays, 100, 10000);
        smallSpeed = d(p, o, "smallSpeedBlocksPerTick", smallSpeed, 0.5, 30);
        smallCooldownTicks = i(p, o, "smallCooldownTicks", smallCooldownTicks, 0, 600);
        hearing = b(p, o, "hearing", hearing);
        hearingRange = d(p, o, "hearingRange", hearingRange, 5, 64);
        needLineOfSight = b(p, o, "needLineOfSight", needLineOfSight);
        ownSounds = b(p, o, "ownSounds", ownSounds);
        soundRangeScale = d(p, o, "soundRangeScale", soundRangeScale, 0.2, 3);
        raysPerTick = i(p, o, "raysPerTick", raysPerTick, 50, 5000);
        losPerTick = i(p, o, "losPerTick", losPerTick, 20, 1000);
        edgeWidth = d(p, o, "edgeWidth", edgeWidth, 0.02, 0.5);
        pointLifetimeSeconds = i(p, o, "pointLifetimeSeconds", pointLifetimeSeconds, 2, 600);
        trackMoving = b(p, o, "trackMoving", trackMoving);
        trackRange = d(p, o, "trackRange", trackRange, 8, 96);
        entityLitTicks = i(p, o, "entityLitTicks", entityLitTicks, 10, 400);
        maxPoints = i(p, o, "maxPoints", maxPoints, 5000, 300000);
        maxDrawnPoints = i(p, o, "maxDrawnPoints", maxDrawnPoints, 1000, 40000);
        verifyPerTick = i(p, o, "verifyPerTick", verifyPerTick, 0, 2000);
        maxWaves = i(p, o, "maxWaves", maxWaves, 4, 100);
        pingSound = b(p, o, "pingSound", pingSound);
        showHud = b(p, o, "showHud", showHud);
        startDark = b(p, o, "startDark", startDark);
        try {
            Files.createDirectories(file.getParent());
            try (Writer w = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
                o.store(w, "Sonar Blind settings");
            }
        } catch (IOException e) {
            SonarBlindClient.LOGGER.warn("Cannot write config", e);
        }
    }

    private static double d(Properties p, Properties o, String k, double def, double lo, double hi) {
        double v = def;
        try {
            v = Math.max(lo, Math.min(hi, Double.parseDouble(p.getProperty(k, String.valueOf(def)).trim())));
        } catch (Exception ignored) {
        }
        o.setProperty(k, String.valueOf(v));
        return v;
    }

    private static int i(Properties p, Properties o, String k, int def, int lo, int hi) {
        int v = def;
        try {
            v = Math.max(lo, Math.min(hi, Integer.parseInt(p.getProperty(k, String.valueOf(def)).trim())));
        } catch (Exception ignored) {
        }
        o.setProperty(k, String.valueOf(v));
        return v;
    }

    private static boolean b(Properties p, Properties o, String k, boolean def) {
        String s = p.getProperty(k);
        boolean v = s == null ? def : Boolean.parseBoolean(s.trim());
        o.setProperty(k, String.valueOf(v));
        return v;
    }
}
