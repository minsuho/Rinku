package de.keksuccino.rinku.acamonitor.mixins;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import de.keksuccino.rinku.acamonitor.ConcertScreen;
import net.dimaskama.mcef.api.MCEFBrowser;
import net.minecraft.client.renderer.texture.AbstractTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "dev.ljk.ytmonitor.client.screen.BrowserTexture", remap = false)
public abstract class MixinBrowserTexture extends AbstractTexture {
    @Unique private GpuTexture rinku$lastTexture;
    @Unique private GpuSampler rinku$original;

    @Inject(method = "updateFrom", at = @At("TAIL"))
    private void rinku$filter(MCEFBrowser browser, CallbackInfo ci) {
        if (texture == null || texture == rinku$lastTexture) return;
        rinku$lastTexture = texture;
        if (rinku$original == null) rinku$original = sampler;
        // Other monitors cap at 1920. Preserve their sampler and the 1920 compatibility mode.
        sampler = ConcertScreen.linear(texture.getWidth(0), texture.getHeight(0))
                ? RenderSystem.getSamplerCache().getRepeat(FilterMode.LINEAR) : rinku$original;
    }
}
