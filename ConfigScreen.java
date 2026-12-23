package pl.example.ktoukradl;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.entity.Entity;
import net.minecraft.text.Text;

import java.util.function.BooleanSupplier;

public class ConfigScreen extends Screen {
    private final Entity aimedAt;

    public ConfigScreen(Entity aimedAt) {
        super(Text.literal("Kto ukradl swieta - HUD"));
        this.aimedAt = aimedAt;
    }

    @Override
    protected void init() {
        int x = width / 2 - 100;
        int y = 50;
        Config config = Config.INSTANCE;
        toggle(x, y, "HUD", () -> config.showHud, () -> config.showHud = !config.showHud);
        toggle(x, y + 24, "Alert o luku", () -> config.bowAlert, () -> config.bowAlert = !config.bowAlert);
        toggle(x, y + 48, "Strzalka do NPC", () -> config.showArrow, () -> config.showArrow = !config.showArrow);
        toggle(x, y + 72, "Podswietl miejsce NPC", () -> config.markNpc, () -> config.markNpc = !config.markNpc);

        addDrawableChild(ButtonWidget.builder(Text.literal("Zapisz cel / NPC przed celownikiem"),
                button -> NpcTarget.save(aimedAt)).dimensions(x, y + 96, 200, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Gotowe"),
                button -> close()).dimensions(x, y + 120, 200, 20).build());
    }

    private void toggle(int x, int y, String name, BooleanSupplier value, Runnable flip) {
        addDrawableChild(ButtonWidget.builder(label(name, value.getAsBoolean()), button -> {
            flip.run();
            Config.save();
            button.setMessage(label(name, value.getAsBoolean()));
        }).dimensions(x, y, 200, 20).build());
    }

    private static Text label(String name, boolean on) {
        return Text.literal(name + ": " + (on ? "WL" : "WYL"));
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 20, 0xFFFFFFFF);
        if (client != null) {
            context.drawCenteredTextWithShadow(textRenderer, NpcTarget.describe(client),
                    width / 2, 34, 0xFFFFFF55);
        }
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
