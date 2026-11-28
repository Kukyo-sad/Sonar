package com.sonarblind;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Логика сонара. Волны расходятся от источника (звук, ты сам, удар по блоку), лучи пускаются один раз,
 * а точки появляются с задержкой по расстоянию, как настоящее эхо. Контуры блоков и существ рисует SonarHud.
 */
public final class SonarClient {
    public static final byte K_BLOCK = 0;
    public static final byte K_ORE = 1;
    public static final byte K_WATER = 2;
    public static final byte K_LAVA = 3;

    public static final int C_PLAYER = 0xFF3CC8;
    public static final int C_HOSTILE = 0xFF1818;
    public static final int C_CREATURE = 0xA0FF40;
    public static final int C_ITEM = 0xFFF3A0;
    public static final int C_WATER = 0x2060C0;
    public static final int C_LAVA = 0xFF6A00;
    public static final int C_ORE_OTHER = 0xA040FF;

    /** Состояние, которое читает SonarHud */
    public static PointCloud cloud;
    public static boolean darkness = true;
    public static boolean hudOn = true;
    public static long tick;
    public static int lastDrawn;
    public static int cooldownLeft;

    public static final class Lit {
        public long from;
        public long until;
        public boolean visible = true;
    }

    public static final Int2ObjectOpenHashMap<Lit> lit = new Int2ObjectOpenHashMap<>();

    private static final class Wave {
        double x, y, z, maxR, speed;
        boolean own, needLos;
        int raysLeft;
        long start;
        final IntOpenHashSet hit = new IntOpenHashSet();
    }

    private static final class SoundReq {
        double x, y, z;
        String path;
        float volume;
    }

    private static final List<Wave> waves = new ArrayList<>();
    private static final ConcurrentLinkedQueue<SoundReq> incoming = new ConcurrentLinkedQueue<>();
    private static final Int2ObjectOpenHashMap<double[]> prev = new Int2ObjectOpenHashMap<>();

    private static ClientLevel lastLevel;
    private static boolean initialized;
    private static long cooldownUntil;
    private static long lastTouch;
    private static SoundEvent pingEvent;
    private static int losBudget;
    private static int outRgb;
    private static byte outKind;

    private SonarClient() {
    }

    // ------------------------------------------------------------------

    public static void tick(Minecraft mc) {
        ClientLevel level = mc.level;
        LocalPlayer p = mc.player;
        if (level == null || p == null) {
            lastLevel = null;
            return;
        }
        if (!initialized) {
            darkness = SonarConfig.startDark;
            hudOn = SonarConfig.showHud;
            initialized = true;
        }
        if (level != lastLevel) {
            lastLevel = level;
            int want = SonarConfig.maxPoints;
            if (cloud == null || cloud.cap != want) {
                cloud = new PointCloud(want);
            } else {
                cloud.clear();
            }
            waves.clear();
            incoming.clear();
            lit.clear();
            prev.clear();
        }
        tick++;
        losBudget = SonarConfig.losPerTick;
        cooldownLeft = (int) Math.max(0, cooldownUntil - tick);

        while (SonarKeys.TOGGLE.consumeClick()) {
            darkness = !darkness;
        }
        while (SonarKeys.HUD.consumeClick()) {
            hudOn = !hudOn;
        }
        while (SonarKeys.CLEAR.consumeClick()) {
            cloud.clear();
            waves.clear();
            lit.clear();
        }
        boolean canAct = mc.screen == null;
        while (SonarKeys.BIG.consumeClick()) {
            if (canAct && tick >= cooldownUntil) {
                startOwn(p, SonarConfig.bigRange, SonarConfig.bigRays, SonarConfig.bigSpeed);
                cooldownUntil = tick + SonarConfig.bigCooldownTicks;
                ping(mc, 0.5f);
            }
        }
        while (SonarKeys.SMALL.consumeClick()) {
            if (canAct && tick >= cooldownUntil) {
                startOwn(p, SonarConfig.smallRange, SonarConfig.smallRays, SonarConfig.smallSpeed);
                cooldownUntil = tick + SonarConfig.smallCooldownTicks;
                ping(mc, 1.3f);
            }
        }

        Vec3 eye = p.getEyePosition();
        processSounds(level, p, eye);
        touch(mc, level, p);
        castRays(level, p);
        lightEntities(level, p, eye);
        trackMoving(level, p, eye);
        verifyPoints(level, p, eye);
    }

