Compile-only signatures of the few Sable classes the wind bridge calls (`com.earthterrain.compat.sable`), written from the
public signatures of Sable 2.0.3 and 2.0.6. They let the mod build without downloading or bundling Sable. They are never put in our jar; at
run time the real classes from the installed Sable are used. Only add what the bridge needs, with exactly the real types.
