package dev.hall127.criticality;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.settings.IKeyConflictContext;
import net.neoforged.neoforge.client.settings.KeyModifier;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/** The key that takes back the last change made with the Trace Pen. It only listens with a pen in hand. */
@EventBusSubscriber(modid = Criticality.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class MimicKeys {

    private MimicKeys() {}

    private static final IKeyConflictContext PEN = new IKeyConflictContext() {
        @Override
        public boolean isActive() {
            Minecraft mc = Minecraft.getInstance();
            return mc.screen == null && mc.player != null && (mc.player.getMainHandItem().getItem() instanceof MimicBoard.PenItem
                    || mc.player.getOffhandItem().getItem() instanceof MimicBoard.PenItem);
        }

        @Override
        public boolean conflicts(IKeyConflictContext other) {
            return this == other;
        }
    };

    static final KeyMapping UNDO = new KeyMapping("key.criticality.undo", PEN, KeyModifier.CONTROL, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_Z, "key.categories.criticality");

    @SubscribeEvent
    public static void register(RegisterKeyMappingsEvent event) {
        event.register(UNDO);
    }

    static void tick() {
        while (UNDO.consumeClick()) PacketDistributor.sendToServer(new MimicPacket.Undo());
    }
}
