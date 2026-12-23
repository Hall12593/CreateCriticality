package dev.hall127.criticality;

import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;

@Mod(value = Criticality.MODID, dist = Dist.CLIENT)
@EventBusSubscriber(modid = Criticality.MODID, value = Dist.CLIENT)
public class CriticalityClient {
    public CriticalityClient(ModContainer container) {
        container.registerExtensionPoint(IConfigScreenFactory.class, ConfigurationScreen::new);
        container.registerConfig(net.neoforged.fml.config.ModConfig.Type.CLIENT, ClientConfig.SPEC);
        if (MotorSupply.AVAILABLE) MotorTerminalRenderer.init();
        net.createmod.ponder.foundation.PonderIndex.addPlugin(new NuclearPonderPlugin());
    }

    @SubscribeEvent
    static void onClientSetup(FMLClientSetupEvent event) {
        Criticality.LOGGER.info("HELLO FROM CLIENT SETUP");
        Criticality.LOGGER.info("MINECRAFT NAME >> {}", Minecraft.getInstance().getUser().getName());
    }
}
