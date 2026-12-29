Compile-only signatures of the few Distant Horizons API classes the clouds (`weather.client.DhBridge`) and far terrain (`compat.dh`) use, written from
the public signatures of Distant Horizons 3.4.1. They let the mod build without downloading or bundling it and are never
put in our jar; at run time the installed mod's real classes are used. Only add what is needed, with exactly the real types.
