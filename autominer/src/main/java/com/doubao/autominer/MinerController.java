package com.doubao.autominer;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 主循环：挖矿 → 到点/背包满 → 走到箱子 → 开箱存矿 → 回去继续挖。
 */
public final class MinerController {
    public enum State {
        IDLE("空闲"),
        GOTO("前往基地"),
        MINING("挖矿中"),
        SCRIPT("执行事件脚本"),
        WALKING("前往箱子"),
        OPENING("开箱子"),
        DEPOSITING("存放矿物"),
        COOLDOWN("收尾");

        private final String label;

        State(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    private static final String PREFIX = "§b[自动采矿]§r ";

    private final MinerConfig config;

    private State state = State.IDLE;
    private int stateTicks = 0;
    private int ticksSinceDeposit = 0;
    private int chestIndex = 0;
    private int walkRetries = 0;
    private int emptyPasses = 0;
    private boolean keepWarned = false;
    /** 这一趟回箱是不是因为背包快满；是的话顺手把杂方块一起存掉。 */
    private boolean junkPass = false;
    private boolean junkWarned = false;

    /** 每次点击之间等服务器回包，避免连点导致物品被反复取出/放回。 */
    private int depositWait = 0;
    /** 保留数量分批存放的进度：0 没做，1 已拿起，2 已分出，3 已放回，接下来送进箱子。 */
    private int reserveStage = 0;
    private int reserveSlot = -1;
    private int reserveEmpty = -1;
    private int reserveLeft = 0;
    /** 存矿有没有进展，长时间不减少就提前走。 */
    private int noProgressTicks = 0;
    private int lastEligible = -1;
    /** 同一种物品最多尝试两次，避免死循环。 */
    private final java.util.Map<Integer, Integer> slotAttempts = new java.util.HashMap<>();
    private final java.util.Set<Integer> slotSkipped = new java.util.HashSet<>();
    private boolean skipWarned = false;

    /** 这一趟要去的分类箱子：null = 还没决定，"" = 默认箱。 */
    private String depositChestName = null;
    /** 这一趟已经去过的分类箱子，避免来回跑同一个。 */
    private final java.util.Set<String> routeVisited = new java.util.HashSet<>();
    private final java.util.Set<String> routeWarned = new java.util.HashSet<>();
    /** 分类箱不可用时，临时允许这些物品落到默认箱。 */
    private String fallbackRoute = "";
    private int mineIdleTicks = 0;
    private int mineRestarts = 0;
    private BlockPos targetChest = null;
    /** 这一轮回箱时，打开后确认真的放不进去的箱子；下一次挑箱先跳过它们。 */
    private final java.util.Set<BlockPos> fullChests = new java.util.HashSet<>();
    /** 触发回箱时记下的挖矿位置，回原位指令里可用 {x}/{y}/{z} 引用。 */
    private BlockPos originPos = null;
    private String originDim = "";
    private int startPointTries = 0;
    private GetJob getJob = null;
    private String pendingDepositReason = "";
    private final List<String> scriptQueue = new ArrayList<>();
    private int scriptIndex = 0;
    private int scriptCooldown = 0;
    private int scriptDoneTicks = 0;
    private int scriptBudget = 0;
    private int scriptSettleTicks = 20;
    private int scriptCommandDelayTicks = 10;
    private Runnable scriptAfter = null;
    private String scriptLabel = "";
    private String scriptMacro = "";
    private boolean scriptMacroPending = false;
    private boolean scriptMacroRunning = false;
    private boolean startHookDone = false;
    private boolean postDepositDone = true;
    private boolean stopHookRunning = false;

    /** 这次回箱是不是为了换镐；箱子里的备用镐试拿过一次没有。 */
    private boolean wantSparePick = false;
    private boolean sparePickTried = false;
    private int noPickWarnTicks = -1;

    /** 给状态面板用：现在在干什么。 */
    public State stateNow() {
        return state;
    }
    private boolean autoStarted = false;

    public MinerController(MinerConfig config) {
        this.config = config;
    }

    public MinerConfig config() {
        return config;
    }

    public State state() {
        return state;
    }

    /** 汉化过的回箱触发描述，比如“每 900 秒 / 钻石 12/64”。 */
    public String depositTriggerLabel() {
        StringBuilder sb = new StringBuilder();
        if (config.intervalSeconds > 0) {
            sb.append("每 ").append(config.intervalSeconds).append(" 秒");
        }
        if (config.depositTriggerItem != null && !config.depositTriggerItem.isEmpty()) {
            LocalPlayer player = Minecraft.getInstance().player;
            int have = player == null ? 0 : countItem(player, config.depositTriggerItem);
            if (!sb.isEmpty()) {
                sb.append(" 或 ");
            }
            sb.append(shortName(config.depositTriggerItem)).append(" ").append(have)
                    .append("/").append(config.depositTriggerCount);
        }
        return sb.isEmpty() ? "关闭" : sb.toString();
    }

    /** 指定矿物当前数量。 */
    public int triggerItemCount(LocalPlayer player) {
        if (config.depositTriggerItem == null || config.depositTriggerItem.isEmpty()) {
            return -1;
        }
        return countItem(player, config.depositTriggerItem);
    }

    public static int countItem(LocalPlayer player, String itemId) {
        if (itemId == null || itemId.isEmpty()) {
            return 0;
        }
        net.minecraft.resources.Identifier id = net.minecraft.resources.Identifier.tryParse(itemId);
        if (id == null) {
            return 0;
        }
        int total = 0;
        Inventory inventory = player.getInventory();
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (!stack.isEmpty() && BuiltInRegistries.ITEM.getKey(stack.getItem()).equals(id)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    /** 身上最好那把镐还剩百分之几耐久；没有镐返回 -1。 */
    public static int pickPercent(LocalPlayer player) {
        if (player == null) {
            return -1;
        }
        int best = -1;
        Inventory inventory = player.getInventory();
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (stack.isEmpty() || !stack.isDamageableItem()) {
                continue;
            }
            String path = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
            if (!path.contains("pickaxe")) {
                continue;
            }
            int max = stack.getMaxDamage();
            if (max <= 0) {
                continue;
            }
            int left = 100 - (int) Math.round(100.0 * stack.getDamageValue() / max);
            if (left > best) {
                best = left;
            }
        }
        return best;
    }

    /** 背包（0-35 格）还剩几个空位。 */
    public static int freeSlots(LocalPlayer player) {
        if (player == null) {
            return -1;
        }
        int free = 0;
        Inventory inventory = player.getInventory();
        for (int slot = 0; slot < 36; slot++) {
            if (inventory.getItem(slot).isEmpty()) {
                free++;
            }
        }
        return free;
    }

    public void start() {
        config.enabled = true;
        config.save();
        state = State.IDLE;
        stateTicks = 0;
        ticksSinceDeposit = 0;
        originPos = null;
        originDim = "";
        mineIdleTicks = 0;
        mineRestarts = 0;
        startHookDone = false;
        postDepositDone = true;
        stopHookRunning = false;
        clearScript();
        if (!BaritoneHook.available()) {
            switch (BaritoneHook.status()) {
                case NO_MOD -> message("没找到男中音的模组。mods 里要放 baritone-api-fabric-1.19.0.jar"
                        + "（26.2 版），并且 Fabric Loader 要 ≥ 0.19.3。");
                case NO_API -> message("找到男中音了，但你装的是精简版 standalone 包，它没有 baritone.api，"
                        + "换 baritone-api-fabric-1.19.0.jar 就好。详细诊断见 /am diag。");
                default -> message("男中音状态异常，输入 /am diag 查看诊断。");
            }
            config.enabled = false;
            config.save();
            return;
        }
        String dest;
        if (config.homeChestName != null && !config.homeChestName.isBlank()) {
            dest = "指定回家箱“" + config.homeChestName + "”";
        } else if (config.autoFindChest) {
            dest = "自动找附近箱子";
        } else {
            dest = config.chests.size() + " 个箱子";
        }
        message("开始自动采矿，已启用 " + config.mineBlocks.size() + " 种矿石、" + dest + "。");
        if (config.chests.isEmpty() && !config.autoFindChest && (config.homeChestName == null || config.homeChestName.isBlank())) {
            message("提醒：还没指定箱子，挖满后不会自动存矿。用 /am chest add <名字> 添加。");
        }
        if (!hasPickaxe(Minecraft.getInstance().player)) {
            message("提醒：背包里好像没有镐子。");
        }
    }

    /** /am get：一次性任务，先挖够原料再合成。 */
    public void startGet(String itemId, int count) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            message("还没进世界，先别急。");
            return;
        }
        if (!BaritoneHook.available()) {
            message("男中音不可用（" + BaritoneHook.status().label + "），输入 /am diag 查原因。");
            return;
        }
        finishStop(true);
        if (mc.player.getRecipeBook() == null) {
            message("读不到配方书，没法计算合成路线。");
            return;
        }
        GetPlan plan = GetPlan.build(mc.level, mc.player.getRecipeBook(), itemId, count);
        if (!plan.ok()) {
            message(plan.error);
            return;
        }
        StringBuilder summary = new StringBuilder("收到：要 " + shortName(itemId) + " ×" + count);
        if (!plan.mines.isEmpty()) {
            summary.append("；先挖 ");
            for (int i = 0; i < plan.mines.size(); i++) {
                GetPlan.MineStep step = plan.mines.get(i);
                if (i > 0) {
                    summary.append("、");
                }
                summary.append(shortName(step.itemId())).append(" ").append(step.qty()).append(" 个");
            }
        }
        if (!plan.smelts.isEmpty()) {
            summary.append("；熔炼 ");
            for (int i = 0; i < plan.smelts.size(); i++) {
                GetPlan.SmeltStep step = plan.smelts.get(i);
                if (i > 0) {
                    summary.append("、");
                }
                summary.append(shortName(step.inputItem())).append("→").append(shortName(step.resultItem()));
            }
        }
        if (!plan.crafts.isEmpty()) {
            summary.append("；再合成 ").append(plan.crafts.size()).append(" 步");
        }
        message(summary.toString());
        if (!plan.smelts.isEmpty()) {
            message("会先到附近现有熔炉自动投喂原料、燃料并取产物；不会复制或刷取物品。");
        }
        getJob = new GetJob(plan, itemId, count, this::message);
        state = State.IDLE;
    }

