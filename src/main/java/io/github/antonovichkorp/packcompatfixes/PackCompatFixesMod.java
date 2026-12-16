package io.github.antonovichkorp.packcompatfixes;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;

@Mod(PackCompatFixesMod.MOD_ID)
public final class PackCompatFixesMod {
    public static final String MOD_ID = "packcompatfixes";

    public PackCompatFixesMod(IEventBus modEventBus) {
        // Event listeners are registered via @EventBusSubscriber on TaczGunPersistenceGuard,
        // BurntTfcFireCompat, and FreecamSableCompat (client-only).
    }
}
