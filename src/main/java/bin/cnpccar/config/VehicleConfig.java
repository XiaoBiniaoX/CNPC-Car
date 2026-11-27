package bin.cnpccar.config;

import bin.cnpccar.api.VehicleAdapter.Capability;
import bincnpc.gun.common.api.SafeJson;
import bincnpc.gun.common.config.Parameter;
import com.google.gson.*;
import java.util.*;

/** The real Gun parameter schema is shared with the editor; validate at ingress. */
public final class VehicleConfig {
    public static final class Field {
        private final String page, title; private final Parameter parameter; private final Capability capability;
        public Field(String page,String title,Parameter parameter,Capability capability) { this.page=page; this.title=title; this.parameter=parameter; this.capability=capability; }
        public String page() { return page; } public String title() { return title; } public Parameter parameter() { return parameter; } public Capability capability() { return capability; }
        @Override public boolean equals(Object o) { if (this==o) return true; if (!(o instanceof Field)) return false; Field f=(Field)o; return Objects.equals(page,f.page)&&Objects.equals(title,f.title)&&Objects.equals(parameter,f.parameter)&&capability==f.capability; }
        @Override public int hashCode() { return Objects.hash(page,title,parameter,capability); }
    }
    public static final Map<String,Field> SCHEMA = new LinkedHashMap<>();
    static {
        add("passenger","允许 NPC 被挤下车",Parameter.bool("ejectable",false),null);
        add("passenger","驾驶必须坐在驾驶位",Parameter.bool("driverSeatRequired",true),Capability.DRIVER);
        add("passenger","允许敌对玩家上车",Parameter.bool("hostilePlayers",false),null);
        add("passenger","无任务时",Parameter.choice("idle","STAY","STAY","EXIT_10S"),null);
        add("passenger","雇佣 NPC 自动跟随上车",Parameter.bool("autoBoard",true),null);
        add("passenger","允许替补驾驶员",Parameter.bool("replaceDriver",true),Capability.DRIVER);
        add("combat","允许车载武器",Parameter.bool("weapons",true),Capability.WEAPONS);
        add("combat","允许驾驶员使用武器",Parameter.bool("driverWeapons",true),Capability.WEAPONS);
        add("combat","允许跨座位操作武器",Parameter.bool("remoteWeapons",false),Capability.WEAPONS);
        add("combat","最大索敌范围",Parameter.number("searchRange",128,5,512),Capability.WEAPONS);
        add("combat","最小开火距离",Parameter.number("minRange",0,0,512),Capability.WEAPONS);
        add("combat","最大开火距离",Parameter.number("maxRange",100,5,512),Capability.WEAPONS);
        add("combat","开火间隔（Tick）",Parameter.integer("fireInterval",20,1,12000),Capability.WEAPONS);
        add("combat","开火误差",Parameter.number("spread",0,0,45),Capability.WEAPONS);
        add("combat","瞄准精度（度）",Parameter.number("precision",3,0.1,45),Capability.WEAPONS);
        add("combat","索敌间隔（Tick）",Parameter.integer("searchInterval",20,5,1200),Capability.WEAPONS);
        add("combat","攻击玩家",Parameter.bool("attackPlayers",true),Capability.WEAPONS);
        add("combat","攻击中立单位",Parameter.bool("attackNeutral",false),Capability.WEAPONS);
        add("combat","攻击友军",Parameter.bool("attackAllies",false),Capability.WEAPONS);
        add("combat","攻击其他载具",Parameter.bool("attackVehicles",true),Capability.WEAPONS);
        add("combat","目标优先级",Parameter.choice("priority","NEAREST","NEAREST","THREAT","DESIGNATED"),Capability.WEAPONS);
        add("combat","各武器独立索敌",Parameter.bool("independentTargets",true),Capability.WEAPONS);
        add("combat","允许集中攻击同一目标",Parameter.bool("sharedTarget",true),Capability.WEAPONS);
        add("ammo","无限子弹",Parameter.bool("infinite",false),Capability.WEAPONS);
        add("ammo","弹药来源",Parameter.choice("source","NATIVE","NATIVE","POOL","DIRECT"),Capability.WEAPONS);
        add("ammo","伪满仓数量",Parameter.integer("fakeFull",100,0,1000000),Capability.WEAPONS);
        add("ammo","独立弹药池容量",Parameter.integer("poolCapacity",100,0,1000000),Capability.WEAPONS);
        add("ammo","无弹药行为",Parameter.choice("empty","CANCEL","RAM","CANCEL","PANIC","RETREAT","DISMOUNT"),Capability.WEAPONS);
        add("ammo","击杀补充",Parameter.bool("killSupply",false),Capability.WEAPONS);
        add("ammo","每次击杀补充数量",Parameter.integer("killAmount",10,0,1000000),Capability.WEAPONS);
        add("ammo","定时补充",Parameter.bool("timedSupply",false),Capability.WEAPONS);
        add("ammo","补充间隔（秒）",Parameter.integer("supplySeconds",10,1,3600),Capability.WEAPONS);
        add("ammo","每次定时补充数量",Parameter.integer("supplyAmount",10,0,1000000),Capability.WEAPONS);
        add("ammo","补充上限",Parameter.integer("supplyLimit",100,0,1000000),Capability.WEAPONS);
        add("driver","允许 NPC 驾驶",Parameter.bool("drive",true),Capability.DRIVER);
        add("driver","驾驶不消耗能源",Parameter.bool("freeEnergy",true),Capability.FUEL);
        add("driver","驾驶速度",Parameter.choice("speed","MEDIUM","SLOW","MEDIUM","FAST","HIGH"),Capability.SPEED_LIMIT);
        add("driver","接近目标点",Parameter.choice("braking","GRADUAL","EMERGENCY","GRADUAL"),Capability.DRIVER);
        add("driver","转弯方式",Parameter.choice("turn","SMOOTH","SMOOTH","SHARP","DRIFT"),Capability.DRIVER);
        add("driver","障碍物处理",Parameter.choice("obstacle","DETOUR","DETOUR","WAIT","BREAK"),Capability.DRIVER);
        add("driver","路径点需要对齐 Y",Parameter.bool("alignPathY",false),Capability.DRIVER);
        add("driver","对地高度保持",Parameter.bool("groundHeightHold",false),Capability.AIR);
        add("driver","保持对地高度（格）",Parameter.number("groundHeight",24,3,256),Capability.AIR);
        add("driver","最低飞行高度",Parameter.number("minAltitude",16,2,256),Capability.AIR);
        add("driver","最高飞行高度",Parameter.number("maxAltitude",100,2,512),Capability.AIR);
        add("driver","目标接近高度",Parameter.number("attackAltitude",24,2,256),Capability.AIR);
        add("driver","爬升倍率",Parameter.number("climb",0.5,0.05,1),Capability.AIR);
        add("driver","下降倍率",Parameter.number("descend",0.5,0.05,1),Capability.AIR);
        add("driver","允许悬停",Parameter.bool("hover",true),Capability.HOVER);
        add("driver","自动起飞",Parameter.bool("takeOff",true),Capability.TAKE_OFF);
        add("driver","自动降落",Parameter.bool("land",false),Capability.LAND);
        add("driver","起落架",Parameter.choice("gear","AUTO","AUTO","DOWN","UP"),Capability.GEAR);
        add("driver","靠岸行为",Parameter.choice("shore","DISTANCE","APPROACH","DISTANCE","NEVER"),Capability.WATER);
        add("driver","目标潜水深度",Parameter.number("depth",8,0,128),Capability.DIVE);
        add("driver","最大安全潜水深度",Parameter.number("maxDepth",32,1,128),Capability.DIVE);
    }
    private final JsonObject values = new JsonObject();
    private final Map<String,JsonObject> stations = new LinkedHashMap<>();
    public VehicleConfig() { SCHEMA.forEach((k,f) -> values.add(k,SafeJson.copy(f.parameter.defaultValue))); }
    private static void add(String page,String title,Parameter p,Capability cap) { SCHEMA.put(p.id,new Field(page,title,p,cap)); }
    public boolean bool(String key) { return values.get(key).getAsBoolean(); }
    public double number(String key) { return values.get(key).getAsDouble(); }
    public int integer(String key) { return values.get(key).getAsInt(); }
    public String choice(String key) { return values.get(key).getAsString(); }
    public double stationNumber(String station,String key) { JsonObject data=stations.get(station); return data!=null&&data.has(key)?data.get(key).getAsDouble():number(key); }
    public boolean stationEnabled(String station) { JsonObject data=stations.get(station); return data==null||!data.has("enabled")||data.get("enabled").getAsBoolean(); }
    public JsonObject write() {
        JsonObject out=new JsonObject(); out.add("values",new JsonParser().parse(values.toString()));
        JsonObject overrides=new JsonObject(); stations.forEach((k,v)->overrides.add(k,new JsonParser().parse(v.toString()))); out.add("stations",overrides); return out;
    }
    public static VehicleConfig read(JsonObject input) {
        VehicleConfig config=new VehicleConfig();
        if (input.has("values")) for (Map.Entry<String,JsonElement> e:input.getAsJsonObject("values").entrySet()) {
            if (e.getKey().equals("safeDistance")) continue;
            Field field=SCHEMA.get(e.getKey()); if (field==null) throw new IllegalArgumentException("Unknown setting: "+e.getKey());
            config.values.add(e.getKey(),field.parameter.validate(e.getValue()));
        }
        if (config.number("minRange")>config.number("maxRange")||config.number("minAltitude")>config.number("maxAltitude")
            ||config.bool("groundHeightHold")&&config.number("groundHeight")>config.number("maxAltitude")||config.number("depth")>config.number("maxDepth")) throw new IllegalArgumentException("Invalid setting interval");
        if (input.has("stations")) {
            JsonObject overrides=input.getAsJsonObject("stations"); if (overrides.size()>128) throw new IllegalArgumentException("Too many stations");
            Set<String> allowed=new HashSet<>(Arrays.asList("minRange","maxRange","searchRange","fireInterval","spread","precision"));
            for (Map.Entry<String,JsonElement> e:overrides.entrySet()) {
                if (e.getKey().length()>256) throw new IllegalArgumentException("Station ID");
                JsonObject station=new JsonObject();
                for (Map.Entry<String,JsonElement> v:e.getValue().getAsJsonObject().entrySet()) {
                    if (v.getKey().equals("enabled")) station.add(v.getKey(),Parameter.bool("enabled",true).validate(v.getValue()));
                    else if (allowed.contains(v.getKey())) station.add(v.getKey(),SCHEMA.get(v.getKey()).parameter.validate(v.getValue()));
                    else throw new IllegalArgumentException("Station setting");
                }
                config.stations.put(e.getKey(),station);
                if (config.stationNumber(e.getKey(),"minRange")>config.stationNumber(e.getKey(),"maxRange")) throw new IllegalArgumentException("Station range");
            }
        }
        return config;
    }
    public double speedFraction() { switch(choice("speed")) { case "SLOW":return .2; case "MEDIUM":return .5; case "FAST":return .8; default:return 1; } }
}
