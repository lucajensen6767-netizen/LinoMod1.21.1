package com.linomod.rune;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/** Every placed rune stone in every dimension. Saved with the overworld. */
public class RuneStoneData extends SavedData {
    private static final String NAME = "linomod_rune_stones";

    public static class Stone {
        public final UUID owner;
        public final String ownerName;
        public String name;
        public boolean isPrivate;
        /** Players the owner shared a private stone with. */
        public final Map<UUID, String> shared = new LinkedHashMap<>();

        public Stone(UUID owner, String ownerName, String name) {
            this.owner = owner;
            this.ownerName = ownerName;
            this.name = name;
        }

        public boolean canUse(UUID player) {
            return !isPrivate || owner.equals(player) || shared.containsKey(player);
        }
    }

    public final Map<GlobalPos, Stone> stones = new LinkedHashMap<>();

    public static RuneStoneData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(new SavedData.Factory<>(RuneStoneData::new, RuneStoneData::load), NAME);
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        stones.forEach((pos, stone) -> {
            CompoundTag entry = new CompoundTag();
            entry.put("pos", GlobalPos.CODEC.encodeStart(NbtOps.INSTANCE, pos).getOrThrow());
            entry.putUUID("owner", stone.owner);
            entry.putString("ownerName", stone.ownerName);
            entry.putString("name", stone.name);
            entry.putBoolean("private", stone.isPrivate);
            ListTag shared = new ListTag();
            stone.shared.forEach((id, name) -> {
                CompoundTag friend = new CompoundTag();
                friend.putUUID("id", id);
                friend.putString("name", name);
                shared.add(friend);
            });
            entry.put("shared", shared);
            list.add(entry);
        });
        tag.put("stones", list);
        return tag;
    }

    public static RuneStoneData load(CompoundTag tag, HolderLookup.Provider registries) {
        RuneStoneData data = new RuneStoneData();
        for (Tag element : tag.getList("stones", Tag.TAG_COMPOUND)) {
            CompoundTag entry = (CompoundTag) element;
            Stone stone = new Stone(entry.getUUID("owner"), entry.getString("ownerName"), entry.getString("name"));
            stone.isPrivate = entry.getBoolean("private");
            for (Tag friendTag : entry.getList("shared", Tag.TAG_COMPOUND)) {
                CompoundTag friend = (CompoundTag) friendTag;
                stone.shared.put(friend.getUUID("id"), friend.getString("name"));
            }
            GlobalPos.CODEC.parse(NbtOps.INSTANCE, entry.get("pos")).result().ifPresent(pos -> data.stones.put(pos, stone));
        }
        return data;
    }
}
