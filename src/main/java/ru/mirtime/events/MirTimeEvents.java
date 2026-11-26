package ru.mirtime.events;

import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.command.*;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MirTimeEvents extends JavaPlugin implements CommandExecutor, TabCompleter, Listener {

    private static final String GUI_TITLE = "&#0055ff&l⚡ &#00E5FF&lИвенты Сервера &8| &#00FF66Mir-Time";

    public enum EventType {
        ZOMBIE("zombie", Material.ZOMBIE_HEAD, "&#00FF66&l🧟 ЗОМБИ-АПОКАЛИПСИС", "Заражённый город: отбейтесь от волн мутантов и Босса!", BarColor.GREEN, false),
        METEOR("meteor", Material.MAGMA_BLOCK, "&#FF5500&l☄ МЕТЕОРИТНЫЙ ДОЖДЬ", "Огненный кратер: ловите небесные сундуки после падения метеоритов!", BarColor.YELLOW, false),
        BLOOD("blood", Material.CRIMSON_NYLIUM, "&#FF2A55&l🩸 КРОВАВАЯ ЖАТВА", "Алтарь душ: битва за центр арены (PvP включено)!", BarColor.RED, true),
        VOID("void", Material.BEACON, "&#00E5FF&l⚡ КИБЕР-ШТОРМ", "Энерго-реактор: уклоняйтесь от молний и собирайте кристаллы!", BarColor.BLUE, false);

        public final String key;
        public final Material icon;
        public final String title;
        public final String desc;
        public final BarColor color;
        public final boolean pvpEnabled;

        EventType(String key, Material icon, String title, String desc, BarColor color, boolean pvpEnabled) {
            this.key = key;
            this.icon = icon;
            this.title = title;
            this.desc = desc;
            this.color = color;
            this.pvpEnabled = pvpEnabled;
        }

        public static EventType fromKey(String k) {
            for (EventType t : values()) {
                if (t.key.equalsIgnoreCase(k)) return t;
            }
            return null;
        }
    }

    public static class EventMenuHolder implements InventoryHolder {
        private Inventory inv;
        @Override public Inventory getInventory() { return inv; }
        public void setInventory(Inventory inv) { this.inv = inv; }
    }

    private World eventWorld;
    private EventType activeType = null;
    private boolean lobbyPhase = false;
    private int timeLeft = 0;
    private int waveNumber = 0;
    private long nextAutoEventTime = 0;

    private BossBar bossBar;
    private BukkitTask eventTickTask;
    private final Map<UUID, Location> savedLocations = new HashMap<>();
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

        long intervalMins = Math.max(5, getConfig().getLong("settings.auto-interval-minutes", 60));
        nextAutoEventTime = System.currentTimeMillis() + intervalMins * 60_000L;

        Bukkit.getScheduler().runTaskTimer(this, () -> {
            if (activeType != null) return;
            if (System.currentTimeMillis() >= nextAutoEventTime) {
                long mins = Math.max(5, getConfig().getLong("settings.auto-interval-minutes", 60));
                nextAutoEventTime = System.currentTimeMillis() + mins * 60_000L;

                int minPlayers = getConfig().getInt("settings.min-players-to-start", 2);
                if (Bukkit.getOnlinePlayers().size() >= minPlayers) {
                    EventType[] all = EventType.values();
                    startEvent(all[random.nextInt(all.length)]);
                }
            }
        }, 200L, 200L);

        getLogger().info("MirTimeEvents v2.0 (GUI-меню + отдельное измерение + 4 ивента) запущен!");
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
    public void openEventMenu(Player p) {
        EventMenuHolder holder = new EventMenuHolder();
        Inventory inv = Bukkit.createInventory(holder, 45, color(GUI_TITLE));
        holder.setInventory(inv);

        ItemStack blue = makeItem(Material.BLUE_STAINED_GLASS_PANE, "&#0055ff▪", null, false);
        ItemStack cyan = makeItem(Material.LIGHT_BLUE_STAINED_GLASS_PANE, "&#00E5FF▫", null, false);
        ItemStack dark = makeItem(Material.BLACK_STAINED_GLASS_PANE, " ", null, false);

        for (int i = 0; i < 45; i++) inv.setItem(i, dark);
        for (int s : new int[]{0, 8, 9, 17, 18, 26, 27, 35, 36, 44}) inv.setItem(s, blue);
        for (int s : new int[]{1, 2, 6, 7, 37, 38, 42, 43}) inv.setItem(s, cyan);

        long minsToAuto = Math.max(1, (nextAutoEventTime - System.currentTimeMillis()) / 60_000L);
        int minPlayers = getConfig().getInt("settings.min-players-to-start", 2);
        boolean isAdmin = p.hasPermission("mirtime.events.admin");

        inv.setItem(4, makeItem(Material.NETHER_STAR, "&#0055ff&l⚡ &#00E5FF&lСИСТЕМА ИВЕНТОВ MIR-TIME", List.of(
                "&7Уникальные события в отдельном измерении",
                "&7с тематическими аренами и ценным лутом!",
                "",
                " &#0055ff● &fАвто-запуск: &eкаждый час &7(от &#00FF66" + minPlayers + " игроков&7)",
                " &#0055ff● &fДо след. авто-ивента: &#00E5FF" + minsToAuto + " мин.",
                " &#0055ff● &fИнвентарь при смерти: &#00FF66сохраняется!"
        ), true));

        if (activeType != null) {
            String phaseText = lobbyPhase ? "&#00FF66Сбор игроков (" + timeLeft + "с)" : "&#FFD700Идёт сражение (" + timeLeft + "с)";
            inv.setItem(22, makeItem(Material.EMERALD_BLOCK, "&#00FF66&l▶ ВОЙТИ НА АКТИВНЫЙ ИВЕНТ!", List.of(
                    "&#0055ff&m                              ",
                    " &fРежим: " + activeType.title,
                    " &fСтатус: " + phaseText,
                    " &fУчастников на арене: &#00E5FF" + getPlayersInArena().size(),
                    " &fPvP на арене: " + (activeType.pvpEnabled ? "&c&lВКЛЮЧЕНО" : "&#00FF66выключено"),
                    "&#0055ff&m                              ",
                    "&#00FF66➥ Нажмите&f, чтобы телепортироваться!"
            ), true));
        } else {
            inv.setItem(22, makeItem(Material.CLOCK, "&#00a6ff&l⏳ ОЖИДАНИЕ СЛЕДУЮЩЕГО ИВЕНТА", List.of(
                    "&7Сейчас на арене тихо и спокойно.",
                    "&7Следующий случайный ивент запустится",
                    "&7автоматически через &#00FF66" + minsToAuto + " мин.",
                    "",
                    isAdmin ? "&#00E5FF[Админ] Нажмите на любой режим по бокам для запуска!" : "&7Следите за оповещениями в чате!"
            ), false));
        }

        int[] modeSlots = {11, 15, 29, 33};
        EventType[] types = EventType.values();
        for (int i = 0; i < types.length; i++) {
            EventType t = types[i];
            List<String> lore = new ArrayList<>();
            lore.add("&#0055ff&m                              ");
            lore.add("&f" + t.desc);
            lore.add("");
            lore.add(" &#0055ff● &fРежим PvP: " + (t.pvpEnabled ? "&cВключено" : "&#00FF66Отключено"));
            lore.add(" &#0055ff● &fНаграда: &#00FF66Монеты + редкие ресурсы");
            lore.add("&#0055ff&m                              ");
            if (isAdmin) {
                lore.add("&#FFD700[Админ ЛКМ] &fЗапустить этот ивент сейчас!");
            } else {
                lore.add("&7Выпадает в случайной ротации каждый час.");
            }
            inv.setItem(modeSlots[i], makeItem(t.icon, t.title, lore, activeType == t));
        }

        if (eventWorld != null && p.getWorld().equals(eventWorld)) {
            inv.setItem(40, makeItem(Material.OAK_DOOR, "&c&l🚪 Покинуть арену ивента", List.of(
                    "&7Вернуться обратно на вашу точку",
                    "&7в основном мире."
            ), false));
        } else {
            inv.setItem(40, makeItem(Material.BARRIER, "&c&l✖ Закрыть меню", null, false));
        }

        p.openInventory(inv);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onMenuClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) return;
        if (!(e.getView().getTopInventory().getHolder() instanceof EventMenuHolder)) return;

        e.setCancelled(true);
        int slot = e.getRawSlot();
        if (slot >= 45) return;

        if (slot == 40) {
            p.closeInventory();
            if (eventWorld != null && p.getWorld().equals(eventWorld)) leaveArena(p);
            return;
        }

        if (slot == 22 && activeType != null) {
            p.closeInventory();
            joinArena(p);
            return;
        }

        if (p.hasPermission("mirtime.events.admin")) {
            EventType chosen = switch (slot) {
                case 11 -> EventType.ZOMBIE;
                case 15 -> EventType.METEOR;
                case 29 -> EventType.BLOOD;
                case 33 -> EventType.VOID;
                default -> null;
            };
            if (chosen != null) {
                p.closeInventory();
                startEvent(chosen);
            }
        }
    }

    public void joinArena(Player p) {
        if (activeType == null || eventWorld == null) {
            p.sendMessage(color("&#0055ff&l⚡ &#00E5FF&lИВЕНТЫ &8» &cСейчас нет активного ивента!"));
            return;
        }
        if (!p.getWorld().equals(eventWorld)) {
            savedLocations.put(p.getUniqueId(), p.getLocation().clone());
        }
        p.teleport(new Location(eventWorld, 0.5, 65.5, 2.5));
        p.playSound(p.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 1.2f);
        p.sendMessage(color("&#0055ff&l⚡ &#00E5FF&lИВЕНТ &8» &#00FF66Вы вошли на арену: " + activeType.title));
    }

    public void leaveArena(Player p) {
        Location back = savedLocations.remove(p.getUniqueId());
        if (back == null || back.getWorld() == null) {
            World spawn = Bukkit.getWorld(getConfig().getString("settings.spawn-world-name", "world"));
            if (spawn == null && !Bukkit.getWorlds().isEmpty()) spawn = Bukkit.getWorlds().get(0);
            back = (spawn != null) ? spawn.getSpawnLocation() : p.getLocation();
        }
        p.teleport(back);
        p.playSound(p.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 0.9f);
        p.sendMessage(color("&#0055ff&l⚡ &#00E5FF&lИВЕНТ &8» &fВы вернулись в основной мир."));
    }
    public void startEvent(EventType type) {
        if (activeType != null) stopEvent(false);
        if (eventWorld == null) setupEventWorld();

        activeType = type;
        lobbyPhase = true;
        waveNumber = 0;
        timeLeft = getConfig().getInt("settings.lobby-wait-seconds", 45);

        buildThemedArena(type);

        bossBar = Bukkit.createBossBar(color(type.title + " &8| &fСбор игроков: &#00FF66" + timeLeft + "с &8(&e/event&8)"), type.color, BarStyle.SEGMENTED_10);
        for (Player p : Bukkit.getOnlinePlayers()) bossBar.addPlayer(p);

        Bukkit.broadcastMessage("");
        Bukkit.broadcastMessage(color("&#0055ff&l⚡ &#00E5FF&lИВЕНТ НАЧИНАЕТСЯ &8| " + type.title));
        Bukkit.broadcastMessage(color(" &8▪ &f" + type.desc));
        Bukkit.broadcastMessage(color(" &8▪ &fОткрыть меню и войти: &#00FF66&l/event &7(старт через &#00E5FF" + timeLeft + " сек.&7)"));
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
                bossBar.setTitle(color(activeType.title + " &8| &fСбор: &#00FF66" + timeLeft + "с &8(&e/event&8)"));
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
            bossBar.setTitle(color(activeType.title + " &8| &fОсталось: &#00E5FF" + timeLeft + "с &8| &fВ бою: &#00FF66" + getPlayersInArena().size()));
        }

        if (timeLeft % 30 == 0 && timeLeft > 0) triggerStageAction();
        if (activeType == EventType.VOID && timeLeft % 10 == 0 && timeLeft > 0) spawnCyberLightning();
        if (timeLeft <= 0) stopEvent(true);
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
                if (waveNumber == 3 || waveNumber == 5) {
                    Zombie boss = (Zombie) eventWorld.spawnEntity(center.clone().add(0, 1, -6), EntityType.ZOMBIE);
                    boss.setCustomName(color("&#FF2A55&l☠ БОСС-НЕКРОМАНТ ☠"));
                    boss.setCustomNameVisible(true);
                    boss.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, 6000, 1));
                    boss.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 6000, 1));
                    if (boss.getEquipment() != null) {
                        boss.getEquipment().setHelmet(new ItemStack(Material.NETHERITE_HELMET));
                        boss.getEquipment().setChestplate(new ItemStack(Material.NETHERITE_CHESTPLATE));
                        boss.getEquipment().setItemInMainHand(new ItemStack(Material.NETHERITE_SWORD));
                    }
                }
                broadcastArena("&#00FF66&l🧟 ВОЛНА #" + waveNumber + "! &fЗаражённые атакуют арену!");
            }
            case METEOR -> {
                for (int i = 0; i < 3; i++) {
                    Location target = randomArenaLoc(center, 24);
                    Location sky = target.clone().add(0, 28, 0);
                    Fireball fb = (Fireball) eventWorld.spawnEntity(sky, EntityType.FIREBALL);
                    fb.setDirection(new Vector(0, -1.5, 0));
                    fb.setYield(0f);

                    Bukkit.getScheduler().runTaskLater(this, () -> {
                        if (activeType != EventType.METEOR) return;
                        eventWorld.strikeLightningEffect(target);
                        eventWorld.spawnParticle(Particle.EXPLOSION_EMITTER, target, 2);
                        eventWorld.playSound(target, Sound.ENTITY_GENERIC_EXPLODE, 1.5f, 0.8f);
                        Block b = target.getBlock();
                        b.setType(Material.CHEST);
                        if (b.getState() instanceof Chest chest) fillEventChest(chest.getBlockInventory(), 1);
                        Blaze blaze = (Blaze) eventWorld.spawnEntity(target.clone().add(1, 1, 0), EntityType.BLAZE);
                        blaze.setCustomName(color("&#FF5500&lСтраж Метеорита"));
                    }, 35L);
                }
                broadcastArena("&#FF5500&l☄ МЕТЕОРИТЫ ПАДАЮТ С НЕБА! &fСобирайте небесные сундуки!");
            }
            case BLOOD -> {
                for (int i = 0; i < 5 + waveNumber * 2; i++) {
                    Location loc = randomArenaLoc(center, 20);
                    WitherSkeleton ws = (WitherSkeleton) eventWorld.spawnEntity(loc, EntityType.WITHER_SKELETON);
                    ws.setCustomName(color("&#FF2A55&lПалач Алтаря"));
                }
                if (waveNumber % 2 == 0) {
                    Block b = center.clone().add(0, 1, 0).getBlock();
                    b.setType(Material.CHEST);
                    if (b.getState() instanceof Chest chest) fillEventChest(chest.getBlockInventory(), 2);
                }
                broadcastArena("&#FF2A55&l🩸 КРОВАВЫЙ ПРИЛИВ! &fАлтарь в центре наполнился сокровищами!");
            }
            case VOID -> {
                for (int i = 0; i < 4 + waveNumber; i++) {
                    Location loc = randomArenaLoc(center, 22);
                    Creeper cr = (Creeper) eventWorld.spawnEntity(loc, EntityType.CREEPER);
                    cr.setPowered(true);
                    cr.setCustomName(color("&#00E5FF&lЭнерго-Крипер"));
                }
                broadcastArena("&#00E5FF&l⚡ ПЕРЕГРУЗКА РЕАКТОРА! &fУклоняйтесь от разрядов молний!");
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
            case ZOMBIE -> { mainFloor = Material.MOSSY_STONE_BRICKS; accentFloor = Material.CRACKED_STONE_BRICKS; pillarMat = Material.COBBLESTONE_WALL; lightMat = Material.SHROOMLIGHT; }
            case METEOR -> { mainFloor = Material.BLACKSTONE; accentFloor = Material.MAGMA_BLOCK; pillarMat = Material.OBSIDIAN; lightMat = Material.GLOWSTONE; }
            case BLOOD -> { mainFloor = Material.NETHER_BRICKS; accentFloor = Material.CRIMSON_NYLIUM; pillarMat = Material.RED_NETHER_BRICKS; lightMat = Material.SEA_LANTERN; }
            default -> { mainFloor = Material.BLUE_CONCRETE; accentFloor = Material.LIGHT_BLUE_STAINED_GLASS; pillarMat = Material.PRISMARINE_BRICKS; lightMat = Material.SEA_LANTERN; }
        }

        int radius = 34;
        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) {
                double dist = Math.hypot(x, z);
                for (int y = 64; y <= 72; y++) eventWorld.getBlockAt(x, y, z).setType(Material.AIR, false);
                if (dist <= radius - 1) {
                    boolean pattern = ((x + z) & 1) == 0 && dist < 12;
                    eventWorld.getBlockAt(x, 64, z).setType(pattern ? accentFloor : mainFloor, false);
                } else if (dist <= radius) {
                    eventWorld.getBlockAt(x, 64, z).setType(lightMat, false);
                    for (int y = 65; y <= 70; y++) eventWorld.getBlockAt(x, y, z).setType(Material.BARRIER, false);
                }
            }
        }

        List<List<Integer>> pillars = List.of(
                List.of(10, 10), List.of(-10, 10), List.of(10, -10), List.of(-10, -10),
                List.of(18, 0), List.of(-18, 0), List.of(0, 18), List.of(0, -18)
        );
        for (List<Integer> c : pillars) {
            int px = c.get(0);
            int pz = c.get(1);
            for (int y = 65; y <= 68; y++) eventWorld.getBlockAt(px, y, pz).setType(pillarMat, false);
            eventWorld.getBlockAt(px, 69, pz).setType(lightMat, false);
        }
        eventWorld.getBlockAt(0, 64, 0).setType(Material.BEACON, false);
    }


    public void stopEvent(boolean giveRewards) {
        if (eventTickTask != null) { eventTickTask.cancel(); eventTickTask = null; }
        if (bossBar != null) { bossBar.removeAll(); bossBar = null; }
        if (activeType == null) return;

        EventType finishedType = activeType;
        activeType = null;
        lobbyPhase = false;

        List<Player> survivors = getPlayersInArena();
        if (giveRewards && !survivors.isEmpty()) {
            List<String> cmds = getConfig().getStringList("rewards." + finishedType.key);
            for (Player p : survivors) {
                for (String cmd : cmds) Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd.replace("%player%", p.getName()));
                p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
                p.sendMessage(color("&#0055ff&l⚡ &#00E5FF&lИВЕНТ ЗАВЕРШЁН &8» &#00FF66Вы выжили и получили награду!"));
            }
            Bukkit.broadcastMessage(color("&#0055ff&l⚡ &#00E5FF&lИВЕНТ &8» " + finishedType.title + " &fзавершился! Выживших героев: &#00FF66" + survivors.size()));
        }

        if (eventWorld != null) {
            for (Player p : new ArrayList<>(eventWorld.getPlayers())) leaveArena(p);
            for (Entity ent : eventWorld.getEntities()) {
                if (!(ent instanceof Player)) ent.remove();
            }
        }
        savedLocations.clear();
    }

    private void fillEventChest(Inventory inv, int tier) {
        ItemStack[] loot = {
                new ItemStack(Material.DIAMOND, 2 + tier * 2),
                new ItemStack(Material.GOLDEN_APPLE, 1 + tier),
                new ItemStack(Material.EMERALD, 4 + tier * 3),
                new ItemStack(Material.EXPERIENCE_BOTTLE, 8 * tier),
                new ItemStack(Material.NETHERITE_SCRAP, tier)
        };
        for (int i = 0; i < 3; i++) inv.setItem(random.nextInt(inv.getSize()), loot[random.nextInt(loot.length)]);
    }

    private List<Player> getPlayersInArena() {
        return (eventWorld == null) ? Collections.emptyList() : new ArrayList<>(eventWorld.getPlayers());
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
    public void onPvP(EntityDamageByEntityEvent e) {
        if (eventWorld != null && e.getEntity().getWorld().equals(eventWorld)) {
            if (e.getEntity() instanceof Player && e.getDamager() instanceof Player) {
                if (activeType == null || lobbyPhase || !activeType.pvpEnabled) e.setCancelled(true);
            }
        }
    }

    @EventHandler
    public void onExplode(EntityExplodeEvent e) {
        if (eventWorld != null && e.getLocation().getWorld().equals(eventWorld)) e.blockList().clear();
    }

    @EventHandler
    public void onBreak(BlockBreakEvent e) {
        if (eventWorld != null && e.getBlock().getWorld().equals(eventWorld) && !e.getPlayer().isOp()) e.setCancelled(true);
    }

    @EventHandler
    public void onPlace(BlockPlaceEvent e) {
        if (eventWorld != null && e.getBlock().getWorld().equals(eventWorld) && !e.getPlayer().isOp()) e.setCancelled(true);
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        if (eventWorld != null && e.getPlayer().getWorld().equals(eventWorld)) {
            Location back = savedLocations.remove(e.getPlayer().getUniqueId());
            if (back != null && back.getWorld() != null) {
                e.setRespawnLocation(back);
            } else {
                World spawn = Bukkit.getWorld(getConfig().getString("settings.spawn-world-name", "world"));
                if (spawn != null) e.setRespawnLocation(spawn.getSpawnLocation());
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        if (eventWorld != null && e.getPlayer().getWorld().equals(eventWorld)) leaveArena(e.getPlayer());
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
            if (sub.equals("join") && sender instanceof Player p) { joinArena(p); return true; }
            if (sub.equals("leave") && sender instanceof Player p) { leaveArena(p); return true; }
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
        if (sender instanceof Player p) openEventMenu(p);
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String alias, String[] args) {
        List<String> list = Arrays.asList(args);
        if (list.size() == 1) {
            return sender.hasPermission("mirtime.events.admin")
                    ? List.of("join", "leave", "start", "stop", "reload")
                    : List.of("join", "leave");
        }
        if (list.size() == 2 && list.get(0).equalsIgnoreCase("start") && sender.hasPermission("mirtime.events.admin")) {
            return List.of("zombie", "meteor", "blood", "void");
        }
        return Collections.emptyList();
    }

    private ItemStack makeItem(Material mat, String name, List<String> lore, boolean glow) {
        ItemStack is = new ItemStack(mat);
        ItemMeta m = is.getItemMeta();
        if (m != null) {
            m.setDisplayName(color(name));
            if (lore != null) {
                List<String> l = new ArrayList<>();
                for (String s : lore) l.add(color(s));
                m.setLore(l);
            }
            if (glow) m.addEnchant(Enchantment.UNBREAKING, 1, true);
            m.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS);
            is.setItemMeta(m);
        }
        return is;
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
