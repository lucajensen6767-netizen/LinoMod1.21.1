package com.linomod.ward;

import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BeaconRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.world.phys.AABB;

public class WardBeaconRenderer implements BlockEntityRenderer<WardBeaconBlockEntity> {
    private static final int BEAM_COLOR = 0xFFB070FF;
    private static final int BEAM_HEIGHT = 256;

    public WardBeaconRenderer(BlockEntityRendererProvider.Context context) {}

    @Override
    public void render(WardBeaconBlockEntity ward, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        if (ward.getLevel() == null) return;
        BeaconRenderer.renderBeaconBeam(pose, buffers, BeaconRenderer.BEAM_LOCATION, partialTick, 1.0F,
                ward.getLevel().getGameTime(), 1, BEAM_HEIGHT, BEAM_COLOR, 0.15F, 0.2F);
    }

    @Override
    public boolean shouldRenderOffScreen(WardBeaconBlockEntity ward) {
        return true;
    }

    @Override
    public int getViewDistance() {
        return 256;
    }

    @Override
    public AABB getRenderBoundingBox(WardBeaconBlockEntity ward) {
        return new AABB(ward.getBlockPos()).expandTowards(0, BEAM_HEIGHT, 0);
    }
}
