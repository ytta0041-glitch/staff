package id.celestiamc.staff;

import static id.celestiamc.staff.StaffPlugin.text;

import io.papermc.paper.event.player.AsyncChatEvent;
import java.io.File;
import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

final class Punishments implements CommandExecutor, Listener {
    /** until: 0 = permanen */
    record Entry(UUID target, String type, String reason, String staff, long created, long until, boolean revoked) {
        boolean active() {
            return !revoked && (until == 0 || until > System.currentTimeMillis());
        }
    }

    private static final class Menu implements InventoryHolder {
        final UUID target;
        Inventory inv;
        Menu(UUID target) { this.target = target; }
        @Override public Inventory getInventory() { return inv; }
    }

    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm").withZone(ZoneId.of("Asia/Jakarta"));

    private final StaffPlugin plugin;
    private final File file;
    private final List<Entry> entries = new CopyOnWriteArrayList<>();

    Punishments(StaffPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "punishments.yml");
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        for (Map<?, ?> m : y.getMapList("entries")) {
            entries.add(new Entry(UUID.fromString((String) m.get("target")), (String) m.get("type"),
                    (String) m.get("reason"), (String) m.get("staff"),
                    ((Number) m.get("created")).longValue(), ((Number) m.get("until")).longValue(),
                    (Boolean) m.get("revoked")));
        }
    }

    private void save() {
        List<Map<String, Object>> list = new ArrayList<>();
        for (Entry e : entries) {
            list.add(Map.of("target", e.target().toString(), "type", e.type(), "reason", e.reason(),
                    "staff", e.staff(), "created", e.created(), "until", e.until(), "revoked", e.revoked()));
        }
        YamlConfiguration y = new YamlConfiguration();
        y.set("entries", list);
        try {
            y.save(file);
        } catch (IOException ex) {
            plugin.getLogger().severe("Gagal menyimpan punishments.yml: " + ex.getMessage());
        }
    }

    private Entry active(UUID id, String type) {
        for (Entry e : entries)
            if (e.target().equals(id) && e.type().equals(type) && e.active()) return e;
        return null;
    }

    private static String until(Entry e) {
        return e.until() == 0 ? "permanen" : DATE.format(Instant.ofEpochMilli(e.until())) + " WIB";
    }

    /** -1 jika format salah, 0 jika permanen */
    private static long duration(String s) {
        if (s.equalsIgnoreCase("perm")) return 0;
        if (!s.matches("[1-9][0-9]{0,5}[smhdw]")) return -1;
        long n = Long.parseLong(s.substring(0, s.length() - 1));
        long unit = switch (s.charAt(s.length() - 1)) {
            case 's' -> 1000L;
            case 'm' -> 60_000L;
            case 'h' -> 3_600_000L;
            case 'd' -> 86_400_000L;
            default -> 604_800_000L;
        };
        return n * unit;
    }

    private void apply(CommandSender by, OfflinePlayer target, String type, long length, String reason) {
        Player online = target.getPlayer();
        if (online != null && online.hasPermission("staffplus.exempt") && by instanceof Player) {
            by.sendMessage(text("Pemain ini tidak bisa dihukum.", NamedTextColor.RED));
            return;
        }
        if (type.equals("kick") && online == null) {
            by.sendMessage(text("Pemain sedang offline.", NamedTextColor.RED));
            return;
        }
        long now = System.currentTimeMillis();
        Entry e = new Entry(target.getUniqueId(), type, reason, by.getName(), now,
                length == 0 ? 0 : now + length, type.equals("kick"));
        if (type.equals("ban") || type.equals("mute")) revoke(target.getUniqueId(), type);
        entries.add(e);
        save();
        if (online != null) {
            switch (type) {
                case "ban" -> online.kick(text("Kamu diban.\nAlasan: " + reason + "\nSampai: " + until(e), NamedTextColor.RED));
                case "kick" -> online.kick(text("Kamu dikick.\nAlasan: " + reason, NamedTextColor.RED));
                case "mute" -> online.sendMessage(text("Kamu dimute sampai " + until(e) + ". Alasan: " + reason, NamedTextColor.RED));
                default -> online.sendMessage(text("Peringatan dari staff: " + reason, NamedTextColor.YELLOW));
            }
        }
        Bukkit.broadcast(text("[Staff] " + by.getName() + " -> " + type + " " + target.getName()
                + " (" + reason + ")", NamedTextColor.GOLD), "staffplus.chat");
        if (!(by instanceof Player p && p.hasPermission("staffplus.chat")))
            by.sendMessage(text("Hukuman diberikan.", NamedTextColor.GREEN));
    }

    private boolean revoke(UUID id, String type) {
        boolean found = false;
        for (int i = 0; i < entries.size(); i++) {
            Entry e = entries.get(i);
            if (e.target().equals(id) && e.type().equals(type) && e.active()) {
                entries.set(i, new Entry(id, type, e.reason(), e.staff(), e.created(), e.until(), true));
                found = true;
            }
        }
        return found;
    }

    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        String c = cmd.getName();
        boolean temp = c.startsWith("temp");
        if (a.length < (temp ? 2 : 1)) {
            s.sendMessage(text("Pakai: /" + c + " <pemain>" + (temp ? " <30m|12h|7d>" : "") + " [alasan]", NamedTextColor.RED));
            return true;
        }
        OfflinePlayer t = Bukkit.getPlayerExact(a[0]);
        if (t == null) t = Bukkit.getOfflinePlayerIfCached(a[0]);
        if (t == null) {
            s.sendMessage(text("Pemain belum pernah masuk server.", NamedTextColor.RED));
            return true;
        }
        if (c.equals("punish")) {
            if (s instanceof Player p) openMenu(p, t);
            return true;
        }
        if (c.equals("history")) {
            s.sendMessage(text("Riwayat " + t.getName() + ":", NamedTextColor.GOLD));
            for (Entry e : entries) {
                if (!e.target().equals(t.getUniqueId())) continue;
                s.sendMessage(text(DATE.format(Instant.ofEpochMilli(e.created())) + " " + e.type() + " oleh "
                        + e.staff() + ": " + e.reason() + " (" + until(e) + (e.revoked() ? ", selesai" : "") + ")",
                        NamedTextColor.GRAY));
            }
            return true;
        }
        if (c.startsWith("un")) {
            boolean ok = revoke(t.getUniqueId(), c.substring(2));
            if (ok) save();
            s.sendMessage(text(ok ? "Hukuman dicabut." : "Tidak ada hukuman aktif.",
                    ok ? NamedTextColor.GREEN : NamedTextColor.RED));
            return true;
        }
        long length = temp ? duration(a[1]) : 0;
        if (length < 0) {
            s.sendMessage(text("Durasi salah. Contoh: 30m, 12h, 7d, 2w", NamedTextColor.RED));
            return true;
        }
        int from = temp ? 2 : 1;
        String reason = a.length > from ? String.join(" ", Arrays.copyOfRange(a, from, a.length)) : "Tanpa alasan";
        apply(s, t, temp ? c.substring(4) : c, length, reason);
        return true;
    }

    private void openMenu(Player staff, OfflinePlayer target) {
        Menu menu = new Menu(target.getUniqueId());
        menu.inv = Bukkit.createInventory(menu, 27, text("Hukum " + target.getName(), NamedTextColor.DARK_RED));
        int slot = 10;
        for (Map<?, ?> p : plugin.getConfig().getMapList("presets")) {
            if (slot >= 27) break;
            Material icon = Material.matchMaterial(String.valueOf(p.get("icon")));
            ItemStack item = new ItemStack(icon == null ? Material.PAPER : icon);
            ItemMeta meta = item.getItemMeta();
            meta.displayName(text(String.valueOf(p.get("name")), NamedTextColor.YELLOW));
            meta.lore(List.of(text(p.get("type") + " " + p.get("time"), NamedTextColor.GRAY)));
            item.setItemMeta(meta);
            menu.inv.setItem(slot++, item);
        }
        staff.openInventory(menu.inv);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Menu menu)) return;
        e.setCancelled(true);
        List<Map<?, ?>> presets = plugin.getConfig().getMapList("presets");
        int i = e.getRawSlot() - 10;
        if (i < 0 || i >= presets.size() || e.getRawSlot() >= 27) return;
        Player staff = (Player) e.getWhoClicked();
        Map<?, ?> p = presets.get(i);
        String type = String.valueOf(p.get("type"));
        long length = duration(String.valueOf(p.get("time")));
        String perm = "staffplus." + (type.equals("ban") || type.equals("mute")
                ? (length > 0 ? "temp" + type : type) : type);
        if (!List.of("ban", "mute", "kick", "warn").contains(type) || length < 0 || !staff.hasPermission(perm)) {
            staff.sendMessage(text("Tidak ada izin atau preset salah.", NamedTextColor.RED));
            return;
        }
        Bukkit.getScheduler().runTask(plugin, () -> {
            staff.closeInventory();
            apply(staff, Bukkit.getOfflinePlayer(menu.target), type, length, String.valueOf(p.get("name")));
        });
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Menu) e.setCancelled(true);
    }

    @EventHandler
    public void onPreLogin(AsyncPlayerPreLoginEvent e) {
        Entry ban = active(e.getUniqueId(), "ban");
        if (ban != null) {
            e.disallow(AsyncPlayerPreLoginEvent.Result.KICK_BANNED,
                    text("Kamu diban.\nAlasan: " + ban.reason() + "\nSampai: " + until(ban), NamedTextColor.RED));
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onChat(AsyncChatEvent e) {
        Entry mute = active(e.getPlayer().getUniqueId(), "mute");
        if (mute == null) return;
        e.setCancelled(true);
        e.getPlayer().sendMessage(text("Kamu dimute sampai " + until(mute), NamedTextColor.RED));
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommandMuted(PlayerCommandPreprocessEvent e) {
        String cmd = e.getMessage().substring(1).split(" ")[0].toLowerCase(Locale.ROOT);
        cmd = cmd.substring(cmd.indexOf(':') + 1);
        if (Set.of("msg", "tell", "w", "whisper", "r", "reply", "me").contains(cmd)
                && active(e.getPlayer().getUniqueId(), "mute") != null) {
            e.setCancelled(true);
            e.getPlayer().sendMessage(text("Kamu sedang dimute.", NamedTextColor.RED));
        }
    }
}
