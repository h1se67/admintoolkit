package me.server.admintoolkit;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import io.papermc.paper.event.player.AsyncChatEvent;
import org.bukkit.event.player.PlayerLoginEvent;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Хранит баны/муты/варны в punishments.yml и выдаёт их по /history. */
public final class PunishmentManager implements Listener, CommandExecutor {
    private final AdminToolkit plugin;
    private final File file;
    private final YamlConfiguration data;
    private static final SimpleDateFormat FORMAT = new SimpleDateFormat("dd.MM.yyyy HH:mm");

    public PunishmentManager(AdminToolkit plugin) {
        this.plugin = plugin;
        plugin.getDataFolder().mkdirs();
        this.file = new File(plugin.getDataFolder(), "punishments.yml");
        this.data = YamlConfiguration.loadConfiguration(file);
    }

    public void register() {
        for (String name : new String[]{"ban", "unban", "mute", "unmute", "warn", "kick", "history"}) {
            plugin.getCommand(name).setExecutor(this);
        }
    }

    private void save() {
        try { data.save(file); } catch (IOException e) { plugin.getLogger().warning(e.getMessage()); }
    }

    private UUID resolve(String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) return online.getUniqueId();
        return Bukkit.getOfflinePlayer(name).getUniqueId();
    }

    /** seconds <= 0 значит навсегда. */
    private void add(UUID id, String name, String type, String reason, String staff, long seconds) {
        List<Map<?, ?>> list = new ArrayList<>(data.getMapList(id.toString()));
        Map<String, Object> entry = new java.util.LinkedHashMap<>();
        entry.put("type", type);
        entry.put("name", name);
        entry.put("reason", reason);
        entry.put("staff", staff);
        entry.put("date", FORMAT.format(new Date()));
        entry.put("until", seconds <= 0 ? -1L : System.currentTimeMillis() + seconds * 1000L);
        entry.put("active", true);
        list.add(entry);
        data.set(id.toString(), list);
        save();
    }

    private String active(UUID id, String type) {
        for (Map<?, ?> entry : data.getMapList(id.toString())) {
            if (!type.equals(entry.get("type")) || !Boolean.TRUE.equals(entry.get("active"))) continue;
            long until = ((Number) entry.get("until")).longValue();
            if (until > 0 && until < System.currentTimeMillis()) continue;
            String reason = String.valueOf(entry.get("reason"));
            return until < 0 ? reason + " (навсегда)" : reason + " (до " + FORMAT.format(new Date(until)) + ")";
        }
        return null;
    }

    public String activeMute(UUID id) { return active(id, "mute"); }

    private void clear(UUID id, String type) {
        List<Map<?, ?>> list = new ArrayList<>(data.getMapList(id.toString()));
        for (Map<?, ?> raw : list) {
            if (type.equals(raw.get("type"))) {
                @SuppressWarnings("unchecked") Map<String, Object> entry = (Map<String, Object>) raw;
                entry.put("active", false);
            }
        }
        data.set(id.toString(), list);
        save();
    }

    /** "1ч", "30м", "7д" -> секунды; без суффикса или нераспознанное -> -1 (навсегда). */
    private long parseDuration(String s) {
        try {
            char unit = s.charAt(s.length() - 1);
            long amount = Long.parseLong(s.substring(0, s.length() - 1));
            return switch (unit) {
                case 'м' -> amount * 60;
                case 'ч' -> amount * 3600;
                case 'д' -> amount * 86400;
                default -> -1;
            };
        } catch (Exception e) { return -1; }
    }

    @EventHandler
    public void onLogin(PlayerLoginEvent event) {
        String reason = active(event.getPlayer().getUniqueId(), "ban");
        if (reason != null) {
            event.disallow(PlayerLoginEvent.Result.KICK_BANNED,
                    Component.text("Вы забанены: " + reason));
        }
    }

    @EventHandler
    public void onChat(AsyncChatEvent event) {
        String reason = activeMute(event.getPlayer().getUniqueId());
        if (reason != null) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(Component.text("Вы в муте: " + reason, NamedTextColor.RED));
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        boolean isHistory = command.getName().equals("history");
        String required = isHistory ? "admintoolkit.staff" : "admintoolkit.punish";
        if (!sender.hasPermission(required)) {
            sender.sendMessage("Нет прав.");
            return true;
        }
        if (args.length < 1) { sender.sendMessage("Укажите ник."); return true; }
        String name = args[0];
        UUID id = resolve(name);
        switch (command.getName()) {
            case "ban", "mute" -> {
                if (args.length < 2) { sender.sendMessage("Укажите причину."); return true; }
                long seconds; String reason;
                long maybe = parseDuration(args[1]);
                if (maybe > 0 && args.length > 2) {
                    seconds = maybe;
                    reason = String.join(" ", java.util.Arrays.copyOfRange(args, 2, args.length));
                } else {
                    seconds = -1;
                    reason = String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length));
                }
                add(id, name, command.getName(), reason, sender.getName(), seconds);
                sender.sendMessage(name + (command.getName().equals("ban") ? " забанен: " : " в муте: ") + reason);
                Player online = Bukkit.getPlayerExact(name);
                if (online != null && command.getName().equals("ban")) {
                    online.kick(Component.text("Вы забанены: " + reason));
                }
            }
            case "unban" -> { clear(id, "ban"); sender.sendMessage(name + " разбанен."); }
            case "unmute" -> { clear(id, "mute"); sender.sendMessage(name + " размучен."); }
            case "warn" -> {
                if (args.length < 2) { sender.sendMessage("Укажите причину."); return true; }
                String reason = String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length));
                add(id, name, "warn", reason, sender.getName(), -1);
                sender.sendMessage(name + " предупреждён: " + reason);
                Player online = Bukkit.getPlayerExact(name);
                if (online != null) online.sendMessage(Component.text("Предупреждение: " + reason, NamedTextColor.YELLOW));
            }
            case "kick" -> {
                String reason = args.length > 1
                        ? String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length)) : "без причины";
                add(id, name, "kick", reason, sender.getName(), -1);
                Player online = Bukkit.getPlayerExact(name);
                if (online != null) online.kick(Component.text("Вы кикнуты: " + reason));
                sender.sendMessage(name + " кикнут: " + reason);
            }
            case "history" -> {
                List<Map<?, ?>> list = data.getMapList(id.toString());
                if (list.isEmpty()) { sender.sendMessage("Наказаний не найдено."); return true; }
                sender.sendMessage("--- История " + name + " ---");
                for (Map<?, ?> entry : list) {
                    sender.sendMessage(entry.get("date") + " [" + entry.get("type") + "] "
                            + entry.get("reason") + " — выдал " + entry.get("staff")
                            + (Boolean.TRUE.equals(entry.get("active")) ? "" : " (снято)"));
                }
            }
            default -> { return false; }
        }
        return true;
    }
}