    /** 采石/铲平模式：清山体方块；off 切回普通矿石清单。 */
    public void startQuarry(boolean on) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            message("还没进世界，先别急。");
            return;
        }
        if (!BaritoneHook.available()) {
            message("男中音不可用（" + BaritoneHook.status().label + "），输入 /am diag 查原因。");
            return;
        }
        finishStop(true);
        config.quarryMode = on;
        config.mineBlocks.clear();
        config.depositItems.clear();
        if (on) {
            config.mineBlocks.addAll(MinerConfig.QUARRY_BLOCKS);
            config.depositItems.addAll(MinerConfig.QUARRY_DROPS);
        } else {
            config.mineBlocks.addAll(MinerConfig.DEFAULT_ORES);
            config.depositItems.addAll(MinerConfig.DEFAULT_DROPS);
        }
        config.save();
        start();
        if (on) {
            message("采石模式已开：优先清石头、岩土、沙砾和常见树木；破块速度保持原版，避免顶到服务器延迟。");
        }
    }

    public GetJob getJob() {
        return getJob;
    }

    private static String shortName(String itemId) {
        return itemId.contains(":") ? itemId.substring(itemId.indexOf(':') + 1) : itemId;
    }

    /** 挖矿清单变了：正在挖的话立刻按新清单重启 Baritone 的挖矿进程。 */
    public void refreshMiningTargets() {
        if (!config.enabled || state != State.MINING) {
            return;
        }
        BaritoneHook.cancelAll();
        BaritoneHook.startMine(config.mineBlocks, config.quarryMode);
        stateTicks = 0;
    }

    public void stop(boolean silent) {
        if (!stopHookRunning && config.enabled && state != State.SCRIPT) {
            stopHookRunning = true;
            if (runHook(HookEvent.STOP, () -> finishStop(silent))) {
                return;
            }
            stopHookRunning = false;
        }
        finishStop(silent);
    }

    private void finishStop(boolean silent) {
        stopHookRunning = false;
        if (config.enabled) {
            config.enabled = false;
            config.save();
        }
        BaritoneHook.cancelAll();
        getJob = null;
        clearScript();
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && isContainerOpen(mc.player)) {
            mc.player.closeContainer();
        }
        state = State.IDLE;
        stateTicks = 0;
        targetChest = null;
        fullChests.clear();
        originPos = null;
        originDim = "";
        mineIdleTicks = 0;
        mineRestarts = 0;
        pendingDepositReason = "";
        postDepositDone = true;
        startHookDone = false;
        if (!silent) {
            message("已停止自动采矿。");
        }
    }

    public void tick() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        ClientLevel level = mc.level;

        if (player == null || level == null) {
            if (state != State.IDLE) {
                state = State.IDLE;
                targetChest = null;
            }
            autoStarted = false;
            return;
        }

        if (getJob != null) {
            if (getJob.finished()) {
                getJob = null;
            } else {
                getJob.tick(mc, player);
                return;
            }
        }

        if (!config.enabled) {
            if (state != State.IDLE) {
                stop(true);
            }
            if (config.autoStartOnJoin && !autoStarted && Onboard.done()) {
                autoStarted = true;
                message("进入世界，自动开始挖矿（可在设置页关掉“进服自动开始”）。");
                start();
            }
            return;
        }

        if (!BaritoneHook.available()) {
            message("男中音现在不可用（" + BaritoneHook.status().label + "），自动采矿已关闭。输入 /am diag 查看原因。");
            stop(true);
            return;
        }

        stateTicks++;
        ticksSinceDeposit++;

        switch (state) {
            case IDLE -> enterMining(mc, player);
            case GOTO -> tickGoto(mc, player);
            case MINING -> tickMining(mc, player, level);
            case SCRIPT -> tickScript(mc, player);
            case WALKING -> tickWalking(mc, player, level);
            case OPENING -> tickOpening(mc, player, level);
            case DEPOSITING -> tickDepositing(mc, player, level);
            case COOLDOWN -> tickCooldown(mc, player);
            default -> state = State.IDLE;
        }
    }

    // ---------------------------------------------------------------- 挖矿

    private void enterMining(Minecraft mc, LocalPlayer player) {
        if (hasStartPoint() && !nearStart(player)) {
            state = State.GOTO;
            stateTicks = 0;
            startPointTries = 0;
            if (BaritoneHook.walkTo(startPointPos(), config.startPointRange)) {
                message("先去基地/矿区（" + fmtPos(startPointPos()) + "），到了再开挖。");
            } else {
                message("寻路到开荒点失败（男中音没就绪），先原地开挖。");
                beginMining(mc);
            }
            return;
        }
        beginMining(mc);
    }

    /** 真正开挖；第一次进入时先执行“开始挖矿”事件脚本。 */
    private void beginMining(Minecraft mc) {
        if (!startHookDone) {
            startHookDone = true;
            if (runHook(HookEvent.START, () -> startMiningNow(mc))) {
                return;
            }
        }
        startMiningNow(mc);
    }

    private void startMiningNow(Minecraft mc) {
        state = State.MINING;
        stateTicks = 0;
        mineIdleTicks = 0;
        mineRestarts = 0;
        if (!BaritoneHook.startMine(config.mineBlocks, config.quarryMode)) {
            message("Baritone 启动挖矿失败，请检查男中音是否正常工作。");
            stop(true);
        }
    }

    private boolean hasStartPoint() {
        return config.startPoint != null && config.startPoint.size() == 3;
    }

    private BlockPos startPointPos() {
        return new BlockPos(config.startPoint.get(0), config.startPoint.get(1), config.startPoint.get(2));
    }

    private boolean nearStart(LocalPlayer player) {
        if (!hasStartPoint() || player == null) {
            return true;
        }
        return player.blockPosition().distSqr(startPointPos()) <= (double) config.startPointRange * config.startPointRange;
    }

    private static String fmtPos(BlockPos p) {
        return p.getX() + "," + p.getY() + "," + p.getZ();
    }

    /** 开荒寻路：走到点就开挖；走丢/被地形卡住就重发寻路。 */
    private void tickGoto(Minecraft mc, LocalPlayer player) {
        if (!hasStartPoint()) {
            enterMining(mc, player);
            return;
        }
        if (nearStart(player)) {
            BaritoneHook.cancelAll();
            message("已到开荒点，开始挖矿。");
            enterMining(mc, player);
            return;
        }
        if (!BaritoneHook.isPathing()) {
            startPointTries++;
            if (startPointTries > 60) {
                message("走到开荒点总是失败（可能被墙/水挡住），先在跟前开挖。");
                enterMining(mc, player);
                return;
            }
            BaritoneHook.walkTo(startPointPos(), config.startPointRange);
        }
    }

    private void tickMining(Minecraft mc, LocalPlayer player, ClientLevel level) {
        if (BaritoneHook.isMining()) {
            mineIdleTicks = 0;
            mineRestarts = 0;
        } else {
            // 挖矿进程自己结束了（通常是附近找不到可挖的矿），有限次重启
            mineIdleTicks++;
            if (mineIdleTicks > 20 * 10) {
                if (mineRestarts >= 3) {
                    message("附近找不到可挖的矿石，任务暂停。换个地方后 /am start 继续。");
                    if (runHook(HookEvent.MINING_DONE, () -> stop(true))) {
                        return;
                    }
                    stop(true);
                    return;
                }
                mineRestarts++;
                mineIdleTicks = 0;
                if (!BaritoneHook.startMine(config.mineBlocks, config.quarryMode)) {
                    message("Baritone 挖矿中断，停止任务。");
                    stop(true);
                    return;
                }
            }
        }

        String reason = depositReason(player);
        if (reason == null) {
            return;
        }
        wantSparePick = config.recycle.enabled && reason.startsWith("镐");
        sparePickTried = false;
        pendingDepositReason = reason;

        if (config.chests.isEmpty() && !config.autoFindChest && (config.homeChestName == null || config.homeChestName.isBlank())) {
            message("要回箱了（" + reason + "），但还没配置箱子。用 /am chest add <名字> 对着箱子添加。");
            config.enabled = false;
            config.save();
            BaritoneHook.cancelAll();
            state = State.IDLE;
            return;
        }

        beginDeposit(reason);
    }

    /** 回箱触发：先跑本次原因对应的脚本，再跑“回箱前”脚本，最后走向箱子。 */
    private void beginDeposit(String reason) {
        recordOrigin();
        // 新的一趟回箱：分类路线从零开始排。
        depositChestName = null;
        fallbackRoute = "";
        routeVisited.clear();
        routeWarned.clear();
        Runnable walk = this::startWalkToChest;
        Runnable pre = () -> runHookOr(HookEvent.PRE_DEPOSIT, walk);
        HookEvent reasonEvent = reasonEvent(reason);
        if (reasonEvent != null) {
            runHookOr(reasonEvent, pre);
        } else {
            pre.run();
        }
    }

    /** 记下触发回箱这一刻的位置，回原位指令可以引用这些坐标。 */
    private void recordOrigin() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            return;
        }
        originPos = mc.player.blockPosition().immutable();
        originDim = mc.level.dimension().identifier().toString();
    }

    private HookEvent reasonEvent(String reason) {
        if (reason == null) {
            return null;
        }
        if (reason.startsWith("背包")) {
            return HookEvent.FULL;
        }
        if (reason.startsWith("镐")) {
            return HookEvent.LOW_PICK;
        }
        if (reason.startsWith("定时")) {
            return HookEvent.INTERVAL;
        }
        if (reason.startsWith("攒够")) {
            return HookEvent.THRESHOLD;
        }
        return null;
    }

    private void runHookOr(HookEvent event, Runnable after) {
        if (!runHook(event, after)) {
            after.run();
        }
    }

    /** 把事件挂的宏/指令/脚本放进队列；没有内容返回 false。 */
    private boolean runHook(HookEvent event, Runnable after) {
        MinerConfig.Hook hook = config.hook(event);
        if (hook == null || !hook.enabled) {
            return false;
        }
        List<String> queue = buildScriptQueue(hook);
        String macro = hook.macro == null ? "" : hook.macro.trim();
        String action = hook.action == null ? "" : hook.action.trim();
        boolean useMacro = !macro.isEmpty() && !"command".equals(action);
        boolean useCommands = !queue.isEmpty() && !"macro".equals(action);
        // 勾选的类型为空时，自动用另一种，避免事件看起来“配了但不执行”。
        if (!useMacro && !useCommands) {
            useMacro = !macro.isEmpty();
            useCommands = !queue.isEmpty();
        }
        if (!useMacro && !useCommands) {
            return false;
        }
        clearScript();
        if (useCommands) {
            scriptQueue.addAll(queue);
        }
        scriptAfter = after;
        scriptLabel = event.label;
        scriptIndex = 0;
        scriptCooldown = 0;
        scriptDoneTicks = 0;
        scriptSettleTicks = hook.settleTicks;
        scriptCommandDelayTicks = hook.commandDelayTicks;
        scriptMacro = useMacro ? macro : "";
        scriptMacroPending = useMacro;
        scriptMacroRunning = false;
        scriptBudget = 200 + scriptQueue.size() * (hook.commandDelayTicks + 5) + hook.settleTicks;
        state = State.SCRIPT;
        stateTicks = 0;
        BaritoneHook.cancelAll();
        if (useMacro && !useCommands) {
            message("执行[" + event.label + "]：跑宏「" + macro + "」。");
        } else if (useMacro) {
            message("执行[" + event.label + "]：先跑宏「" + macro + "」，再发 " + scriptQueue.size() + " 条指令。");
        } else {
            message("执行[" + event.label + "]：先发 " + scriptQueue.size() + " 条指令。");
        }
        return true;
    }

    private List<String> buildScriptQueue(MinerConfig.Hook hook) {
        List<String> queue = new ArrayList<>();
        if (hook.commands != null) {
            for (String raw : hook.commands) {
                addCommands(queue, raw);
            }
        }
        if (hook.script != null && !hook.script.isBlank()) {
            try {
                Path script = FabricLoader.getInstance().getConfigDir().resolve(hook.script.trim());
                if (Files.isRegularFile(script) && Files.size(script) <= 64 * 1024) {
                    for (String line : Files.readAllLines(script, StandardCharsets.UTF_8)) {
                        addCommands(queue, line);
                    }
                }
            } catch (Throwable t) {
                message("读脚本失败（" + hook.script + "）：" + t.getClass().getSimpleName());
            }
        }
        return queue;
    }

    private void addCommands(List<String> out, String raw) {
        if (raw == null) {
            return;
        }
        String line = raw.replace("\uFEFF", "").trim();
        if (line.isEmpty() || line.startsWith("#")) {
            return;
        }
        for (String part : line.split("\\|")) {
            String cmd = part.trim();
            if (cmd.startsWith("/")) {
                cmd = cmd.substring(1);
            }
            cmd = applyPlaceholders(cmd);
            if (!cmd.isEmpty() && cmd.length() <= 240 && out.size() < 50) {
                out.add(cmd);
            }
        }
    }

    /** 把回原位指令里的 {x}/{y}/{z}/{dim} 换成触发回箱时的位置。 */
    private String applyPlaceholders(String cmd) {
        if (originPos == null || cmd.indexOf('{') < 0) {
            return cmd;
        }
        String pos = originPos.getX() + " " + originPos.getY() + " " + originPos.getZ();
        return cmd
                .replace("{x}", String.valueOf(originPos.getX()))
                .replace("{y}", String.valueOf(originPos.getY()))
                .replace("{z}", String.valueOf(originPos.getZ()))
                .replace("{X}", String.valueOf(originPos.getX()))
                .replace("{Y}", String.valueOf(originPos.getY()))
                .replace("{Z}", String.valueOf(originPos.getZ()))
                .replace("{pos}", pos)
                .replace("{POS}", pos)
                .replace("{dim}", originDim)
                .replace("{DIM}", originDim);
    }

    private void tickScript(Minecraft mc, LocalPlayer player) {
        if (scriptMacroPending) {
            scriptMacroPending = false;
            if (MacroManager.startPlay(scriptMacro, true)) {
                scriptMacroRunning = true;
                message("[" + scriptLabel + "] 开始执行宏「" + scriptMacro + "」。");
                return;
            }
            message("[" + scriptLabel + "] 宏「" + scriptMacro + "」启动失败"
                    + (scriptQueue.isEmpty() ? "，事件结束。" : "，继续发指令。"));
        }
        if (scriptMacroRunning) {
            if (MacroManager.isPlaying()) {
                return;
            }
            scriptMacroRunning = false;
            stateTicks = 0;
            message("[" + scriptLabel + "] 宏执行结束。");
        }
        if (stateTicks > scriptBudget) {
            finishScript("脚本等待超时");
            return;
        }
        if (scriptCooldown > 0) {
            scriptCooldown--;
            return;
        }
        if (scriptIndex >= scriptQueue.size()) {
            scriptDoneTicks++;
            if (scriptDoneTicks >= Math.max(1, scriptSettleTicks)) {
                finishScript(null);
            }
            return;
        }
        String cmd = scriptQueue.get(scriptIndex++);
        try {
            if (player.connection != null) {
                player.connection.sendCommand(cmd);
                message("[" + scriptLabel + "] " + scriptIndex + "/" + scriptQueue.size() + " 已发送");
            }
        } catch (Throwable t) {
            message("[" + scriptLabel + "] 指令发送失败：" + t.getClass().getSimpleName());
        }
        scriptCooldown = Math.max(0, scriptCommandDelayTicks);
        scriptDoneTicks = 0;
    }

    private void finishScript(String note) {
        Runnable after = scriptAfter;
        String label = scriptLabel;
        clearScript();
        state = State.IDLE;
        stateTicks = 0;
        if (note != null) {
            message("[" + label + "] " + note + "，继续下一步。");
        }
        if (after != null) {
            after.run();
        }
    }

    private void clearScript() {
        if (scriptMacroRunning) {
            MacroManager.stopPlayback();
        }
        scriptQueue.clear();
        scriptIndex = 0;
        scriptCooldown = 0;
        scriptDoneTicks = 0;
        scriptBudget = 0;
        scriptAfter = null;
        scriptLabel = "";
        scriptMacro = "";
        scriptMacroPending = false;
        scriptMacroRunning = false;
        scriptSettleTicks = 20;
        scriptCommandDelayTicks = 10;
    }

    private void startWalkToChest() {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            state = State.IDLE;
            return;
        }
        LocalPlayer walker = Minecraft.getInstance().player;
        if (depositChestName == null) {
            String route = chooseRoute(walker);
            if (route == null) {
                // 走到这一步时已经没有要存的东西了，别白跑一趟。
                if (!wantSparePick) {
                    message("背包里没有需要存的物品，继续挖。");
                    resumeMining();
                    return;
                }
                route = "";
            }
            depositChestName = route;
        }
        MinerConfig.ChestEntry entry = resolveRouteChest(level, depositChestName);
        if (entry == null) {
            if (!fullChests.isEmpty()) {
                message("这轮试过的箱子都塞不下了（共 " + fullChests.size() + " 个），暂停挖矿。"
                        + "清一下箱子再 /am start；想确认是哪几个，用 /am chest check。");
            } else if (config.homeChestName != null && !config.homeChestName.isBlank()) {
                message("指定的回家箱“" + config.homeChestName + "”在配置里找不到，暂时停下。用 /am chest check 看详情。");
            } else if (config.autoFindChest) {
                message("附近 " + Math.max(1, Math.min(6, config.chestScanRadius))
                        + " 区块内没找到箱子，暂时停下。放好箱子后 /am start。");
            } else {
                message("还没有可用的箱子，暂停挖矿。先用 /am chest add <名字> 指定箱子。");
            }
            config.enabled = false;
            config.save();
            BaritoneHook.cancelAll();
            state = State.IDLE;
            return;
        }
        targetChest = entry.pos();
        ticksSinceDeposit = 0;
        walkRetries = 0;
        postDepositDone = false;
        junkPass = config.depositJunkWhenFull && pendingDepositReason.startsWith("背包只剩");
        junkWarned = false;
        state = State.WALKING;
        stateTicks = 0;
        BaritoneHook.cancelAll();
        BaritoneHook.walkTo(targetChest, config.returnRange);
        String where = depositChestName == null || depositChestName.isBlank()
                ? entry.describe()
                : "分类箱「" + depositChestName + "」" + entry.describe();
        String why = pendingDepositReason == null || pendingDepositReason.isBlank()
                ? "继续去存矿" : "准备回箱存矿（" + pendingDepositReason + "）";
        message(why + "：" + where);
        pendingDepositReason = "";
    }

    /** 这一箱存完：还有别的分类就去下一个，没有就收工回去挖。 */
    private void finishRoute(LocalPlayer player) {
        if (player == null) {
            return;
        }
        String done = depositChestName == null ? "" : depositChestName;
        routeVisited.add(done);
        player.closeContainer();
        depositChestName = null;
        if (done.isEmpty()) {
            fallbackRoute = "";
        }
        String next = chooseRoute(player);
        if (next == null || next.equals(done)) {
            closeAndResume(player);
            return;
        }
        state = State.WALKING;
        stateTicks = 0;
        startWalkToChest();
    }

    /** 按分类配置挑这一趟先送哪个箱子；返回 null 表示没有要存的了。 */
    private String chooseRoute(LocalPlayer player) {
        if (player == null) {
            return "";
        }
        boolean hasPlain = false;
        for (int i = 0; i < 36; i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (stack.isEmpty() || !shouldDeposit(player, stack)) {
                continue;
            }
            String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
            String route = config.chestForItem(id);
            if (route == null || route.isBlank()) {
                hasPlain = true;
                continue;
            }
            if (routeVisited.contains(route)) {
                continue;
            }
            MinerConfig.ChestEntry entry = config.chestByName(route);
            if (entry == null || fullChests.contains(entry.pos())) {
                continue;
            }
            return route;
        }
        if (hasPlain && !routeVisited.contains("")) {
            return "";
        }
        return null;
    }

    /** 分类箱不存在或满了就退回默认箱，别让矿石卡在背包里。 */
    private MinerConfig.ChestEntry resolveRouteChest(ClientLevel level, String chestName) {
        if (chestName != null && !chestName.isBlank()) {
            MinerConfig.ChestEntry fixed = config.chestByName(chestName);
            if (fixed != null && !fullChests.contains(fixed.pos())) {
                return fixed;
            }
            routeVisited.add(chestName);
            fallbackRoute = chestName;
            if (routeWarned.add(chestName)) {
                message("分类箱「" + chestName + "」" + (fixed == null ? "在配置里找不到" : "满了")
                        + "，这类物品这趟先送默认箱。");
            }
            depositChestName = "";
        }
        return pickChest(level);
    }

    /** 这个物品这一趟该不该存进当前箱子。 */
    private boolean routeMatches(String itemId) {
        String route = config.chestForItem(itemId);
        String cur = depositChestName == null ? "" : depositChestName;
        if (route == null || route.isBlank()) {
            // 没分类的东西只放默认箱，别混进分类箱。
            return cur.isEmpty();
        }
        if (route.equals(cur)) {
            return true;
        }
        // 分类箱不存在/满时，允许这类物品临时落到默认箱。
        return cur.isEmpty() && !fallbackRoute.isEmpty() && route.equals(fallbackRoute);
    }

    /** 背包里还有没有属于当前箱子的待存物品。 */
    private boolean hasPendingForCurrent(LocalPlayer player) {
        if (player == null) {
            return false;
        }
        for (int i = 0; i < 36; i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (stack.isEmpty() || !shouldDeposit(player, stack)) {
                continue;
            }
            if (routeMatches(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString())) {
                return true;
            }
        }
        return false;
    }

    /** 为什么该回箱了；不该回就返回 null。 */
    private String depositReason(LocalPlayer player) {
        if (config.intervalSeconds > 0 && ticksSinceDeposit >= config.intervalSeconds * 20) {
            return "定时";
        }
        if (config.depositTriggerItem != null && !config.depositTriggerItem.isEmpty()
                && config.depositTriggerCount > 0
                && countItem(player, config.depositTriggerItem) >= config.depositTriggerCount) {
            return "攒够";
        }
        boolean itemTrigger = config.depositTriggerItem != null
                && !config.depositTriggerItem.isEmpty()
                && config.depositTriggerCount > 0;
        if (config.recycle != null && config.recycle.enabled
                && (!config.chests.isEmpty() || config.autoFindChest || (config.homeChestName != null && !config.homeChestName.isBlank()))) {
            int pct = pickPercent(player);
            if (config.recycle.pickDurabilityPercent > 0 && pct >= 0 && pct <= config.recycle.pickDurabilityPercent) {
                return "镐子耐久 " + pct + "%";
            }
            // 已经指定“攒够某个物品”时，默认不再让背包空位抢先触发；
            // 否则用户设了“残骸 2 个回箱”，背包一满就会提前回家，看起来像设置没生效。
            int free = freeSlots(player);
            if (!itemTrigger && config.recycle.minFreeSlots > 0 && free >= 0 && free <= config.recycle.minFreeSlots) {
                return "背包只剩 " + free + " 格";
            }
        }
        return null;
    }

    private boolean shouldDeposit(LocalPlayer player) {
        return depositReason(player) != null;
    }

    private boolean hasPickaxe(LocalPlayer player) {
        if (player == null) {
            return true;
        }
        Inventory inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (!stack.isEmpty() && stack.getItem().getDescriptionId().contains("pickaxe")) {
                return true;
            }
        }
        return false;
    }

    // ---------------------------------------------------------------- 走路

    private void tickWalking(Minecraft mc, LocalPlayer player, ClientLevel level) {
        if (targetChest == null) {
            state = State.MINING;
            return;
        }

        if (player.distanceToSqr(Vec3.atCenterOf(targetChest)) <= (double) config.returnRange * config.returnRange + 1.0) {
            state = State.OPENING;
            stateTicks = 0;
            return;
        }

        if (!BaritoneHook.isPathing()) {
            if (stateTicks < 20) {
                return;
            }
            if (walkRetries < 2) {
                walkRetries++;
                stateTicks = 0;
                BaritoneHook.walkTo(targetChest, config.returnRange);
                return;
            }
            message("走不到箱子，换下一个。");
            if (!nextChestOrGiveUp(level)) {
                return;
            }
            return;
        }

        // 兜底：三分钟还没到，放弃这次存矿
        if (stateTicks > 20 * 180) {
            failDeposit("前往箱子超时");
        }
    }

    private boolean nextChestOrGiveUp(ClientLevel level) {
        if (depositChestName != null && !depositChestName.isBlank()) {
            routeVisited.add(depositChestName);
            fallbackRoute = depositChestName;
            message("走不到分类箱「" + depositChestName + "」，这类先送默认箱。");
            depositChestName = "";
        }
        MinerConfig.ChestEntry next = pickChest(level);
        if (next == null) {
            failDeposit("没有可用的箱子");
            return false;
        }
        targetChest = next.pos();
        walkRetries = 0;
        stateTicks = 0;
        state = State.WALKING;
        BaritoneHook.walkTo(targetChest, config.returnRange);
        return true;
    }

    // ---------------------------------------------------------------- 开箱

    private void tickOpening(Minecraft mc, LocalPlayer player, ClientLevel level) {
        if (isContainerOpen(player)) {
            state = State.DEPOSITING;
            stateTicks = 0;
            keepWarned = false;
            resetDepositState();
            return;
        }

        if (stateTicks > 20 * 10) {
            failDeposit("箱子打不开（可能被挡住或没权限）");
            return;
        }

        // 每 10 tick 点一次右键，直到容器打开
        if (stateTicks % 10 == 1 && targetChest != null) {
            Vec3 hit = Vec3.atCenterOf(targetChest);
            mc.gameMode.useItemOn(player, InteractionHand.MAIN_HAND,
                    new BlockHitResult(hit, Direction.UP, targetChest, false));
        }
    }

    // ---------------------------------------------------------------- 存矿

    private void tickDepositing(Minecraft mc, LocalPlayer player, ClientLevel level) {
        if (!isContainerOpen(player)) {
            failDeposit("箱子界面已关闭");
            return;
        }
        AbstractContainerMenu menu = player.containerMenu;

        if (stateTicks > 20 * 30) {
            message("存矿超过 30 秒，先回去挖。");
            closeAndResume(player);
            return;
        }

        // 每次点完箱子都要等服务器回一次，不能在同一个 tick 里连点，否则会被服务器当作重复操作，
        // 表现就是“放进去又被拿出来”“反复拿同一组”。
        if (depositWait > 0) {
            depositWait--;
            return;
        }

        // 留着数量的分批存，拆成几个 tick 慢慢做。
        if (reserveStage > 0) {
            tickReserve(mc, player, menu);
            return;
        }

        if (stateTicks % 2 != 0) {
            return;
        }

        // 一段时间内可存物品总数没变化，说明卡住了，早点走，不要站着干等。
        int eligible = totalEligible(player);
        if (eligible >= lastEligible) {
            noProgressTicks += 2;
        } else {
            noProgressTicks = 0;
        }
        lastEligible = eligible;
        if (noProgressTicks > 80) {
            message("存矿没有进展（服务器可能没响应，或箱子有存取限制），先回去挖。");
            closeAndResume(player);
            return;
        }

        if (moveOneStack(mc, player, menu)) {
            emptyPasses = 0;
            return;
        }

        // 这个箱子负责的物品都存完了：还有下一类就去下一个箱子，没有就正常收工。
        if (!hasPendingForCurrent(player)) {
            finishRoute(player);
            return;
        }

        // 一件都塞不进去，且界面里确实没有空位/可叠位置：这个箱子真的满了，换下一个。
        if (!menuHasAnyRoom(menu, player)) {
            if (targetChest != null) {
                fullChests.add(targetChest);
            }
            message("这个箱子打开后确实没位置了，换下一个箱子。");
            player.closeContainer();
            targetChest = null;
            walkRetries = 0;
            startWalkToChest();
            return;
        }

        if (wantSparePick && !sparePickTried) {
            sparePickTried = true;
            boolean got = takePickFromChest(mc, player, menu);
            if (got) {
                message("从箱子里拿了一把备用镐。");
                emptyPasses = 0;
            } else {
                message("箱子里没找到备用镐" + (config.recycle.continueWithoutSpare
                        ? "，先接着挖，记得手动换镐。" : "。"));
            }
            return;
        }

        emptyPasses++;
        if (emptyPasses >= 2) {
            if (!hasAnyDepositTarget(player) && !junkWarned) {
                junkWarned = true;
                message("背包里没有能存进去的东西（挖出来的方块可能不在存矿清单里）。"
                        + "想让杂方块也存，用 /am junk on，或 /am depositall 开全部入库。");
            }
            closeAndResume(player);
        }
    }

    /** 背包里有没有至少一件“该存”的东西。 */
    private boolean hasAnyDepositTarget(LocalPlayer player) {
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (!stack.isEmpty() && shouldDeposit(player, stack)) {
                return true;
            }
        }
        return false;
    }

    /** 把一件符合条件的物品快速移进箱子。 */
    private boolean moveOneStack(Minecraft mc, LocalPlayer player, AbstractContainerMenu menu) {
        for (Slot slot : menu.slots) {
            if (slot.container != player.getInventory()) {
                continue;
            }
            if (slot.getContainerSlot() >= 36) {
                continue; // 跳过盔甲与副手
            }
            if (slotSkipped.contains(slot.index)) {
                continue;
            }
            ItemStack stack = slot.getItem();
            if (stack.isEmpty()) {
                continue;
            }
            String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
            if (!routeMatches(id)) {
                continue; // 这个箱子不负责这类物品
            }
            int keep = config.keepAmount(id);
            int total = countItem(player, id);
            if (keep > 0 && total > keep) {
                int reserve = keep - (total - stack.getCount());
                if (reserve > 0 && stack.getCount() > reserve) {
                    if (beginReserve(mc, player, menu, slot, reserve)) {
                        return true;
                    }
                    continue;
                }
            }
            if (!shouldDeposit(player, stack)) {
                continue;
            }
            if (!menuHasRoom(menu, player, stack)) {
                // 这一组放不进去不代表箱子满了，继续看下一组。
                continue;
            }
            noteAttempt(slot.index);
            mc.gameMode.handleContainerInput(menu.containerId, slot.index, 0, ContainerInput.QUICK_MOVE, player);
            depositWait = 5;
            return true;
        }
        return false;
    }

    /** 同一格最多点两次；两次都没动就跳过，别在原地反复拿。 */
    private void noteAttempt(int slotIndex) {
        int n = slotAttempts.merge(slotIndex, 1, Integer::sum);
        if (n >= 2) {
            slotSkipped.add(slotIndex);
            if (!skipWarned) {
                skipWarned = true;
                message("有几组一直存不进去（服务器没响应或箱子有规则限制），这一趟先跳过。");
            }
        }
    }

    /** 背包里“该存”的物品总数，用来判断存矿有没有进展。 */
    private int totalEligible(LocalPlayer player) {
        int total = 0;
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (!stack.isEmpty() && shouldDeposit(player, stack)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    /** 保留数量：分几个 tick 做，先拿起整组，再分出要留的，最后把剩下的送进箱子。 */
    private boolean beginReserve(Minecraft mc, LocalPlayer player, AbstractContainerMenu menu,
                                 Slot source, int reserve) {
        int empty = findEmptyInventorySlot(menu, player);
        if (empty < 0) {
            if (!keepWarned) {
                keepWarned = true;
                message("背包没有空格，暂时无法留出保留数量，这组先不存。");
            }
            return false;
        }
        if (!menuHasRoom(menu, player, source.getItem())) {
            return false;
        }
        noteAttempt(source.index);
        reserveSlot = source.index;
        reserveEmpty = empty;
        reserveLeft = reserve;
        reserveStage = 1;
        depositWait = 3;
        mc.gameMode.handleContainerInput(menu.containerId, reserveSlot, 0, ContainerInput.PICKUP, player);
        return true;
    }

    private void tickReserve(Minecraft mc, LocalPlayer player, AbstractContainerMenu menu) {
        if (reserveStage == 1) {
            ItemStack carried = menu.getCarried();
            if (carried.isEmpty()) {
                // 没拿起来（可能服务器拒绝），这一趟别再折腾这组。
                slotSkipped.add(reserveSlot);
                reserveStage = 0;
                depositWait = 2;
                return;
            }
            int placed = 0;
            while (placed < reserveLeft && !menu.getCarried().isEmpty()) {
                mc.gameMode.handleContainerInput(menu.containerId, reserveEmpty, 1, ContainerInput.PICKUP, player);
                placed++;
            }
            reserveStage = 2;
            depositWait = 4;
            return;
        }
        if (reserveStage == 2) {
            if (!menu.getCarried().isEmpty()) {
                // 手里还有剩下的，放回原格，下一步再整组送箱子。
                mc.gameMode.handleContainerInput(menu.containerId, reserveSlot, 0, ContainerInput.PICKUP, player);
            }
            reserveStage = 3;
            depositWait = 4;
            return;
        }
        // stage 3：原格里剩的就是要存的部分
        mc.gameMode.handleContainerInput(menu.containerId, reserveSlot, 0, ContainerInput.QUICK_MOVE, player);
        reserveStage = 0;
        reserveSlot = -1;
        reserveEmpty = -1;
        reserveLeft = 0;
        depositWait = 6;
    }

    /** 每次开箱重新开始计数。 */
    private void resetDepositState() {
        depositWait = 0;
        reserveStage = 0;
        reserveSlot = -1;
        reserveEmpty = -1;
        reserveLeft = 0;
        noProgressTicks = 0;
        lastEligible = -1;
        slotAttempts.clear();
        slotSkipped.clear();
        skipWarned = false;
        emptyPasses = 0;
    }

    private boolean shouldDeposit(LocalPlayer player, ItemStack stack) {
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        int keep = config.keepAmount(id);
        if (keep > 0 && countItem(player, id) <= keep) {
            return false;
        }
        if (config.depositItems.contains(id)) {
            return true;
        }
        // 因为背包快满回箱：挖出来的杂方块也一起存，否则包会被圆石泥土塞死。
        if (junkPass && config.depositJunkWhenFull) {
            if (config.keepItems.contains(id)) {
                return false;
            }
            return stack.getMaxStackSize() > 1;
        }
        if (!config.depositAll) {
            return false;
        }
        if (config.keepItems.contains(id)) {
            return false;
        }
        // 不可堆叠的基本都是工具/装备/药水，留在身上
        return stack.getMaxStackSize() > 1;
    }

    private int findEmptyInventorySlot(AbstractContainerMenu menu, LocalPlayer player) {
        for (Slot slot : menu.slots) {
            if (slot.container != player.getInventory()) continue;
            if (slot.getContainerSlot() >= 36) continue;
            if (slot.getItem().isEmpty()) return slot.index;
        }
        return -1;
    }

    /** 箱子/容器里有没有空位或可叠加的空间。 */
    private boolean menuHasRoom(AbstractContainerMenu menu, LocalPlayer player, ItemStack stack) {
        for (Slot slot : menu.slots) {
            if (slot.container == player.getInventory()) continue;
            ItemStack target = slot.getItem();
            if (target.isEmpty()) return true;
            if (ItemStack.isSameItemSameComponents(target, stack) && target.getCount() < target.getMaxStackSize()) {
                return true;
            }
        }
        return false;
    }

    /** 打开的容器里还有没有位置：空格，或能和身上同类物品叠加。 */
    private boolean menuHasAnyRoom(AbstractContainerMenu menu, LocalPlayer player) {
        for (Slot slot : menu.slots) {
            if (slot.container == player.getInventory()) {
                continue;
            }
            if (slot.getItem().isEmpty()) {
                return true;
            }
        }
        for (Slot slot : menu.slots) {
            if (slot.container == player.getInventory()) {
                continue;
            }
            ItemStack target = slot.getItem();
            if (target.isEmpty() || target.getCount() >= target.getMaxStackSize()) {
                continue;
            }
            for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
                ItemStack own = player.getInventory().getItem(i);
                if (!own.isEmpty() && ItemStack.isSameItemSameComponents(own, target)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** 从打开的箱子里拿一把镐，拿到手后自动切到那一格。 */
    private boolean takePickFromChest(Minecraft mc, LocalPlayer player, AbstractContainerMenu menu) {
        MinerConfig.Recycle rc = config.recycle;
        String wantId = rc == null ? "" : rc.pickItemId;
        for (Slot slot : menu.slots) {
            if (slot.container == player.getInventory()) {
                continue;
            }
            ItemStack stack = slot.getItem();
            if (stack.isEmpty() || !stack.isDamageableItem()) {
                continue;
            }
            String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
            String path = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
            boolean match = (wantId != null && !wantId.isEmpty())
                    ? id.equals(wantId) || path.equals(wantId)
                    : path.contains("pickaxe");
            if (!match) {
                continue;
            }
            mc.gameMode.handleContainerInput(menu.containerId, slot.index, 0, ContainerInput.QUICK_MOVE, player);
            selectBestPick(player);
            return true;
        }
        return false;
    }

    /** 拿到新镐后，把快捷键切到耐久最好的那把。 */
    private void selectBestPick(LocalPlayer player) {
        Inventory inventory = player.getInventory();
        int bestSlot = -1;
        int bestLeft = -1;
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (stack.isEmpty() || !stack.isDamageableItem()) {
                continue;
            }
            if (!BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath().contains("pickaxe")) {
                continue;
            }
            int max = stack.getMaxDamage();
            if (max <= 0) {
                continue;
            }
            int left = max - stack.getDamageValue();
            if (left > bestLeft) {
                bestLeft = left;
                bestSlot = slot;
            }
        }
        if (bestSlot >= 0) {
            inventory.setSelectedSlot(bestSlot);
        }
    }

    private void closeAndResume(LocalPlayer player) {
        player.closeContainer();
        state = State.COOLDOWN;
        stateTicks = 0;
    }

    private void tickCooldown(Minecraft mc, LocalPlayer player) {
        if (stateTicks < 10) {
            return;
        }
        if (wantSparePick) {
            int pct = pickPercent(player);
            if (pct < 0) {
                message("身上已经没有镐了，自动采矿暂停。");
                wantSparePick = false;
                if (!config.recycle.continueWithoutSpare) {
                    stop(true);
                    return;
                }
            } else if (pct <= config.recycle.pickDurabilityPercent) {
                message("换镐没成功，现在这把只剩 " + pct + "%，继续挖但留意点。");
            }
            wantSparePick = false;
        }
        if (!postDepositDone) {
            postDepositDone = true;
            if (runHook(HookEvent.POST_DEPOSIT, this::resumeMining)) {
                return;
            }
        }
        resumeMining();
    }

    // ---------------------------------------------------------------- 工具

    /**
     * 回箱途中失败。自动找箱通常意味着玩家已经被传送回基地，
     * 这时不能在基地原地开挖，直接停下来等人工处理。
     */
    private void failDeposit(String reason) {
        if (config.autoFindChest || (config.homeChestName != null && !config.homeChestName.isBlank())) {
            message(reason + "，已停在原地，不会在回家点乱挖。处理好后 /am start。");
            config.enabled = false;
            config.save();
            BaritoneHook.cancelAll();
            targetChest = null;
            state = State.IDLE;
            stateTicks = 0;
            return;
        }
        message(reason + "，先继续挖矿。");
        resumeMining();
    }

    private void resumeMining() {
        targetChest = null;
        walkRetries = 0;
        mineIdleTicks = 0;
        mineRestarts = 0;
        // 新一轮挖矿，重新给每个箱子一次机会（可能已经清过了）。
        fullChests.clear();
        state = State.MINING;
        stateTicks = 0;
        BaritoneHook.startMine(config.mineBlocks, config.quarryMode);
    }

    private MinerConfig.ChestEntry pickChest(ClientLevel level) {
        if (config.homeChestName != null && !config.homeChestName.isBlank()) {
            MinerConfig.ChestEntry fixed = config.chestByName(config.homeChestName);
            if (fixed == null || fullChests.contains(fixed.pos())) {
                return null;
            }
            return fixed;
        }
        if (config.autoFindChest) {
            List<MinerConfig.ChestEntry> nearby = scanNearbyChests(level);
            if (!nearby.isEmpty()) {
                return nearby.get(0);
            }
            return null;
        }
        int size = config.chests.size();
        if (size == 0) {
            return null;
        }
        for (int i = 0; i < size; i++) {
            int index = (chestIndex + i) % size;
            MinerConfig.ChestEntry entry = config.chests.get(index);
            if (fullChests.contains(entry.pos())) {
                continue;
            }
            if (hasFreeSpace(level, entry.pos())) {
                chestIndex = (index + 1) % size;
                return entry;
            }
        }
        return null;
    }

    /**
     * 扫描玩家周围已加载区块里的容器，按距离从近到远返回还有空位的箱子/木桶/潜影盒。
     * 只读客户端区块，不写仓库索引，也不会把临时箱子写进配置。
     */
    private List<MinerConfig.ChestEntry> scanNearbyChests(ClientLevel level) {
        List<MinerConfig.ChestEntry> found = new ArrayList<>();
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return found;
        }
        int radius = Math.max(1, Math.min(6, config.chestScanRadius));
        BlockPos center = player.blockPosition();
        int pcx = center.getX() >> 4;
        int pcz = center.getZ() >> 4;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                LevelChunk chunk;
                try {
                    chunk = level.getChunkSource().getChunk(pcx + dx, pcz + dz, ChunkStatus.FULL, false);
                } catch (Throwable t) {
                    continue;
                }
                if (chunk == null) {
                    continue;
                }
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    if (!(be instanceof Container container) || !isStorageBlock(be) || !hasFreeSlot(container)) {
                        continue;
                    }
                    found.add(new MinerConfig.ChestEntry("附近箱子", be.getBlockPos()));
                }
            }
        }
        found.sort(Comparator.comparingDouble(e -> distanceSq(e.pos(), center)));
        return found;
    }

    private static boolean isStorageBlock(BlockEntity be) {
        String path = BuiltInRegistries.BLOCK.getKey(be.getBlockState().getBlock()).getPath();
        return path.contains("chest") || path.equals("barrel") || path.contains("shulker_box");
    }

    private static boolean hasFreeSlot(Container container) {
        int size;
        try {
            size = container.getContainerSize();
        } catch (Throwable t) {
            return true;
        }
        if (size <= 0) {
            return true;
        }
        try {
            for (int slot = 0; slot < size; slot++) {
                if (container.getItem(slot).isEmpty()) {
                    return true;
                }
            }
        } catch (Throwable t) {
            return true;
        }
        return false;
    }

    private static double distanceSq(BlockPos a, BlockPos b) {
        double dx = a.getX() - b.getX();
        double dy = a.getY() - b.getY();
        double dz = a.getZ() - b.getZ();
        return dx * dx + dy * dy + dz * dz;
    }

    private boolean hasFreeSpace(ClientLevel level, BlockPos pos) {
        if (!level.isLoaded(pos)) {
            // 区块还没加载：看不到箱子内容，不能当成满了，先走过去。
            return true;
        }
        BlockEntity blockEntity = level.getBlockEntity(pos);
        if (!(blockEntity instanceof Container container)) {
            return true;
        }
        return hasFreeSlot(container);
    }

    /** /am chest check：把每个箱子当前能看到的状态列出来。 */
    public String chestReport() {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            return "还没进世界。";
        }
        StringBuilder sb = new StringBuilder("箱子检查（看空位数）：");
        if (config.homeChestName != null && !config.homeChestName.isBlank()) {
            MinerConfig.ChestEntry fixed = config.chestByName(config.homeChestName);
            sb.append("\n指定回家箱“").append(config.homeChestName).append("”：")
                    .append(fixed == null ? "配置里没有这个名字" : describeChest(level, fixed.pos()));
        }
        if (config.chests.isEmpty()) {
            sb.append("\n还没有配置箱子（/am chest add <名字>）");
        }
        for (int i = 0; i < config.chests.size(); i++) {
            MinerConfig.ChestEntry entry = config.chests.get(i);
            sb.append("\n").append(i + 1).append(". ").append(entry.name).append(" ")
                    .append(describeChest(level, entry.pos()));
        }
        if (config.autoFindChest) {
            sb.append("\n自动找箱：已开（附近 ").append(Math.max(1, Math.min(6, config.chestScanRadius)))
                    .append(" 区块内最近的空箱）");
        }
        if (!fullChests.isEmpty()) {
            sb.append("\n这轮已确认塞满：").append(fullChests.size()).append(" 个");
        }
        return sb.toString();
    }

    private String describeChest(ClientLevel level, BlockPos pos) {
        String where = "(" + pos.getX() + "," + pos.getY() + "," + pos.getZ() + ")";
        if (!level.isLoaded(pos)) {
            return where + " 区块还没加载，看不到内容（不会算满）";
        }
        BlockEntity be = level.getBlockEntity(pos);
        if (be == null) {
            return where + " 没读到方块实体，可能坐标/维度不对";
        }
        String block = BuiltInRegistries.BLOCK.getKey(be.getBlockState().getBlock()).getPath();
        if (!(be instanceof Container container)) {
            return where + " 是 " + block + "，不是能存的容器";
        }
        int size = container.getContainerSize();
        int free = 0;
        for (int slot = 0; slot < size; slot++) {
            if (container.getItem(slot).isEmpty()) {
                free++;
            }
        }
        String note = free == 0 ? "（缓存显示满，开箱会再确认）" : "";
        return where + " " + block + " " + size + " 格，空 " + free + " 格" + note;
    }

    private boolean isContainerOpen(LocalPlayer player) {
        return player.containerMenu != null
                && player.containerMenu != player.inventoryMenu
                && player.containerMenu.containerId != player.inventoryMenu.containerId;
    }

    private void message(String text) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            mc.player.sendSystemMessage(Component.literal(PREFIX + text));
        }
        AutoMiner.LOGGER.info(text);
    }
}
