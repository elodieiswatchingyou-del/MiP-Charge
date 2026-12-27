package com.enigma.charge;

import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

public final class MiPCharge extends JavaPlugin implements Listener, CommandExecutor {
    private static final int[] SLOTS = {10, 11, 12, 14, 15, 16};
    private final Map<Integer, Location> terminals = new HashMap<>();
    private final Map<UUID, Inventory> viewers = new HashMap<>();
    private final Set<UUID> participants = new LinkedHashSet<>();
    private final Random random = new Random();
    private final DateTimeFormatter timeFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private int terminal = 1, miniStage = 1;
    private int[] sequence = new int[3];
    private int inputIndex = 0;
    private boolean running = false, showing = false, waitingForNext = false;
    private long transitionDeadline = 0L;
    private BukkitTask transitionTask;
    private String lastSuccess = "暂无成功记录";

    @Override public void onEnable() {
        saveDefaultConfig();
        loadTerminals();
        lastSuccess = getConfig().getString("last-success", "暂无成功记录");
        Objects.requireNonNull(getCommand("charge")).setExecutor(this);
        getServer().getPluginManager().registerEvents(this, this);
        getLogger().info("MiP-Charge enabled.");
    }

    @Override public void onDisable() {
        if (transitionTask != null) transitionTask.cancel();
        viewers.clear();
    }

