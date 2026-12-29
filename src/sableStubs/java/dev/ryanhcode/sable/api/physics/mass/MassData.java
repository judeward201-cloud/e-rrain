// Compile-only signature of Sable's API (see src/sableStubs/README.md). Not in the jar.
package dev.ryanhcode.sable.api.physics.mass;

public interface MassData {
    double getMass();
    default boolean isInvalid() { throw new AssertionError(); }
}
