package ru.mirtime.events;

import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.command.*;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MirTimeEvents extends JavaPlugin implements CommandExecutor, TabCompleter, Listener {

    public enum EventType {
        ZOMBIE("zombie", "&#00FF66&l🧟 ЗОМБИ-АПОКАЛИПСИС", "Заражённый город: отбейтесь от 5 волн мутантов!", BarColor.GREEN),
        METEOR("meteor", "&#FF5500&l☄ МЕТЕОРИТНЫЙ ДОЖДЬ", "Огненный кратер: собирайте небесные ядра и бейте стражей!", BarColor.YELLOW),
        BLOOD("blood", "&#FF2A55&l🩸 КРОВАВАЯ ЖАТВА", "Алтарь душ: удерживайте центр (PvP включено)!", BarColor.RED),
        VOID("void", "&#00E5FF&l⚡ КИБЕР-ШТОРМ", "Энерго-реактор: уклоняйтесь от молний и забирайте кристаллы!", BarColor.BLUE);

        public final String key;
        public final String title;
        public final String desc;
        public final BarColor color;

        EventType(String key, String title, String desc, BarColor color) {
            this.key = key;
            this.title = title;
            this.desc = desc;
            this.color = color;
        }

        public static EventType fromKey(String k) {
            for (EventType t : values()) {
                if (t.key.equalsIgnoreCase(k)) return t;
            }
            return null;
        }
    }

    private World eventWorld;
    private EventType activeType = null;
    private boolean lobbyPhase = false;
    private int timeLeft = 0;
    private int waveNumber = 0;

    private BossBar bossBar;
    private BukkitTask eventTickTask;
    private final Set<UUID> participants = new HashSet<>();
    private final Random random = new Random();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        setupEventWorld();

        if (getCommand("mtevent") != null) {
            getCommand("mtevent").setExecutor(this);
            getCommand("mtevent").setTabCompleter(this);
        }
        Bukkit.getPluginManager().registerEvents(this, this);

        long intervalTicks = Math.max(5, getConfig().getLong("settings.auto-interval-minutes", 60)) * 60L * 20L;
        Bukkit.getScheduler().runTaskTimer(this, () -> {
            if (activeType != null) return;
            int minPlayers = getConfig().getInt("settings.min-players-to-start", 2);
            if (Bukkit.getOnlinePlayers().size() >= minPlayers) {
                EventType[] all = EventType.values();
                startEvent(all[random.nextInt(all.length)]);
            }
        }, intervalTicks, intervalTicks);

        getLogger().info("MirTimeEvents v1.0.0 (Отдельный мир + 4 тематических ивента) запущен!");
    }

    @Override
    public void onDisable() {
        stopEvent(false);
    }

    private void setupEventWorld() {
        String wName = getConfig().getString("settings.event-world-name", "mirtime_events");
        eventWorld = Bukkit.getWorld(wName);
        if (eventWorld == null) {
            WorldCreator wc = new WorldCreator(wName);
            wc.type(WorldType.FLAT);
            wc.generatorSettings("{\"layers\":[],\"biome\":\"minecraft:the_void\"}");
            wc.generateStructures(false);
            eventWorld = wc.createWorld();
        }
        if (eventWorld != null) {
            eventWorld.setGameRule(GameRule.DO_DAYLIGHT_CYCLE, false);
            eventWorld.setGameRule(GameRule.DO_MOB_SPAWNING, false);
            eventWorld.setGameRule(GameRule.KEEP_INVENTORY, true);
            eventWorld.setTime(18000L);
        }
    }

    public void startEvent(EventType type) {
        if (activeType != null) stopEvent(false);
        if (eventWorld == null) setupEventWorld();

        activeType = type;
        lobbyPhase = true;
        waveNumber = 0;
        participants.clear();
        timeLeft = getConfig().getInt("settings.lobby-wait-seconds", 45);

        buildThemedArena(type);

        bossBar = Bukkit.createBossBar(color(type.title + " &8| &fСбор игроков: &#00FF66" + timeLeft + "с"), type.color, BarStyle.SEGMENTED_10);
        for (Player p : Bukkit.getOnlinePlayers()) bossBar.addPlayer(p);

        Bukkit.broadcastMessage("");
        Bukkit.broadcastMessage(color("&#0055ff&l⚡ &#00E5FF&lИВЕНТ НАЧИНАЕТСЯ &8| " + type.title));
        Bukkit.broadcastMessage(color(" &8▪ &f" + type.desc));
        Bukkit.broadcastMessage(color(" &8▪ &fВход открыт! Введите &#00FF66&l/event &f(старт через &#00E5FF" + timeLeft + " сек.&f)"));
        Bukkit.broadcastMessage("");

        for (Player p : Bukkit.getOnlinePlayers()) {
            p.playSound(p.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 0.7f, 1.2f);
        }

        eventTickTask = Bukkit.getScheduler().runTaskTimer(this, this::tickEvent, 20L, 20L);
    }
    private void tickEvent() {
        if (activeType == null) return;

        for (Player p : Bukkit.getOnlinePlayers()) {
            if (bossBar != null && !bossBar.getPlayers().contains(p)) bossBar.addPlayer(p);
        }

        if (lobbyPhase) {
            timeLeft--;
            if (bossBar != null) {
                int maxWait = Math.max(1, getConfig().getInt("settings.lobby-wait-seconds", 45));
                bossBar.setProgress(Math.max(0.0, Math.min(1.0, (double) timeLeft / maxWait)));
                bossBar.setTitle(color(activeType.title + " &8| &fДо начала боя: &#00FF66" + timeLeft + "с &8(&e/event&8)"));
            }

            if (timeLeft <= 0) {
                lobbyPhase = false;
                timeLeft = getConfig().getInt("settings.event-duration-seconds", 300);
                Bukkit.broadcastMessage(color("&#0055ff&l⚡ &#00E5FF&lИВЕНТ &8» " + activeType.title + " &#00FF66&lНАЧАЛСЯ! &fУдачи участникам!"));
                triggerStageAction();
            }
            return;
        }

        timeLeft--;
        if (bossBar != null) {
            int maxDur = Math.max(1, getConfig().getInt("settings.event-duration-seconds", 300));
            bossBar.setProgress(Math.max(0.0, Math.min(1.0, (double) timeLeft / maxDur)));
            bossBar.setTitle(color(activeType.title + " &8| &fОсталось: &#00E5FF" + timeLeft + "с &8| &fУчастников: &#00FF66" + getPlayersInArena().size()));
        }

        if (timeLeft % 30 == 0 && timeLeft > 0) {
            triggerStageAction();
        }

        if (activeType == EventType.VOID && timeLeft % 10 == 0 && timeLeft > 0) {
            spawnCyberLightning();
        }

        if (timeLeft <= 0) {
            stopEvent(true);
        }
    }

    private void triggerStageAction() {
        if (eventWorld == null || activeType == null) return;
        waveNumber++;
        Location center = new Location(eventWorld, 0.5, 65, 0.5);

        switch (activeType) {
            case ZOMBIE -> {
                int count = 6 + waveNumber * 3;
                for (int i = 0; i < count; i++) {
                    Location loc = randomArenaLoc(center, 22);
                    Zombie z = (Zombie) eventWorld.spawnEntity(loc, EntityType.ZOMBIE);
                    z.setCustomName(color("&#00FF66&lМутант &7[Волна " + waveNumber + "]"));
                    z.setCustomNameVisible(true);
                    z.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 6000, 1));
                    if (waveNumber >= 3 && z.getEquipment() != null) {
                        z.getEquipment().setHelmet(new ItemStack(Material.IRON_HELMET));
                        z.getEquipment().setItemInMainHand(new ItemStack(Material.IRON_SWORD));
                    }
                }
                broadcastArena("&#00FF66&l🧟 ВОЛНА #" + waveNumber + "! &fЗаражённые прорвали периметр!");
            }
            case METEOR -> {
                for (int i = 0; i < 3; i++) {
                    Location loc = randomArenaLoc(center, 24);
                    eventWorld.strikeLightningEffect(loc);
                    eventWorld.spawnParticle(Particle.EXPLOSION_EMITTER, loc, 2);
                    eventWorld.playSound(loc, Sound.ENTITY_GENERIC_EXPLODE, 1.5f, 0.8f);

                    Block b = loc.getBlock();
                    b.setType(Material.CHEST);
                    if (b.getState() instanceof Chest chest) {
                        fillEventChest(chest.getBlockInventory(), 1);
                    }
                    Blaze blaze = (Blaze) eventWorld.spawnEntity(loc.clone().add(1, 1, 0), EntityType.BLAZE);
                    blaze.setCustomName(color("&#FF5500&lСтраж Метеорита"));
                }
                broadcastArena("&#FF5500&l☄ УПАЛИ МЕТЕОРИТЫ! &fИщите небесные сундуки на арене!");
            }
            case BLOOD -> {
                for (int i = 0; i < 5 + waveNumber * 2; i++) {
                    Location loc = randomArenaLoc(center, 20);
                    WitherSkeleton ws = (WitherSkeleton) eventWorld.spawnEntity(loc, EntityType.WITHER_SKELETON);
                    ws.setCustomName(color("&#FF2A55&lПалач Алтаря"));
                }
                if (waveNumber % 2 == 0) {
                    Block b = center.getBlock();
                    b.setType(Material.CHEST);
                    if (b.getState() instanceof Chest chest) fillEventChest(chest.getBlockInventory(), 2);
                }
                broadcastArena("&#FF2A55&l🩸 КРОВАВЫЙ ПРИЛИВ! &fАлтарь в центре наполнился энергией!");
            }
            case VOID -> {
                for (int i = 0; i < 4 + waveNumber; i++) {
                    Location loc = randomArenaLoc(center, 22);
                    Creeper cr = (Creeper) eventWorld.spawnEntity(loc, EntityType.CREEPER);
                    cr.setPowered(true);
                    cr.setCustomName(color("&#00E5FF&lЭнерго-Крипер"));
                }
                broadcastArena("&#00E5FF&l⚡ ПЕРЕГРУЗКА РЕАКТОРА! &fОстерегайтесь молний и энерго-криперов!");
            }
        }
    }

    private void spawnCyberLightning() {
        Location center = new Location(eventWorld, 0.5, 65, 0.5);
        for (int i = 0; i < 4; i++) {
            Location target = randomArenaLoc(center, 26);
            eventWorld.spawnParticle(Particle.ELECTRIC_SPARK, target.clone().add(0, 1, 0), 35, 1.2, 0.5, 1.2, 0.1);
            Bukkit.getScheduler().runTaskLater(this, () -> {
                if (activeType == EventType.VOID) eventWorld.strikeLightning(target);
            }, 40L);
        }
    }

    private void buildThemedArena(EventType type) {
        if (eventWorld == null) return;
        for (Entity ent : eventWorld.getEntities()) {
            if (!(ent instanceof Player)) ent.remove();
        }

        Material mainFloor, accentFloor, pillarMat, lightMat;
        switch (type) {
            case ZOMBIE -> {
                mainFloor = Material.MOSSY_STONE_BRICKS;
                accentFloor = Material.CRACKED_STONE_BRICKS;
                pillarMat = Material.COBBLESTONE_WALL;
                lightMat = Material.SHROOMLIGHT;
            }
            case METEOR -> {
                mainFloor = Material.BLACKSTONE;
                accentFloor = Material.MAGMA_BLOCK;
                pillarMat = Material.OBSIDIAN;
                lightMat = Material.GLOWSTONE;
            }
            case BLOOD -> {
                mainFloor = Material.NETHER_BRICKS;
                accentFloor = Material.CRIMSON_NYLIUM;
                pillarMat = Material.RED_NETHER_BRICKS;
                lightMat = Material.SEA_LANTERN;
            }
            default -> {
                mainFloor = Material.BLUE_CONCRETE;
                accentFloor = Material.LIGHT_BLUE_STAINED_GLASS;
                pillarMat = Material.PRISMARINE_BRICKS;
                lightMat = Material.SEA_LANTERN;
            }
        }

        int radius = 34;
        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) {
                double dist = Math.hypot(x, z);
                for (int y = 64; y <= 72; y++) {
                    eventWorld.getBlockAt(x, y, z).setType(Material.AIR, false);
                }
                if (dist <= radius - 1) {
                    boolean pattern = ((x + z) & 1) == 0 && dist < 12;
                    eventWorld.getBlockAt(x, 64, z).setType(pattern ? accentFloor : mainFloor, false);
                } else if (dist <= radius) {
                    eventWorld.getBlockAt(x, 64, z).setType(lightMat, false);
                    for (int y = 65; y <= 70; y++) {
                        eventWorld.getBlockAt(x, y, z).setType(Material.BARRIER, false);
                    }
                }
            }
        }

        // 4 тематические колонны-укрытия вокруг центра
        int[][] pillars = {{10, 10}, {-10, 10}, {10, -10}, {-10, -10}, {18, 0}, {-18, 0}, {0, 18}, {0, -18}};
        for (int[] c : pillars) {
            for (int y = 65; y <= 68; y++) {
                eventWorld.getBlockAt(c[0], y, c[1]).setType(pillarMat, false);
            }
            eventWorld.getBlockAt(c[0], 69, c[1]).setType(lightMat, false);
        }
        eventWorld.getBlockAt(0, 64, 0).setType(Material.BEACON, false);
    }
    public void stopEvent(boolean giveRewards) {
        if (eventTickTask != null) {
            eventTickTask.cancel();
            eventTickTask = null;
        }
        if (bossBar != null) {
            bossBar.removeAll();
            bossBar = null;
        }
        if (activeType == null) return;

        EventType finishedType = activeType;
        activeType = null;
        lobbyPhase = false;

        List<Player> survivors = getPlayersInArena();
        if (giveRewards && !survivors.isEmpty()) {
            List<String> cmds = getConfig().getStringList("rewards." + finishedType.key);
            for (Player p : survivors) {
                for (String cmd : cmds) {
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd.replace("%player%", p.getName()));
                }
                p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
                p.sendMessage(color("&#0055ff&l⚡ &#00E5FF&lИВЕНТ ЗАВЕРШЁН &8» &#00FF66Вы выжили и получили награду за участие!"));
            }
            Bukkit.broadcastMessage(color("&#0055ff&l⚡ &#00E5FF&lИВЕНТ &8» " + finishedType.title + " &fзавершился! Выживших героев: &#00FF66" + survivors.size()));
        }

        World spawnWorld = Bukkit.getWorld(getConfig().getString("settings.spawn-world-name", "world"));
        if (spawnWorld == null && !Bukkit.getWorlds().isEmpty()) spawnWorld = Bukkit.getWorlds().get(0);

        if (eventWorld != null && spawnWorld != null) {
            for (Player p : new ArrayList<>(eventWorld.getPlayers())) {
                p.teleport(spawnWorld.getSpawnLocation());
            }
            for (Entity ent : eventWorld.getEntities()) {
                if (!(ent instanceof Player)) ent.remove();
            }
        }
        participants.clear();
    }

    private void fillEventChest(Inventory inv, int tier) {
        ItemStack[] loot = {
                new ItemStack(Material.DIAMOND, 2 + tier * 2),
                new ItemStack(Material.GOLDEN_APPLE, 1 + tier),
                new ItemStack(Material.EMERALD, 4 + tier * 3),
                new ItemStack(Material.EXPERIENCE_BOTTLE, 8 * tier),
                new ItemStack(Material.NETHERITE_SCRAP, tier)
        };
        for (int i = 0; i < 3; i++) {
            inv.setItem(random.nextInt(inv.getSize()), loot[random.nextInt(loot.length)]);
        }
    }

    private List<Player> getPlayersInArena() {
        if (eventWorld == null) return Collections.emptyList();
        return new ArrayList<>(eventWorld.getPlayers());
    }

    private Location randomArenaLoc(Location center, int radius) {
        double angle = random.nextDouble() * Math.PI * 2;
        double dist = 4 + random.nextDouble() * Math.max(1, radius - 4);
        int x = (int) Math.round(center.getX() + Math.cos(angle) * dist);
        int z = (int) Math.round(center.getZ() + Math.sin(angle) * dist);
        return new Location(eventWorld, x + 0.5, 65.2, z + 0.5);
    }

    private void broadcastArena(String msg) {
        if (eventWorld == null) return;
        for (Player p : eventWorld.getPlayers()) {
            p.sendMessage(color("&#0055ff&l⚡ " + msg));
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 1.3f);
        }
    }

    @EventHandler
    public void onBreak(BlockBreakEvent e) {
        if (eventWorld != null && e.getBlock().getWorld().equals(eventWorld) && !e.getPlayer().isOp()) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onPlace(BlockPlaceEvent e) {
        if (eventWorld != null && e.getBlock().getWorld().equals(eventWorld) && !e.getPlayer().isOp()) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        if (eventWorld != null && e.getEntity().getWorld().equals(eventWorld)) {
            World spawn = Bukkit.getWorld(getConfig().getString("settings.spawn-world-name", "world"));
            if (spawn != null) e.setRespawnLocation(spawn.getSpawnLocation());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        if (eventWorld != null && e.getPlayer().getWorld().equals(eventWorld)) {
            World spawn = Bukkit.getWorld(getConfig().getString("settings.spawn-world-name", "world"));
            if (spawn != null) e.getPlayer().teleport(spawn.getSpawnLocation());
        }
    }

    @EventHandler
    public void onMobDeath(EntityDeathEvent e) {
        if (eventWorld != null && e.getEntity().getWorld().equals(eventWorld) && !(e.getEntity() instanceof Player)) {
            e.getDrops().clear();
            e.setDroppedExp(25);
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        List<String> list = Arrays.asList(args);
        if (!list.isEmpty()) {
            String sub = list.get(0).toLowerCase();
            if (sub.equals("start") && sender.hasPermission("mirtime.events.admin")) {
                EventType type = (list.size() >= 2) ? EventType.fromKey(list.get(1)) : EventType.ZOMBIE;
                if (type == null) {
                    sender.sendMessage(color("&#0055ff&l⚡ &#00E5FF&lИВЕНТЫ &8» &cДоступные режимы: zombie, meteor, blood, void"));
                    return true;
                }
                startEvent(type);
                return true;
            }
            if (sub.equals("stop") && sender.hasPermission("mirtime.events.admin")) {
                stopEvent(false);
                sender.sendMessage(color("&#0055ff&l⚡ &#00E5FF&lИВЕНТЫ &8» &eТекущий ивент остановлен вручную."));
                return true;
            }
            if (sub.equals("reload") && sender.hasPermission("mirtime.events.admin")) {
                reloadConfig();
                sender.sendMessage(color("&#0055ff&l⚡ &#00E5FF&lИВЕНТЫ &8» &#00FF66Конфигурация перезагружена!"));
                return true;
            }
        }

        if (!(sender instanceof Player p)) return true;

        if (activeType == null) {
            p.sendMessage(color("&#0055ff&l⚡ &#00E5FF&lИВЕНТЫ &8» &fСейчас нет активного ивента! Авто-запуск каждый час (от 2 игроков онлайн)."));
            return true;
        }

        if (eventWorld != null) {
            p.teleport(new Location(eventWorld, 0.5, 65.5, 0.5));
            participants.add(p.getUniqueId());
            p.playSound(p.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 1.2f);
            p.sendMessage(color("&#0055ff&l⚡ &#00E5FF&lИВЕНТ &8» &#00FF66Вы телепортированы на арену: " + activeType.title));
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String alias, String[] args) {
        if (args.length == 1) {
            return sender.hasPermission("mirtime.events.admin")
                    ? List.of("join", "start", "stop", "reload")
                    : List.of("join");
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("start") && sender.hasPermission("mirtime.events.admin")) {
            return List.of("zombie", "meteor", "blood", "void");
        }
        return Collections.emptyList();
    }

    public static String color(String text) {
        if (text == null) return "";
        Matcher m = Pattern.compile("&#([A-Fa-f0-9]{6})").matcher(text);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            StringBuilder rep = new StringBuilder("§x");
            for (char c : m.group(1).toCharArray()) rep.append('§').append(c);
            m.appendReplacement(sb, rep.toString());
        }
        m.appendTail(sb);
        return ChatColor.translateAlternateColorCodes('&', sb.toString());
    }
}
