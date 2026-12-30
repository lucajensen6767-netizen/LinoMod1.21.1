package com.linomod.rune;

import java.util.Optional;

import com.linomod.LinoMod;

import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(LinoMod.MODID)
@PrefixGameTestTemplate(false)
public class RuneGameTests {
    private static final BlockPos FROM = new BlockPos(1, 2, 1);
    private static final BlockPos TO = new BlockPos(7, 2, 7);

    private static ServerPlayer playerAtStart(GameTestHelper helper, int levels) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(GameType.SURVIVAL);
        player.setExperienceLevels(levels);
        Vec3 start = helper.absoluteVec(new Vec3(2.5, 2, 1.5));
        player.setPos(start.x, start.y, start.z);
        return player;
    }

    private static GlobalPos place(GameTestHelper helper, BlockPos pos, ServerPlayer owner) {
        helper.setBlock(pos, LinoMod.RUNE_STONE.get());
        RuneStones.register(helper.getLevel(), helper.absolutePos(pos), owner, "Test");
        return GlobalPos.of(helper.getLevel().dimension(), helper.absolutePos(pos));
    }

    private static void floor(GameTestHelper helper) {
        for (int x = 0; x < 9; x++) for (int z = 0; z < 9; z++) helper.setBlock(x, 1, z, Blocks.STONE);
    }

    private static void act(ServerPlayer player, GlobalPos stone, RuneNetwork.Action action, String text, GlobalPos target) {
        RuneStones.handle(player, new RuneNetwork.ActionPayload(stone.pos(), action, text, Optional.ofNullable(target)));
    }

    private static void finish(GameTestHelper helper, ServerPlayer... players) {
        helper.setBlock(FROM, Blocks.AIR);
        helper.setBlock(TO, Blocks.AIR);
        for (ServerPlayer player : players) player.discard();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "rune_teleport")
    public static void teleportCostsLevels(GameTestHelper helper) {
        floor(helper);
        ServerPlayer player = playerAtStart(helper, 0);
        GlobalPos from = place(helper, FROM, player);
        GlobalPos to = place(helper, TO, player);
        Vec3 before = player.position();

        act(player, from, RuneNetwork.Action.TELEPORT, "", to);
        helper.assertTrue(player.position().equals(before), "should not teleport without levels");

        player.setExperienceLevels(5);
        act(player, from, RuneNetwork.Action.TELEPORT, "", to);
        helper.assertTrue(player.position().distanceTo(Vec3.atCenterOf(to.pos())) < 2.5, "should arrive beside the other stone");
        helper.assertValueEqual(player.experienceLevel, 4, "levels left");
        finish(helper, player);
    }

    @GameTest(template = "empty", batch = "rune_private")
    public static void privateStonesNeedSharing(GameTestHelper helper) {
        floor(helper);
        ServerPlayer owner = playerAtStart(helper, 5);
        ServerPlayer other = playerAtStart(helper, 5);
        GlobalPos from = place(helper, FROM, owner);
        GlobalPos to = place(helper, TO, owner);
        RuneStoneData.Stone target = RuneStoneData.get(helper.getLevel().getServer()).stones.get(to);
        target.isPrivate = true;
        Vec3 before = other.position();

        helper.assertTrue(RuneStones.destinations(other, from).isEmpty(), "stranger should not see it");
        helper.assertValueEqual(RuneStones.destinations(owner, from).size(), 1, "stones the owner sees");
        act(other, from, RuneNetwork.Action.TELEPORT, "", to);
        helper.assertTrue(other.position().equals(before), "stranger should not reach it");
        act(other, from, RuneNetwork.Action.RENAME, "Stolen", null);
        helper.assertValueEqual(RuneStoneData.get(helper.getLevel().getServer()).stones.get(from).name, "Test", "name");

        target.shared.put(other.getUUID(), "friend");
        helper.assertValueEqual(RuneStones.destinations(other, from).size(), 1, "stones a friend sees");
        act(other, from, RuneNetwork.Action.TELEPORT, "", to);
        helper.assertFalse(other.position().equals(before), "friend should reach it");
        finish(helper, owner, other);
    }

    @GameTest(template = "empty", batch = "rune_save")
    public static void stonesSurviveSavingAndUnregisterWhenBroken(GameTestHelper helper) {
        ServerPlayer owner = playerAtStart(helper, 0);
        GlobalPos from = place(helper, FROM, owner);
        RuneStoneData data = RuneStoneData.get(helper.getLevel().getServer());
        data.stones.get(from).isPrivate = true;
        data.stones.get(from).shared.put(owner.getUUID(), "friend");

        var registries = helper.getLevel().registryAccess();
        RuneStoneData.Stone loaded = RuneStoneData.load(data.save(new CompoundTag(), registries), registries).stones.get(from);
        helper.assertTrue(loaded != null && loaded.isPrivate && loaded.owner.equals(owner.getUUID())
                && loaded.shared.containsValue("friend"), "stone should load back the same");

        helper.setBlock(FROM, Blocks.AIR);
        helper.assertFalse(data.stones.containsKey(from), "broken stone should leave the network");
        finish(helper, owner);
    }

    @GameTest(template = "empty", batch = "rune_loot")
    public static void ancientCityChestsHoldRunes(GameTestHelper helper) {
        var level = helper.getLevel();
        LootTable table = level.getServer().reloadableRegistries().getLootTable(
                ResourceKey.create(Registries.LOOT_TABLE, ResourceLocation.withDefaultNamespace("chests/ancient_city")));
        LootParams params = new LootParams.Builder(level)
                .withParameter(LootContextParams.ORIGIN, Vec3.ZERO).create(LootContextParamSets.CHEST);
        int found = 0;
        for (int i = 0; i < 1000; i++) {
            if (table.getRandomItems(params).stream().anyMatch(stack -> stack.is(LinoMod.ANCIENT_RUNE.get()))) found++;
        }
        LinoMod.LOGGER.info("Ancient runes in {} of 1000 ancient city chests", found);
        helper.assertTrue(found > 150 && found < 350, "expected about 250 of 1000 chests, got " + found);
        helper.succeed();
    }
}
