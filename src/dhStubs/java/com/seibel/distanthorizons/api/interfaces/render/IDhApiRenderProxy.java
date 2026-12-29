package com.seibel.distanthorizons.api.interfaces.render;

public interface IDhApiRenderProxy {
    com.seibel.distanthorizons.api.objects.DhApiResult<Integer> getDhDepthTextureGlId();
    com.seibel.distanthorizons.api.enums.config.EDhApiDepthRange getDepthRange();
    com.seibel.distanthorizons.api.enums.config.EDhApiDepthDirection getDepthDirection();
}
