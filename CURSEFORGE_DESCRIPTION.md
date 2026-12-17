# Pack Compat Fixes (NeoForge 1.21.1)

**Pack Compat Fixes** is a lightweight, zero-hard-dependency compatibility bridge designed for large **Minecraft 1.21.1 (NeoForge)** modpacks combining **TaCZ (Timeless & Classics Zero)**, **Freecam**, **Sable / Create: Aeronautics**, **Burnt**, and **TerraFirmaCraft**.

---

## ✨ What It Fixes

### 1. TaCZ (`modern_kinetic_gun`) `GunId` Wipe on World Rejoin
- **The Problem:** In 1.21.1 NeoForge modpacks, TaCZ guns (`tacz:modern_kinetic_gun`) can lose their `minecraft:custom_data` component on world reload/rejoin, turning working firearms into broken `GunId: "tacz:empty"` items.
- **The Fix:** `TaczGunPersistenceGuard` continuously snapshots valid `GunId`, ammo count, fire mode, and attachment tags per player slot into lightweight world `SavedData` (`packcompatfixes_tacz_gun_backup`). On login (and during the first 3 seconds after gunpack sync), any gun that reverted to `tacz:empty` is **automatically restored** to its exact saved state.

### 2. Freecam Stuck in Player Body with Sable / Create: Aeronautics
- **The Problem:** `Freecam 1.3.0`'s `FreeCamera` extends `LocalPlayer`, causing `Sable`'s `LocalPlayer` & `Camera` mixins to trap the detached camera inside the player's body so WASD movement does nothing.
- **The Fix:** `FreecamSableCompat` (client-only) detects when Freecam is enabled via soft reflection, unlocks `noPhysics` / gravity, and drives smooth 3D `WASD` + `Space` / `Shift` (+ `Ctrl` sprint) flight directly onto `FreeCamera` whenever Sable suppresses normal movement.

### 3. Burnt + TerraFirmaCraft Fire Extinguishing & Weak Ignition
- **The Problem:** Running `Burnt` alongside `TerraFirmaCraft` can cause freshly lit `minecraft:fire` blocks above logs, planks, leaves, and wool to snuff out almost immediately.
- **The Fix:** `BurntTfcFireCompat` stabilizes newly placed fire above flammable wood/fuel blocks by resetting initial fire age so fire catches and burns reliably.

---

## 📦 Compatibility & Requirements
- **Minecraft:** `1.21.1`
- **Mod Loader:** `NeoForge` (`21.1.251+`)
- **Hard Dependencies:** **None!** Every bridge uses safe soft-reflection and mod-presence checks — you can safely include it in any pack even if only one of the listed mods is installed.
- **Side:** Required on both Client and Server (singleplayer & multiplayer).

---

## 🔗 Source Code & Issues
- **GitHub:** https://github.com/antonovichkorp1985-maker/PackCompatFixes
- **Author:** ChemistryCat
- **License:** MIT

---

### Краткое описание (RU)
Лёгкий мод-мост совместимости для крупных сборок на **NeoForge 1.21.1** (без жёстких зависимостей):
- **TaCZ:** автоматически сохраняет и восстанавливает `GunId`, патроны и обвесы оружия при перезаходе в мир (защита от сброса в `tacz:empty`).
- **Freecam + Sable:** возвращает свободный 3D-полёт камеры (`WASD` + `Пробел`/`Shift`), когда миксины Sable запирают её в теле игрока.
- **Burnt + TerraFirmaCraft:** стабилизирует розжиг и горение огня над горючими блоками.
