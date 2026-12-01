package com.doubao.autominer;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;

import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 自动采矿助手的配置文件（config/autominer.json）。
 */
public class MinerConfig {
    /** 默认要挖的矿石方块（给 Baritone 的 mine 进程用）。 */
    public static final List<String> DEFAULT_ORES = List.of(
            "minecraft:coal_ore", "minecraft:deepslate_coal_ore",
            "minecraft:iron_ore", "minecraft:deepslate_iron_ore",
            "minecraft:copper_ore", "minecraft:deepslate_copper_ore",
            "minecraft:gold_ore", "minecraft:deepslate_gold_ore", "minecraft:nether_gold_ore",
            "minecraft:redstone_ore", "minecraft:deepslate_redstone_ore",
            "minecraft:lapis_ore", "minecraft:deepslate_lapis_ore",
            "minecraft:diamond_ore", "minecraft:deepslate_diamond_ore",
            "minecraft:emerald_ore", "minecraft:deepslate_emerald_ore",
            "minecraft:nether_quartz_ore", "minecraft:ancient_debris"
    );

    /** 默认需要送进箱子的矿物掉落物。 */
    public static final List<String> DEFAULT_DROPS = List.of(
            "minecraft:coal", "minecraft:raw_iron", "minecraft:raw_copper", "minecraft:raw_gold",
            "minecraft:redstone", "minecraft:lapis_lazuli", "minecraft:diamond", "minecraft:emerald",
            "minecraft:quartz", "minecraft:amethyst_shard", "minecraft:gold_nugget",
            "minecraft:ancient_debris", "minecraft:netherite_scrap"
    );

    /** depositAll 模式下始终留在身上的物品。 */
    public static final List<String> DEFAULT_KEEP = List.of(
            "minecraft:torch", "minecraft:water_bucket", "minecraft:bread", "minecraft:cooked_beef"
    );

    /** 采石/铲平模式要清掉的山体方块：石头、岩土、沙砾和常见树木。 */
    public static final List<String> QUARRY_BLOCKS = List.of(
            "minecraft:stone", "minecraft:cobblestone", "minecraft:deepslate", "minecraft:cobbled_deepslate",
            "minecraft:granite", "minecraft:diorite", "minecraft:andesite",
            "minecraft:dirt", "minecraft:grass_block", "minecraft:coarse_dirt",
            "minecraft:sand", "minecraft:gravel", "minecraft:sandstone",
            "minecraft:oak_log", "minecraft:birch_log", "minecraft:spruce_log", "minecraft:acacia_log",
            "minecraft:dark_oak_log", "minecraft:cherry_log", "minecraft:jungle_log",
            "minecraft:oak_leaves", "minecraft:birch_leaves", "minecraft:spruce_leaves",
            "minecraft:acacia_leaves", "minecraft:dark_oak_leaves", "minecraft:cherry_leaves",
            "minecraft:jungle_leaves"
    );

    /** 采石/铲平模式要收进箱子的掉落物。 */
    public static final List<String> QUARRY_DROPS = List.of(
            "minecraft:cobblestone", "minecraft:stone", "minecraft:cobbled_deepslate",
            "minecraft:granite", "minecraft:diorite", "minecraft:andesite",
            "minecraft:dirt", "minecraft:sand", "minecraft:gravel", "minecraft:sandstone",
            "minecraft:oak_log", "minecraft:birch_log", "minecraft:spruce_log", "minecraft:acacia_log",
            "minecraft:dark_oak_log", "minecraft:cherry_log", "minecraft:jungle_log"
    );

    public boolean enabled = false;

    /** 采石/铲平模式：优先清山体方块，而不是只找矿石。 */
    public boolean quarryMode = false;

    /** 存矿目标箱子列表。 */
    public List<ChestEntry> chests = new ArrayList<>();

    /** 进服后自动发送的认证指令（多条用 | 分隔，例如 register 密码 密码|login 密码）；空 = 不发送。 */
    public String autoAuthCommands = "";

    /** 进服后等几秒再发认证指令（给服务器一点加载时间）。 */
    public int autoAuthDelaySeconds = 5;

    /** 自动进服：服务器地址 host:port，空 = 不自动连（多开挂机时用）。 */
    public String autoJoinServer = "";

