package bin.cnpccar.persistence;

import bin.cnpccar.CNPCCar;
import bin.cnpccar.core.NpcVehicleData;
import bincnpc.gun.compat.cnpcplus.ExternalStoreBridge;
import com.google.gson.JsonParseException;
import net.minecraft.nbt.CompoundTag;
import noppes.npcs.entity.EntityNPCInterface;

/** Uses the same CNPCplus atomic/fork/portable store bridge as Gun, not a parallel store. */
public final class VehiclePersistence {
    public static final String KEY = "CNPCCarData", ID = "CNPCCarStoreId", STATE = "CNPCCarStoreState";
    private static ExternalStoreBridge store;
    private VehiclePersistence() {}
    private static ExternalStoreBridge store() {
        if (store == null) store = new ExternalStoreBridge("cnpccar", ID, STATE, KEY);
        return store;
    }
    public static void load(EntityNPCInterface npc, CompoundTag tag) {
        if (npc.level().isClientSide) return;
        store().load(npc, tag);
        if (tag.contains(KEY, 10)) {
            try { ((NpcVehicleData.Access)npc).cnpccar$data().read(tag.getCompound(KEY)); }
            catch (IllegalArgumentException | IllegalStateException | JsonParseException invalid) {
                CNPCCar.LOGGER.error("Invalid Car settings for NPC {}; original NBT retained", npc.getUUID(), invalid);
                ((NpcVehicleData.Access)npc).cnpccar$data().read(new CompoundTag());
                ((NpcVehicleData.Access)npc).cnpccar$data().invalidData = tag.getCompound(KEY).copy();
            }
        }
    }
    public static void save(EntityNPCInterface npc, CompoundTag tag) {
        if (npc.level().isClientSide) { tag.putUUID("CNPCCarSource", npc.getUUID()); return; }
        tag.put(KEY, ((NpcVehicleData.Access)npc).cnpccar$data().write()); store().save(npc, tag);
    }
    public static boolean portable(CompoundTag tag) {
        if (tag.hasUUID("CNPCCarSource")) {
            var server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
            if (server == null || !server.isSameThread()) return false;
            for (var level : server.getAllLevels()) {
                var source = level.getEntity(tag.getUUID("CNPCCarSource"));
                if (source instanceof EntityNPCInterface npc) {
                    tag.put(KEY, ((NpcVehicleData.Access)npc).cnpccar$data().write());
                    tag.remove("CNPCCarSource"); tag.remove(ID); tag.remove(STATE); break;
                }
            }
            if (tag.hasUUID("CNPCCarSource")) return false;
        }
        return store().portable(tag, ID, STATE, KEY);
    }
}
