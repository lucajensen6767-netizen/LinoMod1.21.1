package com.linomod.ward;

import com.linomod.LinoMod;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Holds no data (see {@link WardData}); it exists so the client can draw the beam. */
public class WardBeaconBlockEntity extends BlockEntity {
    public WardBeaconBlockEntity(BlockPos pos, BlockState state) {
        super(LinoMod.WARD_BEACON_ENTITY.get(), pos, state);
    }
}
