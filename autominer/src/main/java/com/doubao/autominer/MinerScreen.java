package com.doubao.autominer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/**
 * 图形界面：M 键打开。
 * 只保留 4 个清楚的页签：挖矿 / 回箱 / 箱子 / 高级。
 * 原来的功能都还在，只是把“设置”“事件”“保留数量”收进回箱和高级，不再来回翻 6 页。
 */
public class MinerScreen extends Screen {
    private static final int ORE_COLUMNS = 2;
    private static final int CHEST_PER_PAGE = 8;
    private static final int PAGES = 5;
    private static final String[] TABS = {"挖矿", "回箱", "箱子", "分类", "高级"};

    private int page = 0;
    private int chestPage = 0;
    /** 分类页当前选中的箱子，放在静态里，切页回来不丢。 */
    private static int routeChestSel = 0;

    public MinerScreen() {
        super(Component.literal("自动采矿助手"));
    }

    private MinerConfig config() {
        return AutoMiner.config();
    }

    private MinerController controller() {
        return AutoMiner.controller();
    }

    @Override
    protected void init() {
        int cx = this.width / 2;

        // 顶部固定页签：一眼能看到现在在哪一页
        int tabW = 76;
        int gap = 6;
        int totalW = PAGES * tabW + (PAGES - 1) * gap;
        int tabX = cx - totalW / 2;
        for (int i = 0; i < PAGES; i++) {
            final int target = i;
            String label = (page == i ? "§f▶ " : "§8") + TABS[i];
            this.addRenderableWidget(Button.builder(Component.literal(label), b -> {
                page = target;
                refreshLater();
            }).bounds(tabX + i * (tabW + gap), 6, tabW, 20).build());
        }

        BaritoneHook.Status st = BaritoneHook.status();
        String baritone = st == BaritoneHook.Status.OK
                ? "§7男中音：§f已就绪"
                : "§c男中音：" + st.label + "（/am diag）";
        this.addRenderableWidget(new StringWidget(cx - 220, 30, 440, 10,
                Component.literal(baritone), this.font));

        switch (page) {
            case 0 -> initOres(cx);
            case 1 -> initReturnHome(cx);
            case 2 -> initChests(cx);
            case 3 -> initRouting(cx);
            default -> initAdvanced(cx);
        }
    }

    // ------------------------------------------------------------ 0 挖矿

    private void initOres(int cx) {
        var types = OreCatalog.ALL;
        int enabled = OreCatalog.enabledCount(config());
        int free = 0;
        var player = Minecraft.getInstance().player;
        if (player != null) {
            for (int slot = 0; slot < 36; slot++) {
                if (player.getInventory().getItem(slot).isEmpty()) {
                    free++;
                }
            }
        }
        String status = "§7挖矿 §f" + enabled + "§8/" + types.size()
                + "   §7状态 §f" + controller().state().label()
                + "   §7空位 §f" + free + "§8/36";
        this.addRenderableWidget(new StringWidget(cx - 220, 42, 440, 14,
                Component.literal(status), this.font));

        int btnW = Math.min(170, (this.width / 2) - 25);
        int startX = cx - btnW - 6;
        int gapX = btnW + 12;

        for (int i = 0; i < types.size(); i++) {
            OreCatalog.OreType type = types.get(i);
            int col = i % ORE_COLUMNS;
            int row = i / ORE_COLUMNS;
            int x = startX + col * gapX;
            int y = 60 + row * 20;
            boolean on = OreCatalog.isEnabled(config(), type);
            Component label = Component.literal((on ? "§f✔ " : "§8✘ ") + (on ? "§f" : "§8") + type.label());
            this.addRenderableWidget(Button.builder(label, b -> {
                OreCatalog.setEnabled(config(), type, !OreCatalog.isEnabled(config(), type));
                AutoMiner.controller().refreshMiningTargets();
                refreshLater();
            }).bounds(x, y, btnW, 18).build());
        }

        int bulkY = 60 + ((types.size() + 1) / 2) * 20 + 2;
        int smallW = Math.min(100, (this.width - 60) / 3);
        this.addRenderableWidget(Button.builder(Component.literal("全选"), b -> {
            for (OreCatalog.OreType type : types) {
                OreCatalog.setEnabled(config(), type, true);
            }
            AutoMiner.controller().refreshMiningTargets();
            refreshLater();
        }).bounds(cx - smallW - 10 - smallW / 2, bulkY, smallW, 18).build());
        this.addRenderableWidget(Button.builder(Component.literal("全不选"), b -> {
            for (OreCatalog.OreType type : types) {
                OreCatalog.setEnabled(config(), type, false);
            }
            AutoMiner.controller().refreshMiningTargets();
            refreshLater();
        }).bounds(cx - smallW / 2, bulkY, smallW, 18).build());
        this.addRenderableWidget(Button.builder(Component.literal("恢复默认"), b -> {
            config().mineBlocks.clear();
            config().mineBlocks.addAll(MinerConfig.DEFAULT_ORES);
            config().depositItems.clear();
            config().depositItems.addAll(MinerConfig.DEFAULT_DROPS);
            config().save();
            AutoMiner.controller().refreshMiningTargets();
            refreshLater();
        }).bounds(cx + smallW / 2 + 10, bulkY, smallW, 18).build());

        int bottomY = bulkY + 24;
        this.addRenderableWidget(Button.builder(
                Component.literal(config().enabled ? "停止" : "开始"),
                b -> {
                    if (config().enabled) {
                        controller().stop(false);
                    } else {
                        controller().start();
                    }
                    refreshLater();
                }).bounds(cx - 155, bottomY, 150, 20).build());

        this.addRenderableWidget(Button.builder(
                Component.literal("进服自动：" + (config().autoStartOnJoin ? "开" : "关")),
                b -> {
                    config().autoStartOnJoin = !config().autoStartOnJoin;
                    config().save();
                    refreshLater();
                }).bounds(cx + 5, bottomY, 150, 20).build());

        this.addRenderableWidget(Button.builder(
                Component.literal("采石模式：" + (config().quarryMode ? "开" : "关")),
                b -> {
                    controller().startQuarry(!config().quarryMode);
                    refreshLater();
                }).bounds(cx - 75, bottomY + 24, 150, 20).build());
    }

