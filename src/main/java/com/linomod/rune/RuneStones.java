package com.linomod.rune;

import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.Nullable;

import com.linomod.Config;
import com.linomod.LinoMod;

import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

/** Server-side rules. The client only sends requests, and every one is checked here. */
public class RuneStones {
    private static final int MAX_NAME = 32;

    public static void register(ServerLevel level, BlockPos pos, ServerPlayer owner, String name) {
        RuneStoneData data = RuneStoneData.get(level.getServer());
        data.stones.put(GlobalPos.of(level.dimension(), pos.immutable()),
                new RuneStoneData.Stone(owner.getUUID(), owner.getGameProfile().getName(), cleanName(name)));
        data.setDirty();
    }

    public static void unregister(ServerLevel level, BlockPos pos) {
        RuneStoneData data = RuneStoneData.get(level.getServer());
        if (data.stones.remove(GlobalPos.of(level.dimension(), pos)) != null) data.setDirty();
    }

    private static String cleanName(String name) {
        String trimmed = name.strip();
        if (trimmed.length() > MAX_NAME) trimmed = trimmed.substring(0, MAX_NAME);
        return trimmed.isEmpty() ? "Rune Stone" : trimmed;
    }

    public static int cost(GlobalPos from, GlobalPos to) {
        if (!from.dimension().equals(to.dimension())) return Config.RUNE_OTHER_DIMENSION_LEVELS.getAsInt();
        double distance = Math.sqrt(from.pos().distSqr(to.pos()));
        return Mth.clamp(Mth.ceil(distance / Config.RUNE_BLOCKS_PER_LEVEL.getAsInt()), 1, Config.RUNE_MAX_LEVELS.getAsInt());
    }

    public static void openMenu(ServerPlayer player, BlockPos pos) {
        GlobalPos here = GlobalPos.of(player.level().dimension(), pos.immutable());
        RuneStoneData data = RuneStoneData.get(player.server);
        // Placed by a command or dispenser: the first person to touch it becomes the owner.
        if (!data.stones.containsKey(here)) register(player.serverLevel(), pos, player, "Rune Stone");

        RuneStoneData.Stone stone = data.stones.get(here);
        if (!stone.canUse(player.getUUID())) {
            fail(player, "private");
            return;
        }
        boolean isOwner = stone.owner.equals(player.getUUID());
        PacketDistributor.sendToPlayer(player, new RuneNetwork.MenuPayload(here.pos(), stone.name, stone.ownerName, stone.isPrivate, isOwner,
                isOwner ? List.copyOf(stone.shared.values()) : List.of(), destinations(player, here)));
    }

    /** Only the stones this player may use; private ones are never sent to anyone else. */
    public static List<RuneNetwork.Destination> destinations(ServerPlayer player, GlobalPos here) {
        List<RuneNetwork.Destination> result = new ArrayList<>();
        RuneStoneData.get(player.server).stones.forEach((pos, stone) -> {
            if (!pos.equals(here) && stone.canUse(player.getUUID())) {
                result.add(new RuneNetwork.Destination(pos, stone.name, stone.ownerName, stone.isPrivate, cost(here, pos)));
            }
        });
        return result;
    }

    public static void handle(ServerPlayer player, RuneNetwork.ActionPayload request) {
        GlobalPos here = GlobalPos.of(player.level().dimension(), request.stone());
        RuneStoneData data = RuneStoneData.get(player.server);
        RuneStoneData.Stone stone = data.stones.get(here);
        if (stone == null || !stone.canUse(player.getUUID()) || !player.canInteractWithBlock(here.pos(), 4.0)) return;

        if (request.action() == RuneNetwork.Action.TELEPORT) {
            request.target().ifPresent(target -> teleport(player, here, target));
            return;
        }
        if (!stone.owner.equals(player.getUUID())) return;

        switch (request.action()) {
            case RENAME -> stone.name = cleanName(request.text());
            case SET_PRIVATE -> stone.isPrivate = true;
            case SET_PUBLIC -> stone.isPrivate = false;
            case SHARE -> {
                ServerPlayer friend = player.server.getPlayerList().getPlayerByName(request.text().strip());
                if (friend == null) {
                    fail(player, "not_online");
                } else if (friend != player) {
                    stone.shared.put(friend.getUUID(), friend.getGameProfile().getName());
                }
            }
            case UNSHARE -> stone.shared.values().removeIf(request.text()::equals);
            default -> {}
        }
        data.setDirty();
        openMenu(player, here.pos());
    }

    /** @return true if the player was moved. Levels are only taken on success. */
    public static boolean teleport(ServerPlayer player, GlobalPos from, GlobalPos to) {
        RuneStoneData data = RuneStoneData.get(player.server);
        RuneStoneData.Stone target = data.stones.get(to);
        ServerLevel level = player.server.getLevel(to.dimension());
        if (from.equals(to) || target == null || level == null || !target.canUse(player.getUUID())) return fail(player, "gone");

        boolean free = player.hasInfiniteMaterials();
        int cost = cost(from, to);
        if (!free && player.experienceLevel < cost) return fail(player, "no_xp", cost);

        if (!level.getBlockState(to.pos()).is(LinoMod.RUNE_STONE.get())) {
            data.stones.remove(to);
            data.setDirty();
            return fail(player, "gone");
        }
        Vec3 spot = safeSpot(level, to.pos(), player);
        if (spot == null) return fail(player, "blocked");

        if (!free) player.giveExperienceLevels(-cost);
        player.level().playSound(null, player.blockPosition(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 1.0F, 0.8F);
        player.stopRiding();
        player.teleportTo(level, spot.x, spot.y, spot.z, player.getYRot(), player.getXRot());
        player.resetFallDistance();
        level.playSound(null, to.pos(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 1.0F, 1.2F);
        return true;
    }

    /** Beside the stone if possible, otherwise on top of it. */
    @Nullable
    private static Vec3 safeSpot(ServerLevel level, BlockPos stone, ServerPlayer player) {
        for (int dy : new int[] {0, -1, 1}) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if ((dx != 0 || dz != 0) && isSafe(level, stone.offset(dx, dy, dz), player)) {
                        return Vec3.atBottomCenterOf(stone.offset(dx, dy, dz));
                    }
                }
            }
        }
        return isSafe(level, stone.above(), player) ? Vec3.atBottomCenterOf(stone.above()) : null;
    }

    private static boolean isSafe(ServerLevel level, BlockPos feet, ServerPlayer player) {
        BlockPos ground = feet.below();
        return !level.getBlockState(ground).getCollisionShape(level, ground).isEmpty()
                && level.getFluidState(feet).isEmpty()
                && level.getFluidState(feet.above()).isEmpty()
                && !level.getBlockState(feet).is(BlockTags.FIRE)
                && level.noCollision(player.getDimensions(Pose.STANDING).makeBoundingBox(Vec3.atBottomCenterOf(feet)));
    }

    private static boolean fail(ServerPlayer player, String reason, Object... args) {
        player.displayClientMessage(Component.translatable("message.linomod.rune." + reason, args), true);
        return false;
    }
}