    /** 标题界面出现后等几秒再自动连（给服务器和模组加载留时间）。 */
    public int autoJoinDelaySeconds = 3;

    /** 连不上（服务器满/被踢）时隔几秒重试一次。 */
    public int autoJoinRetrySeconds = 10;

    /** 最多重试几次（含第一次）。 */
    public int autoJoinMaxAttempts = 30;

    /** 图形登录（第三方菜单）自动化配置。 */
    public GuiLogin guiLogin = new GuiLogin();

    /** 进入世界后自动开始挖矿（多开挂机时用）。 */
    public boolean autoStartOnJoin = true;

    /** 进服并登录后自动发送的指令（例如 home、tpa 队友、kit），按顺序发；空 = 不发。 */
    public List<String> onJoinCommands = new ArrayList<>();

    /** 开荒：开挖前先走到这个点（基地/矿区），格式 [x, y, z]；空 = 原地开挖。 */
    public List<Integer> startPoint = new ArrayList<>();

    /** 认为“已经走到开荒点”的判定半径。 */
    public int startPointRange = 3;

    /** 定时回箱间隔（秒），0 = 关闭定时。 */
    public int intervalSeconds = 900;

    /** 生命周期事件挂的指令/脚本：开始、回箱前、爆仓、镐快坏、定时、回箱后、挖完、停止。 */
    public List<Hook> hooks = new ArrayList<>();

    /** 兼容 1.13 旧配置：回箱前是否执行自定义指令/脚本。 */
    public boolean preDepositEnabled = true;
    /** 回箱前按顺序执行的游戏指令（发给服务器，不需要写开头的 /）。 */
    public List<String> preDepositCommands = new ArrayList<>();
    /** 回箱前脚本文件名，放 config 目录；一行一条指令，也可用 | 分隔；空 = 不读。 */
    public String preDepositScript = "pre_deposit.txt";
    /** 每条回箱前指令之间等几 tick（20 tick = 1 秒）。 */
    public int preDepositCommandDelayTicks = 10;
    /** 最后一条指令执行完，再等几 tick 才走向箱子。 */
    public int preDepositSettleTicks = 20;

    /** 回箱触发用的“指定矿物”：物品 id，空字符串 = 关闭。 */
    public String depositTriggerItem = "minecraft:diamond";

    /** 指定矿物在背包里攒到这么多个就回箱一次。 */
    public int depositTriggerCount = 64;

    /** 认为“已经到箱子旁边”的判定半径。 */
    public int returnRange = 2;

    /** 回箱时自动扫描附近容器，不用提前用 C 键记录箱子坐标。 */
    public boolean autoFindChest = false;

    /** 指定回家回箱用的箱子名（来自 chests 列表）；空 = 自动找/按列表走。 */
    public String homeChestName = "";

    /** 自动找箱的扫描半径（区块，1 区块 = 16 格）。 */
    public int chestScanRadius = 2;

    /** true：除工具装备与 keepItems 外，所有东西都存进箱子。 */
    public boolean depositAll = false;

    /**
     * true：因为背包快满而回箱时，顺手把挖矿带出来的杂方块（圆石、泥土、沙砾、安山岩…）
     * 一起存掉，避免“包里全是没列进存矿清单的方块，越挖越满”。
     */
    public boolean depositJunkWhenFull = true;

    /** 背包里这些方块优先当杂料处理（配合 depositJunkWhenFull）。 */
    public static final List<String> JUNK_BLOCKS = List.of(
            "minecraft:cobblestone", "minecraft:stone", "minecraft:cobbled_deepslate", "minecraft:deepslate",
            "minecraft:tuff", "minecraft:granite", "minecraft:diorite", "minecraft:andesite",
            "minecraft:dirt", "minecraft:coarse_dirt", "minecraft:grass_block", "minecraft:rooted_dirt",
            "minecraft:podzol", "minecraft:mycelium", "minecraft:mud", "minecraft:clay",
            "minecraft:gravel", "minecraft:sand", "minecraft:red_sand", "minecraft:sandstone",
            "minecraft:netherrack", "minecraft:basalt", "minecraft:blackstone", "minecraft:calcite",
            "minecraft:dripstone_block", "minecraft:pointed_dripstone",
            "minecraft:oak_leaves", "minecraft:birch_leaves", "minecraft:spruce_leaves",
            "minecraft:jungle_leaves", "minecraft:acacia_leaves", "minecraft:dark_oak_leaves",
            "minecraft:cherry_leaves", "minecraft:azalea_leaves", "minecraft:flowering_azalea_leaves",
            "minecraft:oak_log", "minecraft:birch_log", "minecraft:spruce_log", "minecraft:jungle_log",
            "minecraft:acacia_log", "minecraft:dark_oak_log", "minecraft:cherry_log"
    );

