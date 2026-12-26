package addon.mcabots.mixin;

import addon.mcabots.Chat;
import com.mojang.brigadier.ParseResults;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Commands.class)
public class CommandsMixin {
    @Inject(method = "performCommand", at = @At("HEAD"))
    private void mcabots$onCommand(ParseResults<CommandSourceStack> parse, String command, CallbackInfo ci) {
        var player = parse.getContext().getSource().getPlayer();
        if (player != null) Chat.command(player, command);
    }
}
