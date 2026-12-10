package com.aermini.whosrotten.manager;

import com.aermini.whosrotten.WhosRotten;
import com.aermini.whosrotten.game.GameMap;
import com.aermini.whosrotten.game.GamePlayer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.*;

public class ConfigManager {
    private final WhosRotten plugin;
    private final Map<String, FileConfiguration> configs = new HashMap<>();
    private volatile Map<Integer, Map<?, ?>> colorsById = Collections.emptyMap();
    private final Map<String, GameMap> maps = new HashMap<>();
    private final Map<UUID, GamePlayer> players = new HashMap<>();

    private String currentGameName;
    private int startTimer;
    private int gameTimer;
    private String winner;
    private int eventCooldown;
    private String mapDisplayName;
    private int gameStartTotalPlayers;

    public ConfigManager(WhosRotten plugin) {
        this.plugin = plugin;
        loadAll();
    }

    public void loadAll() {
        configs.clear();
        maps.clear();
        String[] files = {"config.yml", "message.yml", "game.yml", "item.yml", "kit.yml", "menu.yml"};
        for (String name : files) {
            File file = new File(plugin.getDataFolder(), name);
            if (!file.exists()) {
                plugin.saveResource(name, false);
            }
            configs.put(name, YamlConfiguration.loadConfiguration(file));
        }
        // Existing installations keep their item.yml when the plugin is upgraded.
        FileConfiguration items = getItemConfig();
        if (items.getInt("discover.cd") == 10
                && "&6狼人探测器&e&l&n(右键开启，持续10秒，30秒CD)".equals(items.getString("discover.name"))) {
            items.set("discover.cd", 30);
        }
        loadColors();
        loadMaps();
    }

    public void reload() {
        loadAll();
    }

    private void loadMaps() {
        maps.clear();
        ConfigurationSection mapsSec = configs.get("game.yml").getConfigurationSection("maps");
        if (mapsSec == null) return;
        for (String key : mapsSec.getKeys(false)) {
            ConfigurationSection sec = mapsSec.getConfigurationSection(key);
            GameMap map = new GameMap(key);
            map.setDisplayName(sec.getString("display", key));
            map.setRegion(sec.getString("region", ""));
            map.setMin(sec.getInt("min", 12));
            map.setMax(sec.getInt("max", 24));
            String region = sec.getString("region", "");
            String lobbyStr = sec.getString("lobby", "");
            map.setLobby(GameMap.parseLocation(lobbyStr, region));
            List<String> spawns = sec.getStringList("spawnpoints");
            for (String s : spawns) {
                Location loc = GameMap.parseLocation(s, region);
                if (loc != null) map.addSpawnPoint(loc);
            }
            List<String> emeralds = sec.getStringList("emeralds");
            for (String s : emeralds) {
                Location loc = GameMap.parseLocation(s, region);
                if (loc != null) map.addEmeraldSpawn(loc);
            }
            maps.put(key, map);
        }
    }

