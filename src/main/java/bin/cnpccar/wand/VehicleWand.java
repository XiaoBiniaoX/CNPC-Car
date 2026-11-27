package bin.cnpccar.wand;

import bin.cnpccar.api.*;
import bin.cnpccar.core.*;
import bin.cnpccar.network.VehicleNetwork;
import java.util.*;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.*;
import net.minecraft.item.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.*;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraft.world.World;
import net.minecraftforge.event.world.WorldEvent;
import net.minecraftforge.fml.common.FMLCommonHandler;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.PlayerEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import noppes.npcs.entity.EntityNPCInterface;

/** Runtime-only NPC selection. Register one instance in RegistryEvent.Register<Item>. */
public final class VehicleWand extends Item {
    public static final int BREAD_BROWN = 0xA66B3F, RANGE = 50;
    private static final class Selection {
        final UUID npc; final int dimension;
        Selection(UUID npc, int dimension) { this.npc = npc; this.dimension = dimension; }
    }
    private static final Map<UUID, Selection> SELECTED = new HashMap<>();
    public VehicleWand() { setMaxStackSize(1); }
    public static boolean holding(EntityPlayer player) {
        return player.getHeldItemMainhand().getItem() instanceof VehicleWand || player.getHeldItemOffhand().getItem() instanceof VehicleWand;
    }
    @Override public boolean itemInteractionForEntity(ItemStack stack, EntityPlayer player, EntityLivingBase target, EnumHand hand) {
        return interact(player, target) != EnumActionResult.PASS;
    }
    public static EnumActionResult interact(EntityPlayer player, Entity target) {
        if (player.world.isRemote) return EnumActionResult.SUCCESS;
        EntityPlayerMP sender = (EntityPlayerMP)player;
        if (!VehicleNetwork.allowed(sender, false)) return EnumActionResult.FAIL;
        if (target instanceof EntityNPCInterface) {
            if (!VehicleCore.validNpc((EntityNPCInterface)target) || target.world != player.world || player.getDistanceSq(target) > RANGE * RANGE) return EnumActionResult.FAIL;
            SELECTED.put(player.getUniqueID(), new Selection(target.getUniqueID(), player.dimension));
            player.sendMessage(new TextComponentTranslation("cnpccar.wand.selected", target.getDisplayName()));
            return EnumActionResult.SUCCESS;
        }
        VehicleAdapter adapter = VehicleRegistry.find(target);
        if (adapter == null) { SELECTED.remove(player.getUniqueID()); return EnumActionResult.PASS; }
        Entity vehicle = VehicleRegistry.root(target);
        Selection selected = SELECTED.remove(player.getUniqueID());
        Entity entity = selected != null && selected.dimension == player.dimension ? sender.getServerWorld().getEntityFromUuid(selected.npc) : null;
        VehicleResult result = entity instanceof EntityNPCInterface && vehicle != null && !(vehicle instanceof EntityNPCInterface)
            && vehicle.world == player.world && !vehicle.isDead && player.getDistanceSq(entity) <= RANGE * RANGE && player.getDistanceSq(vehicle) <= RANGE * RANGE
            ? VehicleAPI.enter((EntityNPCInterface)entity, vehicle, "", false) : VehicleResult.fail("SELECT_NPC_FIRST");
        player.sendMessage(new TextComponentTranslation("cnpccar.result." + result.code().toLowerCase(Locale.ROOT)));
        return result.success() ? EnumActionResult.SUCCESS : EnumActionResult.FAIL;
    }
    @Override public ActionResult<ItemStack> onItemRightClick(World world, EntityPlayer player, EnumHand hand) {
        if (world.isRemote) open();
        return new ActionResult<>(EnumActionResult.SUCCESS, player.getHeldItem(hand));
    }
    @SideOnly(Side.CLIENT) private static void open() { bin.cnpccar.client.CarClient.openWand(); }
    public static void forgetVehicle(UUID vehicle) {
        MinecraftServer server = FMLCommonHandler.instance().getMinecraftServerInstance();
        SELECTED.entrySet().removeIf(entry -> {
            Entity npc = server == null ? null : server.getEntityFromUuid(entry.getValue().npc);
            if (npc == null) return true;
            Entity root = VehicleRegistry.root(npc.getRidingEntity());
            return root != null && root.getUniqueID().equals(vehicle);
        });
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) { SELECTED.remove(event.player.getUniqueID()); }
    @SubscribeEvent public static void dimension(PlayerEvent.PlayerChangedDimensionEvent event) { SELECTED.remove(event.player.getUniqueID()); }
    @SubscribeEvent public static void unload(WorldEvent.Unload event) {
        if (!event.getWorld().isRemote && event.getWorld().provider.getDimension() == 0) stopped();
    }
    public static void stopped() { SELECTED.clear(); }
    @SubscribeEvent public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        MinecraftServer server = FMLCommonHandler.instance().getMinecraftServerInstance();
        if (server == null || server.getTickCounter() % 20 != 0) return;
        SELECTED.entrySet().removeIf(entry -> {
            EntityPlayerMP player = server.getPlayerList().getPlayerByUUID(entry.getKey());
            if (player == null || player.dimension != entry.getValue().dimension || !holding(player)) return true;
            Entity npc = player.getServerWorld().getEntityFromUuid(entry.getValue().npc);
            return npc == null || !npc.isEntityAlive() || npc.isDead || player.getDistanceSq(npc) > RANGE * RANGE;
        });
    }
}
