package local.ae2mtbridge.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import local.ae2mtbridge.BridgeLogic;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import yalter.mousetweaks.IGuiScreenHandler;
import yalter.mousetweaks.handlers.GuiContainerHandler;

/**
 * Hooks the mouse wheel of AE2's terminal screen. The wheel is routed to {@link BridgeLogic} first; if it does not
 * handle the event, AE2 continues as usual (scrolling the item list).
 */
@Mixin(targets = "appeng.client.gui.me.common.MEStorageScreen", remap = false)
public abstract class MEStorageScreenMixin {

    @Unique
    private IGuiScreenHandler ae2mtbridge$handler;

    /** Mouse Tweaks' own generic container handler (slot lookup / slot clicks), same one it uses for this screen. */
    @Unique
    private IGuiScreenHandler ae2mtbridge$handler() {
        if (this.ae2mtbridge$handler == null) {
            this.ae2mtbridge$handler = new GuiContainerHandler((AbstractContainerScreen<?>) (Object) this);
        }
        return this.ae2mtbridge$handler;
    }

    // m_6050_ = mouseScrolled(double, double, double) in SRG names
    @Inject(method = "m_6050_(DDD)Z", at = @At("HEAD"), cancellable = true, remap = false)
    private void ae2mtbridge$wheel(double x, double y, double delta, CallbackInfoReturnable<Boolean> cir) {
        if (BridgeLogic.tryWheel(this.ae2mtbridge$handler(), (Screen) (Object) this, x, y, delta)) {
            cir.setReturnValue(true);
        }
    }
}
