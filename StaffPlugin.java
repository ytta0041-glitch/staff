package id.celestiamc.staff;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.plugin.java.JavaPlugin;

public final class StaffPlugin extends JavaPlugin {
    private Punishments punishments;
    private StaffMode staffMode;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        punishments = new Punishments(this);
        staffMode = new StaffMode(this);
        getServer().getPluginManager().registerEvents(punishments, this);
        getServer().getPluginManager().registerEvents(staffMode, this);
        for (String c : new String[]{"staff", "vanish", "freeze", "invsee", "sc"})
            getCommand(c).setExecutor(staffMode);
        for (String c : new String[]{"punish", "ban", "tempban", "unban", "mute", "tempmute",
                "unmute", "kick", "warn", "history"})
            getCommand(c).setExecutor(punishments);
    }

    @Override
    public void onDisable() {
        if (staffMode != null) staffMode.shutdown();
    }

    static Component text(String s, NamedTextColor color) {
        return Component.text(s, color);
    }
}