    // ------------------------------------------------------------ 1 回箱

    private void initReturnHome(int cx) {
        MinerConfig config = config();
        MinerConfig.Hook threshold = config.hookOrCreate(HookEvent.THRESHOLD);
        MinerConfig.Hook post = config.hookOrCreate(HookEvent.POST_DEPOSIT);

        this.addRenderableWidget(new StringWidget(cx - 220, 42, 440, 14,
                Component.literal("§7回箱  §8攒够 · 定时 · 回家 · 存箱 · 回原位"), this.font));

        // 1. 上面是预设，下面两个输入框会直接跟着填。
        this.addRenderableWidget(new StringWidget(cx - 215, 60, 40, 10,
                Component.literal("§8预设"), this.font));

        EditBox itemBox = new EditBox(this.font, cx - 215, 94, 145, 16, Component.literal("ancient_debris"));
        itemBox.setMaxLength(64);
        itemBox.setValue(config.depositTriggerItem == null ? "" : config.depositTriggerItem);
        itemBox.setResponder(text -> {
            String raw = text.trim().toLowerCase();
            config.depositTriggerItem = raw.isEmpty() ? "" : (raw.contains(":") ? raw : "minecraft:" + raw);
        });

        EditBox countBox = new EditBox(this.font, cx - 62, 94, 44, 16, Component.literal("2"));
        countBox.setMaxLength(4);
        countBox.setValue(String.valueOf(config.depositTriggerCount));
        countBox.setResponder(text ->
                config.depositTriggerCount = Math.max(1, Math.min(3456, parseInt(text, config.depositTriggerCount))));

        Button preset = Button.builder(Component.literal("残骸 2 个"), b -> {
            config.depositTriggerItem = "minecraft:ancient_debris";
            config.depositTriggerCount = 2;
            if (!config.mineBlocks.contains("minecraft:ancient_debris")) {
                config.mineBlocks.add("minecraft:ancient_debris");
            }
            if (!config.depositItems.contains("minecraft:ancient_debris")) {
                config.depositItems.add("minecraft:ancient_debris");
            }
            itemBox.setValue("ancient_debris");
            countBox.setValue("2");
            config.save();
        }).bounds(cx - 170, 56, 90, 18).build();
        this.addRenderableWidget(preset);

        this.addRenderableWidget(Button.builder(Component.literal("清空"), b -> {
            config.depositTriggerItem = "";
            config.depositTriggerCount = 1;
            itemBox.setValue("");
            countBox.setValue("1");
            config.save();
        }).bounds(cx - 72, 56, 50, 18).build());

        this.addRenderableWidget(new StringWidget(cx - 215, 82, 150, 10,
                Component.literal("§8物品 id（留空 = 关）"), this.font));
        this.addRenderableWidget(new StringWidget(cx - 62, 82, 40, 10,
                Component.literal("§8数量"), this.font));
        this.addRenderableWidget(itemBox);
        this.addRenderableWidget(countBox);

        // 2. 定时 + 等待
        this.addRenderableWidget(new StringWidget(cx - 215, 118, 80, 10,
                Component.literal("§8定时回箱（秒）"), this.font));
        EditBox intervalBox = new EditBox(this.font, cx - 215, 130, 70, 16, Component.literal("900"));
        intervalBox.setMaxLength(6);
        intervalBox.setValue(String.valueOf(config.intervalSeconds));
        intervalBox.setResponder(text ->
                config.intervalSeconds = Math.max(0, Math.min(86400, parseInt(text, config.intervalSeconds))));
        this.addRenderableWidget(intervalBox);

        this.addRenderableWidget(new StringWidget(cx - 135, 118, 60, 10,
                Component.literal("§8回家等（秒）"), this.font));
        EditBox waitBox = new EditBox(this.font, cx - 135, 130, 45, 16, Component.literal("3"));
        waitBox.setMaxLength(2);
        waitBox.setValue(String.valueOf(waitSeconds(threshold)));
        waitBox.setResponder(text -> {
            int seconds = parseInt(text, waitSeconds(threshold));
            setHookCommand(threshold, firstCommand(threshold), seconds);
            setHookCommand(post, firstCommand(post), seconds);
        });
        this.addRenderableWidget(waitBox);

        // 3. 回家指令
        this.addRenderableWidget(new StringWidget(cx - 75, 118, 230, 10,
                Component.literal("§8回家指令（例：home）"), this.font));
        EditBox homeBox = new EditBox(this.font, cx - 75, 130, 235, 16, Component.literal("home"));
        homeBox.setMaxLength(240);
        homeBox.setValue(firstCommand(threshold));
        homeBox.setResponder(text -> setHookCommand(threshold, text, waitSeconds(threshold)));
        this.addRenderableWidget(homeBox);

        // 4. 回家箱
        this.addRenderableWidget(new StringWidget(cx - 215, 152, 250, 10,
                Component.literal("§8回家箱"), this.font));
        this.addRenderableWidget(Button.builder(Component.literal(homeChestLabel(config)), b -> {
            cycleHomeChest(1);
        }).bounds(cx - 215, 164, 255, 18).build());
        this.addRenderableWidget(Button.builder(Component.literal("准星箱子"), b -> {
            MinerConfig.ChestEntry entry = ChestPicker.addOrGetLastTarget(true);
            if (entry != null) {
                config.homeChestName = entry.name;
                config.autoFindChest = false;
                config.save();
                refreshLater();
            }
        }).bounds(cx + 45, 164, 85, 18).build());
        this.addRenderableWidget(Button.builder(Component.literal("回箱保留"), b -> {
            Minecraft mc = Minecraft.getInstance();
            mc.gui.setScreen(new KeepScreen(this));
        }).bounds(cx + 135, 164, 80, 18).build());

        // 5. 回原位
        this.addRenderableWidget(new StringWidget(cx - 215, 188, 300, 10,
                Component.literal("§8回原位指令（支持 {x} {y} {z}）"), this.font));
        EditBox backBox = new EditBox(this.font, cx - 215, 200, 300, 16, Component.literal("back"));
        backBox.setMaxLength(240);
        backBox.setValue(firstCommand(post));
        backBox.setResponder(text -> setHookCommand(post, text, waitSeconds(post)));
        this.addRenderableWidget(backBox);

        this.addRenderableWidget(new StringWidget(cx + 95, 188, 120, 10,
                Component.literal("§8当前：" + controller().depositTriggerLabel()), this.font));

        this.addRenderableWidget(Button.builder(
                Component.literal("满包存杂方块：" + (config.depositJunkWhenFull ? "开" : "关")),
                b -> {
                    config.depositJunkWhenFull = !config.depositJunkWhenFull;
                    config.save();
                    refreshLater();
                }).bounds(cx - 215, 222, 200, 18).build());
        this.addRenderableWidget(new StringWidget(cx - 10, 226, 230, 10,
                Component.literal("§8背包快满时，圆石泥土沙砾一起存"), this.font));
    }

