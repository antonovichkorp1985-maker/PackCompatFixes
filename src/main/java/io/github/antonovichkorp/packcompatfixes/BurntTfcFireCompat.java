package io.github.antonovichkorp.packcompatfixes;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.BlockEvent;

/**
 * Compatibility bridge between Burnt and TerraFirmaCraft fire mechanics:
 * prevents Burnt/TFC neighbor updates from prematurely extinguishing freshly ignited fire
 * above flammable logs, planks, leaves, and wool blocks.
 */
@EventBusSubscriber(modid = PackCompatFixesMod.MOD_ID)
public final class BurntTfcFireCompat {
    private BurntTfcFireCompat() {}

    @SubscribeEvent
    public static void onFirePlaced(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        BlockState placed = event.getPlacedBlock();
        if (!placed.is(Blocks.FIRE)) return;
        BlockPos pos = event.getPos();
        BlockPos below = pos.below();
        BlockState support = level.getBlockState(below);
        if (isFlammableWoodOrFuel(level, below, support) && placed.hasProperty(FireBlock.AGE)) {
            // Reset initial fire age to 0 so Burnt/TFC rapid-ticking doesn't snuff it out on tick 1
            level.setBlock(pos, placed.setValue(FireBlock.AGE, 0), 3);
        }
    }

    private static boolean isFlammableWoodOrFuel(ServerLevel level, BlockPos pos, BlockState state) {
        return state.is(BlockTags.LOGS)
            || state.is(BlockTags.PLANKS)
            || state.is(BlockTags.LEAVES)
            || state.is(BlockTags.WOOL)
            || state.getFlammability(level, pos, Direction.UP) > 0;
    }
}
