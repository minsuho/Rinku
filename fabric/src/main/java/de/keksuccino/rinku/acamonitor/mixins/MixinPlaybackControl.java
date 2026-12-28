package de.keksuccino.rinku.acamonitor.mixins;

import de.keksuccino.rinku.acamonitor.PageHelper;
import net.dimaskama.mcef.api.MCEFBrowser;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Both block and personal screens prepare streaming pages here. */
@Pseudo
@Mixin(targets = "dev.ljk.ytmonitor.client.screen.PlaybackControl", remap = false)
public abstract class MixinPlaybackControl {

    @Inject(method = "preparePageScreen", at = @At("TAIL"))
    private static void rinku$installHelper(MCEFBrowser browser, int volume, boolean playing, int ticks, CallbackInfo ci) {
        PageHelper.install(browser, volume);
    }

    @Inject(method = "setVolume", at = @At("TAIL"))
    private static void rinku$rememberVolume(MCEFBrowser browser, int volume, CallbackInfo ci) {
        PageHelper.rememberVolume(browser, volume);
    }
}
