package bin.cnpccar;

import bin.cnpccar.api.VehicleAdapter;
import bin.cnpccar.combat.AmmunitionSystem;
import bin.cnpccar.command.VehicleCommand;
import bin.cnpccar.core.VehicleCore;
import bin.cnpccar.core.VehicleRegistry;
import bin.cnpccar.network.VehicleNetwork;
import bin.cnpccar.passenger.PassengerSystem;
import bin.cnpccar.persistence.VehiclePersistence;
import bin.cnpccar.script.CNPCScriptAPI;
import bin.cnpccar.wand.VehicleWand;
import java.lang.reflect.Field;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.util.EnumActionResult;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegistryEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.fml.common.Loader;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.SidedProxy;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPostInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import net.minecraftforge.fml.common.event.FMLServerAboutToStartEvent;
import net.minecraftforge.fml.common.event.FMLServerStartingEvent;
import net.minecraftforge.fml.common.event.FMLServerStoppedEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import noppes.npcs.CustomItems;
import noppes.npcs.controllers.ScriptContainer;
import noppes.npcs.entity.EntityNPCInterface;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

@Mod(modid = CNPCCar.MOD_ID, name = "CNPC Car", version = CNPCCar.VERSION,
    acceptedMinecraftVersions = "[1.12.2]",
    dependencies = "required-after:customnpcs;required-after:cnpcplus@[4.1.0,);required-after:npcpathfindinglegacy;required-after:cnpcgun@[1.2.0,);required-after:mixinbooter;after:flansmod;after:mcheli")
@Mod.EventBusSubscriber(modid = CNPCCar.MOD_ID)
public final class CNPCCar {
    public static final String MOD_ID = "cnpccar", VERSION = "1.0.0";
    public static final Logger LOGGER = LogManager.getLogger(MOD_ID);
    private static VehicleWand wand;
    public static final Supplier<VehicleWand> WAND = () -> wand;

    @SidedProxy(clientSide = "bin.cnpccar.ClientProxy", serverSide = "bin.cnpccar.CommonProxy")
    public static CommonProxy proxy;

    @SubscribeEvent public static void items(RegistryEvent.Register<Item> event) {
        wand = new VehicleWand();
        if (wand.getRegistryName() == null) wand.setRegistryName(MOD_ID, "vehicle_wand");
        wand.setTranslationKey(MOD_ID + ".vehicle_wand");
        wand.setCreativeTab(CustomItems.tab);
        event.getRegistry().register(wand);
    }

    @Mod.EventHandler public void preInit(FMLPreInitializationEvent event) {
        VehicleNetwork.init();
        MinecraftForge.EVENT_BUS.register(VehicleCore.INSTANCE);
        MinecraftForge.EVENT_BUS.register(PassengerSystem.class);
        MinecraftForge.EVENT_BUS.register(AmmunitionSystem.class);
        MinecraftForge.EVENT_BUS.register(VehicleNetwork.class);
        MinecraftForge.EVENT_BUS.register(VehicleWand.class);
    }

    @Mod.EventHandler public void init(FMLInitializationEvent event) {
        VehiclePersistence.init();
        proxy.init();
    }

    @Mod.EventHandler public void postInit(FMLPostInitializationEvent event) {
        if (Loader.isModLoaded("flansmod")) register("flansmod", "bin.cnpccar.adapter.flan.FlanAdapter");
        if (Loader.isModLoaded("mcheli")) register("mcheli", "bin.cnpccar.adapter.mcheli.MCHeliAdapter");
        // Legacy CNPC keeps its extension map private; register once before any script runs.
        try {
            Field field = ScriptContainer.class.getDeclaredField("Data");
            field.setAccessible(true);
            @SuppressWarnings("unchecked") Map<String, Object> globals = (Map<String, Object>) field.get(null);
            globals.put("Car", new CNPCScriptAPI());
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("CNPC Car cannot register the Car script global", failure);
        }
    }

    private static void register(String mod, String className) {
        try {
            VehicleRegistry.register((VehicleAdapter) Class.forName(className).getConstructor().newInstance());
        } catch (ReflectiveOperationException | LinkageError incompatible) {
            LOGGER.error("Car adapter {} unavailable; other Car features remain enabled", mod, incompatible);
        }
    }

    @Mod.EventHandler public void commands(FMLServerStartingEvent event) {
        event.registerServerCommand(new VehicleCommand());
    }

    @Mod.EventHandler public void starting(FMLServerAboutToStartEvent event) {
        VehicleCore.INSTANCE.start(event);
    }

    @Mod.EventHandler public void stopped(FMLServerStoppedEvent event) {
        VehicleCore.INSTANCE.stop(event);
        VehicleNetwork.stopped();
        VehicleWand.stopped();
    }

    @SubscribeEvent public static void interact(PlayerInteractEvent.EntityInteract event) {
        EntityPlayer player = event.getEntityPlayer();
        Entity target = event.getTarget();
        if (event.getItemStack().getItem() instanceof VehicleWand) {
            EnumActionResult result = VehicleWand.interact(player, target);
            if (result != EnumActionResult.PASS) {
                event.setCancellationResult(result);
                event.setCanceled(true);
            }
        } else if (target instanceof EntityNPCInterface && target.getRidingEntity() != null
            && !player.isSneaking() && event.getItemStack().getItem() != CustomItems.wand) {
            VehicleAdapter adapter = VehicleRegistry.find(target.getRidingEntity());
            if (adapter == null) return;
            Entity vehicle = adapter.root(target.getRidingEntity());
            event.setCancellationResult(vehicle.processInitialInteract(player, event.getHand())
                ? EnumActionResult.SUCCESS : EnumActionResult.FAIL);
            event.setCanceled(true);
        }
    }
}