    private void loadTerminals() {
        terminals.clear();
        for (int i = 1; i <= 4; i++) {
            String raw = getConfig().getString("terminals." + i);
            if (raw == null) continue;
            String[] p = raw.split(",", 4);
            if (p.length != 4) continue;
            World w = Bukkit.getWorld(p[0]);
            if (w == null) continue;
            try { terminals.put(i, new Location(w, Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3]))); }
            catch (NumberFormatException ignored) {}
        }
    }

    private void saveTerminal(int id, Location l) {
        getConfig().set("terminals." + id, l.getWorld().getName() + "," + l.getBlockX() + "," + l.getBlockY() + "," + l.getBlockZ());
        saveConfig();
        terminals.put(id, l.getBlock().getLocation());
    }

    @EventHandler(ignoreCancelled = true)
    public void onTerminalInteract(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getClickedBlock() == null) return;
        int id = terminalAt(e.getClickedBlock().getLocation());
        if (id == 0) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        boolean newlyStarted = false;
        boolean beginAfterOpen = false;
        if (!running) {
            if (id != 1) { p.sendMessage("§e[充能系统] 当前终端尚未开放，请从1号终端开始。"); return; }
            startChallenge(p);
            newlyStarted = true;
        }
        if (waitingForNext) {
            if (id != terminal) { p.sendMessage("§e[充能系统] 当前终端尚未开放，请等待前序充能完成。"); return; }
            if (System.currentTimeMillis() > transitionDeadline) { fail("未能在规定时间内启动下一终端。"); return; }
            cancelTransition();
            waitingForNext = false;
            p.sendMessage("§a[充能系统] 下一终端已接入。");
            beginAfterOpen = true;
        } else if (id != terminal) {
            p.sendMessage("§e[充能系统] 当前开放终端为 " + terminal + " 号，请勿操作其他终端。");
            return;
        }
        participants.add(p.getUniqueId());
        openGame(p);
        if (newlyStarted || beginAfterOpen) beginMiniStage();
    }

    private int terminalAt(Location l) {
        for (var entry : terminals.entrySet()) if (sameBlock(entry.getValue(), l)) return entry.getKey();
        return 0;
    }
    private boolean sameBlock(Location a, Location b) {
        return a.getWorld().equals(b.getWorld()) && a.getBlockX()==b.getBlockX() && a.getBlockY()==b.getBlockY() && a.getBlockZ()==b.getBlockZ();
    }

    private void startChallenge(Player p) {
        running = true; terminal = 1; miniStage = 1; inputIndex = 0; waitingForNext = false;
        participants.clear(); participants.add(p.getUniqueId());
        broadcast("§b[充能系统] 四组终端充能程序启动。请按提示完成记忆序列。");
    }

    // Available memory nodes: terminal 1 = 3, terminals 2-3 = 4, terminal 4 = 5.
    private int choicesFor(int round) { return switch (round) { case 1 -> 3; case 2,3 -> 4; default -> 5; }; }

    private void beginMiniStage() {
        if (!running) return;
        int count = choicesFor(terminal);
        for (int i=0;i<3;i++) sequence[i] = random.nextInt(count);
        inputIndex = 0; showing = true;
        broadcast("§b[充能系统] 终端 " + terminal + " / 阶段 " + miniStage + "：请记忆显示的方块顺序。");
        refreshAll();
        showSequence(0);
    }

    private void showSequence(int index) {
        if (!running) return;
        if (index >= sequence.length) {
            showing = false;
            broadcast("§a[充能系统] 序列显示完毕，请依次点击对应方块。");
            refreshAll();
            return;
        }
        int selected = sequence[index];
        for (Inventory inv : viewers.values()) paint(inv, selected, true);
        Bukkit.getScheduler().runTaskLater(this, () -> {
            for (Inventory inv : viewers.values()) paint(inv, selected, false);
            Bukkit.getScheduler().runTaskLater(this, () -> showSequence(index + 1), 8L);
        }, 12L);
    }

    private void paint(Inventory inv, int selected, boolean lit) {
        if (inv == null || !isOurInventory(inv)) return;
        int count = choicesFor(terminal);
        for (int i=0;i<count;i++) {
            Material mat = lit && i == selected ? Material.GLOWSTONE : blockMaterial(i);
            inv.setItem(SLOTS[i], item(mat, lit && i == selected ? "§e◆ 信号 ◆" : "§f记忆节点 " + (i+1), "§7按显示顺序点击"));
        }
    }

    private Material blockMaterial(int i) {
        return switch (i) {
            case 0 -> Material.RED_CONCRETE; case 1 -> Material.BLUE_CONCRETE;
            case 2 -> Material.GREEN_CONCRETE; case 3 -> Material.YELLOW_CONCRETE;
            case 4 -> Material.PURPLE_CONCRETE; default -> Material.ORANGE_CONCRETE;
        };
    }

    private void openGame(Player p) {
        Inventory inv = Bukkit.createInventory(null, 27, "§0MiP 终端 " + terminal + " 充能");
        viewers.put(p.getUniqueId(), inv);
        refresh(inv);
        p.openInventory(inv);
    }

    private void refreshAll() { for (Inventory inv : viewers.values()) refresh(inv); }
    private void refresh(Inventory inv) {
        inv.clear();
        inv.setItem(4, item(Material.CLOCK, "§b终端 " + terminal + " / 阶段 " + miniStage, "§7全队共享同一组序列", "§7进度：" + inputIndex + "/3"));
        inv.setItem(22, item(Material.PAPER, showing ? "§e请观察信号" : "§a请按顺序输入", "§7操作任意一个记忆节点"));
        int count = choicesFor(terminal);
        for (int i=0;i<count;i++) inv.setItem(SLOTS[i], item(blockMaterial(i), "§f记忆节点 " + (i+1), "§7点击此节点"));
    }
    private boolean isOurInventory(Inventory inv) { return viewers.containsValue(inv); }
    private ItemStack item(Material material, String name, String... lore) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        meta.setDisplayName(name);
        meta.setLore(Arrays.asList(lore));
        stack.setItemMeta(meta);
        return stack;
    }

    @EventHandler public void onClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) return;
        Inventory inv = e.getView().getTopInventory();
        if (!isOurInventory(inv)) return;
        e.setCancelled(true);
        if (e.getClickedInventory() != inv || e.getRawSlot() < 0 || e.getRawSlot() >= inv.getSize()) return;
        if (!running || waitingForNext || showing) { p.sendMessage("§e[充能系统] 当前不可输入，请等待信号显示完成。"); return; }
        int chosen = -1;
        for (int i=0;i<choicesFor(terminal);i++) if (SLOTS[i] == e.getRawSlot()) chosen = i;
        if (chosen < 0) return;
        participants.add(p.getUniqueId());
        if (chosen != sequence[inputIndex]) { fail("输入错误，充能程序已中止。"); return; }
        inputIndex++;
        p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.8f, 1.4f);
        if (inputIndex < 3) { refreshAll(); return; }
        if (miniStage < 3) {
            miniStage++;
            beginMiniStage();
        } else if (terminal < 4) {
            terminal++;
            waitingForNext = true;
            transitionDeadline = System.currentTimeMillis() + 5000L;
            broadcast("§a[充能系统] 终端 " + (terminal-1) + " 充能完成。下一终端已开放，请在5秒内启动。");
            refreshAll();
            transitionTask = Bukkit.getScheduler().runTaskLater(this, () -> {
                if (running && waitingForNext) fail("下一终端未在5秒内启动，充能失败。");
            }, 100L);
        } else {
            succeed();
        }
    }

    @EventHandler public void onClose(InventoryCloseEvent e) {
        if (e.getPlayer() instanceof Player p) viewers.remove(p.getUniqueId());
    }

    private void succeed() {
        String names = participants.stream().map(Bukkit::getOfflinePlayer).map(OfflinePlayer::getName).filter(Objects::nonNull).distinct().reduce((a,b)->a+", "+b).orElse("未知");
        lastSuccess = "完成时间：" + LocalDateTime.now().format(timeFormat) + "；参与者：" + names + "；结果：四组终端全部充能成功。";
        getConfig().set("last-success", lastSuccess); saveConfig();
        broadcast("§a§l[充能系统] 四组终端全部充能成功！充能程序完成。");
        for (Player admin : Bukkit.getOnlinePlayers()) if (admin.hasPermission("mipcharge.admin")) admin.sendMessage("§6[MiP-Charge] 最新成功记录：" + lastSuccess);
        resetState(false);
    }

    private void fail(String reason) {
        broadcast("§c[充能系统] " + reason + " 已重置，请从1号终端重新开始。");
        resetState(true);
    }

    private void resetState(boolean closeInventories) {
        cancelTransition();
        running = false; showing = false; waitingForNext = false;
        terminal = 1; miniStage = 1; inputIndex = 0; participants.clear();
        if (closeInventories) for (Player p : Bukkit.getOnlinePlayers()) if (viewers.containsKey(p.getUniqueId())) p.closeInventory();
        viewers.clear();
    }
    private void cancelTransition() { if (transitionTask != null) { transitionTask.cancel(); transitionTask = null; } }
    private void broadcast(String msg) { Bukkit.broadcastMessage(msg); }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("mipcharge.admin")) { sender.sendMessage("§c你没有权限执行此命令。"); return true; }
        if (args.length == 0) { sender.sendMessage("§e/charge bind <1-4> | unbind <1-4> | status | reset | last"); return true; }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "bind" -> {
                if (!(sender instanceof Player p) || args.length != 2) { sender.sendMessage("§c用法：/charge bind <1-4>（玩家执行并看向方块）"); return true; }
                int id = parseId(args[1]); if (id == 0) { sender.sendMessage("§c终端编号必须为1-4。"); return true; }
                Block b = p.getTargetBlockExact(6);
                if (b == null) { sender.sendMessage("§c请在6格范围内看向一个方块。"); return true; }
                saveTerminal(id, b.getLocation()); sender.sendMessage("§a已将 " + id + " 号终端绑定到 " + b.getWorld().getName() + " " + b.getX()+","+b.getY()+","+b.getZ());
            }
            case "unbind" -> {
                if (args.length != 2) { sender.sendMessage("§c用法：/charge unbind <1-4>"); return true; }
                int id = parseId(args[1]); if (id == 0) { sender.sendMessage("§c终端编号必须为1-4。"); return true; }
                terminals.remove(id); getConfig().set("terminals."+id, null); saveConfig(); sender.sendMessage("§a已解除 " + id + " 号终端绑定。");
            }
            case "status" -> {
                sender.sendMessage("§b§l[MiP-Charge] 终端状态");
                for (int i=1;i<=4;i++) { Location l=terminals.get(i); sender.sendMessage("§7"+i+"号终端： "+(l==null?"§c未绑定":"§a"+l.getWorld().getName()+" "+l.getBlockX()+","+l.getBlockY()+","+l.getBlockZ())); }
                sender.sendMessage("§7挑战状态：" + (running ? "§a进行中（终端"+terminal+"，阶段"+miniStage+"）" : "§e待启动"));
                if (waitingForNext) sender.sendMessage("§7下一终端剩余：" + Math.max(0, (transitionDeadline-System.currentTimeMillis()+999)/1000) + "秒");
            }
            case "reset" -> { resetState(true); sender.sendMessage("§a充能状态已强制重置。"); }
            case "last" -> sender.sendMessage("§6[MiP-Charge] " + lastSuccess);
            default -> sender.sendMessage("§e/charge bind <1-4> | unbind <1-4> | status | reset | last");
        }
        return true;
    }
    private int parseId(String s) { try { int i=Integer.parseInt(s); return i>=1&&i<=4?i:0; } catch (NumberFormatException ex) { return 0; } }
}