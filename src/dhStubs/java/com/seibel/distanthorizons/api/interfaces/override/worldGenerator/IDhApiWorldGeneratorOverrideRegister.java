package com.seibel.distanthorizons.api.interfaces.override.worldGenerator;

public interface IDhApiWorldGeneratorOverrideRegister {
    com.seibel.distanthorizons.api.objects.DhApiResult<Void> registerWorldGeneratorOverride(
            com.seibel.distanthorizons.api.interfaces.world.IDhApiLevelWrapper levelWrapper, IDhApiWorldGenerator worldGenerator);
}
