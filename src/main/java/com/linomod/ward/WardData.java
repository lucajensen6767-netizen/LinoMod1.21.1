package com.linomod.ward;

import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

import org.jetbrains.annotations.Nullable;

import com.linomod.Config;
import com.linomod.rune.RuneStoneBlock;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Clearable;
import net.minecraft.world.Container;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.BeehiveBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Fallable;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.TntBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.shapes.CollisionContext;

/** Every ward in a dimension, plus the broken blocks each one still has to rebuild. Saved with the world. */
public class WardData extends SavedData {
    /** Edge length of the protected cube. */
    public static final int SIZE = 50;
    private static final int HALF = SIZE / 2;
    private static final String NAME = "linomod_wards";

    private record Broken(BlockState state, @Nullable CompoundTag blockEntity, long brokenAt) {}

    /** Ward position -> broken blocks, oldest first. */
    private final Map<BlockPos, LinkedHashMap<BlockPos, Broken>> wards = new HashMap<>();

    public static WardData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(WardData::new, WardData::load), NAME);
    }

    public void addWard(BlockPos pos) {
        wards.putIfAbsent(pos.immutable(), new LinkedHashMap<>());
        setDirty();
    }

    public void removeWard(BlockPos pos) {
        if (wards.remove(pos) != null) setDirty();
    }

    public int pendingCount(BlockPos ward) {
        Map<BlockPos, Broken> pending = wards.get(ward);
        return pending == null ? 0 : pending.size();
    }

    /** The cube is exactly SIZE wide: 25 blocks to the negative side, the ward itself, 24 to the positive side. */
    public static boolean covers(BlockPos ward, BlockPos pos) {
        return inRange(pos.getX() - ward.getX()) && inRange(pos.getY() - ward.getY()) && inRange(pos.getZ() - ward.getZ());
    }

    private static boolean inRange(int offset) {
        return offset >= -HALF && offset < HALF;
    }

    @Nullable
    private LinkedHashMap<BlockPos, Broken> pendingFor(BlockPos pos) {
        for (var ward : wards.entrySet()) {
            if (covers(ward.getKey(), pos)) return ward.getValue();
        }
        return null;
    }

    /** Wards must stay breakable, and a rebuilt rune stone would have no owner. The others would lose their contents. */
    private static boolean isExempt(BlockState state) {
        Block block = state.getBlock();
        return state.isAir() || block instanceof WardBeaconBlock || block instanceof RuneStoneBlock || block instanceof ShulkerBoxBlock
                || block instanceof BeehiveBlock || block instanceof TntBlock;
    }

    /**
     * Remembers a block that is being broken.
     *
     * @return true if the ward will rebuild it, so it must not drop itself
     */
    public boolean record(ServerLevel level, BlockPos pos, BlockState state, @Nullable BlockEntity blockEntity) {
        if (isExempt(state)) return false;
        LinkedHashMap<BlockPos, Broken> pending = pendingFor(pos);
        if (pending == null) return false;

        Broken existing = pending.get(pos);
        // Something else was put in the hole: it is not part of the protected build, so it drops normally.
        if (existing != null) return existing.state.is(state.getBlock());

        put(level, pending, pos, state, blockEntity);
        BlockPos otherPos = otherHalf(pos, state);
        if (otherPos != null) {
            BlockState other = level.getBlockState(otherPos);
            if (other.is(state.getBlock()) && !pending.containsKey(otherPos)) {
                put(level, pending, otherPos, other, level.getBlockEntity(otherPos));
            }
        }
        setDirty();
        return true;
    }

    private static void put(ServerLevel level, Map<BlockPos, Broken> pending, BlockPos pos, BlockState state, @Nullable BlockEntity blockEntity) {
        // Containers spill their items when broken, so they come back empty instead of duplicating them.
        boolean keepData = blockEntity != null && !(blockEntity instanceof Container) && !(blockEntity instanceof Clearable);
        CompoundTag tag = keepData ? blockEntity.saveWithFullMetadata(level.registryAccess()) : null;
        pending.put(pos.immutable(), new Broken(state, tag, level.getGameTime()));
    }

    /** The other half of a door, tall plant or bed. */
    @Nullable
    private static BlockPos otherHalf(BlockPos pos, BlockState state) {
        if (state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) {
            return state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER ? pos.above() : pos.below();
        }
        if (state.getBlock() instanceof BedBlock) {
            var facing = state.getValue(BedBlock.FACING);
            return pos.relative(state.getValue(BedBlock.PART) == BedPart.FOOT ? facing : facing.getOpposite());
        }
        return null;
    }

    public void tick(ServerLevel level) {
        if (wards.isEmpty() || level.getGameTime() % Config.WARD_TICKS_PER_BLOCK.getAsInt() != 0) return;
        for (var pending : wards.values()) {
            if (!pending.isEmpty()) rebuildOne(level, pending);
        }
    }

    private void rebuildOne(ServerLevel level, LinkedHashMap<BlockPos, Broken> pending) {
        long readyBefore = level.getGameTime() - Config.WARD_DELAY_SECONDS.getAsInt() * 20L;
        BlockPos chosen = null;
        for (Iterator<Map.Entry<BlockPos, Broken>> it = pending.entrySet().iterator(); it.hasNext();) {
            var entry = it.next();
            if (entry.getValue().brokenAt > readyBefore) break; // oldest first, so the rest are newer
            BlockPos pos = entry.getKey();
            if (!level.isLoaded(pos)) continue;
            if (level.getBlockState(pos).equals(entry.getValue().state)) {
                it.remove(); // already back
                setDirty();
                continue;
            }
            if (canRebuild(level, pending, pos, entry.getValue().state)) {
                chosen = pos;
                break;
            }
        }
        if (chosen == null) return;

        Broken broken = pending.remove(chosen);
        place(level, chosen, broken);
        BlockPos otherPos = otherHalf(chosen, broken.state);
        if (otherPos != null) {
            Broken other = pending.get(otherPos);
            if (other != null && level.isLoaded(otherPos) && level.getBlockState(otherPos).canBeReplaced()) {
                pending.remove(otherPos);
                place(level, otherPos, other);
            }
        }
        level.levelEvent(2001, chosen, Block.getId(broken.state)); // block particles and sound
        setDirty();
    }

    private static boolean canRebuild(ServerLevel level, Map<BlockPos, Broken> pending, BlockPos pos, BlockState state) {
        return level.getBlockState(pos).canBeReplaced()
                && state.canSurvive(level, pos)
                && !(state.getBlock() instanceof Fallable && pending.containsKey(pos.below()))
                && level.isUnobstructed(state, pos, CollisionContext.empty()); // never inside a player or mob
    }

    private static void place(ServerLevel level, BlockPos pos, Broken broken) {
        // KNOWN_SHAPE: put back exactly what was there, without neighbours reshaping or popping off.
        level.setBlock(pos, broken.state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        if (broken.blockEntity == null) return;
        BlockEntity blockEntity = level.getBlockEntity(pos);
        if (blockEntity != null) {
            blockEntity.loadWithComponents(broken.blockEntity, level.registryAccess());
            blockEntity.setChanged();
            level.sendBlockUpdated(pos, broken.state, broken.state, Block.UPDATE_CLIENTS);
        }
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag wardList = new ListTag();
        wards.forEach((wardPos, pending) -> {
            ListTag blocks = new ListTag();
            pending.forEach((pos, broken) -> {
                CompoundTag block = new CompoundTag();
                block.putLong("pos", pos.asLong());
                block.put("state", NbtUtils.writeBlockState(broken.state));
                block.putLong("time", broken.brokenAt);
                if (broken.blockEntity != null) block.put("data", broken.blockEntity);
                blocks.add(block);
            });
            CompoundTag ward = new CompoundTag();
            ward.putLong("pos", wardPos.asLong());
            ward.put("blocks", blocks);
            wardList.add(ward);
        });
        tag.put("wards", wardList);
        return tag;
    }

    public static WardData load(CompoundTag tag, HolderLookup.Provider registries) {
        WardData data = new WardData();
        var blockLookup = registries.lookupOrThrow(Registries.BLOCK);
        for (Tag wardTag : tag.getList("wards", Tag.TAG_COMPOUND)) {
            CompoundTag ward = (CompoundTag) wardTag;
            LinkedHashMap<BlockPos, Broken> pending = new LinkedHashMap<>();
            for (Tag blockTag : ward.getList("blocks", Tag.TAG_COMPOUND)) {
                CompoundTag block = (CompoundTag) blockTag;
                BlockState state = NbtUtils.readBlockState(blockLookup, block.getCompound("state"));
                if (state.isAir()) continue; // from a mod that has since been removed
                pending.put(BlockPos.of(block.getLong("pos")),
                        new Broken(state, block.contains("data") ? block.getCompound("data") : null, block.getLong("time")));
            }
            data.wards.put(BlockPos.of(ward.getLong("pos")), pending);
        }
        return data;
    }
}
