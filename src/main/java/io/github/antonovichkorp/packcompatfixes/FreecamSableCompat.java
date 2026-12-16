package io.github.antonovichkorp.packcompatfixes;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.world.entity.Entity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import java.lang.reflect.Method;

/**
 * Client-side compatibility bridge between Freecam 1.3.0 and Sable / Create: Aeronautics.
 *
 * Sable's LocalPlayer mixins can freeze FreeCamera (which extends LocalPlayer) inside the
 * player's body. When Freecam is enabled, this bridge forces `noPhysics = true` and drives
 * smooth 3D WASD + Space/Shift flight directly onto the FreeCamera entity every client tick.
 */
@EventBusSubscriber(modid = PackCompatFixesMod.MOD_ID, value = Dist.CLIENT)
public final class FreecamSableCompat {
    private static volatile boolean resolved = false;
    private static Method isEnabledMethod = null;
    private static Method getFreeCameraMethod = null;

    private FreecamSableCompat() {}

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (!ModList.get().isLoaded("freecam")) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.screen != null) return;

        resolveFreecam();
        if (isEnabledMethod == null || getFreeCameraMethod == null) return;

        try {
            Object enabledObj = isEnabledMethod.invoke(null);
            if (!(enabledObj instanceof Boolean enabled) || !enabled) return;
            Object camObj = getFreeCameraMethod.invoke(null);
            if (!(camObj instanceof Entity cam)) return;

            // Ensure Sable cannot trap FreeCamera in solid collision or zero velocity
            cam.noPhysics = true;
            cam.setNoGravity(true);

            Options opt = mc.options;
            double forward = (opt.keyUp.isDown() ? 1.0 : 0.0) - (opt.keyDown.isDown() ? 1.0 : 0.0);
            double strafe = (opt.keyLeft.isDown() ? 1.0 : 0.0) - (opt.keyRight.isDown() ? 1.0 : 0.0);
            double vertical = (opt.keyJump.isDown() ? 1.0 : 0.0) - (opt.keyShift.isDown() ? 1.0 : 0.0);

            if (forward == 0.0 && strafe == 0.0 && vertical == 0.0) return;

            // Only apply direct displacement if FreeCamera barely moved on its own (trapped by Sable)
            if (cam.getDeltaMovement().lengthSqr() > 0.02) return;

            double speed = opt.keySprint.isDown() ? 0.75 : 0.35;
            double yawRad = Math.toRadians(cam.getYRot());
            double sin = Math.sin(yawRad);
            double cos = Math.cos(yawRad);

            double dx = (-sin * forward + cos * strafe) * speed;
            double dz = (cos * forward + sin * strafe) * speed;
            double dy = vertical * speed;

            cam.setPos(cam.getX() + dx, cam.getY() + dy, cam.getZ() + dz);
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
