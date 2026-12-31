package id.celestiamc.staff;

import static id.celestiamc.staff.StaffPlugin.text;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

final class StaffMode implements CommandExecutor, Listener {
    private final StaffPlugin plugin;
    private final NamespacedKey toolKey;
    private final Set<UUID> inMode = new HashSet<>();
    private final Set<UUID> vanished = new HashSet<>();
    private final Set<UUID> frozen = new HashSet<>();
    private final Set<UUID> inspecting = new HashSet<>();

    StaffMode(StaffPlugin plugin) {
        this.plugin = plugin;
        this.toolKey = new NamespacedKey(plugin, "tool");
    }

    void shutdown() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (inspecting.contains(p.getUniqueId())) p.closeInventory();
            if (inMode.contains(p.getUniqueId())) disable(p);
            else if (vanished.contains(p.getUniqueId())) setVanish(p, false);
        }
    }

    private File stateFile(Player p) {
        return new File(plugin.getDataFolder(), "state/" + p.getUniqueId() + ".yml");
    }

    private void enable(Player p) {
        p.closeInventory();
        YamlConfiguration y = new YamlConfiguration();
        y.set("inventory", Arrays.asList(p.getInventory().getContents()));
        y.set("gamemode", p.getGameMode().name());
        y.set("location", p.getLocation());
        y.set("allowFlight", p.getAllowFlight());
        y.set("invulnerable", p.isInvulnerable());
        try {
            y.save(stateFile(p));
        } catch (IOException ex) {
            p.sendMessage(text("Gagal menyimpan inventory, staff mode dibatalkan.", NamedTextColor.RED));
            return;
        }
        inMode.add(p.getUniqueId());
        p.getInventory().clear();
        p.setGameMode(GameMode.SURVIVAL);
        p.setAllowFlight(true);
        p.setFlying(true);
        p.setInvulnerable(true);
        p.getInventory().setItem(0, tool(Material.COMPASS, "random", "Teleport Acak"));
        p.getInventory().setItem(1, tool(Material.BOOK, "invsee", "Cek Inventory"));
        p.getInventory().setItem(2, tool(Material.PACKED_ICE, "freeze", "Freeze"));
        p.getInventory().setItem(3, tool(Material.IRON_AXE, "punish", "Menu Hukuman"));
        p.getInventory().setItem(7, tool(Material.LIME_DYE, "vanish", "Vanish On/Off"));
        p.getInventory().setItem(8, tool(Material.BARRIER, "exit", "Keluar Staff Mode"));
        setVanish(p, true);
        p.sendMessage(text("Staff mode aktif.", NamedTextColor.GREEN));
    }

    private void disable(Player p) {
        File f = stateFile(p);
        if (!f.exists()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        p.closeInventory();
        p.getInventory().clear();
        p.getInventory().setContents(y.getList("inventory", List.of()).toArray(new ItemStack[0]));
        if (y.getLocation("location") != null) p.teleport(y.getLocation("location"));
        p.setGameMode(GameMode.valueOf(y.getString("gamemode", "SURVIVAL")));
        p.setAllowFlight(y.getBoolean("allowFlight"));
        p.setInvulnerable(y.getBoolean("invulnerable"));
        p.setFallDistance(0);
        setVanish(p, false);
        inMode.remove(p.getUniqueId());
        if (!f.delete()) plugin.getLogger().warning("Tidak bisa menghapus " + f.getName());
        p.sendMessage(text("Staff mode nonaktif.", NamedTextColor.YELLOW));
    }

    private ItemStack tool(Material m, String id, String name) {
        ItemStack item = new ItemStack(m);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(text(name, NamedTextColor.AQUA));
        meta.getPersistentDataContainer().set(toolKey, PersistentDataType.STRING, id);
        item.setItemMeta(meta);
        return item;
    }

    private String toolId(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        return item.getItemMeta().getPersistentDataContainer().get(toolKey, PersistentDataType.STRING);
    }

    private void setVanish(Player p, boolean on) {
        if (on) vanished.add(p.getUniqueId());
        else vanished.remove(p.getUniqueId());
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (other.equals(p)) continue;
            if (on && !other.hasPermission("staffplus.see")) other.hidePlayer(plugin, p);
            else other.showPlayer(plugin, p);
        }
    }

    private void toggleFreeze(Player by, Player t) {
        if (frozen.remove(t.getUniqueId())) {
            t.sendMessage(text("Kamu sudah tidak dibekukan.", NamedTextColor.GREEN));
            by.sendMessage(text(t.getName() + " dilepas.", NamedTextColor.GREEN));
        } else if (t.hasPermission("staffplus.exempt")) {
            by.sendMessage(text("Pemain ini tidak bisa dibekukan.", NamedTextColor.RED));
        } else {
            frozen.add(t.getUniqueId());
            t.closeInventory();
            t.sendMessage(text("Kamu dibekukan staff. Jangan keluar server, ikuti instruksi staff.", NamedTextColor.RED));
            by.sendMessage(text(t.getName() + " dibekukan.", NamedTextColor.AQUA));
        }
    }

    private void invsee(Player staff, Player target) {
        if (staff.equals(target)) return;
        staff.openInventory(target.getInventory());
        inspecting.add(staff.getUniqueId());
    }

    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        if (!(s instanceof Player p)) {
            s.sendMessage("Hanya untuk pemain.");
            return true;
        }
        switch (cmd.getName()) {
            case "staff" -> {
                if (inMode.contains(p.getUniqueId())) disable(p);
                else enable(p);
            }
            case "vanish" -> {
                boolean on = !vanished.contains(p.getUniqueId());
                setVanish(p, on);
                p.sendMessage(text("Vanish " + (on ? "aktif" : "nonaktif"), NamedTextColor.GRAY));
            }
            case "sc" -> Bukkit.broadcast(text("[StaffChat] " + p.getName() + ": " + String.join(" ", a),
                    NamedTextColor.LIGHT_PURPLE), "staffplus.chat");
            default -> {
                Player t = a.length > 0 ? Bukkit.getPlayerExact(a[0]) : null;
                if (t == null) p.sendMessage(text("Pemain tidak online.", NamedTextColor.RED));
                else if (cmd.getName().equals("freeze")) toggleFreeze(p, t);
                else invsee(p, t);
            }
        }
        return true;
    }

    private boolean locked(Player p) {
        return inMode.contains(p.getUniqueId()) || frozen.contains(p.getUniqueId());
    }

    @EventHandler
    public void onUse(PlayerInteractEvent e) {
        Player p = e.getPlayer();
        if (!locked(p)) return;
        e.setCancelled(true);
        if (e.getHand() != EquipmentSlot.HAND || e.getAction() == Action.PHYSICAL || !inMode.contains(p.getUniqueId())) return;
        String id = toolId(e.getItem());
        if (id == null) return;
        switch (id) {
            case "random" -> {
                List<Player> list = new ArrayList<>(Bukkit.getOnlinePlayers());
                list.removeIf(o -> o.equals(p) || inMode.contains(o.getUniqueId()));
                if (!list.isEmpty()) p.teleport(list.get(ThreadLocalRandom.current().nextInt(list.size())));
            }
            case "vanish" -> p.performCommand("vanish");
            case "exit" -> Bukkit.getScheduler().runTask(plugin, () -> disable(p));
            default -> p.sendMessage(text("Klik kanan pada pemain.", NamedTextColor.GRAY));
        }
    }

    @EventHandler
    public void onUseEntity(PlayerInteractEntityEvent e) {
        Player p = e.getPlayer();
        if (!locked(p)) return;
        e.setCancelled(true);
        if (e.getHand() != EquipmentSlot.HAND || !inMode.contains(p.getUniqueId())
                || !(e.getRightClicked() instanceof Player t)) return;
        String id = toolId(p.getInventory().getItemInMainHand());
        if (id == null) return;
        if (id.equals("freeze") && p.hasPermission("staffplus.freeze")) toggleFreeze(p, t);
        if (id.equals("invsee") && p.hasPermission("staffplus.invsee")) invsee(p, t);
        if (id.equals("punish") && p.hasPermission("staffplus.punish")) p.performCommand("punish " + t.getName());
    }

    @EventHandler
    public void onArmorStand(PlayerArmorStandManipulateEvent e) {
        if (locked(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        Player p = (Player) e.getWhoClicked();
        if (locked(p) || (inspecting.contains(p.getUniqueId()) && !p.hasPermission("staffplus.invsee.edit")))
            e.setCancelled(true);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        Player p = (Player) e.getWhoClicked();
        if (locked(p) || (inspecting.contains(p.getUniqueId()) && !p.hasPermission("staffplus.invsee.edit")))
            e.setCancelled(true);
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        inspecting.remove(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent e) {
        if (locked(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler
    public void onSwap(PlayerSwapHandItemsEvent e) {
        if (locked(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler
    public void onPickup(EntityPickupItemEvent e) {
        if (e.getEntity() instanceof Player p && locked(p)) e.setCancelled(true);
    }

    @EventHandler
    public void onBreak(BlockBreakEvent e) {
        if (locked(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler
    public void onPlace(BlockPlaceEvent e) {
        if (locked(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler
    public void onAttack(EntityDamageByEntityEvent e) {
        if (e.getDamager() instanceof Player p && locked(p)) e.setCancelled(true);
    }

    @EventHandler
    public void onDamage(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p && locked(p)) e.setCancelled(true);
    }

    @EventHandler
    public void onTarget(EntityTargetEvent e) {
        if (e.getTarget() instanceof Player p && vanished.contains(p.getUniqueId())) e.setCancelled(true);
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        if (!inMode.contains(e.getEntity().getUniqueId())) return;
        e.setKeepInventory(true);
        e.getDrops().clear();
    }

    @EventHandler
    public void onMove(PlayerMoveEvent e) {
        if (frozen.contains(e.getPlayer().getUniqueId()) && e.hasChangedPosition()) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onCommandFrozen(PlayerCommandPreprocessEvent e) {
        if (!frozen.contains(e.getPlayer().getUniqueId())) return;
        String cmd = e.getMessage().split(" ")[0].toLowerCase(Locale.ROOT);
        if (!cmd.equals("/msg") && !cmd.equals("/r")) e.setCancelled(true);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        // pulihkan inventory jika server sempat crash saat staff mode
        if (stateFile(p).exists()) disable(p);
        for (Player other : Bukkit.getOnlinePlayers())
            if (vanished.contains(other.getUniqueId()) && !p.hasPermission("staffplus.see"))
                p.hidePlayer(plugin, other);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        // tutup inventory yang sedang dilihat staff
        for (Player viewer : Bukkit.getOnlinePlayers())
            if (inspecting.contains(viewer.getUniqueId())
                    && viewer.getOpenInventory().getTopInventory().getHolder() == p)
                viewer.closeInventory();
        if (inMode.contains(p.getUniqueId())) disable(p);
        vanished.remove(p.getUniqueId());
        if (frozen.contains(p.getUniqueId()))
            Bukkit.broadcast(text(p.getName() + " keluar saat dibekukan!", NamedTextColor.RED), "staffplus.chat");
    }
}
