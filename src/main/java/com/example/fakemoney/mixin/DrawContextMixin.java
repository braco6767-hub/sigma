package com.example.fakemoney.mixin;

import com.example.fakemoney.FakeMoneyClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(DrawContext.class)
public class DrawContextMixin {

    @ModifyVariable(
            method = "drawText(Lnet/minecraft/client/font/TextRenderer;Lnet/minecraft/text/Text;IIIZ)V",
            at = @At("HEAD"), argsOnly = true)
    private Text fakemoney$rewrite(Text text) {
        return FakeMoneyClient.rewrite(text);
    }

    @ModifyVariable(
            method = "drawText(Lnet/minecraft/client/font/TextRenderer;Lnet/minecraft/text/OrderedText;IIIZ)V",
            at = @At("HEAD"), argsOnly = true)
    private OrderedText fakemoney$rewriteOrdered(OrderedText text) {
        return FakeMoneyClient.rewriteOrdered(text);
    }
}
