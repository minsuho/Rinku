package de.keksuccino.rinku.acamonitor.mixins;

import dev.ljk.ytmonitor.client.net.PersonalPlayPayload;
import dev.ljk.ytmonitor.client.screen.EmbedUrlResolver;
import dev.ljk.ytmonitor.client.screen.PlaybackControl;
import net.dimaskama.mcef.api.MCEFBrowser;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Block screens enlarge the player of a streaming page and set its volume while it loads; the personal screen did not. */
@Pseudo
@Mixin(targets = "dev.ljk.ytmonitor.client.screen.PersonalScreenManager", remap = false)
public abstract class MixinPersonalScreenManager {

    @Unique
    private static final int RINKU$INTERVAL_TICKS = 20;

    /** Same limit as ACAmonitor's block screens. */
    @Unique
    private static final int RINKU$LIMIT_TICKS = 400;

    @Shadow
    private static volatile PersonalPlayPayload current;

    @Shadow
    private static volatile MCEFBrowser browser;

    @Shadow
    private static int volumePercent;

    @Unique
    private static MCEFBrowser rinku$prepared;

    @Unique
    private static int rinku$ticks;

    @Inject(method = "init", at = @At("TAIL"))
    private static void rinku$registerTick(CallbackInfo ci) {
        ClientTickEvents.END_CLIENT_TICK.register(MixinPersonalScreenManager::rinku$preparePage);
    }

    @Unique
    private static void rinku$preparePage(Minecraft minecraft) {
        MCEFBrowser open = browser;
        PersonalPlayPayload play = current;
        if (open != rinku$prepared) {
            rinku$prepared = open;
            rinku$ticks = 0;
        }
        if (open == null || play == null || rinku$ticks >= RINKU$LIMIT_TICKS || !EmbedUrlResolver.isPageMode(play.url())) return;
        if (++rinku$ticks % RINKU$INTERVAL_TICKS == 0) {
            PlaybackControl.preparePageScreen(open, volumePercent, play.playing(), rinku$ticks);
        }
    }
}
