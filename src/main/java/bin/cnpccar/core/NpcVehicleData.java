package bin.cnpccar.core;

import bin.cnpccar.api.VehicleAdapter.Category;
import bin.cnpccar.config.VehicleConfig;
import com.google.gson.*;
import java.util.*;
import net.minecraft.nbt.NBTTagCompound;

public final class NpcVehicleData {
    public interface Access { NpcVehicleData cnpccar$data(); }
    public final Map<Category,VehicleConfig> profiles=new EnumMap<>(Category.class);
    public final Map<String,Integer> pools=new HashMap<>();
    public NBTTagCompound invalidData;
    public UUID vehicle,ignoredVehicle;
    public String dimension="",seat="";
    public long idleSince=-1,nextSupply,revision;
    public NpcVehicleData() { for (Category c:Category.values()) profiles.put(c,new VehicleConfig()); }
    public VehicleConfig config(Category category) { return profiles.get(category); }
    public void unbind() { vehicle=null; dimension=""; seat=""; idleSince=-1; nextSupply=0; }
    public NBTTagCompound write() {
        NBTTagCompound out=new NBTTagCompound(); out.setInteger("Version",1);
        JsonObject settings=new JsonObject(); profiles.forEach((k,v)->settings.add(k.name(),v.write())); out.setString("Profiles",settings.toString());
        NBTTagCompound ammo=new NBTTagCompound(); pools.forEach(ammo::setInteger); out.setTag("Pools",ammo);
        if (invalidData!=null) out.setTag("InvalidData",invalidData.copy());
        if (vehicle!=null) { out.setUniqueId("Vehicle",vehicle); out.setString("Dimension",dimension); out.setString("Seat",seat); }
        return out;
    }
    public void read(NBTTagCompound tag) {
        invalidData=tag.hasKey("InvalidData",10)?tag.getCompoundTag("InvalidData").copy():null;
        if (tag.getInteger("Version")>1) throw new IllegalArgumentException("Unsupported Car data version");
        profiles.clear(); for(Category c:Category.values()) profiles.put(c,new VehicleConfig());
        if(tag.hasKey("Profiles")) { JsonObject source=new JsonParser().parse(tag.getString("Profiles")).getAsJsonObject(); for(Category c:Category.values()) if(source.has(c.name())) profiles.put(c,VehicleConfig.read(source.getAsJsonObject(c.name()))); }
        pools.clear(); NBTTagCompound ammo=tag.getCompoundTag("Pools");
        for(String key:ammo.getKeySet()) if(key.length()<=320) pools.put(key,Math.max(0,Math.min(1000000,ammo.getInteger(key))));
        unbind(); ignoredVehicle=null;
        if(tag.hasUniqueId("Vehicle")) { vehicle=tag.getUniqueId("Vehicle"); dimension=tag.getString("Dimension"); seat=tag.getString("Seat"); }
    }
}
