package tw.tsukieru.guildraid;

import net.milkbowl.vault.economy.Economy;
import org.bukkit.entity.Player;
import org.bukkit.plugin.RegisteredServiceProvider;

public final class EconomyService {
    private final GuildRaidPlugin plugin;
    private Economy economy;

    public EconomyService(GuildRaidPlugin plugin) {
        this.plugin = plugin;
        hook();
    }

    private void hook() {
        if (!plugin.getConfig().getBoolean("bank.use-vault", true)) return;
        if (plugin.getServer().getPluginManager().getPlugin("Vault") == null) return;
        RegisteredServiceProvider<Economy> registration = plugin.getServer().getServicesManager().getRegistration(Economy.class);
        if (registration != null) economy = registration.getProvider();
    }

    public boolean available() { return economy != null; }
    public double balance(Player p) { return economy == null ? 0D : economy.getBalance(p); }
    public String getCurrency(double amount) { return economy == null ? String.format("%.2f", amount) : economy.format(amount); }
    public boolean withdraw(Player p, double amount) {
        amount = Guild.quantize(amount);
        return economy != null && Double.isFinite(amount) && amount > 0
                && economy.withdrawPlayer(p, amount).transactionSuccess();
    }
    public boolean deposit(Player p, double amount) {
        amount = Guild.quantize(amount);
        return economy != null && Double.isFinite(amount) && amount > 0
                && economy.depositPlayer(p, amount).transactionSuccess();
    }
}
