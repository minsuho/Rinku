package de.keksuccino.rinku.acamonitor.mixins;

import de.keksuccino.rinku.acamonitor.DistanceVolume;
import de.keksuccino.rinku.acamonitor.ConcertAudio;
import de.keksuccino.rinku.acamonitor.ConcertScreen;
import dev.ljk.ytmonitor.client.screen.RemoteScreen;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import net.dimaskama.mcef.api.MCEFBrowser;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "dev.ljk.ytmonitor.client.screen.ScreenManager", remap = false)
public abstract class MixinScreenManager {

    @Inject(method = "resolutionOf", at = @At("RETURN"), cancellable = true)
    private static void rinku$concertSize(RemoteScreen screen, CallbackInfoReturnable<int[]> cir) {
        try {
            int[] size = ConcertScreen.size(screen.widthBlocks(), screen.heightBlocks(), screen.url());
            if (size != null) cir.setReturnValue(size);
        } catch (RuntimeException | LinkageError failure) {
            // Keep ACA's original resolution when it cannot identify the concert page.
            ConcertAudio.disable(failure);
        }
    }

    /** A page that was still loading missed the last volume, so it is sent again now and then. */
    @Unique
    private static final int RINKU$RESEND_TICKS = 40;

    /** Volume follows the distance in steps instead of on every tick. */
    @Unique
    private static final int RINKU$CHECK_TICKS = 4;

    @Shadow
    @Final
    private static Map<String, RemoteScreen> SCREENS;

    @Shadow
    @Final
    private static Map<String, MCEFBrowser> BROWSERS;

    @Shadow
    @Final
    private static Set<String> AUDIBLE;

    @Unique
    private static final Map<String, Integer> rinku$sentVolume = new HashMap<>();

    @Unique
    private static int rinku$ticks;

    @Shadow
    private static int currentVolume(RemoteScreen screen) {
        throw new AssertionError();
    }

    @Shadow
    static void applyPersonalVolume(String monitorId) {
        throw new AssertionError();
    }

    /** Looks for a marker of ACAmonitor's own CEF build, which is not what runs here. */
    @Inject(method = "warnIfCodecMissing", at = @At("HEAD"), cancellable = true)
    private static void rinku$noInstallWarning(CallbackInfo ci) {
        ci.cancel();
    }

    /** Full volume at the screen, falling to 0 at the end of its range. */
    @Inject(method = "currentVolume", at = @At("RETURN"), cancellable = true)
    private static void rinku$fadeWithDistance(RemoteScreen screen, CallbackInfoReturnable<Integer> cir) {
        LocalPlayer player = Minecraft.getInstance().player;
        int volume = cir.getReturnValueI();
        if (volume <= 0 || player == null) return;
        double dx = player.getX() - screen.centerX();
        double dy = player.getY() - screen.centerY();
        double dz = player.getZ() - screen.centerZ();
        cir.setReturnValue(DistanceVolume.fade(volume, Math.sqrt(dx * dx + dy * dy + dz * dz), screen.rangeBlocks()));
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private static void rinku$followDistance(Minecraft minecraft, CallbackInfo ci) {
        boolean check = ++rinku$ticks % RINKU$CHECK_TICKS == 0;
        boolean resend = rinku$ticks % RINKU$RESEND_TICKS == 0;
        if (check) rinku$sentVolume.keySet().retainAll(BROWSERS.keySet());
        for (String id : BROWSERS.keySet()) {
            RemoteScreen screen = SCREENS.get(id);
            if (screen == null || !AUDIBLE.contains(id)) {
                if (check) rinku$sentVolume.remove(id);
                continue;
            }
            ConcertAudio.update(minecraft, screen, BROWSERS.get(id));
            if (!check) continue;
            int volume = currentVolume(screen);
            Integer sent = rinku$sentVolume.put(id, volume);
            if (resend || sent == null || sent != volume) applyPersonalVolume(id);
        }
    }
}