    /** 回家箱按钮：自动找 → 箱子1 → 箱子2 → … → 自动找。 */
    private void cycleHomeChest(int delta) {
        MinerConfig config = config();
        int total = config.chests.size() + 1;
        int current = 0;
        for (int i = 0; i < config.chests.size(); i++) {
            if (config.chests.get(i).name.equals(config.homeChestName)) {
                current = i + 1;
                break;
            }
        }
        int next = Math.floorMod(current + delta, total);
        if (next == 0) {
            config.homeChestName = "";
            config.autoFindChest = true;
        } else {
            config.homeChestName = config.chests.get(next - 1).name;
            config.autoFindChest = false;
        }
        config.save();
        refreshLater();
    }

    private static String homeChestLabel(MinerConfig config) {
        if (config.homeChestName == null || config.homeChestName.isBlank()) {
            return "§f自动找附近箱子";
        }
        MinerConfig.ChestEntry entry = config.chestByName(config.homeChestName);
        if (entry == null) {
            return "§c箱子已删除：" + config.homeChestName;
        }
        return "§f" + entry.name + " §8(" + entry.x + ", " + entry.y + ", " + entry.z + ")";
    }

    private static String firstCommand(MinerConfig.Hook hook) {
        if (hook == null || hook.commands == null || hook.commands.isEmpty()) {
            return "";
        }
        return String.join("|", hook.commands);
    }

