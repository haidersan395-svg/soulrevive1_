SoulRevive 2.0.0 - by _Nitozs0
Target: Paper 1.21.11 / Java 21

FEATURES
- First death: player becomes spectator; team member or OP can revive using the player's head + Heavy Core at Soul Fire.
- Second death: player becomes spectator; team member or OP can revive using the player's head + Netherite Block at Soul Fire.
- Third death: permanent name ban.
- Revival consumes one head and one offering, displays lightning effect, and returns the player to survival at the fire.
- Independent death counts for multiple players.
- /soul reset <player>
- /soul reset @a
- Teams, invitations, colored name prefixes, team chat, member kick/ban/unban/mute, personal hide/show, color changes, disband.
- /leave team
- /team private [on|off] - OP-only global team creation lock (without argument toggles it).
- /team disable <player|@a|none> - OP-only per-player creation lock; using the player name toggles that player's restriction.
- Console banner credits _Nitozs0 in green ANSI text.

TEAM COMMANDS
/team create <name> <color>
/team invite <player>
/team accept
/team kick <player>
/team ban <player>
/team unban <player>
/team mute <player>       (blocks that member from team chat)
/team chat                (toggle team-only chat for yourself)
/team hide <player>       (hide/show that player from your own view)
/team color <color>
/team disband
/leave team

Color names use Bukkit ChatColor names, e.g. RED, BLUE, GREEN, DARK_PURPLE, GOLD.

NOTES / VERIFICATION
- The supplied original ZIP contained only the SoulRevive Java class, pom.xml, plugin.yml and config.yml. It did not contain an infinite-trading feature or any villager-trading source code. Infinite villager trading has therefore NOT been added or verified; please clarify whether you mean unlimited villager trade stock/restocks or a separate trading system.
- No visible sidebar scoreboard is created. Bukkit scoreboard teams are used internally only for the colored name prefix above players' heads; this is the standard Paper/Bukkit name-tag mechanism.
- The source targets Java 21 and Paper API 1.21.11. A Maven build could not be run in this environment because Maven is not installed, so compilation/runtime compatibility still needs testing on a build machine and Paper 1.21.11 test server.
- Data is saved in plugins/SoulRevive/data.yml.
