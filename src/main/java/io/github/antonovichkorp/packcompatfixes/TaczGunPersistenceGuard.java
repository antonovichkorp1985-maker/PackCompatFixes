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
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

import java.util.HashMap;
import java.util.Map;

/**
 * Fixes TACZ 1.21.1 bug where `tacz:modern_kinetic_gun` loses its `minecraft:custom_data`
 * (`GunId` -> `tacz:empty`) upon leaving and rejoining a world.
 *
 * Strictly zero-touch during normal gameplay:
 *  - Snapshots valid gun `CustomData` ONLY on logout (HIGHEST priority), player save (Pause/autosave),
 *    and server shutdown.
 *  - Restores ONCE on login if and only if a gun's `GunId` was wiped to empty/`tacz:empty`,
 *    copying the saved NBT verbatim without altering ammo/barrel flags or spamming inventory resyncs.
 */
@EventBusSubscriber(modid = PackCompatFixesMod.MOD_ID)
public final class TaczGunPersistenceGuard {
    private static final ResourceLocation TACZ_GUN_ID = ResourceLocation.fromNamespaceAndPath("tacz", "modern_kinetic_gun");
    private static final String DATA_NAME = "packcompatfixes_tacz_gun_backup";

    private TaczGunPersistenceGuard() {}

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            snapshotGuns(player);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onPlayerSave(PlayerEvent.SaveToFile event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            snapshotGuns(player);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onServerStopping(ServerStoppingEvent event) {
        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) {
            snapshotGuns(player);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            restoreGunsOnce(player);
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
            if (!isTaczItem(stack)) {
                data.remove(uuid, slot);
                continue;
            }
            CustomData cd = stack.get(DataComponents.CUSTOM_DATA);
            if (cd != null) {
                CompoundTag tag = cd.copyTag();
                if (hasValidTaczData(tag)) {
                    data.put(uuid, slot, tag);
                }
            }
        }
    }

    private static void restoreGunsOnce(ServerPlayer player) {
        BackupData data = getData(player);
        String uuid = player.getUUID().toString();
        var inv = player.getInventory();
        boolean changed = false;
        for (int slot = 0; slot < inv.getContainerSize(); slot++) {
            ItemStack stack = inv.getItem(slot);
            if (!isTaczItem(stack)) continue;
            CustomData cd = stack.get(DataComponents.CUSTOM_DATA);
            CompoundTag cur = cd != null ? cd.copyTag() : null;
            if (cur == null || !hasValidTaczData(cur)) {
                CompoundTag saved = data.get(uuid, slot);
                if (saved != null && hasValidTaczData(saved)) {
                    stack.set(DataComponents.CUSTOM_DATA, CustomData.of(saved.copy()));
                    inv.setChanged();
                    changed = true;
                }
            }
        }
        if (changed) {
            player.inventoryMenu.broadcastChanges();
        }
    }

    private static boolean isTaczItem(ItemStack stack) {
        if (stack.isEmpty()) return false;
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return id != null && "tacz".equals(id.getNamespace());
    }

    private static boolean hasValidTaczData(CompoundTag tag) {
        if (tag == null || tag.isEmpty()) return false;
        for (String key : new String[]{"GunId", "AttachmentId", "AmmoId", "BlockId"}) {
            if (tag.contains(key)) {
                String v = tag.getString(key);
                if (!v.isEmpty() && !v.equals("tacz:empty")) return true;
            }
        }
        return false;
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
