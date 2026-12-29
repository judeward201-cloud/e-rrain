package com.seibel.distanthorizons.api.interfaces.override.worldGenerator;

import com.seibel.distanthorizons.api.enums.worldGeneration.EDhApiDistantGeneratorMode;
import com.seibel.distanthorizons.api.enums.worldGeneration.EDhApiWorldGeneratorReturnType;
import com.seibel.distanthorizons.api.objects.data.IDhApiFullDataSource;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;

public interface IDhApiWorldGenerator extends java.io.Closeable, com.seibel.distanthorizons.api.interfaces.override.IDhApiOverrideable {
    default byte getSmallestDataDetailLevel() { return 0; }
    default byte getLargestDataDetailLevel() { return 0; }
    default boolean runApiValidation() { return true; }
    default CompletableFuture<Void> generateLod(int chunkPosMinX, int chunkPosMinZ, int lodPosX, int lodPosZ, byte detailLevel,
            IDhApiFullDataSource pooledFullDataSource, EDhApiDistantGeneratorMode generatorMode, ExecutorService worldGeneratorThreadPool,
            Consumer<IDhApiFullDataSource> resultConsumer) { return null; }
    default EDhApiWorldGeneratorReturnType getReturnType() { return null; }
    void preGeneratorTaskStart();
    void close();
}
