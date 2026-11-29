package com.doubao.autominer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 回箱保留的独立小页：主界面只留一个“回箱保留”按钮，不再把主页面挤满。
 * 每页 7 项，仍然可以改数量、删除、添加、预设残骸留 1。
 */
public class KeepScreen extends Screen {
    private static final int ROWS = 7;
    private final Screen parent;
    private int page = 0;

    public KeepScreen(Screen parent) {
        super(Component.literal("回箱保留"));
        this.parent = parent;
    }

    private MinerConfig config() {
        return AutoMiner.config();
    }

    @Override
    protected void init() {
        int cx = this.width / 2;
        List<Map.Entry<String, Integer>> entries = new ArrayList<>(config().keepAmounts.entrySet());
        int pages = Math.max(1, (entries.size() + ROWS - 1) / ROWS);
        page = Math.max(0, Math.min(page, pages - 1));

        this.addRenderableWidget(new StringWidget(cx - 210, 24, 300, 14,
                Component.literal("§7回箱保留  §8每个物品最少留几个在身上"), this.font));

        Button prev = Button.builder(Component.literal("◀"), b -> {
            page = Math.max(0, page - 1);
            rebuild();
        }).bounds(cx + 120, 20, 28, 18).build();
        prev.active = page > 0;
        this.addRenderableWidget(prev);

        Button next = Button.builder(Component.literal("▶"), b -> {
            page = Math.min(pages - 1, page + 1);
            rebuild();
        }).bounds(cx + 182, 20, 28, 18).build();
        next.active = page < pages - 1;
        this.addRenderableWidget(next);

        this.addRenderableWidget(new StringWidget(cx + 150, 24, 32, 10,
                Component.literal("§8" + (page + 1) + "/" + pages), this.font));

        int start = page * ROWS;
        int shown = Math.min(ROWS, entries.size() - start);
        for (int i = 0; i < shown; i++) {
            Map.Entry<String, Integer> e = entries.get(start + i);
            String key = e.getKey();
            int y = 44 + i * 22;
            String shortName = key.startsWith("minecraft:") ? key.substring(10) : key;
            this.addRenderableWidget(new StringWidget(cx - 210, y + 5, 190, 10,
                    Component.literal("§f" + shortName), this.font));

            EditBox count = new EditBox(this.font, cx + 20, y, 40, 16, Component.literal("1"));
            count.setMaxLength(2);
            count.setValue(String.valueOf(Math.max(1, e.getValue() == null ? 1 : e.getValue())));
            count.setResponder(text -> {
                config().keepAmounts.put(key, Math.max(1, Math.min(64, parseInt(text, 1))));
                config().keepAmountsConfigured = true;
            });
            this.addRenderableWidget(count);

            this.addRenderableWidget(Button.builder(Component.literal("§8✖"), b -> {
                config().keepAmounts.remove(key);
                config().keepAmountsConfigured = true;
                config().save();
                rebuild();
            }).bounds(cx + 65, y, 30, 16).build());
        }

        if (entries.isEmpty()) {
            this.addRenderableWidget(new StringWidget(cx - 210, 48, 420, 12,
                    Component.literal("§7还没有保留项。下面输入物品 id 添加，或点“残骸留 1 个”。"), this.font));
        }

        int addY = 44 + ROWS * 22;
        EditBox newId = new EditBox(this.font, cx - 210, addY, 160, 16, Component.literal("ancient_debris"));
        newId.setMaxLength(64);
        newId.setValue("ancient_debris");
        this.addRenderableWidget(newId);

        EditBox newCount = new EditBox(this.font, cx - 40, addY, 40, 16, Component.literal("1"));
        newCount.setMaxLength(2);
        newCount.setValue("1");
        this.addRenderableWidget(newCount);

        this.addRenderableWidget(Button.builder(Component.literal("添加"), b -> {
            String raw = newId.getValue().trim().toLowerCase();
            if (raw.isEmpty()) return;
            String id = raw.contains(":") ? raw : "minecraft:" + raw;
            config().keepAmounts.put(id, Math.max(1, Math.min(64, parseInt(newCount.getValue(), 1))));
            config().keepAmountsConfigured = true;
            config().save();
            rebuild();
        }).bounds(cx + 8, addY, 50, 16).build());

        this.addRenderableWidget(Button.builder(Component.literal("残骸留 1 个"), b -> {
            newId.setValue("ancient_debris");
            newCount.setValue("1");
            config().keepAmounts.put("minecraft:ancient_debris", 1);
            config().keepAmountsConfigured = true;
            config().save();
            rebuild();
        }).bounds(cx + 66, addY, 90, 16).build());

        this.addRenderableWidget(Button.builder(Component.literal("返回"), b -> {
            Minecraft.getInstance().gui.setScreen(parent);
        }).bounds(cx - 50, addY + 22, 100, 18).build());
    }

    private void rebuild() {
        Minecraft mc = this.minecraft;
        mc.execute(() -> {
            if (this.minecraft.gui.screen() == this) {
                this.rebuildWidgets();
            }
        });
    }

    private static int parseInt(String text, int fallback) {
        try {
            return Integer.parseInt(text.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    @Override
    public void onClose() {
        config().save();
        Minecraft.getInstance().gui.setScreen(parent);
    }
}
