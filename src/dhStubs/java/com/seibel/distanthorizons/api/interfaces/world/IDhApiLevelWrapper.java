package com.seibel.distanthorizons.api.interfaces.world;

public interface IDhApiLevelWrapper extends com.seibel.distanthorizons.api.interfaces.IDhApiUnsafeWrapper {
    int getMaxHeight();
    default int getMinHeight() { return 0; }
}
