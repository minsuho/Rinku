package de.keksuccino.rinku.acamonitor.mixins;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Pseudo
@Mixin(targets = "dev.ljk.ytmonitor.client.screen.EmbedUrlResolver", remap = false)
public abstract class MixinEmbedUrlResolver {

    /** The extension check fails on "video.mp4?token=1": compare the path only. */
    @ModifyVariable(method = "isVideoPath", at = @At("HEAD"), argsOnly = true)
    private static String rinku$pathOnly(String url) {
        if (!url.regionMatches(true, 0, "http", 0, 4)) return url;
        int end = url.length();
        int query = url.indexOf('?');
        if (query >= 0) end = query;
        int fragment = url.indexOf('#');
        if (fragment >= 0 && fragment < end) end = fragment;
        return url.substring(0, end);
    }
}
