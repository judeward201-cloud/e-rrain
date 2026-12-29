// Compile-only signature of Sable's API (see src/sableStubs/README.md). Not in the jar.
package dev.ryanhcode.sable.api.sublevel;

import net.minecraft.server.level.ServerLevel;

public abstract class SubLevelContainer {
    public static ServerSubLevelContainer getContainer(ServerLevel level) { throw new AssertionError(); }
}
