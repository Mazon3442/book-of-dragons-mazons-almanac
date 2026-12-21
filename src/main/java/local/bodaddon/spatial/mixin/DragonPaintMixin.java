package local.bodaddon.spatial.mixin;

import local.bodaddon.client.PaintedSkins;
import net.magister.liberanimalium.chassis.FaunaBase;
import net.magister.liberanimalium.render.FaunaRenderer;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = FaunaRenderer.class, remap = false)
public abstract class DragonPaintMixin {
    @Inject(method = "getTextureLocationCached", at = @At("RETURN"), cancellable = true, require = 1)
    private static void bodaddon$skin(FaunaBase animal, CallbackInfoReturnable<ResourceLocation> result) {
        ResourceLocation original = result.getReturnValue();
        ResourceLocation painted = PaintedSkins.resolve(animal, original);
        if (painted != original) result.setReturnValue(painted);
    }
}
