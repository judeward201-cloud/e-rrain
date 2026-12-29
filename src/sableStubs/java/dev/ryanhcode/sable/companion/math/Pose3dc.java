// Compile-only signature of Sable's API (see src/sableStubs/README.md). Not in the jar.
package dev.ryanhcode.sable.companion.math;

import org.joml.Vector3d;

public interface Pose3dc {
    default Vector3d transformPositionInverse(Vector3d v) { throw new AssertionError(); }
    default Vector3d transformNormalInverse(Vector3d v) { throw new AssertionError(); }
}
