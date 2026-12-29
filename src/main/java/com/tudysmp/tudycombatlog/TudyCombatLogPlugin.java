package com.tudysmp.tudycombatlog;

import com.tudysmp.tudycombatlog.util.UpdateChecker;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class TudyCombatLogPlugin extends JavaPlugin implements TabExecutor, Listener {

    private static final MiniMessage MM = MiniMessage.miniMessage();

    private YamlConfiguration messagesConfig;
    private final Map<UUID, Long> combatUntil = new ConcurrentHashMap<>();
    private final Map<UUID, BossBar> activeBars = new ConcurrentHashMap<>();
    private ScheduledTask tickTask;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        getConfig().options().copyDefaults(true);
        saveConfig();
        reloadMessages();

        getServer().getPluginManager().registerEvents(this, this);

        PluginCommand cmd = getCommand("tudycombatlog");
        if (cmd != null) {
            cmd.setExecutor(this);
            cmd.setTabCompleter(this);
        }

        this.tickTask = getServer().getGlobalRegionScheduler().runAtFixedRate(this, task -> tickCombat(), 5L, 5L);

        new UpdateChecker(this).checkAsync();
        getComponentLogger().info(Component.text("TudyCombatLog başarıyla yüklendi!", NamedTextColor.AQUA));
    }

    @Override
    public void onDisable() {
        if (tickTask != null) {
            tickTask.cancel();
            tickTask = null;
        }
        for (Map.Entry<UUID, BossBar> entry : activeBars.entrySet()) {
            Player p = Bukkit.getPlayer(entry.getKey());
            if (p != null) {
                p.hideBossBar(entry.getValue());
            }
        }
        activeBars.clear();
        combatUntil.clear();
    }

    private void reloadMessages() {
        ensureLocaleFile("en");
        ensureLocaleFile("tr");
        String locale = getConfig().getString("locale", "en").trim().toLowerCase(Locale.ROOT);
        Path path = getDataPath().resolve("locale").resolve("messages_" + locale + ".yml");
        if (!Files.isRegularFile(path)) {
            path = getDataPath().resolve("locale").resolve("messages_en.yml");
        }
        this.messagesConfig = YamlConfiguration.loadConfiguration(path.toFile());
    }

    private void ensureLocaleFile(String code) {
        String resource = "locale/messages_" + code + ".yml";
        Path path = getDataPath().resolve("locale").resolve("messages_" + code + ".yml");
        if (!Files.isRegularFile(path)) {
            try {
                if (getResource(resource) != null) {
                    saveResource(resource, false);
                }
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    public boolean isInCombat(UUID uuid) {
        Long until = combatUntil.get(uuid);
        return until != null && until > System.currentTimeMillis();
    }

    public long getRemainingSeconds(UUID uuid) {
        Long until = combatUntil.get(uuid);
        if (until == null) return 0L;
        long rem = until - System.currentTimeMillis();
        return rem > 0L ? (rem + 999L) / 1000L : 0L;
    }

    private long getDurationMillis() {
        return Math.max(1L, getConfig().getLong("combat.duration-seconds", 15L)) * 1000L;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player victim)) {
            return;
        }
        if (event.getFinalDamage() <= 0.0) {
            return;
        }
        Player attacker = resolveAttacker(event.getDamager());
        if (attacker == null || attacker.getUniqueId().equals(victim.getUniqueId())) {
            return;
        }

        tagPlayer(attacker);
        tagPlayer(victim);
    }

    private Player resolveAttacker(Entity damager) {
        if (damager instanceof Player p) {
            return p;
        }
        if (damager instanceof Projectile proj && proj.getShooter() instanceof Player shooter) {
            return shooter;
        }
        return null;
    }

    private void tagPlayer(Player player) {
        if (player.hasPermission("tudycombatlog.bypass")) {
            return;
        }
        long durationMs = getDurationMillis();
        long now = System.currentTimeMillis();
        boolean wasInCombat = isInCombat(player.getUniqueId());
        combatUntil.put(player.getUniqueId(), now + durationMs);
        if (!wasInCombat) {
            long secs = (durationMs + 999L) / 1000L;
            send(player, "combat-start", Placeholder.unparsed("seconds", String.valueOf(secs)));
        }
    }

    private void tickCombat() {
        if (combatUntil.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        long totalMs = getDurationMillis();
        String timerType = messagesConfig.getString("messages.combat-timer.type", "BOTH").trim().toUpperCase(Locale.ROOT);
        String timerRaw = messagesConfig.getString("messages.combat-timer.text", "<gray>Savaşta · <aqua><seconds> sn</aqua></gray>");

        for (UUID uuid : Set.copyOf(combatUntil.keySet())) {
            Long until = combatUntil.get(uuid);
            if (until == null) continue;
            Player player = Bukkit.getPlayer(uuid);
            if (player == null || !player.isOnline()) {
                clearCombat(uuid, null);
                continue;
            }
            long remainingMs = until - now;
            if (remainingMs <= 0L) {
                clearCombat(uuid, player);
                send(player, "combat-end");
                continue;
            }

            boolean showTimer = isCombatTimerEnabled(uuid);
            if (!showTimer) {
                BossBar existing = activeBars.remove(uuid);
                if (existing != null) {
                    player.hideBossBar(existing);
                }
                continue;
            }

            long remainingSec = (remainingMs + 999L) / 1000L;
            Component label = MM.deserialize(timerRaw, Placeholder.unparsed("seconds", String.valueOf(remainingSec)));
            float progress = Math.max(0.0f, Math.min(1.0f, (float) remainingMs / (float) totalMs));

            if ("ACTIONBAR".equals(timerType) || "BOTH".equals(timerType)) {
                player.sendActionBar(label);
            }
            if ("BOSSBAR".equals(timerType) || "BOTH".equals(timerType)) {
                BossBar bar = activeBars.computeIfAbsent(uuid, id -> {
                    BossBar created = BossBar.bossBar(label, progress, resolveBarColor(), resolveBarOverlay());
                    player.showBossBar(created);
                    return created;
                });
                bar.name(label);
                bar.progress(progress);
            }
        }
    }

    private boolean isCombatTimerEnabled(UUID uuid) {
        org.bukkit.plugin.Plugin settings = Bukkit.getPluginManager().getPlugin("TudySettings");
        if (settings == null || !settings.isEnabled()) return true;
        try {
            java.lang.reflect.Method m = settings.getClass().getMethod("isCombatTimerEnabled", UUID.class);
            Object res = m.invoke(settings, uuid);
            return !(res instanceof Boolean b) || b;
        } catch (ReflectiveOperationException ignored) {
            return true;
        }
    }

    private void clearCombat(UUID uuid, @Nullable Player player) {
        combatUntil.remove(uuid);
        BossBar bar = activeBars.remove(uuid);
        if (bar != null && player != null) {
            player.hideBossBar(bar);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();
        if (!isInCombat(uuid)) {
            clearCombat(uuid, player);
            return;
        }
        clearCombat(uuid, player);
        if (getConfig().getBoolean("combat.kill-on-quit", true) && !player.isDead()) {
            player.setHealth(0.0);
            if (getConfig().getBoolean("combat.broadcast-combat-log", true)) {
                for (Player online : Bukkit.getOnlinePlayers()) {
                    if (!online.getUniqueId().equals(uuid)) {
                        send(online, "combat-logged", Placeholder.unparsed("player", player.getName()));
                    }
                }
            }
        }
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        Player player = event.getPlayer();
        clearCombat(player.getUniqueId(), player);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommandPreprocess(PlayerCommandPreprocessEvent event) {
        Player player = event.getPlayer();
        if (player.hasPermission("tudycombatlog.bypass") || !isInCombat(player.getUniqueId())) {
            return;
        }
        String raw = event.getMessage().trim();
        if (!raw.startsWith("/")) return;
        String baseCmd = raw.substring(1).split("\\s+", 2)[0].toLowerCase(Locale.ROOT);
        if (baseCmd.contains(":")) {
            baseCmd = baseCmd.substring(baseCmd.indexOf(':') + 1);
        }

        Set<String> blocked = new HashSet<>();
        for (String s : getConfig().getStringList("combat.blocked-commands")) {
            blocked.add(s.trim().toLowerCase(Locale.ROOT));
        }
        if (blocked.contains(baseCmd)) {
            event.setCancelled(true);
            long remSec = Math.max(1L, (combatUntil.getOrDefault(player.getUniqueId(), 0L) - System.currentTimeMillis() + 999L) / 1000L);
            send(player, "command-blocked", Placeholder.unparsed("seconds", String.valueOf(remSec)));
        }
    }

    private BossBar.Color resolveBarColor() {
        String raw = getConfig().getString("combat.bossbar-color", "BLUE").trim().toUpperCase(Locale.ROOT);
        try {
            return BossBar.Color.valueOf(raw);
        } catch (IllegalArgumentException e) {
            return BossBar.Color.BLUE;
        }
    }

    private BossBar.Overlay resolveBarOverlay() {
        String raw = getConfig().getString("combat.bossbar-overlay", "PROGRESS").trim().toUpperCase(Locale.ROOT);
        try {
            return BossBar.Overlay.valueOf(raw);
        } catch (IllegalArgumentException e) {
            return BossBar.Overlay.PROGRESS;
        }
    }

    private void send(CommandSender sender, String key, TagResolver... resolvers) {
        String base = "messages." + key;
        String type = messagesConfig.getString(base + ".type", "CHAT").trim().toUpperCase(Locale.ROOT);
        String textRaw = messagesConfig.getString(base + ".text", "");
        if (textRaw == null || textRaw.isBlank()) return;
        Component comp = MM.deserialize(textRaw, resolvers);
        if (!(sender instanceof Player player)) {
            sender.sendMessage(comp);
            return;
        }
        switch (type) {
            case "ACTIONBAR" -> player.sendActionBar(comp);
            case "TITLE" -> {
                String sub = messagesConfig.getString(base + ".subtitle", "");
                player.showTitle(Title.title(comp, MM.deserialize(sub != null ? sub : "", resolvers),
                        Title.Times.times(Duration.ofMillis(200), Duration.ofMillis(1800), Duration.ofMillis(300))));
            }
            default -> player.sendMessage(comp);
        }
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!sender.hasPermission("tudycombatlog.admin")) {
            send(sender, "no-permission");
            return true;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
            reloadConfig();
            reloadMessages();
            send(sender, "reloaded");
            return true;
        }
        sender.sendMessage(MM.deserialize("<gray>Kullanım: <white>/tudycombatlog reload</white></gray>"));
        return true;
    }

    @Override
    public @Nullable List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (args.length == 1 && sender.hasPermission("tudycombatlog.admin")) {
            return "reload".startsWith(args[0].toLowerCase(Locale.ROOT)) ? List.of("reload") : List.of();
        }
        return List.of();
    }
}
