// Compile-only signature of Sable's API (see src/sableStubs/README.md). Not in the jar.
package dev.ryanhcode.sable.sublevel;

import dev.ryanhcode.sable.api.physics.force.ForceGroup;
import dev.ryanhcode.sable.api.physics.force.QueuedForceGroup;
import dev.ryanhcode.sable.api.physics.mass.MassData;
import org.joml.Vector3d;

public class ServerSubLevel extends SubLevel {
    public final Vector3d latestLinearVelocity = null;
    public MassData getMassTracker() { throw new AssertionError(); }
    public QueuedForceGroup getOrCreateQueuedForceGroup(ForceGroup group) { throw new AssertionError(); }
}
