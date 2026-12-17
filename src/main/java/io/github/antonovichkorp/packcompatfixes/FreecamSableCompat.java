package io.github.antonovichkorp.packcompatfixes;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import java.lang.reflect.Method;

/**
 * Client-side compatibility bridge between Freecam 1.3.0 and Sable / FirstPerson / Create: Aeronautics.
 *
 * Sable/FirstPerson mixins can reset the camera entity or clamp FreeCamera's move() so the camera
 * stays frozen inside the player's body even when deltaMovement is non-zero.
 * This bridge:
 *  1) Ensures `mc.getCameraEntity()` stays bound to `FreeCamera` while Freecam is enabled.
 *  2) Tracks actual position displacement across ticks (not deltaMovement) and drives smooth 3D
 *     WASD + Space/Shift flight directly onto `FreeCamera` whenever native movement is blocked.
 */
@EventBusSubscriber(modid = PackCompatFixesMod.MOD_ID, value = Dist.CLIENT)
public final class FreecamSableCompat {
    private static volatile boolean resolved = false;
    private static Method isEnabledMethod = null;
    private static Method getFreeCameraMethod = null;

    private static double lastX = Double.NaN;
    private static double lastY = Double.NaN;
    private static double lastZ = Double.NaN;

    private FreecamSableCompat() {}

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (!ModList.get().isLoaded("freecam")) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            lastX = Double.NaN;
            return;
        }

        resolveFreecam();
        if (isEnabledMethod == null || getFreeCameraMethod == null) return;

        try {
            Object enabledObj = isEnabledMethod.invoke(null);
            if (!(enabledObj instanceof Boolean enabled) || !enabled) {
                lastX = Double.NaN;
                return;
            }
            Object camObj = getFreeCameraMethod.invoke(null);
            if (!(camObj instanceof Entity cam)) {
                lastX = Double.NaN;
                return;
            }

            // Keep camera entity bound to FreeCamera and flying physics enabled
            if (mc.getCameraEntity() != cam) {
                mc.setCameraEntity(cam);
            }
            cam.noPhysics = true;
            cam.setNoGravity(true);
            if (cam instanceof LocalPlayer lp) {
                lp.getAbilities().mayfly = true;
                lp.getAbilities().flying = true;
            }

            double curX = cam.getX();
            double curY = cam.getY();
            double curZ = cam.getZ();

            if (mc.screen != null) {
                lastX = curX;
                lastY = curY;
                lastZ = curZ;
                return;
            }

            Options opt = mc.options;
            double forward = (opt.keyUp.isDown() ? 1.0 : 0.0) - (opt.keyDown.isDown() ? 1.0 : 0.0);
            double strafe = (opt.keyLeft.isDown() ? 1.0 : 0.0) - (opt.keyRight.isDown() ? 1.0 : 0.0);
            double vertical = (opt.keyJump.isDown() ? 1.0 : 0.0) - (opt.keyShift.isDown() ? 1.0 : 0.0);

            boolean movedNaturally = !Double.isNaN(lastX)
                && ((curX - lastX) * (curX - lastX) + (curY - lastY) * (curY - lastY) + (curZ - lastZ) * (curZ - lastZ)) > 0.0025;

            if ((forward != 0.0 || strafe != 0.0 || vertical != 0.0) && !movedNaturally) {
                double speed = opt.keySprint.isDown() ? 0.90 : 0.42;
                double yawRad = Math.toRadians(cam.getYRot());
                double sin = Math.sin(yawRad);
                double cos = Math.cos(yawRad);

                double dx = (-sin * forward + cos * strafe) * speed;
                double dz = (cos * forward + sin * strafe) * speed;
                double dy = vertical * speed;

                cam.xo = curX;
                cam.yo = curY;
                cam.zo = curZ;
                cam.setDeltaMovement(Vec3.ZERO);
                cam.setPos(curX + dx, curY + dy, curZ + dz);
                curX = cam.getX();
                curY = cam.getY();
                curZ = cam.getZ();
            }

            lastX = curX;
            lastY = curY;
            lastZ = curZ;
        } catch (Throwable ignored) {}
    }

    private static void resolveFreecam() {
        if (resolved) return;
        synchronized (FreecamSableCompat.class) {
            if (resolved) return;
            try {
                Class<?> cls = Class.forName("net.xolt.freecam.Freecam");
                isEnabledMethod = cls.getMethod("isEnabled");
                getFreeCameraMethod = cls.getMethod("getFreeCamera");
            } catch (Throwable ignored) {
                isEnabledMethod = null;
                getFreeCameraMethod = null;
            }
            resolved = true;
        }
    }
}
