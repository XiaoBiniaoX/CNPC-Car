package bin.cnpccar.wand;

import bin.cnpccar.api.*;
import bin.cnpccar.core.*;
import bin.cnpccar.network.VehicleNetwork;
import java.util.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.DistExecutor;
import noppes.npcs.entity.EntityNPCInterface;

/** Selection is per player and runtime-only. No item or player NBT is written. */
public final class VehicleWand extends Item {
    public static final int BREAD_BROWN = 0xA66B3F;
    public static final int RANGE = 50;
    private record Selection(UUID npc, String dimension) {}
    private static final Map<UUID, Selection> SELECTED = new HashMap<>();
    public VehicleWand() { super(new Properties().stacksTo(1)); }
    public static boolean holding(Player player) { return player.getMainHandItem().getItem() instanceof VehicleWand || player.getOffhandItem().getItem() instanceof VehicleWand; }
    @Override public InteractionResult interactLivingEntity(ItemStack stack, Player player, LivingEntity target, InteractionHand hand) {
        return interact(player, target);
    }
    public static InteractionResult interact(Player player, Entity target) {
        if (player.level().isClientSide) return InteractionResult.SUCCESS;
        ServerPlayer sender = (ServerPlayer)player;
        if (!VehicleNetwork.allowed(sender, false)) return InteractionResult.FAIL;
        if (target instanceof EntityNPCInterface npc && VehicleCore.validNpc(npc) && player.distanceToSqr(npc) <= RANGE * RANGE) {
            SELECTED.put(player.getUUID(), new Selection(npc.getUUID(), npc.level().dimension().location().toString()));
            player.sendSystemMessage(Component.translatable("cnpccar.wand.selected", npc.getName())); return InteractionResult.SUCCESS;
        }
        if (VehicleRegistry.find(target) == null) { SELECTED.remove(player.getUUID()); return InteractionResult.PASS; }
        Selection selected = SELECTED.remove(player.getUUID());
        Entity entity = selected != null && selected.dimension.equals(player.level().dimension().location().toString())
            ? sender.serverLevel().getEntity(selected.npc) : null;
        VehicleResult result = entity instanceof EntityNPCInterface npc && player.distanceToSqr(npc) <= RANGE * RANGE && player.distanceToSqr(target) <= RANGE * RANGE
            ? VehicleAPI.enter(npc, target, "", false) : VehicleResult.fail("SELECT_NPC_FIRST");
        player.sendSystemMessage(Component.translatable("cnpccar.result." + result.code().toLowerCase(Locale.ROOT)));
        return result.success() ? InteractionResult.SUCCESS : InteractionResult.FAIL;
    }
    @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (level.isClientSide) DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> bin.cnpccar.client.CarClient.openWand());
        return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide);
    }
    public static void forgetVehicle(UUID vehicle) {
        // Selection holds an NPC only; dropping stale riding NPCs also invalidates associated selections.
        SELECTED.entrySet().removeIf(entry -> {
            var server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
            if (server == null) return true;
            for (var level : server.getAllLevels()) {
                Entity npc = level.getEntity(entry.getValue().npc);
                if (npc != null) return npc.getVehicle() != null && npc.getVehicle().getUUID().equals(vehicle);
            }
            return true;
        });
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) { SELECTED.remove(event.getEntity().getUUID()); }
    @SubscribeEvent public static void dimension(PlayerEvent.PlayerChangedDimensionEvent event) { SELECTED.remove(event.getEntity().getUUID()); }
    @SubscribeEvent public static void stop(ServerStoppedEvent event) { SELECTED.clear(); }
    @SubscribeEvent public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        var server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null || server.getTickCount() % 20 != 0) return;
        SELECTED.entrySet().removeIf(entry -> {
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            if (player == null || !entry.getValue().dimension.equals(player.level().dimension().location().toString())) return true;
            Entity npc = player.serverLevel().getEntity(entry.getValue().npc);
            return npc == null || !npc.isAlive() || npc.isRemoved() || player.distanceToSqr(npc) > RANGE * RANGE;
        });
    }
}
