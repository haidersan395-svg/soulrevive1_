package com.example.soulrevive;

import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.command.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.util.*;

public final class SoulRevive extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {
    private final Map<UUID, Integer> deaths = new HashMap<>();
    private final Set<UUID> waiting = new HashSet<>();
    private final Map<UUID, Location> deathLocations = new HashMap<>();
    private final Set<UUID> processing = new HashSet<>();
    private final Map<String, SoulTeam> teams = new HashMap<>();
    private final Map<UUID, String> invitations = new HashMap<>();
    private final Set<UUID> teamCreationDisabled = new HashSet<>();
    private final Set<UUID> teamChatEnabled = new HashSet<>();
    private final Set<UUID> globallyHiddenTargets = new HashSet<>();
    private boolean teamsPrivate;
    private Scoreboard scoreboard;

    private static final class SoulTeam {
        String name;
        ChatColor color;
        UUID leader;
        final Set<UUID> members = new HashSet<>();
        final Set<UUID> banned = new HashSet<>();
        final Set<UUID> muted = new HashSet<>();
        SoulTeam(String name, ChatColor color, UUID leader) {
            this.name = name; this.color = color; this.leader = leader; members.add(leader);
        }
    }

    @Override public void onEnable() {
        saveDefaultConfig();
        loadData();
        scoreboard = Bukkit.getScoreboardManager().getMainScoreboard();
        getServer().getPluginManager().registerEvents(this, this);
        Objects.requireNonNull(getCommand("soul")).setExecutor(this);
        Objects.requireNonNull(getCommand("team")).setExecutor(this);
        Objects.requireNonNull(getCommand("soul")).setTabCompleter(this);
        Objects.requireNonNull(getCommand("team")).setTabCompleter(this);
        for (Player p : Bukkit.getOnlinePlayers()) refreshName(p);
        new BukkitRunnable() { @Override public void run() { scanSoulFires(); } }.runTaskTimer(this, 2L, 2L);
        String green = "\u001B[32m", reset = "\u001B[0m";
        System.out.println(green + "+--------------------------------------------+");
        System.out.println("|          SOUL REVIVE PLUGIN                |");
        System.out.println("|            by _Nitozs0                    |");
        System.out.println("|       SOUL REVIVAL + TEAM SYSTEM          |");
        System.out.println("+--------------------------------------------+" + reset);
    }

    @Override public void onDisable() { saveData(); }

    private void loadData() {
        if (!getDataFolder().exists()) getDataFolder().mkdirs();
        var file = new org.bukkit.configuration.file.YamlConfiguration();
        try { file.load(new java.io.File(getDataFolder(), "data.yml")); } catch (Exception ignored) { }
        for (String key : file.getConfigurationSection("deaths") == null ? Collections.<String>emptySet() : file.getConfigurationSection("deaths").getKeys(false)) {
            try { deaths.put(UUID.fromString(key), file.getInt("deaths." + key)); } catch (IllegalArgumentException ignored) { }
        }
        teamsPrivate = file.getBoolean("teams-private", false);
        for (String key : file.getStringList("creation-disabled")) try { teamCreationDisabled.add(UUID.fromString(key)); } catch (IllegalArgumentException ignored) { }
        if (file.getConfigurationSection("teams") != null) for (String key : file.getConfigurationSection("teams").getKeys(false)) {
            String path = "teams." + key;
            try {
                UUID leader = UUID.fromString(file.getString(path + ".leader"));
                ChatColor color = ChatColor.valueOf(file.getString(path + ".color", "WHITE"));
                SoulTeam t = new SoulTeam(file.getString(path + ".name", key), color, leader);
                t.members.clear();
                for (String s : file.getStringList(path + ".members")) try { t.members.add(UUID.fromString(s)); } catch (IllegalArgumentException ignored) { }
                t.banned.clear();
                for (String s : file.getStringList(path + ".banned")) try { t.banned.add(UUID.fromString(s)); } catch (IllegalArgumentException ignored) { }
                t.muted.clear();
                for (String s : file.getStringList(path + ".muted")) try { t.muted.add(UUID.fromString(s)); } catch (IllegalArgumentException ignored) { }
                if (t.members.contains(leader)) teams.put(key.toLowerCase(Locale.ROOT), t);
            } catch (Exception ignored) { }
        }
    }