    private static int waitSeconds(MinerConfig.Hook hook) {
        if (hook == null) {
            return 1;
        }
        return Math.max(0, Math.min(30, (hook.settleTicks + 10) / 20));
    }

    private void setHookCommand(MinerConfig.Hook hook, String raw, int seconds) {
        if (hook == null) {
            return;
        }
        hook.enabled = true;
        hook.action = "command";
        hook.commands.clear();
        if (raw != null) {
            for (String part : raw.split("\\|")) {
                String cmd = part.trim();
                if (!cmd.isEmpty()) {
                    hook.commands.add(cmd);
                }
            }
        }
        hook.settleTicks = Math.max(0, Math.min(600, seconds * 20));
    }

    // ------------------------------------------------------------ 2 箱子

    private void initChests(int cx) {
        MinerConfig config = config();
        int total = config.chests.size();
        int rows = Math.max(3, Math.min(CHEST_PER_PAGE, (this.height - 68 - 30) / 24));
        int pages = Math.max(1, (total + rows - 1) / rows);
        chestPage = Math.min(chestPage, pages - 1);

        this.addRenderableWidget(new StringWidget(cx - 220, 44, 440, 16,
                Component.literal("§7存矿箱子  §8准星对准箱子按 C 添加"), this.font));

        int listW = Math.min(360, this.width - 40);
        int listX = cx - listW / 2;
        int start = chestPage * rows;
        int shown = Math.min(rows, total - start);

        if (total == 0) {
            this.addRenderableWidget(new StringWidget(cx - 220, 70, 440, 16,
                    Component.literal("§7还没有箱子：准星对着箱子按 §fC §7，或点下面按钮。"), this.font));
        }

        for (int i = 0; i < shown; i++) {
            MinerConfig.ChestEntry entry = config.chests.get(start + i);
            int y = 68 + i * 24;
            this.addRenderableWidget(Button.builder(
                    Component.literal("§8✖ §f" + entry.name + " §8(" + entry.x + ", " + entry.y + ", " + entry.z + ")"),
                    b -> {
                        config.chests.remove(entry);
                        config.save();
                        refreshLater();
                    }).bounds(listX, y, listW, 20).build());
        }

        int rowY = 68 + rows * 24 - 4;
        this.addRenderableWidget(Button.builder(Component.literal("添加准星箱子"), b -> {
            ChestPicker.addLastTarget(true);
            refreshLater();
        }).bounds(cx - 180, rowY, 150, 20).build());

        Button prev = Button.builder(Component.literal("◀"), b -> {
            chestPage = Math.max(0, chestPage - 1);
            refreshLater();
        }).bounds(cx - 20, rowY, 40, 20).build();
        prev.active = chestPage > 0;
        this.addRenderableWidget(prev);

        Button next = Button.builder(Component.literal("▶"), b -> {
            chestPage = Math.min(pages - 1, chestPage + 1);
            refreshLater();
        }).bounds(cx + 25, rowY, 40, 20).build();
        next.active = chestPage < pages - 1;
        this.addRenderableWidget(next);

        this.addRenderableWidget(new StringWidget(cx + 75, rowY + 6, 90, 10,
                Component.literal("§8第 " + (chestPage + 1) + "/" + pages + " 页"), this.font));
    }

