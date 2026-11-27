package bin.cnpccar;

import bin.cnpccar.combat.AmmunitionSystem;
import bin.cnpccar.core.VehicleCore;
import bin.cnpccar.network.VehicleNetwork;
import bin.cnpccar.passenger.PassengerSystem;
import bin.cnpccar.script.CNPCScriptAPI;
import bin.cnpccar.wand.VehicleWand;
import com.mojang.logging.LogUtils;
import net.minecraft.world.item.Item;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.registries.*;
import org.slf4j.Logger;

@Mod(CNPCCar.MOD_ID)
public final class CNPCCar {
    public static final String MOD_ID = "cnpccar";
    public static final Logger LOGGER = LogUtils.getLogger();
    public static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, MOD_ID);
    public static final RegistryObject<Item> WAND = ITEMS.register("vehicle_wand", VehicleWand::new);
    public CNPCCar() {
        var bus = FMLJavaModLoadingContext.get().getModEventBus();
        ITEMS.register(bus); bus.addListener(this::setup); bus.addListener(this::creative);
        VehicleNetwork.init();
        MinecraftForge.EVENT_BUS.register(VehicleCore.INSTANCE);
        MinecraftForge.EVENT_BUS.register(PassengerSystem.class);
        MinecraftForge.EVENT_BUS.register(AmmunitionSystem.class);
        MinecraftForge.EVENT_BUS.register(VehicleNetwork.class);
        MinecraftForge.EVENT_BUS.register(VehicleWand.class);
        MinecraftForge.EVENT_BUS.register(bin.cnpccar.command.VehicleCommand.class);
        MinecraftForge.EVENT_BUS.addListener(this::interact);
    }
    private void setup(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            if (ModList.get().isLoaded("superbwarfare")) register("superbwarfare", "bin.cnpccar.adapter.superb.SuperbAdapter");
            if (ModList.get().isLoaded("ywzj_vehicle")) register("ywzj_vehicle", "bin.cnpccar.adapter.eternal.EternalAdapter");
            noppes.npcs.controllers.ScriptContainer.Data.put("Car", new CNPCScriptAPI());
        });
    }
    /** Load the optional adapter only after its owning mod is present. */
    private static void register(String mod, String adapterClass) {
        try {
            var adapter = (bin.cnpccar.api.VehicleAdapter)Class.forName(adapterClass).getConstructor().newInstance();
            bin.cnpccar.core.VehicleRegistry.register(adapter);
        } catch (ReflectiveOperationException | LinkageError incompatible) {
            LOGGER.error("Car adapter {} unavailable; other Car features remain enabled", mod, incompatible);
        }
    }
    private void creative(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().location().equals(new net.minecraft.resources.ResourceLocation("customnpcs", "cnpcs"))) event.accept(WAND);
    }
    private void interact(PlayerInteractEvent.EntityInteract event) {
        if (event.getItemStack().getItem() instanceof VehicleWand) {
            var result = VehicleWand.interact(event.getEntity(), event.getTarget());
            if (result != net.minecraft.world.InteractionResult.PASS) { event.setCancellationResult(result); event.setCanceled(true); }
        } else if (event.getTarget() instanceof noppes.npcs.entity.EntityNPCInterface npc && npc.getVehicle() != null
            && bin.cnpccar.core.VehicleRegistry.find(npc.getVehicle()) != null && !event.getEntity().isShiftKeyDown()
            && !event.getItemStack().is(noppes.npcs.CustomItems.wand)) {
            // Forward the click, rather than CNPC addInteract() stopping the driver's navigation.
            var result = npc.getVehicle().interact(event.getEntity(), event.getHand());
            event.setCancellationResult(result == net.minecraft.world.InteractionResult.PASS ? net.minecraft.world.InteractionResult.FAIL : result);
            event.setCanceled(true);
        }
    }
}