    public void saveMapData(GameMap map) {
        FileConfiguration gameYml = configs.get("game.yml");
        String base = "maps." + map.getGameName();
        gameYml.set(base + ".display", map.getDisplayName());
        gameYml.set(base + ".region", map.getRegion());
        gameYml.set(base + ".min", map.getMin());
        gameYml.set(base + ".max", map.getMax());
        gameYml.set(base + ".lobby", GameMap.locationToString(map.getLobby()));
        List<String> spawns = new ArrayList<>();
        for (org.bukkit.Location loc : map.getSpawnPoints()) spawns.add(GameMap.locationToString(loc));
        gameYml.set(base + ".spawnpoints", spawns);
        List<String> emeralds = new ArrayList<>();
        for (org.bukkit.Location loc : map.getEmeraldSpawns()) emeralds.add(GameMap.locationToString(loc));
        gameYml.set(base + ".emeralds", emeralds);
        try {
            gameYml.save(new File(plugin.getDataFolder(), "game.yml"));
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public FileConfiguration getConfig() { return configs.get("config.yml"); }
    public FileConfiguration getMessage() { return configs.get("message.yml"); }
    public FileConfiguration getGameConfig() { return configs.get("game.yml"); }
    public FileConfiguration getItemConfig() { return configs.get("item.yml"); }
    public FileConfiguration getKitConfig() { return configs.get("kit.yml"); }
    public FileConfiguration getMenuConfig() { return configs.get("menu.yml"); }

    public GameMap getMap(String name) { return maps.get(name); }
    public Collection<GameMap> getAllMaps() { return maps.values(); }

    public GamePlayer getGamePlayer(UUID uuid) { return players.get(uuid); }
    public GamePlayer getOrCreateGamePlayer(UUID uuid) {
        return players.computeIfAbsent(uuid, GamePlayer::new);
    }
    public void removeGamePlayer(UUID uuid) { players.remove(uuid); }
    public Map<UUID, GamePlayer> getAllGamePlayers() { return players; }

    public String getMsg(String key) {
        Object val = configs.get("message.yml").get(key);
        if (val instanceof List) {
            List<String> list = (List<String>) val;
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < list.size(); i++) {
                if (i > 0) sb.append("\n");
                sb.append(list.get(i));
            }
            return sb.toString();
        }
        return val != null ? val.toString() : "";
    }

    public List<String> getMsgList(String key) {
        Object val = configs.get("message.yml").get(key);
        if (val instanceof List) return (List<String>) val;
        if (val != null) return Collections.singletonList(val.toString());
        return Collections.emptyList();
    }

    public ConfigurationSection getKitSection(String kitId) {
        return configs.get("kit.yml").getConfigurationSection(kitId);
    }

    public ConfigurationSection getColorSection(String colorId) {
        List<Map<?, ?>> colors = configs.get("config.yml").getMapList("colors");
        for (Map<?, ?> c : colors) {
            if (String.valueOf(c.get("id")).equals(colorId)) {

                return null;
            }
        }
        return null;
    }

    private void loadColors() {
        List<Map<?, ?>> entries = getConfig().getMapList("colors");
        Map<Integer, Map<?, ?>> byId = new LinkedHashMap<>();
        Set<Integer> usedRgb = new HashSet<>();
        // Existing servers keep their config.yml. Repair only the original brown/orange pair.
        boolean hasLegacyBrown = entries.stream().anyMatch(entry -> parseColorId(entry.get("id")) == 6
                && "深褐色".equals(entry.get("text")) && "#816431".equals(entry.get("color")));
        for (Map<?, ?> entry : entries) {
            int id = parseColorId(entry.get("id"));
            String hex = String.valueOf(entry.get("color")).trim();
            if (hex.startsWith("#")) hex = hex.substring(1);
            if (id <= 0 || !hex.matches("[0-9a-fA-F]{1,6}")) {
                plugin.getPluginLogger().warning("已跳过 config.yml 中无效的颜色: " + entry);
                continue;
            }
            int rgb = Integer.parseInt(hex, 16);
            if (hasLegacyBrown && id == 7 && rgb == 0x816431 && "橙色".equals(entry.get("text"))) {
                rgb = 0xFFA500;
            }
            if (byId.containsKey(id) || !usedRgb.add(rgb)) {
                plugin.getPluginLogger().warning("已跳过 config.yml 中编号或护甲颜色重复的颜色: " + entry);
                continue;
            }
            Map<Object, Object> color = new LinkedHashMap<>(entry);
            color.put("id", id);
            color.put("color", String.format(Locale.ROOT, "#%06X", rgb));
            byId.put(id, Collections.unmodifiableMap(color));
        }
        colorsById = Collections.unmodifiableMap(byId);
    }

    private static int parseColorId(Object value) {
        try {
            return Integer.parseInt(String.valueOf(value).trim());
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    public Set<Integer> getColorIds() { return colorsById.keySet(); }

    public Map<?, ?> getColorMap(String colorId) {
        return colorsById.get(parseColorId(colorId));
    }

    public ConfigurationSection getItemSection(String itemId) {
        return configs.get("item.yml").getConfigurationSection(itemId);
    }

    public int getStartTimer() { return startTimer; }
    public void setStartTimer(int t) { this.startTimer = t; }
    public int getGameTimer() { return gameTimer; }
    public void setGameTimer(int t) { this.gameTimer = t; }
    public String getWinner() { return winner; }
    public void setWinner(String w) { this.winner = w; }
    public int getEventCooldown() { return eventCooldown; }
    public void setEventCooldown(int cd) { this.eventCooldown = cd; }
    public String getMapDisplayName() { return mapDisplayName; }
    public void setMapDisplayName(String name) { this.mapDisplayName = name; }
    public String getCurrentGameName() { return currentGameName; }
    public void setCurrentGameName(String name) { this.currentGameName = name; }

    public int getOnlinePlayers() {
        return players.size();
    }
    public int getTotalPlayers() { return gameStartTotalPlayers; }
    public void setGameStartTotalPlayers(int n) { this.gameStartTotalPlayers = n; }
    public int getMaxPlayers() {
        GameMap map = maps.get(currentGameName);
        return map != null ? map.getMax() : 24;
    }
    public int getMinPlayers() {
        GameMap map = maps.get(currentGameName);
        return map != null ? map.getMin() : 12;
    }

    public int getKitCount(String kitId) {
        int count = 0;
        for (GamePlayer gp : players.values()) {
            if (gp.isAlive() && gp.getKitId().equals(kitId)) count++;
        }
        return count;
    }

    public int getKitGT(String kitId) {
        ConfigurationSection sec = getKitSection(kitId);
        return sec != null ? sec.getInt("gt", 0) : 0;
    }
}
