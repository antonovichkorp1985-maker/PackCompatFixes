package io.github.antonovichkorp.packcompatfixes;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Camera;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;

import java.lang.reflect.Method;

/**
 * Client-side compatibility bridge between Freecam 1.3.0 and Sable / FirstPerson / Create: Aeronautics.
 *
 * When another mod blocks FreeCamera's LocalPlayer movement or snaps Camera back to mc.player:
 *  1) Reads raw GLFW key states (WASD + Space/Shift + Sprint) so consumed KeyMappings never freeze flight.
 *  2) Drives smooth 3D displacement directly onto FreeCamera and updates xo/yo/zo for clean interpolation.
 *  3) In ViewportEvent.ComputeCameraAngles (LOWEST priority), ensures the rendered Camera actually
 *     sits at FreeCamera's interpolated eye position even if another mixin snapped it back to mc.player.
 */
@EventBusSubscriber(modid = PackCompatFixesMod.MOD_ID, value = Dist.CLIENT)
public final class FreecamSableCompat {
    private static volatile boolean resolved = false;
    private static Method isEnabledMethod = null;
    private static Method getFreeCameraMethod = null;
    private static Method cameraSetPositionMethod = null;

    private static boolean wasEnabled = false;
    private static double prevX = Double.NaN;
    private static double prevY = Double.NaN;
    private static double prevZ = Double.NaN;
    private static double curX = Double.NaN;
    private static double curY = Double.NaN;
    private static double curZ = Double.NaN;

    private FreecamSableCompat() {}

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (!ModList.get().isLoaded("freecam")) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            reset();
            return;
        }

        resolveReflect();
        if (isEnabledMethod == null || getFreeCameraMethod == null) return;

        try {
            Object enabledObj = isEnabledMethod.invoke(null);
            if (!(enabledObj instanceof Boolean enabled) || !enabled) {
                reset();
                return;
            }
            Object camObj = getFreeCameraMethod.invoke(null);
            if (!(camObj instanceof Entity cam)) {
                reset();
                return;
            }

            if (!wasEnabled) {
                wasEnabled = true;
                prevX = curX = cam.getX();
                prevY = curY = cam.getY();
                prevZ = curZ = cam.getZ();
                org.slf4j.LoggerFactory.getLogger("PackCompatFixes").info("Freecam enabled — PackCompatFixes 3D flight assist active.");
            }

            if (mc.getCameraEntity() != cam) {
                mc.setCameraEntity(cam);
            }
            cam.noPhysics = true;
            cam.setNoGravity(true);
            if (cam instanceof LocalPlayer lp) {
                lp.getAbilities().mayfly = true;
                lp.getAbilities().flying = true;
            }

            // If FreeCamera moved naturally on its own, track its real position
            double ex = cam.getX();
            double ey = cam.getY();
            double ez = cam.getZ();
            double naturalDistSq = (ex - curX) * (ex - curX) + (ey - curY) * (ey - curY) + (ez - curZ) * (ez - curZ);

            prevX = curX;
            prevY = curY;
            prevZ = curZ;

            if (naturalDistSq > 0.0025) {
                curX = ex;
                curY = ey;
                curZ = ez;
                return;
            }

            if (mc.screen != null) return;

            long window = mc.getWindow().getWindow();
            Options opt = mc.options;
            double forward = (isPressed(window, opt.keyUp) ? 1.0 : 0.0) - (isPressed(window, opt.keyDown) ? 1.0 : 0.0);
            double strafe = (isPressed(window, opt.keyLeft) ? 1.0 : 0.0) - (isPressed(window, opt.keyRight) ? 1.0 : 0.0);
            double vertical = (isPressed(window, opt.keyJump) ? 1.0 : 0.0) - (isPressed(window, opt.keyShift) ? 1.0 : 0.0);

            if (forward != 0.0 || strafe != 0.0 || vertical != 0.0) {
                double speed = isPressed(window, opt.keySprint) ? 1.15 : 0.50;
                double yawRad = Math.toRadians(cam.getYRot());
                double sin = Math.sin(yawRad);
                double cos = Math.cos(yawRad);

                curX += (-sin * forward + cos * strafe) * speed;
                curZ += (cos * forward + sin * strafe) * speed;
                curY += vertical * speed;

                cam.xo = prevX;
                cam.yo = prevY;
                cam.zo = prevZ;
                cam.setDeltaMovement(Vec3.ZERO);
                cam.setPos(curX, curY, curZ);
            }
        } catch (Throwable ignored) {}
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onComputeCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        if (!wasEnabled || Double.isNaN(curX) || cameraSetPositionMethod == null) return;
        try {
            Object camObj = getFreeCameraMethod != null ? getFreeCameraMethod.invoke(null) : null;
            if (!(camObj instanceof Entity cam)) return;
            double pt = event.getPartialTick();
            double ix = prevX + (curX - prevX) * pt;
            double iy = prevY + (curY - prevY) * pt + cam.getEyeHeight();
            double iz = prevZ + (curZ - prevZ) * pt;
            Camera camera = event.getCamera();
            Vec3 cPos = camera.getPosition();
            if (cPos.distanceToSqr(ix, iy, iz) > 0.01) {
                cameraSetPositionMethod.invoke(camera, ix, iy, iz);
            }
        } catch (Throwable ignored) {}
    }

    private static boolean isPressed(long window, KeyMapping mapping) {
        if (mapping.isDown()) return true;
        InputConstants.Key key = mapping.getKey();
        if (key.getType() == InputConstants.Type.KEYSYM && key.getValue() != InputConstants.UNKNOWN.getValue()) {
            return InputConstants.isKeyDown(window, key.getValue());
        }
        return false;
    }

    private static void reset() {
        wasEnabled = false;
        prevX = prevY = prevZ = Double.NaN;
        curX = curY = curZ = Double.NaN;
    }

    private static void resolveReflect() {
        if (resolved) return;
        synchronized (FreecamSableCompat.class) {
            if (resolved) return;
            try {
                Class<?> cls = Class.forName("net.xolt.freecam.Freecam");
                isEnabledMethod = cls.getMethod("isEnabled");
                getFreeCameraMethod = cls.getMethod("getFreeCamera");
                cameraSetPositionMethod = Camera.class.getDeclaredMethod("setPosition", double.class, double.class, double.class);
                cameraSetPositionMethod.setAccessible(true);
            } catch (Throwable ignored) {
                isEnabledMethod = null;
                getFreeCameraMethod = null;
            }
            resolved = true;
        }
    }
}
