package com.linomod.rune;

import java.util.List;
import java.util.Optional;

import com.linomod.LinoMod;

import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

@EventBusSubscriber(modid = LinoMod.MODID)
public class RuneNetwork {
    public enum Action { TELEPORT, RENAME, SET_PRIVATE, SET_PUBLIC, SHARE, UNSHARE }

    public record Destination(GlobalPos pos, String name, String owner, boolean isPrivate, int cost) {
        static final StreamCodec<RegistryFriendlyByteBuf, Destination> CODEC = StreamCodec.composite(
                GlobalPos.STREAM_CODEC, Destination::pos,
                ByteBufCodecs.STRING_UTF8, Destination::name,
                ByteBufCodecs.STRING_UTF8, Destination::owner,
                ByteBufCodecs.BOOL, Destination::isPrivate,
                ByteBufCodecs.VAR_INT, Destination::cost,
                Destination::new);
    }

    /** Server to client: open or refresh the menu. */
    public record MenuPayload(BlockPos stone, String name, String owner, boolean isPrivate, boolean isOwner,
            List<String> shared, List<Destination> destinations) implements CustomPacketPayload {
        public static final Type<MenuPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(LinoMod.MODID, "rune_menu"));
        private static final StreamCodec<RegistryFriendlyByteBuf, List<String>> NAMES =
                ByteBufCodecs.STRING_UTF8.<RegistryFriendlyByteBuf>cast().apply(ByteBufCodecs.list());
        private static final StreamCodec<RegistryFriendlyByteBuf, List<Destination>> DESTINATIONS = Destination.CODEC.apply(ByteBufCodecs.list());
        static final StreamCodec<RegistryFriendlyByteBuf, MenuPayload> CODEC = StreamCodec.of((buf, menu) -> {
            buf.writeBlockPos(menu.stone);
            buf.writeUtf(menu.name);
            buf.writeUtf(menu.owner);
            buf.writeBoolean(menu.isPrivate);
            buf.writeBoolean(menu.isOwner);
            NAMES.encode(buf, menu.shared);
            DESTINATIONS.encode(buf, menu.destinations);
        }, buf -> new MenuPayload(buf.readBlockPos(), buf.readUtf(), buf.readUtf(), buf.readBoolean(), buf.readBoolean(),
                NAMES.decode(buf), DESTINATIONS.decode(buf)));

        @Override
        public Type<MenuPayload> type() {
            return TYPE;
        }
    }

    /** Client to server: something was clicked in the menu. */
    public record ActionPayload(BlockPos stone, Action action, String text, Optional<GlobalPos> target) implements CustomPacketPayload {
        public static final Type<ActionPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(LinoMod.MODID, "rune_action"));
        static final StreamCodec<RegistryFriendlyByteBuf, ActionPayload> CODEC = StreamCodec.of((buf, request) -> {
            buf.writeBlockPos(request.stone);
            buf.writeEnum(request.action);
            buf.writeUtf(request.text, 64);
            buf.writeOptional(request.target, GlobalPos.STREAM_CODEC);
        }, buf -> new ActionPayload(buf.readBlockPos(), buf.readEnum(Action.class), buf.readUtf(64), buf.readOptional(GlobalPos.STREAM_CODEC)));

        @Override
        public Type<ActionPayload> type() {
            return TYPE;
        }
    }

    @SubscribeEvent
    static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(MenuPayload.TYPE, MenuPayload.CODEC, (menu, context) -> RuneStoneScreen.show(menu));
        registrar.playToServer(ActionPayload.TYPE, ActionPayload.CODEC,
                (request, context) -> RuneStones.handle((ServerPlayer) context.player(), request));
    }
}