    /** 自动回收：镐子快坏了 / 背包快满时回箱，顺手从箱子里拿备用镐。 */
    public Recycle recycle = new Recycle();

    /** 一个生命周期事件对应的指令/脚本。 */
    public static class Hook {
        /** HookEvent.key */
        public String event = "";
        public boolean enabled = true;
        public List<String> commands = new ArrayList<>();
        /** macro=只跑宏，command=只发指令，both=宏后接指令；空 = 老配置自动推断。 */
        public String action = "";
        /** 先执行的宏名（对应 宏/<名字>.txt）；空 = 不执行宏。 */
        public String macro = "";
        /** 放 config 目录的脚本文件名；一行一条，空 = 不读。 */
        public String script = "";
        public int commandDelayTicks = 10;
        public int settleTicks = 20;

        public Hook() {
        }

        public Hook(String event) {
            this.event = event;
        }
    }

    public Hook hook(HookEvent event) {
        if (event == null || hooks == null) {
            return null;
        }
        for (Hook hook : hooks) {
            if (hook != null && event.key.equals(hook.event)) {
                return hook;
            }
        }
        return null;
    }

    public Hook hookOrCreate(HookEvent event) {
        if (hooks == null) {
            hooks = new ArrayList<>();
        }
        Hook hook = hook(event);
        if (hook == null) {
            hook = new Hook(event.key);
            hooks.add(hook);
        }
        return hook;
    }

    public static class Recycle {
        /** 总开关。 */
        public boolean enabled = true;
        /** 镐子剩余耐久低于这个百分比就回箱换镐（0 = 关）。 */
        public int pickDurabilityPercent = 15;
        /** 背包空位少于等于这个数就回箱（0 = 关）。 */
        public int minFreeSlots = 1;
        /** 从箱子里拿的工具物品 id，空 = 自动找名称里带 pickaxe 的。 */
        public String pickItemId = "";
        /** 一次从箱子拿几把镐（一般是 1，拿多了占背包）。 */
        public int takeCount = 1;
        /** 箱子里没有备用镐时，是否还在身上继续挖（true = 继续挖并提醒）。 */
        public boolean continueWithoutSpare = true;
    }

    public List<String> mineBlocks = new ArrayList<>(DEFAULT_ORES);
    public List<String> depositItems = new ArrayList<>(DEFAULT_DROPS);
    public List<String> keepItems = new ArrayList<>(DEFAULT_KEEP);

    /** 回箱时按物品保留的最小数量，例如 ancient_debris=1。 */
    public Map<String, Integer> keepAmounts = new LinkedHashMap<>();
    /** 老配置第一次加载时补上默认“留 1 个远古残骸”；用户清空后不再自动加回。 */
    public boolean keepAmountsConfigured = false;

    /** 分类存放：物品 ID → 箱子名字。没在这里的物品走默认箱。 */
    public Map<String, String> itemChests = new LinkedHashMap<>();

    /** 这个物品该送哪个箱子；没配置返回 null。 */
    public String chestForItem(String itemId) {
        if (itemId == null || itemChests == null) {
            return null;
        }
        String hit = itemChests.get(itemId.trim().toLowerCase());
        return hit == null || hit.isBlank() ? null : hit;
    }

    /** 这个箱子负责哪些物品。 */
    public List<String> itemsForChest(String chestName) {
        List<String> out = new ArrayList<>();
        if (chestName == null || itemChests == null) {
            return out;
        }
        String want = chestName.trim();
        for (Map.Entry<String, String> e : itemChests.entrySet()) {
            if (e.getValue() != null && e.getValue().trim().equalsIgnoreCase(want)) {
                out.add(e.getKey());
            }
        }
        return out;
    }

