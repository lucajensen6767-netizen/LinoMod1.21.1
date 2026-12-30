package com.linomod.rune;

import java.util.List;
import java.util.Optional;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Client only. One page lists destinations, the other holds the owner's settings. */
public class RuneStoneScreen extends Screen {
    private static final int WIDTH = 240;
    private static final int ROW = 22;

    private RuneNetwork.MenuPayload menu;
    private boolean settings;
    private int page;

    private RuneStoneScreen(RuneNetwork.MenuPayload menu) {
        super(Component.translatable("block.linomod.rune_stone"));
        this.menu = menu;
    }

    public static void show(RuneNetwork.MenuPayload menu) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen instanceof RuneStoneScreen open && open.menu.stone().equals(menu.stone())) {
            open.menu = menu;
            open.rebuildWidgets();
        } else {
            minecraft.setScreen(new RuneStoneScreen(menu));
        }
    }

    private static MutableComponent text(String key, Object... args) {
        return Component.translatable("gui.linomod.rune." + key, args);
    }

    private void send(RuneNetwork.Action action, String value, Optional<GlobalPos> target) {
        PacketDistributor.sendToServer(new RuneNetwork.ActionPayload(menu.stone(), action, value, target));
    }

    private Button button(Component label, int x, int y, int width, Runnable onPress) {
        return addRenderableWidget(Button.builder(label, b -> onPress.run()).bounds(x, y, width, 20).build());
    }

    @Override
    protected void init() {
        int left = (width - WIDTH) / 2;
        int bottom = height - 28;
        if (settings) initSettings(left, bottom);
        else initDestinations(left, bottom);

        if (menu.isOwner()) {
            button(text(settings ? "back" : "settings"), left, bottom, WIDTH / 2 - 2, () -> {
                settings = !settings;
                page = 0;
                rebuildWidgets();
            });
        }
        button(text("close"), left + WIDTH / 2 + 2, bottom, WIDTH / 2 - 2, this::onClose);
    }

    private void initDestinations(int left, int bottom) {
        List<RuneNetwork.Destination> all = menu.destinations();
        int y = 44;
        int perPage = rowsBetween(y, bottom);
        for (RuneNetwork.Destination stone : pageOf(all, perPage)) {
            MutableComponent label = Component.literal(stone.name()).append(" - ").append(text("cost", stone.cost()));
            if (stone.isPrivate()) label.withStyle(ChatFormatting.LIGHT_PURPLE);
            Button go = button(label, left, y, WIDTH, () -> {
                send(RuneNetwork.Action.TELEPORT, "", Optional.of(stone.pos()));
                onClose();
            });
            go.setTooltip(Tooltip.create(text(stone.isPrivate() ? "tooltip_private" : "tooltip_public", stone.owner(),
                    stone.pos().dimension().location().getPath(), stone.pos().pos().toShortString())));
            y += ROW;
        }
        pageButtons(left, bottom, all.size(), perPage);
    }

    private void initSettings(int left, int bottom) {
        EditBox name = addRenderableWidget(new EditBox(font, left, 44, 176, 20, text("name")));
        name.setMaxLength(32);
        name.setValue(menu.name());
        button(text("rename"), left + 180, 44, 60, () -> send(RuneNetwork.Action.RENAME, name.getValue(), Optional.empty()));

        button(text(menu.isPrivate() ? "is_private" : "is_public"), left, 66, WIDTH, () -> send(
                menu.isPrivate() ? RuneNetwork.Action.SET_PUBLIC : RuneNetwork.Action.SET_PRIVATE, "", Optional.empty()));
        if (!menu.isPrivate()) return;

        EditBox friend = addRenderableWidget(new EditBox(font, left, 88, 176, 20, text("friend")));
        friend.setMaxLength(16);
        friend.setHint(text("friend").withStyle(ChatFormatting.DARK_GRAY));
        button(text("share"), left + 180, 88, 60, () -> send(RuneNetwork.Action.SHARE, friend.getValue(), Optional.empty()));

        int y = 110;
        int perPage = rowsBetween(y, bottom);
        for (String shared : pageOf(menu.shared(), perPage)) {
            button(text("unshare", shared), left, y, WIDTH, () -> send(RuneNetwork.Action.UNSHARE, shared, Optional.empty()));
            y += ROW;
        }
        pageButtons(left, bottom, menu.shared().size(), perPage);
    }

    /** Leaves room for the page buttons above the bottom row. */
    private static int rowsBetween(int top, int bottom) {
        return Math.max(1, (bottom - ROW - top) / ROW);
    }

    private <T> List<T> pageOf(List<T> all, int perPage) {
        page = Math.min(page, Math.max(0, (all.size() - 1) / perPage));
        return all.subList(page * perPage, Math.min(all.size(), (page + 1) * perPage));
    }

    private void pageButtons(int left, int bottom, int count, int perPage) {
        if (count <= perPage) return;
        button(Component.literal("<"), left, bottom - ROW, WIDTH / 2 - 2, () -> turn(-1)).active = page > 0;
        button(Component.literal(">"), left + WIDTH / 2 + 2, bottom - ROW, WIDTH / 2 - 2, () -> turn(1)).active = (page + 1) * perPage < count;
    }

    private void turn(int by) {
        page += by;
        rebuildWidgets();
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(font, menu.name(), width / 2, 14, 0x7FE8E0);
        graphics.drawCenteredString(font, text("owner", menu.owner()), width / 2, 27, 0xA0A0A0);
        if (!settings && menu.destinations().isEmpty()) {
            graphics.drawCenteredString(font, text("empty"), width / 2, 60, 0xFFFFFF);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