    // ------------------------------------------------------------ 3 分类

    private void initRouting(int cx) {
        MinerConfig config = config();
        this.addRenderableWidget(new StringWidget(cx - 220, 42, 440, 14,
                Component.literal("§7分类存放  §8点物品分到箱子，再点一次取消"), this.font));

        if (config.chests.isEmpty()) {
            this.addRenderableWidget(new StringWidget(cx - 220, 70, 440, 14,
                    Component.literal("§c还没有箱子，先去「箱子」页对着箱子添加。"), this.font));
            return;
        }
        if (routeChestSel < 0 || routeChestSel >= config.chests.size()) {
            routeChestSel = 0;
        }
        MinerConfig.ChestEntry sel = config.chests.get(routeChestSel);
        this.addRenderableWidget(Button.builder(
                Component.literal("§7存到 → §f" + sel.name + " §8（点我换箱子）"),
                b -> {
                    routeChestSel = (routeChestSel + 1) % config().chests.size();
                    refreshLater();
                }).bounds(cx - 220, 58, 250, 20).build());

        this.addRenderableWidget(new StringWidget(cx + 40, 63, 60, 10,
                Component.literal("§8已分 §f" + config.itemsForChest(sel.name).size() + " §8种"), this.font));

        this.addRenderableWidget(Button.builder(Component.literal("§8清空本箱"), b -> {
            config.itemChests.values().removeIf(v -> v != null && v.trim().equalsIgnoreCase(sel.name));
            config.save();
            refreshLater();
        }).bounds(cx + 105, 58, 65, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal("§8全部清空"), b -> {
            config.itemChests.clear();
            config.save();
            refreshLater();
        }).bounds(cx + 175, 58, 65, 20).build());

        var items = backpackItems();
        if (items.isEmpty()) {
            this.addRenderableWidget(new StringWidget(cx - 220, 92, 440, 14,
                    Component.literal("§8背包里没有可分类的物品。"), this.font));
            return;
        }

        int cols = 3;
        int rows = 7;
        int btnW = 140;
        int gapX = 6;
        int rowH = 20;
        int startX = cx - (cols * btnW + (cols - 1) * gapX) / 2;
        int shown = 0;
        for (var e : items.entrySet()) {
            if (shown >= cols * rows) {
                break;
            }
            String id = e.getKey();
            String name = e.getValue();
            String owner = config.chestForItem(id);
            boolean mine = owner != null && owner.equalsIgnoreCase(sel.name);
            String label = (mine ? "§a✔ " : owner != null ? "§7" : "§8")
                    + name + (owner != null && !mine ? " §8@" + owner : "");
            int x = startX + (shown % cols) * (btnW + gapX);
            int y = 88 + (shown / cols) * rowH;
            this.addRenderableWidget(Button.builder(Component.literal(label), b -> {
                MinerConfig cfg = config();
                if (mine) {
                    cfg.itemChests.remove(id);
                } else {
                    cfg.itemChests.put(id, sel.name);
                    if (!cfg.depositItems.contains(id)) {
                        cfg.depositItems.add(id);
                    }
                }
                cfg.save();
                refreshLater();
            }).bounds(x, y, btnW, 18).build());
            shown++;
        }

        if (items.size() > cols * rows) {
            this.addRenderableWidget(new StringWidget(cx - 220, 88 + rows * rowH + 2, 440, 10,
                    Component.literal("§8只列背包里前 " + (cols * rows) + " 种，其余的用 /am route set"), this.font));
        }
    }

    /** 背包里出现过的物品：ID → 显示名，按背包顺序去重。 */
    private java.util.LinkedHashMap<String, String> backpackItems() {
        java.util.LinkedHashMap<String, String> map = new java.util.LinkedHashMap<>();
        var player = Minecraft.getInstance().player;
        if (player == null) {
            return map;
        }
        for (int i = 0; i < 36; i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (stack.isEmpty()) {
                continue;
            }
            String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
            map.putIfAbsent(id, stack.getHoverName().getString());
        }
        return map;
    }

    private static String keyOfItem(MinerConfig config, String chestName, String itemId) {
        String owner = config.chestForItem(itemId);
        return owner != null && owner.equalsIgnoreCase(chestName) ? itemId : null;
    }