    private void saveData() {
        var file = new org.bukkit.configuration.file.YamlConfiguration();
        for (var e : deaths.entrySet()) file.set("deaths." + e.getKey(), e.getValue());
        file.set("teams-private", teamsPrivate);
        file.set("creation-disabled", teamCreationDisabled.stream().map(UUID::toString).toList());
        for (var e : teams.entrySet()) {
            String p = "teams." + e.getKey(); SoulTeam t = e.getValue();
            file.set(p + ".name", t.name); file.set(p + ".color", t.color.name()); file.set(p + ".leader", t.leader.toString());
            file.set(p + ".members", t.members.stream().map(UUID::toString).toList());
            file.set(p + ".banned", t.banned.stream().map(UUID::toString).toList());
            file.set(p + ".muted", t.muted.stream().map(UUID::toString).toList());
        }
        try { file.save(new java.io.File(getDataFolder(), "data.yml")); } catch (Exception ex) { getLogger().severe("Could not save data.yml: " + ex.getMessage()); }
    }

    @EventHandler public void onDeath(PlayerDeathEvent event) {
        Player p = event.getEntity(); UUID id = p.getUniqueId();
        int count = deaths.getOrDefault(id, 0) + 1; deaths.put(id, count);
        Location loc = p.getLocation().clone(); deathLocations.put(id, loc);
        if (getConfig().getBoolean("auto-drop-player-head", true)) {
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            SkullMeta meta = (SkullMeta) head.getItemMeta();
            if (meta != null) { meta.setOwningPlayer(p); head.setItemMeta(meta); loc.getWorld().dropItemNaturally(loc, head); }
        }
        if (count >= 3 && getConfig().getBoolean("permanent-ban-on-third-death", true)) {
            waiting.remove(id); processing.remove(id);
            Bukkit.getScheduler().runTask(this, () -> {
                Bukkit.getBanList(BanList.Type.NAME).addBan(p.getName(), "Third death - SoulRevive", null, "_Nitozs0");
                p.kickPlayer(ChatColor.RED + "You have used both revives. Third death = ban.");
            });
            return;
        }
        waiting.add(id);
        p.sendMessage(ChatColor.AQUA + "You are now awaiting revival (Spectator).");
        p.sendMessage(ChatColor.YELLOW + (count == 1 ? "Offering: your PLAYER HEAD + HEAVY CORE at SOUL FIRE." : "Offering: your PLAYER HEAD + NETHERITE BLOCK at SOUL FIRE."));
        p.sendMessage(ChatColor.GRAY + "A teammate or an operator can perform the revival.");
        saveData();
    }

    @EventHandler public void onRespawn(PlayerRespawnEvent event) {
        UUID id = event.getPlayer().getUniqueId(); if (!waiting.contains(id)) return;
        Location death = deathLocations.get(id); if (death != null && death.getWorld() != null) event.setRespawnLocation(death);
        Bukkit.getScheduler().runTask(this, () -> { Player p = event.getPlayer(); if (p.isOnline() && waiting.contains(id) && getConfig().getBoolean("spectator-on-death", true)) p.setGameMode(GameMode.SPECTATOR); });
    }

