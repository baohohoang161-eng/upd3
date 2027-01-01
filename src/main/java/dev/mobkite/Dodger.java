package dev.mobkite;

import java.text.Normalizer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;

public class Dodger {
    public static boolean bossOn = true, arrowOn = true;
    static final int MIN_DIST = 8;     // luôn né ít nhất 8 ô
    static final int HOLD_TICKS = 80;  // giữ khoảng cách 4 giây sau mỗi thông báo

    // chỉ nhận thông báo của server, người chơi gõ lại câu này sẽ không kích hoạt
    private static final Pattern WARNING = Pattern.compile(
            "^\\s*SkyDungeon\\s*».*Rời xa boss\\s+(\\d{1,2})\\s*ô",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private static int bossTicks = 0, arrowTicks = 0;
    private static double goal = MIN_DIST, ax, az;
    private static Mob boss;
    private static boolean driving = false;

    public static void onMessage(String raw) {
        if (!bossOn) return;
        String s = Normalizer.normalize(raw.replaceAll("§.", ""), Normalizer.Form.NFC);
        Matcher m = WARNING.matcher(s);
        if (!m.find()) return;
        goal = Math.max(MIN_DIST, Integer.parseInt(m.group(1)) + 1);
        bossTicks = HOLD_TICKS;
        boss = null;
    }

    /** true = đang giành quyền điều khiển, Kiter tạm nghỉ */
    public static boolean tick(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null || !p.isAlive()) {
            bossTicks = 0; arrowTicks = 0; boss = null;
            release();
            return false;
        }
        if (bossTicks > 0) {
            bossTicks--;
            if (boss == null || !boss.isAlive() || boss.level() != mc.level) boss = findBoss(mc, p);
            if (boss != null) {
                double dx = p.getX() - boss.getX(), dz = p.getZ() - boss.getZ();
                if (Math.sqrt(dx * dx + dz * dz) < goal) flee(mc, p, dx, dz);
                else release();
                return true;
            }
            if (bossTicks == HOLD_TICKS - 1) Kiter.say(mc, "Không tìm thấy boss");
        }
        if (arrowOn && findArrow(mc, p)) arrowTicks = 6;
        if (arrowTicks > 0) {
            arrowTicks--;
            if (!clear(mc, p, ax, az)) { ax = -ax; az = -az; }
            if (clear(mc, p, ax, az)) {
                move(p, ax, az, false);
                return true;
            }
        }
        release();
        return false;
    }

    private static void release() {
        if (!driving) return;
        driving = false;
        Kiter.idle();
    }

    // boss = mob có máu tối đa cao nhất quanh đây, bằng nhau thì lấy con gần nhất
    private static Mob findBoss(Minecraft mc, LocalPlayer p) {
        Mob best = null;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (!(e instanceof Mob m) || !m.isAlive() || m.distanceTo(p) > 32) continue;
            if (best == null || m.getMaxHealth() > best.getMaxHealth()
                    || (m.getMaxHealth() == best.getMaxHealth() && m.distanceTo(p) < best.distanceTo(p)))
                best = m;
        }
        if (best != null) Kiter.say(mc, "Né boss: " + best.getName().getString());
        return best;
    }

    private static void flee(Minecraft mc, LocalPlayer p, double dx, double dz) {
        double base = Math.atan2(dz, dx);
        // thử chạy thẳng ra xa, bị tường hoặc hố thì lệch dần sang hai bên
        for (int deg : new int[]{0, 30, -30, 60, -60, 90, -90, 120, -120}) {
            double a = base + Math.toRadians(deg);
            double mx = Math.cos(a), mz = Math.sin(a);
            if (!clear(mc, p, mx, mz)) continue;
            p.setYRot((float) Math.toDegrees(Math.atan2(-mx, mz))); // quay mặt để chạy nước rút
            move(p, mx, mz, true);
            return;
        }
        release();
    }

    private static boolean clear(Minecraft mc, LocalPlayer p, double mx, double mz) {
        for (double d = 0.8; d <= 1.7; d += 0.8) {
            if (!Kiter.safe(mc, p, mx * d, mz * d)) return false;
            if (!mc.level.noCollision(p, p.getBoundingBox().move(mx * d, 1.05, mz * d))) return false;
        }
        return true;
    }

    private static void move(LocalPlayer p, double mx, double mz, boolean run) {
        double yaw = Math.toRadians(p.getYRot());
        double f = mx * -Math.sin(yaw) + mz * Math.cos(yaw);
        double l = mx * Math.cos(yaw) + mz * Math.sin(yaw);
        Kiter.idle();
        Kiter.forward = (float) Mth.clamp(f, -1, 1);
        Kiter.left = (float) Mth.clamp(l, -1, 1);
        Kiter.sprint = run;
        Kiter.jump = p.horizontalCollision && p.onGround();
        Kiter.drive = true;
        driving = true;
    }

    // đoán đường bay: mũi tên nào sắp trúng thì bước ngang ra khỏi đường đó
    private static boolean findArrow(Minecraft mc, LocalPlayer p) {
        for (Entity e : mc.level.entitiesForRendering()) {
            String id = BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getPath();
            if (!id.equals("arrow") && !id.equals("spectral_arrow")) continue;
            Vec3 v = e.getDeltaMovement();
            double vv = v.x * v.x + v.z * v.z;
            if (vv < 0.25) continue; // đã cắm xuống đất
            double rx = p.getX() - e.getX(), rz = p.getZ() - e.getZ();
            double t = (rx * v.x + rz * v.z) / vv; // số tick nữa thì tới gần nhất
            if (t <= 0 || t > 15) continue;
            double ox = rx - v.x * t, oz = rz - v.z * t;
            if (ox * ox + oz * oz > 1.44) continue;
            double y = e.getY() + v.y * t - 0.025 * t * t - p.getY();
            if (y < -0.5 || y > 2.3) continue;
            double len = Math.sqrt(vv);
            double side = (-v.z * ox + v.x * oz) >= 0 ? 1 : -1;
            ax = -v.z / len * side;
            az = v.x / len * side;
            return true;
        }
        return false;
    }
}
