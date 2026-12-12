package me.server.admintoolkit;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.HashSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class AdminToolkit extends JavaPlugin implements Listener, CommandExecutor {
    private final Set<UUID> vanished = new HashSet<>();
    private final Set<UUID> frozen = new HashSet<>();
    private final Map<UUID, Location> frozenAt = new HashMap<>();
    private final Map<UUID, Long> reportCooldown = new HashMap<>();

    private PunishmentManager punishments;
    private PermsMenu permsMenu;

    @Override
    public void onEnable() {
        punishments = new PunishmentManager(this);
        permsMenu = new PermsMenu(this);
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getPluginManager().registerEvents(punishments, this);
        getServer().getPluginManager().registerEvents(permsMenu, this);
        for (String name : new String[]{"vanish", "freeze", "sc", "report", "tps"}) {
            getCommand(name).setExecutor(this);
        }
        punishments.register();
        permsMenu.register();
    }

    public Set<UUID> vanished() { return vanished; }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player joined = event.getPlayer();
        permsMenu.apply(joined);
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (vanished.contains(other.getUniqueId()) && !other.equals(joined)
                    && !joined.hasPermission("admintoolkit.staff")) {
                joined.hidePlayer(this, other);
            }
        }
        if (punishments.activeMute(joined.getUniqueId()) != null) {
            joined.sendMessage(Component.text("Вы в муте: "
                    + punishments.activeMute(joined.getUniqueId()), NamedTextColor.RED));
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        vanished.remove(id);
        frozen.remove(id);
        frozenAt.remove(id);
    }

    @EventHandler
    public void onMove(PlayerMoveEvent event) {
        Player p = event.getPlayer();
        if (!frozen.contains(p.getUniqueId())) return;
        Location at = frozenAt.get(p.getUniqueId());
        if (at == null) { frozenAt.put(p.getUniqueId(), p.getLocation()); return; }
        if (event.getTo() != null && (event.getTo().getX() != at.getX()
                || event.getTo().getZ() != at.getZ())) {
            event.setTo(at);
        }
    }

    @EventHandler
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player p && frozen.contains(p.getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onBreak(BlockBreakEvent event) {
        if (frozen.contains(event.getPlayer().getUniqueId())) event.setCancelled(true);
    }

    @EventHandler
    public void onPlace(BlockPlaceEvent event) {
        if (frozen.contains(event.getPlayer().getUniqueId())) event.setCancelled(true);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        switch (command.getName()) {
            case "vanish": return vanish(sender);
            case "freeze": return freeze(sender, args);
            case "sc": return staffChat(sender, args);
            case "report": return report(sender, args);
            case "tps": return tps(sender);
            default: return false;
        }
    }

    private boolean vanish(CommandSender sender) {
        if (!(sender instanceof Player p)) { sender.sendMessage("Только в игре."); return true; }
        if (!p.hasPermission("admintoolkit.staff")) { p.sendMessage("Нет прав."); return true; }
        UUID id = p.getUniqueId();
        if (vanished.remove(id)) {
            for (Player other : Bukkit.getOnlinePlayers()) other.showPlayer(this, p);
            p.sendMessage(Component.text("Вы снова видимы.", NamedTextColor.GREEN));
        } else {
            vanished.add(id);
            for (Player other : Bukkit.getOnlinePlayers()) {
                if (!other.hasPermission("admintoolkit.staff")) other.hidePlayer(this, p);
            }
            p.sendMessage(Component.text("Вы невидимы для игроков.", NamedTextColor.GRAY));
        }
        return true;
    }

    private boolean freeze(CommandSender sender, String[] args) {
        if (!sender.hasPermission("admintoolkit.staff")) { sender.sendMessage("Нет прав."); return true; }
        if (args.length < 1) { sender.sendMessage("/freeze <ник>"); return true; }
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null) { sender.sendMessage("Игрок не в сети."); return true; }
        UUID id = target.getUniqueId();
        if (frozen.remove(id)) {
            frozenAt.remove(id);
            sender.sendMessage(Component.text(target.getName() + " разморожен.", NamedTextColor.GREEN));
            target.sendMessage(Component.text("Вас разморозили.", NamedTextColor.GREEN));
        } else {
            frozen.add(id);
            frozenAt.put(id, target.getLocation());
            sender.sendMessage(Component.text(target.getName() + " заморожен.", NamedTextColor.YELLOW));
            target.sendMessage(Component.text("Вас заморозил администратор, не выключайте игру.",
                    NamedTextColor.RED));
        }
        return true;
    }

    private boolean staffChat(CommandSender sender, String[] args) {
        if (!sender.hasPermission("admintoolkit.staff")) { sender.sendMessage("Нет прав."); return true; }
        if (args.length < 1) { sender.sendMessage("/sc <сообщение>"); return true; }
        String text = String.join(" ", args);
        Component out = Component.text("[STAFF] " + sender.getName() + ": " + text, NamedTextColor.LIGHT_PURPLE);
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.hasPermission("admintoolkit.staff")) p.sendMessage(out);
        }
        Bukkit.getConsoleSender().sendMessage(out);
        return true;
    }

    private boolean report(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p)) { sender.sendMessage("Только в игре."); return true; }
        if (args.length < 2) { p.sendMessage("/report <ник> <причина>"); return true; }
        long now = System.currentTimeMillis();
        long last = reportCooldown.getOrDefault(p.getUniqueId(), 0L);
        if (now - last < 30_000) { p.sendMessage("Подождите перед следующей жалобой."); return true; }
        reportCooldown.put(p.getUniqueId(), now);
        String reason = String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length));
        Component out = Component.text("[REPORT] " + p.getName() + " жалуется на " + args[0]
                + ": " + reason, NamedTextColor.RED);
        for (Player staff : Bukkit.getOnlinePlayers()) {
            if (staff.hasPermission("admintoolkit.staff")) staff.sendMessage(out);
        }
        Bukkit.getConsoleSender().sendMessage(out);
        p.sendMessage(Component.text("Жалоба отправлена администрации.", NamedTextColor.GREEN));
        return true;
    }

    private boolean tps(CommandSender sender) {
        double[] t = Bukkit.getTPS();
        double mspt = Bukkit.getAverageTickTime();
        Runtime rt = Runtime.getRuntime();
        long usedMb = (rt.totalMemory() - rt.freeMemory()) / 1024 / 1024;
        long maxMb = rt.maxMemory() / 1024 / 1024;
        sender.sendMessage("TPS (1м/5м/15м): " + String.format("%.1f / %.1f / %.1f", t[0], t[1], t[2]));
        sender.sendMessage("Время тика: " + String.format("%.1f мс", mspt));
        sender.sendMessage("Игроков онлайн: " + Bukkit.getOnlinePlayers().size());
        sender.sendMessage("Память: " + usedMb + " / " + maxMb + " МБ");
        return true;
    }
}