    public static class GuiLogin {
        /** 打开这个开关才会自动点菜单。 */
        public boolean enabled = false;
        /** 菜单标题里要包含的文字，空 = 任何菜单都算。 */
        public String titleKeyword = "登录";
        /** 点第几格（用 gui dump 看编号），-1 = 自动按 slotKeyword 挑。 */
        public int clickSlot = -1;
        /** clickSlot = -1 时，按格子里物品的名字自动挑（逗号分隔，中文英文都行）。 */
        public String slotKeyword = "登录,登入,登陆,进入,确认,密码,Login";
        /** 最多点几次（点出下一层菜单会继续点）。 */
        public int maxTries = 6;
        /** 点完之后要发的聊天内容（很多菜单点了会要求聊天输密码）。 */
        public String chatText = "";
        /** 菜单弹出后等几秒再点。 */
        public int delaySeconds = 2;
    }

    /** 最后一次读/写这个文件时它的修改时间，用来做热重载判断。 */
    private static long lastModified = -1L;

    public static long lastModified() {
        return lastModified;
    }

    public static void touchLastModified() {
        try {
            if (Files.exists(configPath())) {
                lastModified = Files.getLastModifiedTime(configPath()).toMillis();
            }
        } catch (Exception ignored) {
        }
    }

    public static class ChestEntry {
        public String name = "箱子";
        public int x;
        public int y;
        public int z;

        public ChestEntry() {
        }

        public ChestEntry(String name, BlockPos pos) {
            this.name = name;
            this.x = pos.getX();
            this.y = pos.getY();
            this.z = pos.getZ();
        }

        public BlockPos pos() {
            return new BlockPos(x, y, z);
        }

        public String describe() {
            return name + " (" + x + ", " + y + ", " + z + ")";
        }
    }

    public static Path configPath() {
        return FabricLoader.getInstance().getConfigDir().resolve("autominer.json");
    }

    public static MinerConfig load() {
        return load(true);
    }

    /**
     * 读配置。persist=false 用于热重载：只读不写。
     * 两个客户端共用一个游戏目录时，谁读都写一遍会让对方以为“配置变了”，
     * 双方每秒互相触发重载，正在跑的挖矿和宏会被反复重置。
     */
    public static MinerConfig load(boolean persist) {
        Path path = configPath();
        MinerConfig config = new MinerConfig();
        boolean existed = Files.exists(path);
        if (existed) {
            try (Reader reader = Files.newBufferedReader(path)) {
                Gson gson = new Gson();
                MinerConfig loaded = gson.fromJson(reader, MinerConfig.class);
                if (loaded != null) {
                    config = loaded;
                }
            } catch (Exception e) {
                AutoMiner.LOGGER.warn("读取 autominer.json 失败，使用默认配置", e);
                config = new MinerConfig();
            }
        }
        config.normalize();
        if (persist || !existed) {
            config.save();
        } else {
            touchLastModified();
        }
        return config;
    }

    /** 两份配置的内容是否完全一样（用来忽略“别人原样写回”的伪重载）。 */
    public static boolean sameContent(MinerConfig a, MinerConfig b) {
        if (a == null || b == null) {
            return a == b;
        }
        try {
            Gson gson = new Gson();
            return gson.toJson(a).equals(gson.toJson(b));
        } catch (Throwable t) {
            return false;
        }
    }

