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
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Client-side compatibility bridge between Freecam 1.3.0 and Sable / FirstPerson / Create: Aeronautics.
 */
@EventBusSubscriber(modid = PackCompatFixesMod.MOD_ID, value = Dist.CLIENT)
public final class FreecamSableCompat {
    private static final Logger LOGGER = LoggerFactory.getLogger("PackCompatFixes");

    private static volatile boolean resolved = false;
    private static Method isEnabledMethod = null;
    private static Method getFreeCameraMethod = null;
    private static Method cameraSetPositionMethod = null;
    private static Field cameraPositionField = null;
    private static Field cameraEntityField = null;

    private static boolean wasEnabled = false;
    private static int activeTicks = 0;
    private static int renderFrames = 0;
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
                activeTicks = 0;
                prevX = curX = cam.getX();
                prevY = curY = cam.getY();
                prevZ = curZ = cam.getZ();
                LOGGER.info("Freecam enabled (v1.0.6) — cam={} setPosMethod={} posField={}",
                    cam.getClass().getSimpleName(), cameraSetPositionMethod != null, cameraPositionField != null);
            }
            activeTicks++;

            if (mc.getCameraEntity() != cam) {
                mc.setCameraEntity(cam);
            }
            cam.noPhysics = true;
            cam.setNoGravity(true);
            if (cam instanceof LocalPlayer lp) {
                lp.getAbilities().mayfly = true;
                lp.getAbilities().flying = true;
            }

            prevX = curX;
            prevY = curY;
            prevZ = curZ;

            if (mc.screen == null) {
                long window = mc.getWindow().getWindow();
                Options opt = mc.options;
                double forward = (isPressed(window, opt.keyUp, GLFW.GLFW_KEY_W) ? 1.0 : 0.0)
                    - (isPressed(window, opt.keyDown, GLFW.GLFW_KEY_S) ? 1.0 : 0.0);
                double strafe = (isPressed(window, opt.keyLeft, GLFW.GLFW_KEY_A) ? 1.0 : 0.0)
                    - (isPressed(window, opt.keyRight, GLFW.GLFW_KEY_D) ? 1.0 : 0.0);
                double vertical = (isPressed(window, opt.keyJump, GLFW.GLFW_KEY_SPACE) ? 1.0 : 0.0)
                    - (isPressed(window, opt.keyShift, GLFW.GLFW_KEY_LEFT_SHIFT) ? 1.0 : 0.0);

                if (forward != 0.0 || strafe != 0.0 || vertical != 0.0) {
                    double speed = isPressed(window, opt.keySprint, GLFW.GLFW_KEY_LEFT_CONTROL) ? 1.15 : 0.50;
                    double yawRad = Math.toRadians(cam.getYRot());
                    double sin = Math.sin(yawRad);
                    double cos = Math.cos(yawRad);

                    curX += (-sin * forward + cos * strafe) * speed;
                    curZ += (cos * forward + sin * strafe) * speed;
                    curY += vertical * speed;
                }
            }

            cam.xo = prevX;
            cam.yo = prevY;
            cam.zo = prevZ;
            cam.xOld = prevX;
            cam.yOld = prevY;
            cam.zOld = prevZ;
            cam.setDeltaMovement(Vec3.ZERO);
            cam.setPosRaw(curX, curY, curZ);
            cam.setPos(curX, curY, curZ);

            if (activeTicks % 40 == 0) {
                LOGGER.info("Freecam diag: target=({},{},{}) entity=({},{},{}) cameraEntity={}",
                    String.format("%.1f", curX), String.format("%.1f", curY), String.format("%.1f", curZ),
                    String.format("%.1f", cam.getX()), String.format("%.1f", cam.getY()), String.format("%.1f", cam.getZ()),
                    mc.getCameraEntity() != null ? mc.getCameraEntity().getClass().getSimpleName() : "null");
            }
        } catch (Throwable t) {
            if (activeTicks % 60 == 0) {
                LOGGER.warn("FreecamSableCompat tick error", t);
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onComputeCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        if (!wasEnabled || Double.isNaN(curX)) return;
        try {
            Object camObj = getFreeCameraMethod != null ? getFreeCameraMethod.invoke(null) : null;
            if (!(camObj instanceof Entity cam)) return;
            double pt = event.getPartialTick();
            double ix = prevX + (curX - prevX) * pt;
            double iy = prevY + (curY - prevY) * pt + cam.getEyeHeight();
            double iz = prevZ + (curZ - prevZ) * pt;
            Camera camera = event.getCamera();
            if (cameraEntityField != null && camera.getEntity() != cam) {
                cameraEntityField.set(camera, cam);
            }
            if (cameraSetPositionMethod != null) {
                cameraSetPositionMethod.invoke(camera, ix, iy, iz);
            } else if (cameraPositionField != null) {
                cameraPositionField.set(camera, new Vec3(ix, iy, iz));
            }
            event.setYaw(cam.getYRot());
            event.setPitch(cam.getXRot());
            renderFrames++;
            if (renderFrames % 120 == 1) {
                Vec3 after = camera.getPosition();
                LOGGER.info("Freecam render diag: applied=({},{},{}) cameraAfter=({},{},{}) yaw={} pitch={} camEnt={}",
                    String.format("%.1f", ix), String.format("%.1f", iy), String.format("%.1f", iz),
                    String.format("%.1f", after.x), String.format("%.1f", after.y), String.format("%.1f", after.z),
                    String.format("%.1f", cam.getYRot()), String.format("%.1f", cam.getXRot()),
                    camera.getEntity() != null ? camera.getEntity().getClass().getSimpleName() : "null");
            }
        } catch (Throwable t) {
            if (activeTicks % 60 == 0) {
                LOGGER.warn("FreecamSableCompat camera override error", t);
            }
        }
    }

    private static boolean isPressed(long window, KeyMapping mapping, int fallbackGlfwKey) {
        if (mapping.isDown()) return true;
        InputConstants.Key key = mapping.getKey();
        if (key.getType() == InputConstants.Type.KEYSYM && key.getValue() != InputConstants.UNKNOWN.getValue()) {
            if (InputConstants.isKeyDown(window, key.getValue())) return true;
        }
        return InputConstants.isKeyDown(window, fallbackGlfwKey);
    }

    private static void reset() {
        wasEnabled = false;
        activeTicks = 0;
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
            } catch (Throwable t) {
                LOGGER.warn("Could not resolve Freecam class", t);
                isEnabledMethod = null;
                getFreeCameraMethod = null;
            }
            try {
                cameraSetPositionMethod = Camera.class.getDeclaredMethod("setPosition", double.class, double.class, double.class);
                cameraSetPositionMethod.setAccessible(true);
            } catch (Throwable ignored) {
                cameraSetPositionMethod = null;
            }
            try {
                cameraPositionField = Camera.class.getDeclaredField("position");
                cameraPositionField.setAccessible(true);
            } catch (Throwable ignored) {
                cameraPositionField = null;
            }
            try {
                cameraEntityField = Camera.class.getDeclaredField("entity");
                cameraEntityField.setAccessible(true);
            } catch (Throwable ignored) {
                cameraEntityField = null;
            }
            resolved = true;
        }
    }
}
