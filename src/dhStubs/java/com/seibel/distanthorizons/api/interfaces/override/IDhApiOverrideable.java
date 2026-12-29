package com.seibel.distanthorizons.api.interfaces.override;

public interface IDhApiOverrideable extends com.seibel.distanthorizons.coreapi.interfaces.dependencyInjection.IBindable {
    default int getPriority() { return 0; }
}
