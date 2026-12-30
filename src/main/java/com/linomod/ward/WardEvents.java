package com.linomod.ward;

import java.util.ArrayList;
import java.util.List;

import com.linomod.LinoMod;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Explosion;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

@EventBusSubscriber(modid = LinoMod.MODID)
public class WardEvents {
    /** Players, including creative mode and wrong-tool breaks that drop nothing. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void onBreak(BlockEvent.BreakEvent event) {
        if (event.getLevel() instanceof ServerLevel level) {
            WardData.get(level).record(level, event.getPos(), event.getState(), level.getBlockEntity(event.getPos()));
        }
    }

    /** Stops free items, and catches blocks that pop off, such as torches whose wall was broken. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void onDrops(BlockDropsEvent event) {
        ServerLevel level = event.getLevel();
        if (WardData.get(level).record(level, event.getPos(), event.getState(), event.getBlockEntity())) {
            event.setCanceled(true);
        }
    }

    /** Explosions still hurt and still make holes, but the holes heal and drop nothing. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void onExplosion(ExplosionEvent.Detonate event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        Explosion.BlockInteraction interaction = event.getExplosion().getBlockInteraction();
        if (interaction != Explosion.BlockInteraction.DESTROY && interaction != Explosion.BlockInteraction.DESTROY_WITH_DECAY) return;

        WardData data = WardData.get(level);
        List<BlockPos> warded = new ArrayList<>();
        event.getAffectedBlocks().removeIf(pos -> {
            boolean recorded = data.record(level, pos, level.getBlockState(pos), level.getBlockEntity(pos));
            if (recorded) warded.add(pos);
            return recorded;
        });
        warded.forEach(pos -> level.removeBlock(pos, false));
    }

    @SubscribeEvent
    static void onLevelTick(LevelTickEvent.Post event) {
        if (event.getLevel() instanceof ServerLevel level) WardData.get(level).tick(level);
    }
}