    // ------------------------------------------------------------------
    // Волны
    // ------------------------------------------------------------------

    private static void startOwn(LocalPlayer p, double range, int rays, double speed) {
        Wave w = new Wave();
        Vec3 e = p.getEyePosition();
        w.x = e.x;
        w.y = e.y;
        w.z = e.z;
        w.maxR = range;
        w.speed = speed;
        w.raysLeft = rays;
        w.own = true;
        w.needLos = true;
        w.start = tick;
        waves.add(0, w);
        trimWaves();
    }

    private static void startAt(double x, double y, double z, double range, int rays, double speed, boolean own) {
        Wave w = new Wave();
        w.x = x;
        w.y = y;
        w.z = z;
        w.maxR = range;
        w.speed = speed;
        w.raysLeft = rays;
        w.own = own;
        w.needLos = true;
        w.start = tick;
        if (own) {
            waves.add(0, w);
        } else {
            waves.add(w);
        }
        trimWaves();
    }

    private static void trimWaves() {
        while (waves.size() > SonarConfig.maxWaves) {
            waves.remove(waves.size() - 1);
        }
    }

    private static void castRays(ClientLevel level, LocalPlayer p) {
        int budget = SonarConfig.raysPerTick;
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        int life = SonarConfig.pointLifetimeSeconds * 20;
        double edge = SonarConfig.edgeWidth;
        for (int wi = 0; wi < waves.size(); wi++) {
            Wave w = waves.get(wi);
            while (w.raysLeft > 0 && budget > 0) {
                w.raysLeft--;
                budget--;
                double zc = rnd.nextDouble() * 2.0 - 1.0;
                double phi = rnd.nextDouble() * Math.PI * 2.0;
                double sr = Math.sqrt(Math.max(0.0, 1.0 - zc * zc));
                Vec3 dir = new Vec3(sr * Math.cos(phi), zc, sr * Math.sin(phi));
                Vec3 from = new Vec3(w.x, w.y, w.z);
                Vec3 to = from.add(dir.scale(w.maxR));
                BlockHitResult bh = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER,
                        ClipContext.Fluid.NONE, p));
                if (bh.getType() != HitResult.Type.BLOCK) {
                    continue;
                }
                Vec3 hp = bh.getLocation();
                double d = hp.distanceTo(from);
                BlockPos bp = bh.getBlockPos();
                BlockState st = level.getBlockState(bp);
                style(st);
                boolean ore = outKind == K_ORE;
                if (!ore) {
                    // контур: оставляем только точки около рёбер грани блока
                    double wEdge = Math.min(0.25, edge * (1.0 + d / 25.0));
                    double fx = hp.x - bp.getX();
                    double fy = hp.y - bp.getY();
                    double fz = hp.z - bp.getZ();
                    double ex, ey;
                    switch (bh.getDirection().getAxis()) {
                        case X -> {
                            ex = Math.min(fy, 1.0 - fy);
                            ey = Math.min(fz, 1.0 - fz);
                        }
                        case Y -> {
                            ex = Math.min(fx, 1.0 - fx);
                            ey = Math.min(fz, 1.0 - fz);
                        }
                        default -> {
                            ex = Math.min(fx, 1.0 - fx);
                            ey = Math.min(fy, 1.0 - fy);
                        }
                    }
                    if (Math.min(ex, ey) > wEdge) {
                        continue;
                    }
                }
                long due = w.start + (long) Math.ceil(d / w.speed);
                cloud.add(hp.x, hp.y, hp.z, outRgb, ore ? life * 2 : life, outKind, due);
            }
            if (budget <= 0) {
                break;
            }
        }
    }

    private static void lightEntities(ClientLevel level, LocalPlayer p, Vec3 eye) {
        // убрать закончившиеся волны
        for (int i = waves.size() - 1; i >= 0; i--) {
            Wave w = waves.get(i);
            double front = (tick - w.start) * w.speed;
            if (front > w.maxR + w.speed && w.raysLeft <= 0) {
                waves.remove(i);
            }
        }
        if (waves.isEmpty()) {
            return;
        }
        double maxR = 0;
        for (Wave w : waves) {
            maxR = Math.max(maxR, w.maxR);
        }
        List<Entity> ents = level.getEntities(p, p.getBoundingBox().inflate(maxR + 4), SonarClient::scannable);
        for (Entity e : ents) {
            Vec3 c = e.getBoundingBox().getCenter();
            for (Wave w : waves) {
                if (w.hit.contains(e.getId())) {
                    continue;
                }
                double d = c.distanceTo(new Vec3(w.x, w.y, w.z));
                if (d > w.maxR || d > (tick - w.start) * w.speed) {
                    continue;
                }
                if (losBudget <= 0) {
                    break;
                }
                losBudget--;
                w.hit.add(e.getId());
                if (clear(level, p, new Vec3(w.x, w.y, w.z), c)) {
                    light(e.getId(), SonarConfig.entityLitTicks);
                }
            }
        }
    }

    private static void light(int id, int ticks) {
        Lit l = lit.get(id);
        if (l == null) {
            l = new Lit();
            l.from = tick;
            lit.put(id, l);
        } else if (tick > l.until) {
            l.from = tick;
        }
        l.until = Math.max(l.until, tick + ticks);
        l.visible = true;
    }

    private static boolean clear(ClientLevel level, LocalPlayer p, Vec3 a, Vec3 b) {
        BlockHitResult r = level.clip(new ClipContext(a, b, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, p));
        return r.getType() == HitResult.Type.MISS;
    }

    // ------------------------------------------------------------------
    // Движущиеся существа постоянно подсвечены
    // ------------------------------------------------------------------

    private static void trackMoving(ClientLevel level, LocalPlayer p, Vec3 eye) {
        if (!SonarConfig.trackMoving) {
            return;
        }
        List<Entity> ents = level.getEntities(p, p.getBoundingBox().inflate(SonarConfig.trackRange),
                e -> e instanceof LivingEntity && !e.isSpectator());
        int checks = 24;
        for (Entity e : ents) {
            double[] pv = prev.get(e.getId());
            if (pv == null) {
                pv = new double[3];
                prev.put(e.getId(), pv);
                pv[0] = e.getX();
                pv[1] = e.getY();
                pv[2] = e.getZ();
                continue;
            }
            double dx = e.getX() - pv[0];
            double dy = e.getY() - pv[1];
            double dz = e.getZ() - pv[2];
            pv[0] = e.getX();
            pv[1] = e.getY();
            pv[2] = e.getZ();
            if (dx * dx + dy * dy + dz * dz < 0.0009 || checks <= 0) {
                continue;
            }
            checks--;
            if (clear(level, p, eye, e.getBoundingBox().getCenter())) {
                light(e.getId(), 8);
            }
        }
        if ((tick & 63) == 0) {
            prev.int2ObjectEntrySet().removeIf(en -> level.getEntity(en.getIntKey()) == null);
        }
        // обновление видимости подсвеченных, очистка устаревших
        var it = lit.int2ObjectEntrySet().iterator();
        while (it.hasNext()) {
            var en = it.next();
            Lit l = en.getValue();
            Entity e = level.getEntity(en.getIntKey());
            if (e == null || tick > l.until) {
                it.remove();
                continue;
            }
            if ((tick + en.getIntKey()) % 3 == 0 && losBudget > 0) {
                losBudget--;
                l.visible = clear(level, p, eye, e.getBoundingBox().getCenter());
            }
        }
    }

    // ------------------------------------------------------------------
    // Ощупывание: удар по существу или блоку
    // ------------------------------------------------------------------

    private static void touch(Minecraft mc, ClientLevel level, LocalPlayer p) {
        if (mc.screen != null || !mc.options.keyAttack.isDown() || tick - lastTouch < 4) {
            return;
        }
        HitResult hr = mc.hitResult;
        if (hr == null) {
            return;
        }
        if (hr instanceof EntityHitResult ehr && scannable(ehr.getEntity())) {
            light(ehr.getEntity().getId(), 30);
            lastTouch = tick;
        } else if (hr instanceof BlockHitResult bhr && hr.getType() == HitResult.Type.BLOCK) {
            Vec3 l = bhr.getLocation();
            startAt(l.x + bhr.getDirection().getStepX() * 0.1, l.y + bhr.getDirection().getStepY() * 0.1,
                    l.z + bhr.getDirection().getStepZ() * 0.1, 2.6, 90, 2.5, true);
            lastTouch = tick;
        }
    }

    // ------------------------------------------------------------------
    // Звуки
    // ------------------------------------------------------------------

    public static void onSound(double x, double y, double z, String path, float volume) {
        if (!SonarConfig.hearing || path == null) {
            return;
        }
        if (incoming.size() > 64) {
            return;
        }
        SoundReq r = new SoundReq();
        r.x = x;
        r.y = y;
        r.z = z;
        r.path = path;
        r.volume = volume;
        incoming.add(r);
    }

    private static double loudness(String path, float volume) {
        if (path.startsWith("ui.") || path.startsWith("music") || path.contains("ambient")
                || path.contains("weather") || path.contains("rain")) {
            return 0.0;
        }
        double f = 0.7;
        if (path.contains("step") || path.contains("swim") || path.contains("flap")) {
            f = 0.3;
        } else if (path.contains("break") || path.contains("place") || path.contains("hit")
                || path.contains("door") || path.contains("chest") || path.contains("hurt")) {
            f = 0.8;
        } else if (path.contains("explode") || path.contains("thunder") || path.contains("death")
                || path.contains("roar") || path.contains("anvil")) {
            f = 1.5;
        }
        return Math.max(0.0, Math.min(3.0, volume)) * f;
    }

    private static void processSounds(ClientLevel level, LocalPlayer p, Vec3 eye) {
        SoundReq r;
        while ((r = incoming.poll()) != null) {
            double dist = Math.sqrt((r.x - eye.x) * (r.x - eye.x) + (r.y - eye.y) * (r.y - eye.y)
                    + (r.z - eye.z) * (r.z - eye.z));
            if (dist > SonarConfig.hearingRange) {
                continue;
            }
            if (dist < 1.5 && !SonarConfig.ownSounds) {
                continue;
            }
            double loud = loudness(r.path, r.volume);
            if (loud <= 0.05) {
                continue;
            }
            Vec3 src = new Vec3(r.x, r.y, r.z);
            if (SonarConfig.needLineOfSight && dist > 1.5 && !clear(level, p, eye, src)) {
                continue;
            }
            boolean dup = false;
            for (Wave w : waves) {
                if (!w.own && tick - w.start < 8 && Math.abs(w.x - r.x) < 2 && Math.abs(w.y - r.y) < 2
                        && Math.abs(w.z - r.z) < 2) {
                    dup = true;
                    break;
                }
            }
            if (dup) {
                continue;
            }
            double maxR = Math.max(5.0, Math.min(32.0, 5.0 + 13.0 * loud)) * SonarConfig.soundRangeScale;
            startAt(r.x, r.y, r.z, maxR, (int) (40 + 80 * Math.min(1.5, loud)), 1.6, false);
            // существо, которое шумит, подсвечивается
            for (Entity e : level.getEntities(p, new net.minecraft.world.phys.AABB(src, src).inflate(2.5),
                    SonarClient::scannable)) {
                light(e.getId(), SonarConfig.entityLitTicks);
            }
        }
    }

    // ------------------------------------------------------------------
    // Удаление точек там, где блока уже нет
    // ------------------------------------------------------------------

    private static void verifyPoints(ClientLevel level, LocalPlayer p, Vec3 eye) {
        int n = SonarConfig.verifyPerTick;
        PointCloud c = cloud;
        if (n <= 0 || c.size == 0) {
            return;
        }
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        for (int k = 0; k < n; k++) {
            int i = rnd.nextInt(c.size);
            if (c.kind[i] != K_BLOCK && c.kind[i] != K_ORE) {
                continue;
            }
            if (tick - c.born[i] < 0 || tick - c.born[i] >= c.life[i]) {
                continue;
            }
            Vec3 pt = new Vec3(c.x[i], c.y[i], c.z[i]);
            Vec3 d = pt.subtract(eye);
            double len = d.length();
            if (len < 1.0 || len > 40.0) {
                continue;
            }
            Vec3 to = pt.add(d.scale(0.12 / len));
            BlockHitResult r = level.clip(new ClipContext(eye, to, ClipContext.Block.OUTLINE,
                    ClipContext.Fluid.NONE, p));
            if (r.getType() == HitResult.Type.MISS) {
                c.life[i] = 0;
            }
        }
    }

    // ------------------------------------------------------------------
    // Цвета
    // ------------------------------------------------------------------

    public static boolean scannable(Entity e) {
        return !e.isSpectator() && (e instanceof LivingEntity || e instanceof ItemEntity);
    }

    public static int colorOf(Entity e) {
        if (e instanceof Player) {
            return C_PLAYER;
        } else if (e instanceof Enemy) {
            return C_HOSTILE;
        } else if (e instanceof LivingEntity) {
            return C_CREATURE;
        }
        return C_ITEM;
    }

    private static void ping(Minecraft mc, float pitch) {
        if (!SonarConfig.pingSound) {
            return;
        }
        if (pingEvent == null) {
            pingEvent = SoundEvent.createVariableRangeEvent(
                    Identifier.fromNamespaceAndPath("minecraft", "block.note_block.hat"));
        }
        mc.getSoundManager().play(SimpleSoundInstance.forUI(pingEvent, pitch, 0.6f));
    }

    private static void style(BlockState st) {
        FluidState fs = st.getFluidState();
        if (!fs.isEmpty() && st.getBlock() instanceof LiquidBlock) {
            if (fs.is(FluidTags.LAVA)) {
                outRgb = C_LAVA;
                outKind = K_LAVA;
            } else {
                outRgb = C_WATER;
                outKind = K_WATER;
            }
            return;
        }
        Identifier id = BuiltInRegistries.BLOCK.getKey(st.getBlock());
        String path = id == null ? "" : id.getPath();
        if (path.endsWith("_ore") || path.equals("ancient_debris") || path.contains("_ore_")) {
            outRgb = oreColor(path);
            outKind = K_ORE;
            return;
        }
        // обычные блоки: светло-голубой контур (как на экране сонара)
        outRgb = 0x5FD8FF;
        outKind = K_BLOCK;
    }

    private static int oreColor(String p) {
        if (p.contains("coal")) return 0xFFFFFF;
        if (p.contains("iron")) return 0xE8B890;
        if (p.contains("copper")) return 0xE07030;
        if (p.contains("gold")) return 0xFFD020;
        if (p.contains("redstone")) return 0xB01030;
        if (p.contains("lapis")) return 0x2850FF;
        if (p.contains("diamond")) return 0x80FFE0;
        if (p.contains("emerald")) return 0x10C050;
        if (p.contains("quartz")) return 0xF0F0F0;
        if (p.contains("debris")) return 0xC040C0;
        return C_ORE_OTHER;
    }
}
