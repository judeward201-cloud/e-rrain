// Compile-only signature of Sable's API (see src/sableStubs/README.md). Not in the jar.
package dev.ryanhcode.sable.sublevel;

import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import dev.ryanhcode.sable.companion.math.Pose3d;
import java.util.UUID;

public abstract class SubLevel {
    public Pose3d logicalPose() { throw new AssertionError(); }
    public BoundingBox3dc boundingBox() { throw new AssertionError(); }
    public boolean isRemoved() { throw new AssertionError(); }
    public UUID getUniqueId() { throw new AssertionError(); }
}
