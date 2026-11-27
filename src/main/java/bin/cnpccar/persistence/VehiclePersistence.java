package bin.cnpccar.persistence;

import bin.cnpccar.CNPCCar;
import bin.cnpccar.core.NpcVehicleData;
import bin.cnpccar.core.VehicleCore;
import bincnpc.gun.compat.cnpcplus.ExternalStoreBridge;
import com.google.gson.JsonParseException;
import net.minecraft.entity.Entity;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.WorldServer;
import net.minecraftforge.fml.common.FMLCommonHandler;
import noppes.npcs.entity.EntityNPCInterface;

/** Uses Gun's real content-addressed store with Car-owned NBT keys on the 4.1 baseline. */
public final class VehiclePersistence {
    public static final String KEY="CNPCCarData",ID="CNPCCarStoreId",STATE="CNPCCarStoreState";
    private static ExternalStoreBridge store;
    private VehiclePersistence() {}
    /** Call during mod initialization, before worlds are loaded. */
    public static void init() {
        // This shipped bridge accepts only cnpcgun and fixes its blob directory to that namespace.
        // Car references use distinct keys; identical content can safely share immutable blobs.
        if(store==null)store=new ExternalStoreBridge("cnpcgun",ID,STATE,KEY);
    }
    public static void load(EntityNPCInterface npc,NBTTagCompound tag) {
        if(npc.world.isRemote)return; init(); store.load(npc,tag);
        if(tag.hasKey(KEY,10)) {
            NpcVehicleData data=VehicleCore.data(npc);
            try { data.read(tag.getCompoundTag(KEY)); }
            catch(IllegalArgumentException|IllegalStateException|JsonParseException invalid) {
                CNPCCar.LOGGER.error("Invalid Car settings for NPC {}; original NBT retained",npc.getUniqueID(),invalid);
                data.read(new NBTTagCompound()); data.invalidData=tag.getCompoundTag(KEY).copy();
            }
        }
    }
    public static void save(EntityNPCInterface npc,NBTTagCompound tag) {
        if(npc.world.isRemote) { tag.setUniqueId("CNPCCarSource",npc.getUniqueID()); return; }
        init(); tag.setTag(KEY,VehicleCore.data(npc).write()); store.save(npc,tag);
    }
    public static boolean portable(NBTTagCompound tag) {
        MinecraftServer server=FMLCommonHandler.instance().getMinecraftServerInstance();
        if(server==null||!server.isCallingFromMinecraftThread())return false;
        if(tag.hasUniqueId("CNPCCarSource")) {
            for(WorldServer world:server.worlds) {
                Entity entity=world.getEntityFromUuid(tag.getUniqueId("CNPCCarSource"));
                if(entity instanceof EntityNPCInterface) { tag.setTag(KEY,VehicleCore.data((EntityNPCInterface)entity).write()); tag.removeTag("CNPCCarSource"); tag.removeTag(ID); tag.removeTag(STATE); break; }
            }
            if(tag.hasUniqueId("CNPCCarSource"))return false;
        }
        init(); return store.portable(tag,ID,STATE,KEY);
    }
}