    // ------------------------------------------------------------ 4 高级

    private void initAdvanced(int cx) {
        MinerConfig config = config();

        this.addRenderableWidget(new StringWidget(cx - 220, 42, 440, 14,
                Component.literal("§7高级  §8一般不用改"), this.font));

        this.addRenderableWidget(Button.builder(
                Component.literal("全部入库：" + (config.depositAll ? "开" : "关")),
                b -> {
                    config.depositAll = !config.depositAll;
                    config.save();
                    refreshLater();
                }).bounds(cx - 215, 60, 140, 18).build());

        this.addRenderableWidget(Button.builder(
                Component.literal("自动回收：" + (config.recycle.enabled ? "开" : "关")),
                b -> {
                    config.recycle.enabled = !config.recycle.enabled;
                    config.save();
                    refreshLater();
                }).bounds(cx - 65, 60, 140, 18).build());

        this.addRenderableWidget(new StringWidget(cx - 215, 84, 90, 10,
                Component.literal("§7镐耐久阈值%"), this.font));
        EditBox pickBox = new EditBox(this.font, cx - 120, 80, 50, 16, Component.literal("15"));
        pickBox.setMaxLength(3);
        pickBox.setValue(String.valueOf(config.recycle.pickDurabilityPercent));
        pickBox.setResponder(text -> {
            config.recycle.pickDurabilityPercent = Math.max(0, Math.min(100, parseInt(text, 15)));
        });
        this.addRenderableWidget(pickBox);

        this.addRenderableWidget(new StringWidget(cx - 55, 84, 80, 10,
                Component.literal("§7背包空位≤"), this.font));
        EditBox freeBox = new EditBox(this.font, cx + 30, 80, 40, 16, Component.literal("1"));
        freeBox.setMaxLength(2);
        freeBox.setValue(String.valueOf(config.recycle.minFreeSlots));
        freeBox.setResponder(text -> {
            config.recycle.minFreeSlots = Math.max(0, Math.min(20, parseInt(text, 1)));
        });
        this.addRenderableWidget(freeBox);

        this.addRenderableWidget(new StringWidget(cx + 80, 84, 140, 10,
                Component.literal("§8设了攒够物品后，空位不抢先触发"), this.font));

        this.addRenderableWidget(new StringWidget(cx - 220, 106, 440, 12,
                Component.literal("§7事件脚本  §8每个事件独立开关"), this.font));

        int colW = 208;
        int leftX = cx - 215;
        int rightX = cx + 8;
        int rowY = 126;
        HookEvent[] events = HookEvent.values();
        for (int i = 0; i < events.length; i++) {
            HookEvent event = events[i];
            MinerConfig.Hook hook = config.hookOrCreate(event);
            int x = i < 5 ? leftX : rightX;
            int y = rowY + (i % 5) * 22;
            String mark = hook.enabled ? "§f" : "§8";
            String what = "macro".equals(hook.action) ? "宏"
                    : "both".equals(hook.action) ? "宏+指令" : "指令";
            String count = hook.commands == null || hook.commands.isEmpty()
                    ? "" : (" §8" + hook.commands.size() + "条");
            String macro = hook.macro == null || hook.macro.isBlank() ? "" : " §8" + hook.macro;
            this.addRenderableWidget(new StringWidget(x, y + 3, 120, 11,
                    Component.literal(mark + event.label + " §7" + what + count + macro), this.font));

            this.addRenderableWidget(Button.builder(
                    Component.literal(hook.enabled ? "开" : "关"),
                    b -> {
                        hook.enabled = !hook.enabled;
                        config.save();
                        refreshLater();
                    }).bounds(x + 120, y, 30, 17).build());

            this.addRenderableWidget(Button.builder(
                    Component.literal("编辑"),
                    b -> {
                        Minecraft mc = Minecraft.getInstance();
                        mc.gui.setScreen(new HookEditScreen(this, event));
                    }).bounds(x + 154, y, 48, 17).build());
        }
    }

    private static int parseInt(String text, int fallback) {
        try {
            return Integer.parseInt(text.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private void refreshLater() {
        Minecraft mc = this.minecraft;
        mc.execute(() -> {
            if (this.minecraft.gui.screen() == this) {
                this.rebuildWidgets();
            }
        });
    }

    @Override
    public void onClose() {
        config().save();
        super.onClose();
    }
}
