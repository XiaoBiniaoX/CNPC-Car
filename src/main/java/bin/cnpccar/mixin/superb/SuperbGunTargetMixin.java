package bin.cnpccar.mixin.superb;

import bin.cnpccar.combat.VehicleCombat;
import bincnpc.gun.common.combat.FriendlyFire;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import noppes.npcs.entity.EntityNPCInterface;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

/** Only supplies Gun's designated-neutral check; its faction/owner hard guards remain untouched. */
@Mixin(value = FriendlyFire.class, remap = false)
public abstract class SuperbGunTargetMixin {
    @Group(name = "cnpccar$stationTarget", min = 1)
    @Redirect(method = "isProtected", at = @At(value = "INVOKE",
        target = "Lnoppes/npcs/entity/EntityNPCInterface;m_5448_()Lnet/minecraft/world/entity/LivingEntity;"), require = 0)
    private static LivingEntity cnpccar$stationTarget(EntityNPCInterface npc, Entity source, Entity victim) {
        LivingEntity target = VehicleCombat.gunTarget(npc, victim);
        return target == null ? npc.getTarget() : target;
    }
    @Group(name = "cnpccar$stationTarget", min = 1)
    @Redirect(method = "isProtected", at = @At(value = "INVOKE",
        target = "Lnoppes/npcs/entity/EntityNPCInterface;getTarget()Lnet/minecraft/world/entity/LivingEntity;"), require = 0)
    private static LivingEntity cnpccar$stationTargetDev(EntityNPCInterface npc, Entity source, Entity victim) {
        LivingEntity target = VehicleCombat.gunTarget(npc, victim);
        return target == null ? npc.getTarget() : target;
    }
}
