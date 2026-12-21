package dev.adaptiveres.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.adaptiveres.client.PauseMenuButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.layouts.GridLayout;
import net.minecraft.client.gui.layouts.LayoutElement;
import net.minecraft.client.gui.layouts.LayoutSettings;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Adds an "Adaptive Resolution" icon button to the pause menu's row of small icon buttons
 * (next to friends / player reporting / feedback), so it fits the vanilla layout.
 * If a future layout change hides that row, a small button is placed in the top-right corner instead.
 */
@Mixin(PauseScreen.class)
public abstract class PauseScreenMixin extends Screen {
    @Shadow @Final private boolean showPauseMenu;

    @Unique private boolean adaptiveres$buttonAdded;

    protected PauseScreenMixin(Component title) {
        super(title);
    }

    @Inject(method = "init", at = @At("HEAD"))
    private void adaptiveres$reset(CallbackInfo ci) {
        adaptiveres$buttonAdded = false;
    }

    @WrapOperation(method = "createPauseMenu", require = 0,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/layouts/GridLayout$RowHelper;addChild(Lnet/minecraft/client/gui/layouts/LayoutElement;ILnet/minecraft/client/gui/layouts/LayoutSettings;)Lnet/minecraft/client/gui/layouts/LayoutElement;"))
    private LayoutElement adaptiveres$addToIconRow(GridLayout.RowHelper helper, LayoutElement child, int occupiedColumns,
                                                   LayoutSettings settings, Operation<LayoutElement> original) {
        if (!adaptiveres$buttonAdded && child instanceof LinearLayout iconRow) {
            iconRow.addChild(PauseMenuButton.create((Screen) (Object) this));
            adaptiveres$buttonAdded = true;
        }
        return original.call(helper, child, occupiedColumns, settings);
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void adaptiveres$fallbackButton(CallbackInfo ci) {
        if (showPauseMenu && !adaptiveres$buttonAdded) {
            Button button = PauseMenuButton.create((Screen) (Object) this);
            button.setPosition(this.width - button.getWidth() - 4, 4);
            addRenderableWidget(button);
            adaptiveres$buttonAdded = true;
        }
    }
}