    @EventHandler public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer(); refreshName(p);
        if (waiting.contains(p.getUniqueId())) Bukkit.getScheduler().runTask(this, () -> p.setGameMode(GameMode.SPECTATOR));
        applyHideRules(p);
    }
    @EventHandler public void onQuit(PlayerQuitEvent event) { teamChatEnabled.remove(event.getPlayer().getUniqueId()); saveData(); }

    @EventHandler public void onChat(AsyncPlayerChatEvent event) {
        Player p = event.getPlayer(); SoulTeam t = getTeam(p.getUniqueId());
        if (t == null || !teamChatEnabled.contains(p.getUniqueId())) return;
        event.setCancelled(true);
        if (t.muted.contains(p.getUniqueId())) { p.sendMessage(ChatColor.RED + "Your team chat permission is muted."); return; }
        String message = event.getMessage();
        for (UUID id : t.members) { Player member = Bukkit.getPlayer(id); if (member != null) member.sendMessage(ChatColor.GRAY + "[" + t.color + t.name + ChatColor.GRAY + "] " + p.getName() + ": " + message); }
    }

    private void scanSoulFires() {
        if (waiting.isEmpty()) return;
        for (World world : Bukkit.getWorlds()) for (Entity entity : world.getEntities()) {
            if (!(entity instanceof Item headItem) || !headItem.isValid() || headItem.getItemStack().getType() != Material.PLAYER_HEAD) continue;
            Location fire = findSoulFire(headItem.getLocation()); if (fire == null) continue;
            UUID owner = getHeadOwner(headItem.getItemStack());
            if (owner == null || !waiting.contains(owner) || processing.contains(owner)) continue;
            Player dead = Bukkit.getPlayer(owner); if (dead == null || !dead.isOnline()) continue;
            // Revival is allowed only when the dead player belongs to a team, or when an operator is nearby.
            SoulTeam team = getTeam(owner);
            boolean operatorNearby = world.getNearbyEntities(fire.clone().add(.5,.5,.5), 5, 5, 5).stream().filter(Player.class::isInstance).map(Player.class::cast).anyMatch(Player::isOp);
            if (team == null && !operatorNearby) continue;
            Material offering = deaths.getOrDefault(owner, 0) == 1 ? Material.HEAVY_CORE : Material.NETHERITE_BLOCK;
            Item partner = findOffering(world, fire, offering, headItem.getUniqueId()); if (partner == null) continue;
            boolean teammateNearby = team != null && world.getNearbyEntities(fire.clone().add(.5,.5,.5), 5, 5, 5).stream().filter(Player.class::isInstance).map(Player.class::cast).anyMatch(pl -> team.members.contains(pl.getUniqueId()));
            if (!operatorNearby && !teammateNearby) continue;
            processing.add(owner); consumeOne(headItem); consumeOne(partner); revive(dead, fire);
        }
    }

    private Location findSoulFire(Location loc) {
        World w = loc.getWorld(); if (w == null) return null;
        for (int y = loc.getBlockY() - 1; y <= loc.getBlockY() + 1; y++) { Block b = w.getBlockAt(loc.getBlockX(), y, loc.getBlockZ()); if (b.getType() == Material.SOUL_FIRE) return b.getLocation(); }
        return null;
    }
    private Item findOffering(World world, Location fire, Material type, UUID except) {
        for (Entity e : world.getNearbyEntities(fire.clone().add(.5,.5,.5), 1.5, 1.5, 1.5)) if (e instanceof Item item && !item.getUniqueId().equals(except) && item.isValid() && item.getItemStack().getType() == type) return item;
        return null;
    }
    private UUID getHeadOwner(ItemStack stack) { if (!(stack.getItemMeta() instanceof SkullMeta meta)) return null; OfflinePlayer owner = meta.getOwningPlayer(); return owner == null ? null : owner.getUniqueId(); }
    private void consumeOne(Item item) { ItemStack s = item.getItemStack(); if (s.getAmount() <= 1) item.remove(); else { s.setAmount(s.getAmount() - 1); item.setItemStack(s); } }
    private void revive(Player p, Location fire) {
        UUID id = p.getUniqueId(); Location spawn = fire.clone().add(.5, 1, .5); spawn.setYaw(p.getLocation().getYaw()); spawn.setPitch(0);
        fire.getWorld().strikeLightningEffect(fire.clone().add(.5, 0, .5));
        Bukkit.getScheduler().runTask(this, () -> {
            if (!p.isOnline()) { processing.remove(id); return; }
            p.setGameMode(GameMode.SURVIVAL); p.teleport(spawn); p.setHealth(p.getMaxHealth()); p.setFoodLevel(20); p.setFireTicks(0);
            waiting.remove(id); processing.remove(id); int used = deaths.getOrDefault(id, 1);
            p.sendMessage(ChatColor.GREEN + "Revived! Attempts used: " + used + "/2.");
            if (used == 1) p.sendMessage(ChatColor.YELLOW + "Next revival needs your head + Netherite Block.");
            saveData();
        });
    }

    private SoulTeam getTeam(UUID id) { for (SoulTeam t : teams.values()) if (t.members.contains(id)) return t; return null; }
    private String teamKey(String name) { return name.toLowerCase(Locale.ROOT); }
    private boolean isLeader(Player p, SoulTeam t) { return p.isOp() || t.leader.equals(p.getUniqueId()); }
    private void refreshName(Player p) {
        for (Team old : scoreboard.getTeams()) if (old.getName().equals("sr_" + p.getUniqueId().toString().replace("-", "").substring(0, 12))) old.unregister();
        SoulTeam t = getTeam(p.getUniqueId());
        p.setDisplayName((t == null ? "" : "[" + t.color + t.name + ChatColor.RESET + "] ") + p.getName());
        p.setPlayerListName(p.getDisplayName());
        if (t != null) {
            String id = "sr_" + p.getUniqueId().toString().replace("-", "").substring(0, 12);
            Team tag = scoreboard.getTeam(id); if (tag == null) tag = scoreboard.registerNewTeam(id);
            tag.setPrefix("[" + t.color + t.name + ChatColor.RESET + "] "); tag.setColor(t.color); tag.addEntry(p.getName()); p.setScoreboard(scoreboard);
        }
    }
    private void refreshTeam(SoulTeam t) { for (UUID id : t.members) { Player p = Bukkit.getPlayer(id); if (p != null) refreshName(p); } }
    private void applyHideRules(Player viewer) {
        for (UUID targetId : globallyHiddenTargets) { Player target = Bukkit.getPlayer(targetId); if (target != null && !viewer.isOp()) viewer.hidePlayer(this, target); }
    }
    private ChatColor parseColor(String s) {
        try { ChatColor c = ChatColor.valueOf(s.toUpperCase(Locale.ROOT)); return c.isColor() ? c : null; } catch (Exception ex) { return null; }
    }
    private void tell(CommandSender s, String m) { s.sendMessage(ChatColor.DARK_AQUA + "[SoulRevive] " + ChatColor.RESET + m); }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] a) {
        if (command.getName().equalsIgnoreCase("soul")) {
            if (a.length == 0 || !a[0].equalsIgnoreCase("reset")) { tell(sender, "Use /soul reset <player|@a>"); return true; }
            if (!sender.hasPermission("soulrevive.admin")) { tell(sender, ChatColor.RED + "No permission."); return true; }
            if (a.length < 2) { tell(sender, "Use /soul reset <player|@a>"); return true; }
            if (a[1].equalsIgnoreCase("@a")) {
                for (UUID id : new HashSet<>(deaths.keySet())) resetSoul(id);
                for (Player p : Bukkit.getOnlinePlayers()) resetSoul(p.getUniqueId());
                Bukkit.getBanList(BanList.Type.NAME).getBanEntries().forEach(e -> { if ("_Nitozs0".equalsIgnoreCase(e.getSource())) Bukkit.getBanList(BanList.Type.NAME).pardon(e.getTarget()); });
                tell(sender, ChatColor.GREEN + "All saved death counts have been reset.");
            } else {
                Player target = Bukkit.getPlayerExact(a[1]); OfflinePlayer off = target != null ? target : Bukkit.getOfflinePlayer(a[1]);
                resetSoul(off.getUniqueId()); Bukkit.getBanList(BanList.Type.NAME).pardon(off.getName());
                tell(sender, ChatColor.GREEN + "Reset soul deaths for " + off.getName() + ".");
            }
            saveData(); return true;
        }
        if (command.getName().equalsIgnoreCase("team")) return teamCommand(sender, a);
        if (command.getName().equalsIgnoreCase("leave")) {
            if (a.length == 1 && a[0].equalsIgnoreCase("team")) return teamCommand(sender, new String[]{"leave"});
            tell(sender, "Use /leave team"); return true;
        }
        return true;
    }

    private void resetSoul(UUID id) {
        deaths.remove(id); waiting.remove(id); processing.remove(id); deathLocations.remove(id);
        Player p = Bukkit.getPlayer(id); if (p != null) { p.setGameMode(GameMode.SURVIVAL); p.sendMessage(ChatColor.GREEN + "Your soul death count has been reset."); }
    }

    private boolean teamCommand(CommandSender sender, String[] a) {
        if (a.length == 0) { tell(sender, "/team create <name> <color>, invite, accept, kick, ban, unban, mute, chat, hide, color, leave, disable, private"); return true; }
        String sub = a[0].toLowerCase(Locale.ROOT);
        if (sub.equals("private")) {
            if (!sender.isOp()) { tell(sender, ChatColor.RED + "Operators only."); return true; }
            teamsPrivate = a.length > 1 ? a[1].equalsIgnoreCase("on") || a[1].equalsIgnoreCase("true") : !teamsPrivate;
            tell(sender, "Team creation is " + (teamsPrivate ? ChatColor.RED + "PRIVATE" : ChatColor.GREEN + "OPEN") + ChatColor.RESET + "."); saveData(); return true;
        }
        if (sub.equals("disable")) {
            if (!sender.isOp() || a.length < 2) { tell(sender, "Use /team disable <player|@a|none> (OP only)"); return true; }
            if (a[1].equalsIgnoreCase("@a")) { for (Player p : Bukkit.getOnlinePlayers()) teamCreationDisabled.add(p.getUniqueId()); }
            else if (a[1].equalsIgnoreCase("none")) teamCreationDisabled.clear();
            else { OfflinePlayer p = Bukkit.getOfflinePlayer(a[1]); if (teamCreationDisabled.contains(p.getUniqueId())) teamCreationDisabled.remove(p.getUniqueId()); else teamCreationDisabled.add(p.getUniqueId()); }
            tell(sender, "Team creation restriction updated."); saveData(); return true;
        }
        if (!(sender instanceof Player p)) { tell(sender, "Players only."); return true; }
        UUID id = p.getUniqueId(); SoulTeam own = getTeam(id);
        switch (sub) {
            case "create" -> {
                if (a.length < 3) { tell(p, "Use /team create <name> <color>"); return true; }
                if (own != null) { tell(p, "You are already in a team."); return true; }
                if (teamCreationDisabled.contains(id) || (teamsPrivate && !p.isOp())) { tell(p, ChatColor.RED + "You are not allowed to create teams."); return true; }
                if (!a[1].matches("[A-Za-z0-9_]{2,16}") || teams.containsKey(teamKey(a[1]))) { tell(p, "Invalid or already used team name."); return true; }
                ChatColor color = parseColor(a[2]); if (color == null) { tell(p, "Invalid color. Example: RED, BLUE, DARK_PURPLE, GREEN."); return true; }
                SoulTeam t = new SoulTeam(a[1], color, id); teams.put(teamKey(a[1]), t); refreshTeam(t); tell(p, "Team created: [" + color + a[1] + ChatColor.RESET + "]."); saveData();
            }
            case "invite" -> {
                if (own == null || !isLeader(p, own) || a.length < 2) { tell(p, "Team leader: /team invite <player>"); return true; }
                Player target = Bukkit.getPlayerExact(a[1]); if (target == null) { tell(p, "Player must be online."); return true; }
                if (getTeam(target.getUniqueId()) != null || own.banned.contains(target.getUniqueId())) { tell(p, "That player cannot join this team."); return true; }
                invitations.put(target.getUniqueId(), teamKey(own.name)); tell(target, "You were invited to " + own.name + ". Use /team accept."); tell(p, "Invitation sent.");
            }
            case "accept" -> {
                String key = invitations.remove(id); SoulTeam t = key == null ? null : teams.get(key);
                if (t == null || getTeam(id) != null || t.banned.contains(id)) { tell(p, "No valid team invitation."); return true; }
                t.members.add(id); refreshTeam(t); tell(p, "Joined team " + t.name + "."); saveData();
            }
            case "kick", "ban", "unban", "mute" -> {
                if (own == null || !isLeader(p, own) || a.length < 2) { tell(p, "Only the team leader/OP can manage members."); return true; }
                OfflinePlayer target = Bukkit.getOfflinePlayer(a[1]); UUID tid = target.getUniqueId();
                if (tid.equals(own.leader)) { tell(p, "You cannot manage the team leader."); return true; }
                if (sub.equals("kick")) { own.members.remove(tid); Player online = Bukkit.getPlayer(tid); if (online != null) { refreshName(online); tell(online, "You were kicked from " + own.name + "."); } }
                if (sub.equals("ban")) { own.members.remove(tid); own.banned.add(tid); Player online = Bukkit.getPlayer(tid); if (online != null) refreshName(online); }
                if (sub.equals("unban")) own.banned.remove(tid);
                if (sub.equals("mute")) { if (!own.muted.add(tid)) own.muted.remove(tid); }
                refreshTeam(own); tell(p, "Team member settings updated."); saveData();
            }
            case "chat" -> { if (own == null) { tell(p, "You are not in a team."); return true; } if (!teamChatEnabled.add(id)) teamChatEnabled.remove(id); tell(p, "Team chat " + (teamChatEnabled.contains(id) ? "enabled" : "disabled") + "."); }
            case "hide" -> {
                if (a.length < 2) { tell(p, "Use /team hide <player> to hide/show them for you."); return true; }
                Player target = Bukkit.getPlayerExact(a[1]); if (target == null || target.equals(p)) { tell(p, "Target must be another online player."); return true; }
                if (p.canSee(target)) { p.hidePlayer(this, target); tell(p, "Player hidden from you."); } else { p.showPlayer(this, target); tell(p, "Player visible to you."); }
            }
            case "color" -> {
                if (own == null || !isLeader(p, own) || a.length < 2) { tell(p, "Leader: /team color <color>"); return true; }
                ChatColor c = parseColor(a[1]); if (c == null) { tell(p, "Invalid color."); return true; } own.color = c; refreshTeam(own); tell(p, "Team color changed."); saveData();
            }
            case "leave" -> {
                if (own == null) { tell(p, "You are not in a team."); return true; }
                own.members.remove(id);
                if (own.leader.equals(id)) {
                    if (own.members.isEmpty()) teams.remove(teamKey(own.name));
                    else own.leader = own.members.iterator().next();
                }
                refreshName(p);
                if (teams.containsKey(teamKey(own.name))) refreshTeam(own);
                tell(p, "You left the team."); saveData();
            }
            case "disband" -> { if (own == null || !isLeader(p, own)) { tell(p, "Only leader/OP can disband your team."); return true; } for (UUID mid : own.members) { Player m = Bukkit.getPlayer(mid); if (m != null) { refreshName(m); tell(m, "Team disbanded."); } } teams.remove(teamKey(own.name)); saveData(); }
            default -> tell(p, "Unknown team command. Use /team for help.");
        }
        return true;
    }

    @Override public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] a) {
        if (command.getName().equalsIgnoreCase("soul")) return a.length == 1 ? List.of("reset") : a.length == 2 ? List.of("@a") : List.of();
        if (command.getName().equalsIgnoreCase("leave")) return a.length == 1 ? List.of("team") : List.of();
        if (a.length == 1) return List.of("create","invite","accept","kick","ban","unban","mute","chat","hide","color","leave","disband","disable","private");
        if (a.length == 2 && a[0].equalsIgnoreCase("create")) return List.of("TheBlack","RED","BLUE","GREEN");
        if (a.length == 2 && (a[0].equalsIgnoreCase("invite") || a[0].equalsIgnoreCase("kick") || a[0].equalsIgnoreCase("ban") || a[0].equalsIgnoreCase("unban") || a[0].equalsIgnoreCase("mute") || a[0].equalsIgnoreCase("hide"))) return Bukkit.getOnlinePlayers().stream().map(Player::getName).toList();
        if (a.length == 2 && a[0].equalsIgnoreCase("color")) return Arrays.stream(ChatColor.values()).filter(ChatColor::isColor).map(c -> c.name().toLowerCase(Locale.ROOT)).toList();
        return List.of();
    }
}
