package io.github.antonovichkorp.packcompatfixes;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Fixes TACZ 1.21.1 bug where `tacz:modern_kinetic_gun` loses its `minecraft:custom_data`
 * (`GunId` -> `tacz:empty`) upon leaving and rejoining a world.
 *
 * Continuously snapshots valid TACZ gun `CustomData` per (player, slot) into world SavedData
 * and automatically restores any gun whose `GunId` was wiped during login/sync.
 */
@EventBusSubscriber(modid = PackCompatFixesMod.MOD_ID)
public final class TaczGunPersistenceGuard {
    private static final ResourceLocation TACZ_GUN_ID = ResourceLocation.fromNamespaceAndPath("tacz", "modern_kinetic_gun");
    private static final String DATA_NAME = "packcompatfixes_tacz_gun_backup";
    private static final Map<UUID, Integer> PENDING_RESTORE_TICKS = new HashMap<>();

    private TaczGunPersistenceGuard() {}

    @SubscribeEvent
    public static void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        restoreGuns(player);
        // Schedule a follow-up restore check for 60 ticks (3s) after login in case TACZ reloads after join
        PENDING_RESTORE_TICKS.put(player.getUUID(), 60);
    }

    @SubscribeEvent
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        snapshotGuns(player);
        PENDING_RESTORE_TICKS.remove(player.getUUID());
    }

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        Integer pending = PENDING_RESTORE_TICKS.get(player.getUUID());
        if (pending != null) {
            if (pending == 59 || pending == 35 || pending == 10) {
                restoreGuns(player);
            }
            if (pending <= 1) {
                PENDING_RESTORE_TICKS.remove(player.getUUID());
            } else {
                PENDING_RESTORE_TICKS.put(player.getUUID(), pending - 1);
            }
            return;
        }
        // Snapshot every 20 ticks (1s) so latest ammo count & barrel state are always up to date
        if (player.tickCount % 20 == 0) {
            snapshotGuns(player);
        }
    }

    private static BackupData getData(ServerPlayer player) {
        ServerLevel overworld = player.server.overworld();
        return overworld.getDataStorage().computeIfAbsent(BackupData.FACTORY, DATA_NAME);
    }

    private static void snapshotGuns(ServerPlayer player) {
        BackupData data = getData(player);
        String uuid = player.getUUID().toString();
        var inv = player.getInventory();
        for (int slot = 0; slot < inv.getContainerSize(); slot++) {
            ItemStack stack = inv.getItem(slot);
            if (!isTaczGun(stack)) {
                data.remove(uuid, slot);
                continue;
            }
            CustomData cd = stack.get(DataComponents.CUSTOM_DATA);
            if (cd != null) {
                CompoundTag tag = cd.copyTag();
                String gunId = tag.getString("GunId");
                if (!gunId.isEmpty() && !gunId.equals("tacz:empty")) {
                    data.put(uuid, slot, tag);
                }
            }
        }
    }

    private static void restoreGuns(ServerPlayer player) {
        BackupData data = getData(player);
        String uuid = player.getUUID().toString();
        var inv = player.getInventory();
        boolean changed = false;
        for (int slot = 0; slot < inv.getContainerSize(); slot++) {
            ItemStack stack = inv.getItem(slot);
            if (!isTaczGun(stack)) continue;
            CustomData cd = stack.get(DataComponents.CUSTOM_DATA);
            String gunId = cd != null ? cd.copyTag().getString("GunId") : "";
            if (gunId.isEmpty() || gunId.equals("tacz:empty")) {
                CompoundTag saved = data.get(uuid, slot);
                if (saved != null && !saved.getString("GunId").isEmpty()) {
                    CompoundTag restored = saved.copy();
                    // Ensure chambered round flag matches remaining ammo so the gun never jams on restore
                    if (restored.getInt("GunCurrentAmmoCount") > 0) {
                        restored.putBoolean("HasBulletInBarrel", true);
                    }
                    stack.set(DataComponents.CUSTOM_DATA, CustomData.of(restored));
                    inv.setChanged();
                    changed = true;
                }
            }
        }
        if (changed) {
            player.inventoryMenu.broadcastChanges();
            player.inventoryMenu.sendAllDataToRemote();
        }
    }

    private static boolean isTaczGun(ItemStack stack) {
        if (stack.isEmpty()) return false;
        return TACZ_GUN_ID.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    public static final class BackupData extends SavedData {
        public static final Factory<BackupData> FACTORY = new Factory<>(BackupData::new, BackupData::load);
        private final Map<String, CompoundTag> entries = new HashMap<>();

        private static String key(String uuid, int slot) {
            return uuid + ":" + slot;
        }

        public void put(String uuid, int slot, CompoundTag tag) {
            String k = key(uuid, slot);
            CompoundTag prev = entries.get(k);
            if (!tag.equals(prev)) {
                entries.put(k, tag.copy());
                setDirty();
            }
        }

        public CompoundTag get(String uuid, int slot) {
            return entries.get(key(uuid, slot));
        }

        public void remove(String uuid, int slot) {
            if (entries.remove(key(uuid, slot)) != null) {
                setDirty();
            }
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            CompoundTag map = new CompoundTag();
            for (var e : entries.entrySet()) {
                map.put(e.getKey(), e.getValue().copy());
            }
            tag.put("guns", map);
            return tag;
        }

        public static BackupData load(CompoundTag tag, HolderLookup.Provider registries) {
            BackupData data = new BackupData();
            CompoundTag map = tag.getCompound("guns");
            for (String k : map.getAllKeys()) {
                data.entries.put(k, map.getCompound(k).copy());
            }
            return data;
        }
    }
}
