package com.earthterrain.mixin;

import com.earthterrain.boat.BoatClimb;
import net.minecraft.world.entity.vehicle.Boat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Boats climb 1-block water steps ({@link BoatClimb}). Runs where the boat is steered: the rider's client, else the server. */
@Mixin(Boat.class)
abstract class BoatMixin {
    @Shadow private double waterLevel;
    @Unique private boolean earth_terrain$climbing;

    /** At a step the boat floats, on water a little above its hull, instead of being under water: vanilla's own buoyancy then lifts it. */
    @Inject(method = "getStatus", at = @At("RETURN"), cancellable = true)
    private void earth_terrain$climb(CallbackInfoReturnable<Boat.Status> cir) {
        Boat boat = (Boat) (Object) this;
        Boat.Status status = cir.getReturnValue();
        earth_terrain$climbing = false;
        boolean under = status == Boat.Status.UNDER_WATER || status == Boat.Status.UNDER_FLOWING_WATER;
        if (!under && status != Boat.Status.IN_WATER) return;
        double surface = BoatClimb.target(boat, under);
        if (Double.isNaN(surface)) return;
        earth_terrain$climbing = true;
        waterLevel = BoatClimb.level(surface, boat.getY());
        cir.setReturnValue(Boat.Status.IN_WATER);
    }

    @Inject(method = "floatBoat", at = @At("TAIL"))
    private void earth_terrain$slowClimb(CallbackInfo ci) {
        if (!earth_terrain$climbing) return;
        Boat boat = (Boat) (Object) this;
        boat.setDeltaMovement(boat.getDeltaMovement().multiply(BoatClimb.SLOW, 1, BoatClimb.SLOW));
    }
}
