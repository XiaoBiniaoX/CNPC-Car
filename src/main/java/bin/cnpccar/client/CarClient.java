package bin.cnpccar.client;

import bin.cnpccar.CNPCCar;
import bin.cnpccar.network.VehicleNetwork.Response;
import bin.cnpccar.wand.VehicleWand;
import bincnpc.gun.api.client.DrawerApi;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterColorHandlersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

@Mod.EventBusSubscriber(modid = CNPCCar.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class CarClient {
    static VehicleConfigScreen configuration;
    private CarClient() {}
    @SubscribeEvent public static void colors(RegisterColorHandlersEvent.Item event) {
        event.register((stack, layer) -> layer == 0 ? VehicleWand.BREAD_BROWN : -1, CNPCCar.WAND.get());
    }
    @SubscribeEvent public static void setup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            ResourceLocation drawer = new ResourceLocation(CNPCCar.MOD_ID, "vehicle");
            DrawerApi.registerDrawer(drawer, Component.translatable("cnpccar.gui.drawer"));
            DrawerApi.registerPage(new ResourceLocation(CNPCCar.MOD_ID, "settings"), drawer,
                Component.translatable("cnpccar.gui.settings"), context -> {
                    configuration = new VehicleConfigScreen(context);
                    return configuration;
                });
        });
    }
    public static void openWand() { Minecraft.getInstance().setScreen(new VehicleWandScreen()); }
    public static void receive(Response packet) {
        Screen current = Minecraft.getInstance().screen;
        if (configuration != null && configuration.page.equals(packet.page())) configuration.receive(packet);
        else if (current instanceof VehicleWandScreen wand && wand.page.equals(packet.page())) wand.receive(packet);
    }
}
