package com.earthterrain.slide;

/** What a slide does to what players built (G4.3.5). */
public enum BuildDamage {
    /** Slides stay clear of builds and change no block of them. */
    OFF,
    /** Glass, wood, wool and the like break where the slide is fast; stone, brick, concrete and metal stand, and are buried. */
    WEAK,
    /** Whatever is in the way of a fast slide goes. */
    ALL
}
