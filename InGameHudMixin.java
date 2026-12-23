package pl.example.ktoukradl.mixin;

import net.minecraft.client.gui.hud.InGameHud;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import pl.example.ktoukradl.RoundState;

@Mixin(InGameHud.class)
public class InGameHudMixin {
    @Inject(method = "setTitle", at = @At("HEAD"))
    private void ktoukradl$title(Text title, CallbackInfo ci) {
        RoundState.onText(title.getString());
    }

    @Inject(method = "setSubtitle", at = @At("HEAD"))
    private void ktoukradl$subtitle(Text subtitle, CallbackInfo ci) {
        RoundState.onText(subtitle.getString());
    }
}
