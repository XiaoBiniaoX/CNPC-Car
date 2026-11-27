package bin.cnpccar.config;

import bin.cnpccar.api.VehicleAdapter.Capability;
import bincnpc.gun.common.api.SafeJson;
import bincnpc.gun.common.config.Parameter;
import com.google.gson.*;
import java.util.LinkedHashMap;
import java.util.Map;

/** Reuses Gun's parameter validation and editor schema; all values are validated at ingress. */
public final class VehicleConfig {
    public record Field(String page, String title, Parameter parameter, Capability capability) {}
    public static final Map<String, Field> SCHEMA = new LinkedHashMap<>();
    static {
        add("passenger", "允许 NPC 被挤下车", Parameter.bool("ejectable", false), null);
        add("passenger", "驾驶必须坐在驾驶位", Parameter.bool("driverSeatRequired", true), Capability.DRIVER);
        add("passenger", "允许敌对玩家上车", Parameter.bool("hostilePlayers", false), null);
        add("passenger", "无任务时", Parameter.choice("idle", "STAY", "STAY", "EXIT_10S"), null);
        add("passenger", "雇佣 NPC 自动跟随上车", Parameter.bool("autoBoard", true), null);
        add("passenger", "允许替补驾驶员", Parameter.bool("replaceDriver", true), Capability.DRIVER);
        add("combat", "允许车载武器", Parameter.bool("weapons", true), Capability.WEAPONS);
        add("combat", "允许驾驶员使用武器", Parameter.bool("driverWeapons", true), Capability.WEAPONS);
        add("combat", "允许跨座位操作武器", Parameter.bool("remoteWeapons", false), Capability.WEAPONS);
        add("combat", "最大索敌范围", Parameter.number("searchRange", 128, 5, 512), Capability.WEAPONS);
        add("combat", "最小开火距离", Parameter.number("minRange", 0, 0, 512), Capability.WEAPONS);
        add("combat", "最大开火距离", Parameter.number("maxRange", 100, 5, 512), Capability.WEAPONS);
        add("combat", "开火间隔（Tick）", Parameter.integer("fireInterval", 20, 1, 12000), Capability.WEAPONS);
        add("combat", "开火误差", Parameter.number("spread", 0, 0, 45), Capability.WEAPONS);
        add("combat", "瞄准精度（度）", Parameter.number("precision", 3, 0.1, 45), Capability.WEAPONS);
        add("combat", "索敌间隔（Tick）", Parameter.integer("searchInterval", 20, 5, 1200), Capability.WEAPONS);
        add("combat", "攻击玩家", Parameter.bool("attackPlayers", true), Capability.WEAPONS);
        add("combat", "攻击中立单位", Parameter.bool("attackNeutral", false), Capability.WEAPONS);
        add("combat", "攻击友军", Parameter.bool("attackAllies", false), Capability.WEAPONS);
        add("combat", "攻击其他载具", Parameter.bool("attackVehicles", true), Capability.WEAPONS);
        add("combat", "目标优先级", Parameter.choice("priority", "NEAREST", "NEAREST", "THREAT", "DESIGNATED"), Capability.WEAPONS);
        add("combat", "各武器独立索敌", Parameter.bool("independentTargets", true), Capability.WEAPONS);
        add("combat", "允许集中攻击同一目标", Parameter.bool("sharedTarget", true), Capability.WEAPONS);
        add("ammo", "无限子弹", Parameter.bool("infinite", false), Capability.WEAPONS);
        add("ammo", "弹药来源", Parameter.choice("source", "NATIVE", "NATIVE", "POOL", "DIRECT"), Capability.WEAPONS);
        add("ammo", "伪满仓数量", Parameter.integer("fakeFull", 100, 0, 1000000), Capability.WEAPONS);
        add("ammo", "独立弹药池容量", Parameter.integer("poolCapacity", 100, 0, 1000000), Capability.WEAPONS);
        add("ammo", "无弹药行为", Parameter.choice("empty", "CANCEL", "RAM", "CANCEL", "PANIC", "RETREAT", "DISMOUNT"), Capability.WEAPONS);
        add("ammo", "击杀补充", Parameter.bool("killSupply", false), Capability.WEAPONS);
        add("ammo", "每次击杀补充数量", Parameter.integer("killAmount", 10, 0, 1000000), Capability.WEAPONS);
        add("ammo", "定时补充", Parameter.bool("timedSupply", false), Capability.WEAPONS);
        add("ammo", "补充间隔（秒）", Parameter.integer("supplySeconds", 10, 1, 3600), Capability.WEAPONS);
        add("ammo", "每次定时补充数量", Parameter.integer("supplyAmount", 10, 0, 1000000), Capability.WEAPONS);
        add("ammo", "补充上限", Parameter.integer("supplyLimit", 100, 0, 1000000), Capability.WEAPONS);
        add("driver", "允许 NPC 驾驶", Parameter.bool("drive", true), Capability.DRIVER);
        add("driver", "驾驶不消耗能源", Parameter.bool("freeEnergy", true), Capability.FUEL);
        add("driver", "驾驶速度", Parameter.choice("speed", "MEDIUM", "SLOW", "MEDIUM", "FAST", "HIGH"), Capability.SPEED_LIMIT);
        add("driver", "接近目标点", Parameter.choice("braking", "GRADUAL", "EMERGENCY", "GRADUAL"), Capability.DRIVER);
        add("driver", "转弯方式", Parameter.choice("turn", "SMOOTH", "SMOOTH", "SHARP", "DRIFT"), Capability.DRIVER);
        add("driver", "障碍物处理", Parameter.choice("obstacle", "DETOUR", "DETOUR", "WAIT", "BREAK"), Capability.DRIVER);
        add("driver", "路径点需要对齐 Y", Parameter.bool("alignPathY", false), Capability.DRIVER);
        add("driver", "对地高度保持", Parameter.bool("groundHeightHold", false), Capability.AIR);
        add("driver", "保持对地高度（格）", Parameter.number("groundHeight", 24, 3, 256), Capability.AIR);
        add("driver", "最低飞行高度", Parameter.number("minAltitude", 16, 2, 256), Capability.AIR);
        add("driver", "最高飞行高度", Parameter.number("maxAltitude", 100, 2, 512), Capability.AIR);
        add("driver", "目标接近高度", Parameter.number("attackAltitude", 24, 2, 256), Capability.AIR);
        add("driver", "爬升倍率", Parameter.number("climb", 0.5, 0.05, 1), Capability.AIR);
        add("driver", "下降倍率", Parameter.number("descend", 0.5, 0.05, 1), Capability.AIR);
        add("driver", "允许悬停", Parameter.bool("hover", true), Capability.HOVER);
        add("driver", "自动起飞", Parameter.bool("takeOff", true), Capability.TAKE_OFF);
        add("driver", "自动降落", Parameter.bool("land", false), Capability.LAND);
        add("driver", "起落架", Parameter.choice("gear", "AUTO", "AUTO", "DOWN", "UP"), Capability.GEAR);
        add("driver", "靠岸行为", Parameter.choice("shore", "DISTANCE", "APPROACH", "DISTANCE", "NEVER"), Capability.WATER);
        add("driver", "目标潜水深度", Parameter.number("depth", 8, 0, 128), Capability.DIVE);
        add("driver", "最大安全潜水深度", Parameter.number("maxDepth", 32, 1, 128), Capability.DIVE);
    }
    private JsonObject values = new JsonObject();
    private final Map<String, JsonObject> stations = new LinkedHashMap<>();
    public VehicleConfig() { SCHEMA.forEach((key, field) -> values.add(key, SafeJson.copy(field.parameter.defaultValue))); }
    private static void add(String page, String title, Parameter p, Capability cap) { SCHEMA.put(p.id, new Field(page, title, p, cap)); }
    public boolean bool(String key) { return values.get(key).getAsBoolean(); }
    public double number(String key) { return values.get(key).getAsDouble(); }
    public int integer(String key) { return values.get(key).getAsInt(); }
    public String choice(String key) { return values.get(key).getAsString(); }
    public double stationNumber(String station, String key) {
        JsonObject data = stations.get(station);
        return data != null && data.has(key) ? data.get(key).getAsDouble() : number(key);
    }
    public boolean stationEnabled(String station) {
        JsonObject data = stations.get(station); return data == null || !data.has("enabled") || data.get("enabled").getAsBoolean();
    }
    public JsonObject write() {
        JsonObject out = new JsonObject(); out.add("values", values.deepCopy());
        JsonObject overrides = new JsonObject(); stations.forEach((key, value) -> overrides.add(key, value.deepCopy()));
        out.add("stations", overrides); return out;
    }
    public static VehicleConfig read(JsonObject input) {
        VehicleConfig config = new VehicleConfig();
        if (input.has("values")) {
            JsonObject source = input.getAsJsonObject("values");
            for (var entry : source.entrySet()) {
                if (entry.getKey().equals("safeDistance")) continue; // Retired field: old saves remain readable, with no movement/fire gate.
                Field field = SCHEMA.get(entry.getKey());
                if (field == null) throw new IllegalArgumentException("Unknown setting: " + entry.getKey());
                config.values.add(entry.getKey(), field.parameter.validate(entry.getValue()));
            }
        }
        if (config.number("minRange") > config.number("maxRange") || config.number("minAltitude") > config.number("maxAltitude")
            || config.bool("groundHeightHold") && config.number("groundHeight") > config.number("maxAltitude")
            || config.number("depth") > config.number("maxDepth")) throw new IllegalArgumentException("Invalid setting interval");
        if (input.has("stations")) {
            JsonObject overrides = input.getAsJsonObject("stations");
            if (overrides.size() > 128) throw new IllegalArgumentException("Too many stations");
            for (var entry : overrides.entrySet()) {
                if (entry.getKey().length() > 256) throw new IllegalArgumentException("Station ID");
                JsonObject station = new JsonObject();
                for (var value : entry.getValue().getAsJsonObject().entrySet()) {
                    if (value.getKey().equals("enabled")) station.add("enabled", Parameter.bool("enabled", true).validate(value.getValue()));
                    else if (java.util.Set.of("minRange", "maxRange", "searchRange", "fireInterval", "spread", "precision").contains(value.getKey()))
                        station.add(value.getKey(), SCHEMA.get(value.getKey()).parameter.validate(value.getValue()));
                    else throw new IllegalArgumentException("Station setting");
                }
                config.stations.put(entry.getKey(), station);
                if (config.stationNumber(entry.getKey(), "minRange") > config.stationNumber(entry.getKey(), "maxRange"))
                    throw new IllegalArgumentException("Station range");
            }
        }
        return config;
    }
    public double speedFraction() {
        return switch (choice("speed")) { case "SLOW" -> .2; case "MEDIUM" -> .5; case "FAST" -> .8; default -> 1; };
    }
}
