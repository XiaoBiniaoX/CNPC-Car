package bin.cnpccar.client;

import bin.cnpccar.network.VehicleNetwork.Response;
import bin.cnpccar.CNPCCar;
import bin.cnpccar.wand.VehicleWand;
import bincnpc.gun.api.client.DrawerApi;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.item.Item;
import net.minecraft.client.renderer.block.model.ModelResourceLocation;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraftforge.client.event.ColorHandlerEvent;
import net.minecraftforge.client.event.ModelRegistryEvent;
import net.minecraftforge.client.model.ModelLoader;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.network.FMLNetworkEvent;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

/** Invoke setup on the client during initialization; no client class is used by common setup. */
@SideOnly(Side.CLIENT)
@Mod.EventBusSubscriber(modid = "cnpccar", value = Side.CLIENT)
public final class CarClient {
    static VehicleConfigScreen configuration;
    private CarClient() {}

    public static void init() {
        bin.cnpccar.network.VehicleNetwork.clientReceiver(CarClient::receive);
        setup();
    }
    @SubscribeEvent public static void models(ModelRegistryEvent event) {
        Item wand = CNPCCar.WAND.get();
        ModelLoader.setCustomModelResourceLocation(wand, 0, new ModelResourceLocation(wand.getRegistryName(), "inventory"));
    }
    @SubscribeEvent public static void colors(ColorHandlerEvent.Item event) {
        event.getItemColors().registerItemColorHandler((stack, layer) -> layer == 0 ? VehicleWand.BREAD_BROWN : -1, CNPCCar.WAND.get());
    }
    @SubscribeEvent public static void disconnected(FMLNetworkEvent.ClientDisconnectionFromServerEvent event) {
        Minecraft.getMinecraft().addScheduledTask(() -> { if (configuration != null) configuration.disconnected(); });
    }

    public static void setup() {
        ResourceLocation drawer = new ResourceLocation("cnpccar", "vehicle");
        DrawerApi.registerDrawer(drawer, new TextComponentTranslation("cnpccar.gui.drawer"));
        DrawerApi.registerPage(new ResourceLocation("cnpccar", "settings"), drawer,
            new TextComponentTranslation("cnpccar.gui.settings"), context -> {
                configuration = new VehicleConfigScreen(context);
                return configuration;
            });
    }

    public static void openWand() { Minecraft.getMinecraft().displayGuiScreen(new VehicleWandScreen()); }

    public static void receive(Response packet) {
        Minecraft mc = Minecraft.getMinecraft();
        mc.addScheduledTask(() -> {
            GuiScreen current = mc.currentScreen;
            if (configuration != null && configuration.page.equals(packet.page())) configuration.receive(packet);
            else if (current instanceof VehicleWandScreen && ((VehicleWandScreen)current).page.equals(packet.page()))
                ((VehicleWandScreen)current).receive(packet);
        });
    }
}
