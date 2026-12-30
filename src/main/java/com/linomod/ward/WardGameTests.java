package com.linomod.ward;

import com.linomod.LinoMod;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Run with: gradlew runGameTestServer. Separate batches, because one ward would cover the other tests. */
@GameTestHolder(LinoMod.MODID)
@PrefixGameTestTemplate(false)
public class WardGameTests {
    private static final BlockPos WARD = new BlockPos(1, 1, 1);
    private static final BlockPos TARGET = new BlockPos(5, 2, 5);

    private static void breakAs(GameTestHelper helper, BlockPos pos) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(GameType.SURVIVAL);
        Vec3 beside = helper.absoluteVec(new Vec3(3.5, 1, 3.5));
        player.setPos(beside.x, beside.y, beside.z);
        player.gameMode.destroyBlock(helper.absolutePos(pos));
        player.discard();
    }

    private static void buildScene(GameTestHelper helper) {
        helper.setBlock(TARGET.below(), Blocks.STONE);
        helper.setBlock(TARGET, Blocks.DIRT);
        helper.setBlock(TARGET.above(), Blocks.TORCH);
        helper.setBlock(WARD, LinoMod.WARD_BEACON.get());
    }

    @GameTest(template = "empty", batch = "ward_area")
    public static void areaIsFiftyWide(GameTestHelper helper) {
        BlockPos ward = BlockPos.ZERO;
        helper.assertTrue(WardData.covers(ward, new BlockPos(-25, -25, -25)), "low corner should be covered");
        helper.assertTrue(WardData.covers(ward, new BlockPos(24, 24, 24)), "high corner should be covered");
        helper.assertFalse(WardData.covers(ward, new BlockPos(-26, 0, 0)), "-26 should be outside");
        helper.assertFalse(WardData.covers(ward, new BlockPos(0, 25, 0)), "+25 should be outside");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "ward_rebuild", timeoutTicks = 600)
    public static void brokenBlocksRebuild(GameTestHelper helper) {
        buildScene(helper);
        breakAs(helper, TARGET);
        helper.assertBlockPresent(Blocks.AIR, TARGET);
        helper.runAfterDelay(100, () -> {
            helper.assertBlockPresent(Blocks.AIR, TARGET);
            helper.assertBlockPresent(Blocks.AIR, TARGET.above());
            helper.assertEntityNotPresent(EntityType.ITEM);
        });
        helper.runAfterDelay(400, () -> {
            helper.assertBlockPresent(Blocks.DIRT, TARGET);
            helper.assertBlockPresent(Blocks.TORCH, TARGET.above());
            helper.setBlock(WARD, Blocks.AIR);
            helper.succeed();
        });
    }

    @GameTest(template = "empty", batch = "ward_explosion", timeoutTicks = 1200)
    public static void explosionsRebuild(GameTestHelper helper) {
        buildScene(helper);
        Vec3 at = helper.absoluteVec(new Vec3(5.5, 2.5, 4.5));
        helper.getLevel().explode(null, at.x, at.y, at.z, 3.0F, Level.ExplosionInteraction.TNT);
        helper.assertBlockPresent(Blocks.AIR, TARGET);
        helper.assertBlockPresent(LinoMod.WARD_BEACON.get(), WARD);
        helper.runAfterDelay(20, () -> helper.assertEntityNotPresent(EntityType.ITEM));
        helper.runAfterDelay(1000, () -> {
            helper.assertBlockPresent(Blocks.DIRT, TARGET);
            helper.assertBlockPresent(Blocks.TORCH, TARGET.above());
            helper.setBlock(WARD, Blocks.AIR);
            helper.succeed();
        });
    }

    @GameTest(template = "empty", batch = "ward_broken", timeoutTicks = 600)
    public static void breakingWardStopsEffect(GameTestHelper helper) {
        buildScene(helper);
        breakAs(helper, TARGET); // still waiting to rebuild when the ward goes
        breakAs(helper, WARD);
        helper.assertBlockPresent(Blocks.AIR, WARD);
        breakAs(helper, TARGET.below());
        helper.runAfterDelay(10, () -> helper.assertItemEntityPresent(LinoMod.WARD_BEACON.get().asItem(), WARD, 3));
        helper.runAfterDelay(400, () -> {
            helper.assertBlockPresent(Blocks.AIR, TARGET);
            helper.assertBlockPresent(Blocks.AIR, TARGET.below());
            helper.succeed();
        });
    }
}
