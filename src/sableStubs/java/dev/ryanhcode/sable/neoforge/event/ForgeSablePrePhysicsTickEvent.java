// Compile-only signature of Sable's API (see src/sableStubs/README.md). Not in the jar.
package dev.ryanhcode.sable.neoforge.event;

import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import net.neoforged.bus.api.Event;

public class ForgeSablePrePhysicsTickEvent extends Event {
    public SubLevelPhysicsSystem getPhysicsSystem() { throw new AssertionError(); }
    public double getTimeStep() { throw new AssertionError(); }
}
