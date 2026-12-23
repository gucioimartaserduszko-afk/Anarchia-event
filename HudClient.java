package pl.example.ktoukradl;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.client.world.ClientWorld;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class HudClient implements ClientModInitializer {
    public static final Logger LOGGER = LoggerFactory.getLogger("ktoukradlhud");

    private KeyBinding openKey;
    private ClientWorld lastWorld;

    @Override
    public void onInitializeClient() {
        Config.load();
        openKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.ktoukradlhud.open", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_O,
                "category.ktoukradlhud"));

        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> RoundState.onText(message.getString()));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> RoundState.reset());
        HudRenderCallback.EVENT.register((context, tickCounter) -> renderHud(context));
    }

    private void tick(MinecraftClient client) {
        if (client.world != lastWorld) {
            lastWorld = client.world;
            RoundState.reset();
        }
        while (openKey.wasPressed()) {
            client.setScreen(new ConfigScreen(client.targetedEntity));
        }
        if (client.world != null && client.world.getTime() % 5 == 0) {
            RoundState.readSidebar(client);
            NpcTarget.mark(client);
        }
    }

    private void renderHud(DrawContext context) {
        MinecraftClient client = MinecraftClient.getInstance();
        Config config = Config.INSTANCE;
        if (!config.showHud || client.player == null || client.options.hudHidden) {
            return;
        }
        RoundState.Role role = RoundState.role;
        context.drawTextWithShadow(client.textRenderer, "Rola: " + role.label, 6, 6, role.color);
        if (role == RoundState.Role.VILLAGER) {
            context.drawTextWithShadow(client.textRenderer,
                    "Zloto: " + RoundState.gold + "/" + RoundState.goldGoal, 6, 18, 0xFFFFAA00);
        }
        if (config.showArrow && config.npcSaved) {
            context.drawTextWithShadow(client.textRenderer, NpcTarget.describe(client), 6, 30, 0xFFFFFFFF);
        }
        if (RoundState.bowAlertActive()) {
            context.drawCenteredTextWithShadow(client.textRenderer, "LUK LEZY NA ZIEMI!",
                    context.getScaledWindowWidth() / 2, 40, 0xFFFF5555);
        }
    }
}
