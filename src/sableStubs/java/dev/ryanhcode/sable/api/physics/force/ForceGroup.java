// Compile-only signature of Sable's API (see src/sableStubs/README.md). Not in the jar.
package dev.ryanhcode.sable.api.physics.force;

import net.minecraft.network.chat.Component;

public record ForceGroup(Component name, Component description, int color, boolean defaultDisplayed) {}
