package me.server.admintoolkit;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.permissions.Permission;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Свой упрощённый менеджер прав: находит все права, зарегистрированные
 * установленными плагинами (из их plugin.yml), и выдаёт их конкретному
 * игроку через меню, без групп и наследования. Если на сервере уже стоит
 * полноценный плагин прав (LuckPerms и т. п.), лучше управлять правами там,
 * а это меню использовать только для быстрых точечных выдач — одновременное
 * управление одним и тем же правом в двух местах может конфликтовать.
 */
public final class PermsMenu implements Listener, CommandExecutor {
    private final AdminToolkit plugin;
    private final File file;
    private final YamlConfiguration data;
    private final Map<UUID, org.bukkit.permissions.PermissionAttachment> attachments = new HashMap<>();

    public PermsMenu(AdminToolkit plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "grants.yml");
        this.data = YamlConfiguration.loadConfiguration(file);
    }

    public void register() { plugin.getCommand("perms").setExecutor(this); }

    private void save() {
        try { data.save(file); } catch (IOException e) { plugin.getLogger().warning(e.getMessage()); }
    }

    private String key(String node) { return node.replace('.', '_'); }

    /** Накладывает на игрока сохранённые выдачи — вызывается при входе. */
    public void apply(Player p) {
        var attachment = p.addAttachment(plugin);
        attachments.put(p.getUniqueId(), attachment);
        var section = data.getConfigurationSection(p.getUniqueId().toString());
        if (section == null) return;
        for (String storedKey : section.getKeys(false)) {
            String node = storedKey.replace('_', '.');
            attachment.setPermission(node, section.getBoolean(storedKey));
        }
    }

    private void setGrant(Player target, String node, Boolean value) {
        String path = target.getUniqueId() + "." + key(node);
        if (value == null) data.set(path, null);
        else data.set(path, value);
        save();
        var attachment = attachments.get(target.getUniqueId());
        if (attachment == null) return;
        if (value == null) attachment.unsetPermission(node);
        else attachment.setPermission(node, value);
    }

    private List<String> allPermissionNodes(String filter) {
        List<String> nodes = new ArrayList<>();
        for (Permission perm : Bukkit.getPluginManager().getPermissions()) {
            if (filter == null || perm.getName().toLowerCase(java.util.Locale.ROOT).contains(filter)) {
                nodes.add(perm.getName());
            }
        }
        nodes.sort(Comparator.naturalOrder());
        return nodes;
    }

    private static final class Menu implements InventoryHolder {
        Inventory inventory;
        UUID target;
        int page;
        List<String> nodes;
        @Override public Inventory getInventory() { return inventory; }
    }

    private void open(Player viewer, UUID target, int page, List<String> nodes) {
        Menu menu = new Menu();
        menu.target = target; menu.page = page; menu.nodes = nodes;
        String name = Bukkit.getOfflinePlayer(target).getName();
        menu.inventory = Bukkit.createInventory(menu, 54,
                Component.text("Права: " + name + " (стр. " + (page + 1) + ")"));
        var section = data.getConfigurationSection(target.toString());
        for (int i = 0; i < 45 && page * 45 + i < nodes.size(); i++) {
            String node = nodes.get(page * 45 + i);
            Boolean value = section != null && section.contains(key(node)) ? section.getBoolean(key(node)) : null;
            Material material = value == null ? Material.GRAY_DYE : value ? Material.LIME_DYE : Material.RED_DYE;
            ItemStack item = new ItemStack(material);
            String state = value == null ? "по умолчанию" : value ? "выдано" : "запрещено";
            item.editMeta(meta -> {
                meta.displayName(Component.text(node, NamedTextColor.YELLOW));
                meta.lore(List.of(
                        Component.text("Статус: " + state, NamedTextColor.GRAY),
                        Component.text("ЛКМ — выдать", NamedTextColor.GREEN),
                        Component.text("ПКМ — запретить", NamedTextColor.RED),
                        Component.text("Shift+ЛКМ — сбросить", NamedTextColor.GRAY)));
            });
            menu.inventory.setItem(i, item);
        }
        if (page > 0) menu.inventory.setItem(45, simple(Material.ARROW, "Назад"));
        if ((page + 1) * 45 < nodes.size()) menu.inventory.setItem(53, simple(Material.ARROW, "Вперёд"));
        menu.inventory.setItem(49, simple(Material.BARRIER, "Всего прав на сервере: " + nodes.size()));
        viewer.openInventory(menu.inventory);
    }

    private ItemStack simple(Material material, String name) {
        ItemStack item = new ItemStack(material);
        item.editMeta(meta -> meta.displayName(Component.text(name, NamedTextColor.WHITE)));
        return item;
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof Menu menu)) return;
        event.setCancelled(true);
        if (event.getClickedInventory() == null
                || !event.getClickedInventory().equals(event.getView().getTopInventory())) {
            return; // клик по своему инвентарю игрока — просто блокируем, меню не трогаем
        }
        Player viewer = (Player) event.getWhoClicked();
        if (!viewer.hasPermission("admintoolkit.perms")) return;
        int slot = event.getRawSlot();
        Player target = Bukkit.getPlayer(menu.target);
        if (slot == 45 && menu.page > 0) { open(viewer, menu.target, menu.page - 1, menu.nodes); return; }
        if (slot == 53) { open(viewer, menu.target, menu.page + 1, menu.nodes); return; }
        int index = menu.page * 45 + slot;
        if (slot < 0 || slot >= 45 || index >= menu.nodes.size()) return;
        String node = menu.nodes.get(index);
        if (target != null) {
            if (event.isShiftClick()) setGrant(target, node, null);
            else if (event.isRightClick()) setGrant(target, node, false);
            else setGrant(target, node, true);
        } else {
            // офлайн-игрок: пишем напрямую в файл, применится при следующем входе
            String path = menu.target + "." + key(node);
            if (event.isShiftClick()) data.set(path, null);
            else data.set(path, !event.isRightClick());
            save();
        }
        Bukkit.getScheduler().runTask(plugin, () -> open(viewer, menu.target, menu.page, menu.nodes));
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof Menu) event.setCancelled(true);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player viewer)) { sender.sendMessage("Только в игре."); return true; }
        if (!viewer.hasPermission("admintoolkit.perms")) { viewer.sendMessage("Нет прав."); return true; }
        if (args.length < 1) { viewer.sendMessage("/perms <ник> [фильтр]"); return true; }
        UUID target = Bukkit.getOfflinePlayer(args[0]).getUniqueId();
        String filter = args.length > 1 ? args[1].toLowerCase(java.util.Locale.ROOT) : null;
        List<String> nodes = allPermissionNodes(filter);
        if (nodes.isEmpty()) { viewer.sendMessage("Прав не найдено."); return true; }
        open(viewer, target, 0, nodes);
        return true;
    }
}
