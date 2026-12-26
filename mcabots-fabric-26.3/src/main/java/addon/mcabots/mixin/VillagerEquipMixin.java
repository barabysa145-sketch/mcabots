package addon.mcabots.mixin;

import addon.mcabots.Locks;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Жителем с инвентарём аддона одевает только аддон. */
@Pseudo
@Mixin(targets = "net.conczin.mca.entity.VillagerEntityMCA", remap = false)
public class VillagerEquipMixin {
    @Inject(method = "setItemSlot", at = @At("HEAD"), cancellable = true)
    private void mcabots$lockSlots(EquipmentSlot slot, ItemStack stack, CallbackInfo ci) {
        if (Locks.locked((Mob) (Object) this)) ci.cancel();
    }

    @Inject(method = "equipItemIfPossible", at = @At("HEAD"), cancellable = true)
    private void mcabots$noPickup(ServerLevel level, ItemStack stack, CallbackInfoReturnable<ItemStack> cir) {
        if (Locks.managed((Mob) (Object) this)) cir.setReturnValue(ItemStack.EMPTY);
    }

    // MCA прячет снятую вещь в свой инвентарь и обнуляет оригинал - для наших жителей не надо
    @Redirect(method = "setItemSlot", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;copyAndClear()Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack mcabots$keepItem(ItemStack previous) {
        return Locks.managed((Mob) (Object) this) ? ItemStack.EMPTY : previous.copyAndClear();
    }
}