    /** 修补手改配置里可能缺失的字段。 */
    public void normalize() {
        if (chests == null) chests = new ArrayList<>();
        if (mineBlocks == null) mineBlocks = new ArrayList<>(DEFAULT_ORES);
        if (depositItems == null) depositItems = new ArrayList<>(DEFAULT_DROPS);
        if (keepItems == null) keepItems = new ArrayList<>(DEFAULT_KEEP);
        if (keepAmounts == null) keepAmounts = new LinkedHashMap<>();
        if (itemChests == null) itemChests = new LinkedHashMap<>();
        if (!itemChests.isEmpty()) {
            Map<String, String> fixedRoutes = new LinkedHashMap<>();
            for (Map.Entry<String, String> e : itemChests.entrySet()) {
                String item = e.getKey();
                String chest = e.getValue();
                if (item == null || item.isBlank() || chest == null || chest.isBlank()) continue;
                item = item.trim().toLowerCase();
                if (!item.contains(":")) item = "minecraft:" + item;
                fixedRoutes.put(item, chest.replaceAll("§.", "").trim());
            }
            itemChests = fixedRoutes;
        }
        if (!keepAmountsConfigured) {
            keepAmountsConfigured = true;
            if (keepAmounts.isEmpty()) {
                keepAmounts.put("minecraft:ancient_debris", 1);
            }
        }
        if (!keepAmounts.isEmpty()) {
            Map<String, Integer> fixed = new LinkedHashMap<>();
            for (Map.Entry<String, Integer> e : keepAmounts.entrySet()) {
                String key = e.getKey();
                if (key == null || key.isBlank()) continue;
                key = key.trim().toLowerCase();
                if (!key.contains(":")) key = "minecraft:" + key;
                int amount = e.getValue() == null ? 0 : e.getValue();
                if (amount < 1) continue;
                fixed.put(key, Math.min(64, amount));
            }
            keepAmounts = fixed;
        }
        if (autoAuthCommands == null) autoAuthCommands = "";
        if (onJoinCommands == null) onJoinCommands = new ArrayList<>();
        if (startPoint == null) startPoint = new ArrayList<>();
        if (startPoint.size() != 3) startPoint = new ArrayList<>();
        if (startPointRange < 1) startPointRange = 1;
        if (startPointRange > 10) startPointRange = 10;
        if (autoAuthDelaySeconds < 0) autoAuthDelaySeconds = 0;
        if (autoAuthDelaySeconds > 120) autoAuthDelaySeconds = 120;
        if (guiLogin == null) guiLogin = new GuiLogin();
        if (guiLogin.titleKeyword == null) guiLogin.titleKeyword = "登录";
        if (guiLogin.chatText == null) guiLogin.chatText = "";
        if (guiLogin.clickSlot < -1) guiLogin.clickSlot = -1;
        if (guiLogin.slotKeyword == null) guiLogin.slotKeyword = "登录,登入,登陆,进入,确认,密码,Login";
        if (guiLogin.maxTries < 1) guiLogin.maxTries = 1;
        if (guiLogin.maxTries > 20) guiLogin.maxTries = 20;
        if (guiLogin.delaySeconds < 0) guiLogin.delaySeconds = 0;
        if (guiLogin.delaySeconds > 30) guiLogin.delaySeconds = 30;
        if (depositTriggerItem == null) depositTriggerItem = "";
        if (autoJoinServer == null) autoJoinServer = "";
        if (autoJoinDelaySeconds < 0) autoJoinDelaySeconds = 0;
        if (autoJoinDelaySeconds > 60) autoJoinDelaySeconds = 60;
        if (autoJoinRetrySeconds < 3) autoJoinRetrySeconds = 3;
        if (autoJoinRetrySeconds > 600) autoJoinRetrySeconds = 600;
        if (autoJoinMaxAttempts < 1) autoJoinMaxAttempts = 1;
        if (autoJoinMaxAttempts > 200) autoJoinMaxAttempts = 200;
        if (depositTriggerCount < 1) depositTriggerCount = 1;
        if (depositTriggerCount > 3456) depositTriggerCount = 3456;
        if (intervalSeconds < 0) intervalSeconds = 0;
        if (intervalSeconds > 86400) intervalSeconds = 86400;
        if (preDepositCommands == null) preDepositCommands = new ArrayList<>();
        if (preDepositScript == null) preDepositScript = "";
        if (preDepositCommandDelayTicks < 0) preDepositCommandDelayTicks = 0;
        if (preDepositCommandDelayTicks > 200) preDepositCommandDelayTicks = 200;
        if (preDepositSettleTicks < 0) preDepositSettleTicks = 0;
        if (preDepositSettleTicks > 600) preDepositSettleTicks = 600;

        boolean hadHooks = hooks != null && !hooks.isEmpty();
        if (hooks == null) hooks = new ArrayList<>();
        for (HookEvent event : HookEvent.values()) {
            Hook hook = null;
            for (Hook candidate : hooks) {
                if (event.key.equals(candidate.event)) {
                    hook = candidate;
                    break;
                }
            }
            if (hook == null) {
                hook = new Hook(event.key);
                hooks.add(hook);
            }
            if (hook.commands == null) hook.commands = new ArrayList<>();
            if (hook.macro == null) hook.macro = "";
            if (hook.action == null || hook.action.isBlank()) {
                boolean hasMacro = !hook.macro.isBlank();
                boolean hasCommands = !hook.commands.isEmpty();
                hook.action = hasMacro && hasCommands ? "both" : (hasMacro ? "macro" : "command");
            }
            if (!"macro".equals(hook.action) && !"command".equals(hook.action) && !"both".equals(hook.action)) {
                hook.action = "command";
            }
            if (hook.script == null) hook.script = "";
            if (hook.commandDelayTicks < 0) hook.commandDelayTicks = 0;
            if (hook.commandDelayTicks > 200) hook.commandDelayTicks = 200;
            if (hook.settleTicks < 0) hook.settleTicks = 0;
            if (hook.settleTicks > 600) hook.settleTicks = 600;
            // 攒够回箱常常伴随 /home 传送，空事件默认留 3 秒；用户改过就不动。
            if (event == HookEvent.THRESHOLD && hook.commands.isEmpty() && hook.script.isBlank()
                    && hook.settleTicks == 20) {
                hook.settleTicks = 60;
            }
        }
        // 1.13 的旧字段迁移到 PRE_DEPOSIT；已有 hooks 的配置不再覆盖。
        if (!hadHooks) {
            Hook pre = hook(HookEvent.PRE_DEPOSIT);
            if (pre != null) {
                pre.enabled = preDepositEnabled;
                pre.commands.clear();
                pre.commands.addAll(preDepositCommands);
                pre.script = preDepositScript;
                pre.commandDelayTicks = preDepositCommandDelayTicks;
                pre.settleTicks = preDepositSettleTicks;
            }
        }
        if (returnRange < 1) returnRange = 1;
        if (returnRange > 6) returnRange = 6;
        if (homeChestName == null) homeChestName = "";
        if (chestScanRadius < 1) chestScanRadius = 1;
        if (chestScanRadius > 6) chestScanRadius = 6;
        if (recycle == null) recycle = new Recycle();
        if (recycle.pickDurabilityPercent < 0) recycle.pickDurabilityPercent = 0;
        if (recycle.pickDurabilityPercent > 90) recycle.pickDurabilityPercent = 90;
        if (recycle.minFreeSlots < 0) recycle.minFreeSlots = 0;
        if (recycle.minFreeSlots > 20) recycle.minFreeSlots = 20;
        if (recycle.takeCount < 1) recycle.takeCount = 1;
        if (recycle.takeCount > 9) recycle.takeCount = 9;
        if (recycle.pickItemId == null) recycle.pickItemId = "";
    }

    public void save() {
        Path path = configPath();
        try {
            Files.createDirectories(path.getParent());
            try (Writer writer = Files.newBufferedWriter(path)) {
                new GsonBuilder().setPrettyPrinting().create().toJson(this, writer);
            }
            lastModified = Files.getLastModifiedTime(path).toMillis();
        } catch (Exception e) {
            AutoMiner.LOGGER.warn("保存 autominer.json 失败", e);
        }
    }

    /** 某个物品在回箱时要保留的数量；0 = 不保留。 */
    public int keepAmount(String itemId) {
        if (itemId == null || keepAmounts == null) return 0;
        Integer value = keepAmounts.get(itemId);
        return value == null ? 0 : Math.max(0, Math.min(64, value));
    }

    public ChestEntry chestByName(String name) {
        if (name == null) {
            return null;
        }
        String want = cleanName(name);
        for (ChestEntry entry : chests) {
            if (entry != null && entry.name != null && cleanName(entry.name).equalsIgnoreCase(want)) {
                return entry;
            }
        }
        return null;
    }

    /** 去掉颜色代码和首尾空白，避免“名字看起来一样但匹配不上”。 */
    private static String cleanName(String raw) {
        return raw.replaceAll("§.", "").trim();
    }
}
