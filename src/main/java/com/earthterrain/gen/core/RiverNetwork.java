package com.earthterrain.gen.core;


/**
 * The region's own rivers (from sources) as one network with solved water levels: every river cell is an edge to its
 * receiver, cut into {@link #PIECES} meandering pieces. Levels never rise downstream, tributaries meet their river at
 * its level, rivers come down to a plan river's level before they join it, and pass through lakes at the lake level.
 * Built once per region (it depends only on the region, its neighbours' heights and the plan) and kept on the region.
 */
public final class RiverNetwork {
    public static final int PIECES = 4;

    /** Edge index of each region cell, or -1. */
    public final int[] edgeOfCell;
    public final int[] cellOfEdge;
    /** Per edge: warped points x0, z0, ... (2 * (PIECES + 1) values). */
    public final double[] path;
    /** Per edge: water level at each point (PIECES + 1 values). */
    public final double[] level;
    /** Per edge: channel half-width at its start and end (sources start narrow). */
    public final double[] halfWidth;
    /** Per edge: drawn half-width at each point (narrower where the water drops steeply). */
    public final double[] drawWidth;
    public final double[] depth;
    /** Per edge: height of the vertical fall at each point (0: none); {@link #level} is the water below it. */
    public final double[] drop;
    /** The vertical falls (G1.9.15.2.1). */
    public java.util.List<Falls.Fall> falls = java.util.List.of();
    /** Per edge: the highest level allowed at each point (ground, lakes, plan rivers, other rivers), for tools. */
    public double[] cap;
    /** Per edge: the edge it flows into, or -1. */
    public int[] next;
    /** Per cell: where its water goes on: the region's receivers, and over the last sand at a plan river's mouth the plan's way (see {@link #mouths}). */
    public int[] down;
    /** River marks the network was built from (see {@link #borderRivers}). */
    public byte[] river;
    /** Per edge: true if it is a plan river (a trunk edge): its level and width come from the plan. */
    public final boolean[] plan;

    private RiverNetwork(int cells, int edges) {
        edgeOfCell = new int[cells];
        java.util.Arrays.fill(edgeOfCell, -1);
        cellOfEdge = new int[edges];
        path = new double[edges * 2 * (PIECES + 1)];
        level = new double[edges * (PIECES + 1)];
        halfWidth = new double[edges * 2];
        drawWidth = new double[edges * (PIECES + 1)];
        plan = new boolean[edges];
        drop = new double[edges * (PIECES + 1)];
        depth = new double[edges];
    }

    public int edges() {
        return cellOfEdge.length;
    }

    public static double channelDepth(double flow) {
        return Grid.clamp(1.5 + 0.35 * Math.sqrt(flow), 1.5, 12);
    }

    /**
     * @param ground the smooth ground height (blocks above sea level) the chunk sampler uses next to rivers
     * @param trunk the plan rivers' cells, or null: their edges carry the plan river's levels and widths and are drawn
     *              like any other edge (one drawing path, G1.5.5.2.3); streams flowing into them end on its path
     */
    public static RiverNetwork build(RegionMaps m, WorldNoise wn, Rivers.Ground ground, Trunk trunk) {
        return build(m, wn, ground, trunk, m.river, m.lakeSurface, trunk == null ? null : planFlow(m, trunk, null));
    }

    /** @param rv river marks to build from: the region's own, or with the rivers that come in over its borders ({@link #borderRivers}); lakes: the lake levels, agreed with the neighbours ({@link LakeLevels}); planFlow: the plan rivers' water ({@link #planFlow}), null without a trunk */
    public static RiverNetwork build(RegionMaps m, WorldNoise wn, Rivers.Ground ground, Trunk trunk, byte[] rv, float[] lakes, float[] planFlow) {
        int n = m.n, cs = m.cellSize, cells = n * n, kp = PIECES + 1;
        boolean[] crossing = lakeCrossings(m, lakes, rv, ground), unknown = trunk == null ? null : Trunk.unknownFlow(m);
        int[] down = m.receiver;
        float[] mouthFlow = new float[0];
        if (trunk != null) {
            down = down.clone();
            planFlow = planFlow.clone();
            mouthFlow = mouths(m, trunk, rv, ground, down, planFlow);
        }
        int edges = 0;
        for (int c = 0; c < cells; c++) if (isEdge(m, rv, c) || crossing[c] || trunk != null && mouthFlow[c] > 0) edges++;
        RiverNetwork net = new RiverNetwork(cells, edges);
        net.river = rv;
        net.down = down;
        int e = 0;
        for (int c = 0; c < cells; c++) {
            if (!isEdge(m, rv, c) && !crossing[c] && (trunk == null || mouthFlow[c] == 0)) continue;
            net.edgeOfCell[c] = e;
            net.cellOfEdge[e++] = c;
        }
        // Sources have no river or lake upstream: they start as a trickle.
        boolean[] fed = new boolean[cells];
        for (int c = 0; c < cells; c++) {
            int r = down[c];
            if (r >= 0 && (rv[c] != 0 || m.isLake(c))) fed[r] = true;
        }
        int[] next = new int[edges];
        boolean[] inLake = new boolean[edges * kp];
        double[] lakeLevel = new double[edges * kp], lakeBeside = new double[edges * kp];
        java.util.Arrays.fill(lakeLevel, Double.NaN);
        double[] cap = new double[edges * kp], len = new double[edges * PIECES];
        // A channel reaching into a lake meets the lake's water, not its bed (which would pull the river below the lake).
        Rivers.Ground overLakes = (gx, gz) -> {
            double g = ground.at(gx, gz), lake = lakeAt(m, lakes, gx, gz);
            return Double.isNaN(lake) ? g : Math.max(g, lake);
        };
        // Width per river cell, fixed the first time its node is seen, so every edge meeting there agrees.
        double[] cellHw = new double[cells];
        java.util.Arrays.fill(cellHw, Double.NaN);
        Rivers.Ground share = trunk == null ? null : trunk.meanderShare(m);
        for (e = 0; e < edges; e++) {
            int c = net.cellOfEdge[e], r = down[c];
            double cax = (m.globalI(c) + 0.5) * cs, caz = (m.globalJ(c) + 0.5) * cs;
            double cbx = (m.globalI(r) + 0.5) * cs, cbz = (m.globalJ(r) + 0.5) * cs;
            // Meandering path that sits on the valley floor (see Rivers.valleyPath).
            double[] p = Rivers.valleyPath(ground, wn, share, cax, caz, cbx, cbz, PIECES);
            if (trunk != null) toTrunk(p, trunk, c, r);
            System.arraycopy(p, 0, net.path, e * 2 * kp, 2 * kp);
        }
        smoothNodes(m, net, trunk);
        int[] fallAt = trunk == null ? new int[edges] : giantFalls(m, net, trunk);
        for (e = 0; e < edges; e++) {
            int c = net.cellOfEdge[e], r = down[c];
            next[e] = nextThroughLakes(m, net, r);
            double[] p = java.util.Arrays.copyOfRange(net.path, e * 2 * kp, (e + 1) * 2 * kp);
            double ax = p[0], az = p[1], bx = p[2 * PIECES], bz = p[2 * PIECES + 1];
            double l = Math.hypot(bx - ax, bz - az);
            double ux0 = l > 0 ? (bx - ax) / l : 1, uz0 = l > 0 ? (bz - az) / l : 0;
            // Steep torrents are narrow (like plan rivers), and no river is wider than its valley floor; width changes
            // smoothly into the next river cell.
            // One width rule (G1.5.5.2.3): a plan river's cell takes the plan's width, which Trunk.hold keeps a valley
            // floor for; every other river cell its flow's width, at most its valley floor.
            if (Double.isNaN(cellHw[c])) cellHw[c] = cellHalfWidth(m, trunk, planFlow, ground, c, ax, az, ux0, uz0);
            if (net.edgeOfCell[r] >= 0 && Double.isNaN(cellHw[r])) cellHw[r] = cellHalfWidth(m, trunk, planFlow, ground, r, bx, bz, ux0, uz0);
            double hw = cellHw[c], hwEnd = net.edgeOfCell[r] < 0 ? hw : trunk != null && trunk.is(r) ? Math.min(hw, cellHw[r]) : cellHw[r]; // a stream keeps its width into a plan river
            net.halfWidth[2 * e] = fed[c] || trunk != null && trunk.next[c] >= 0 && unknown[c] ? hw : Math.min(hw, 1.5); // plan rivers begin small too, unless they come in from outside
            net.halfWidth[2 * e + 1] = hwEnd;
            net.depth[e] = channelDepth(trunk == null ? m.flow[c] : Math.max(m.flow[c], mouthFlow[c]));
            double ux = l > 0 ? (bx - ax) / l : 1, uz = l > 0 ? (bz - az) / l : 0;
            boolean onTrunk = trunk != null && trunk.next[c] >= 0;
            int hold = crossing[c] && !m.isLake(r) ? lastInLake(m, lakes, ground, p) : PIECES;
            for (int k = 0; k <= PIECES; k++) {
                double x = p[2 * k], z = p[2 * k + 1];
                double w = net.width(e, k);
                double cp = Rivers.channelLevel(overLakes, x, z, ux, uz, w * 1.45);
                // Under a lake the river is hidden; it passes through at the lake level so the outlet leaves at it.
                double lake = lakeAt(m, lakes, x, z);
                lakeBeside[e * kp + k] = lake;
                if (!Double.isNaN(lake) && ground.at(x, z) < lake) {
                    cp = Math.max(cp, lake - LAKE_PASS);
                    inLake[e * kp + k] = true;
                    if (trunk == null || trunk.next[c] < 0) lakeLevel[e * kp + k] = lake;
                }
                // A river flowing into a lake arrives at the lake's level. Otherwise a river wider than a small lake
                // keeps its own higher level up to the lake cell, and the lake drawn there is a hole in the river,
                // with the river water standing above the lake's dry edge.
                if (k == PIECES && m.isLake(r)) cp = Math.min(cp, lakes[r]);
                // A river reaches the sea at sea level, also where waves cut the coast back to a steep shore: the ground there
                // can stand blocks above the water, and the river ended as a wall over the sea (G1.9.25).
                if (k == PIECES && !onTrunk && m.height[r] <= 0) cp = Math.min(cp, 0);
                // A river crossing a lake's dry ground runs at the lake's level; from there its outlet comes down.
                if (crossing[c] && !onTrunk && (k < PIECES || m.isLake(r)) && (k <= hold || !LAKE_LETS_GO)) {
                    cp = lakeLevel[e * kp + k] = lakes[c];
                    inLake[e * kp + k] = true;
                } else if (crossing[c] && !onTrunk && k < PIECES) {
                    cp = Math.min(cp, lakes[c]);
                }
                // A stream ends at the plan river's level (streamsStayAbove keeps it above it all the way).
                if (!onTrunk && trunk != null && trunk.is(r) && k == PIECES) cp = Math.max(cp, trunk.level[r]);
                // A river leaving the cell where a plan river ends (into a lake or the ground) starts at the plan river's
                // level and comes down along its course: otherwise the plan river's last piece fell to it (G1.5.5.26).
                if (!onTrunk && trunk != null && trunk.is(c) && k == 0 && trunk.level[c] > 0) {
                    cp = Math.max(cp, trunk.level[c]);
                    inLake[e * kp + k] = true;
                }
                if (onTrunk) {
                    // The plan river itself: its level is fixed, streams come down to it.
                    double a = trunk.level[c], b = trunk.is(r) ? trunk.level[r] : a;
                    cp = a + (Math.min(a, b) - a) * k / PIECES;
                    if (fallAt[e] > 0) { // level to the lip of a giant fall, and on from its foot
                        GiantFalls.Face g = trunk.segments.get(trunk.segment[c]).fall();
                        cp = k < fallAt[e] ? a + (g.top() - a) * k / fallAt[e] : g.foot() + (b - g.foot()) * (k - fallAt[e]) / (PIECES - fallAt[e]);
                    }
                    // Through a lake of the region's own a little above the plan's level (the region's erosion moves lakes the
                    // plan doesn't know), it runs at the lake's surface: 3 blocks below it, it ran beside the lake's water
                    // (seed -2581685313789953974 (11847,-560), G1.5.5.29).
                    if (!Double.isNaN(lake) && cp < lake && cp >= lake - BACKWATER) cp = lakeLevel[e * kp + k] = lake;
                    inLake[e * kp + k] = true;
                }
                cap[e * kp + k] = cp;
                if (k < PIECES) len[e * PIECES + k] = Math.hypot(p[2 * k + 2] - x, p[2 * k + 3] - z);
            }
            net.plan[e] = onTrunk;
        }
        backwater(net, next, cap, lakeLevel);
        outlets(net, next, cap, len, lakeLevel, lakeBeside);
        if (trunk != null) streamsStayAbove(net, trunk, next, cap);
        double[] lv = Rivers.solve(next, cap, len, PIECES, Rivers.MAX_SLOPE, Rivers.MAX_CUT, inLake, null, Rivers.STEEPEST, Rivers.DEEP_CUT);
        if (Falls.ENABLED && RockField.ENABLED) {
            Falls falls = new Falls(m, wn, net, next, cap, len, lv, inLake, lakeBeside);
            lv = Rivers.solve(next, cap, len, PIECES, Rivers.MAX_SLOPE, Rivers.MAX_CUT, inLake, falls.lip, Rivers.STEEPEST, Rivers.DEEP_CUT);
            net.falls = falls.finish(lv);
        }
        if (trunk != null) {
            java.util.List<Falls.Fall> giants = Falls.giants(m, net, next, trunk, fallAt);
            if (!giants.isEmpty()) {
                giants.addAll(net.falls);
                net.falls = giants;
            }
        }
        // No cross caps between separate rivers (G1.5.5.8): pulling a higher stream down to a nearby lower one's bank
        // made gorges on steep slopes (seed 8675309 coast: 42% of river columns 20+ blocks below the ground, 0.2%
        // without) and RiverScan found no water above a bank without them. Each river keeps its own valley.
        System.arraycopy(lv, 0, net.level, 0, lv.length);
        net.cap = cap;
        net.next = next;
        // Steep reaches narrow. A node takes the steepest piece meeting there, so every river meeting there agrees.
        double[] nodeSlope = new double[edges];
        for (e = 0; e < edges; e++) nodeSlope[e] = fallless(net, lv, e, 0);
        for (e = 0; e < edges; e++) {
            if (next[e] >= 0) nodeSlope[next[e]] = Math.max(nodeSlope[next[e]], Rivers.pieceSlope(net.path, e * 2 * kp, lv, e * kp, PIECES - 1));
        }
        for (e = 0; e < edges; e++) {
            for (int k = 0; k <= PIECES; k++) {
                double sl;
                if (k == 0) sl = nodeSlope[e];
                else if (k == PIECES) sl = next[e] >= 0 ? nodeSlope[next[e]] : Rivers.pieceSlope(net.path, e * 2 * kp, lv, e * kp, k - 1);
                else sl = Math.max(fallless(net, lv, e, k - 1), Rivers.pieceSlope(net.path, e * 2 * kp, lv, e * kp, k));
                double w = net.width(e, k);
                // The plan's widths already narrow where it is steep. Streams follow the same rule (WIDTH_DROP, G1.9.15.1): 20-50 blocks
                // wide on a fjord's or gorge's side they lay beside their own next bend, with water steps of 3-4 and rims above the ground.
                net.drawWidth[e * kp + k] = net.plan[e] ? w : Math.min(w, Math.max(1.5, Math.min(w * Rivers.steepNarrowing(sl), ContinentalPlan.WIDTH_DROP / Math.max(1e-6, sl))));
            }
        }
        widenSlowly(m, net, len);
        return net;
    }

    /** Slope of piece k of an edge without the fall at its end. */
    private static double fallless(RiverNetwork net, double[] lv, int e, int k) {
        int kp = PIECES + 1, i = e * kp + k + 1;
        if (net.drop[i] == 0) return Rivers.pieceSlope(net.path, e * 2 * kp, lv, e * kp, k);
        double[] l = java.util.Arrays.copyOfRange(lv, e * kp, e * kp + kp);
        l[k + 1] += net.drop[i];
        return Rivers.pieceSlope(net.path, e * 2 * kp, l, 0, k);
    }

    /** A stream gets at most this many blocks wider to each side per block along its course away from a steep reach. */
    public static volatile double WIDENING = 0.5;

    /**
     * Away from a reach that is narrow because it is steep a stream widens gradually, up and down its course. One flat
     * piece (8 blocks) between two steep ones otherwise got the full width: a round pool 50 wide hanging on the hillside,
     * with its rim 5 blocks above the ground beside it (seed 42 (2473,-33419), G1.9.15.7).
     */
    private static void widenSlowly(RegionMaps m, RiverNetwork net, double[] len) {
        int kp = PIECES + 1, edges = net.next.length;
        int[] main = new int[edges]; // the biggest stream ending at each edge's start: a small steep one does not narrow the river
        java.util.Arrays.fill(main, -1);
        for (int e = 0; e < edges; e++) {
            int j = net.next[e];
            if (j < 0 || net.plan[e] || net.plan[j]) continue;
            if (main[j] < 0 || m.flow[net.cellOfEdge[e]] > m.flow[net.cellOfEdge[main[j]]]) main[j] = e;
        }
        double[] most = new double[net.drawWidth.length]; // only steep reaches hold others narrow, not a river's narrow start
        for (int e = 0; e < edges; e++) for (int k = 0; k < kp; k++) {
            int i = e * kp + k;
            most[i] = !net.plan[e] && net.drawWidth[i] < net.width(e, k) - 1e-6 ? net.drawWidth[i] : Double.POSITIVE_INFINITY;
        }
        boolean changed = true;
        for (int pass = 0; pass < 64 && changed; pass++) {
            changed = false;
            for (int e = 0; e < edges; e++) {
                if (net.plan[e]) continue;
                int b = e * kp, j = net.next[e];
                double start = most[b], end = most[b + PIECES];
                if (main[e] >= 0) most[b] = Math.min(most[b], most[main[e] * kp + PIECES]);
                if (j >= 0 && !net.plan[j]) most[b + PIECES] = Math.min(most[b + PIECES], most[j * kp]);
                for (int k = 1; k < kp; k++) most[b + k] = Math.min(most[b + k], most[b + k - 1] + WIDENING * len[e * PIECES + k - 1]);
                for (int k = PIECES - 1; k >= 0; k--) most[b + k] = Math.min(most[b + k], most[b + k + 1] + WIDENING * len[e * PIECES + k]);
                changed |= most[b] < start || most[b + PIECES] < end;
            }
        }
        for (int i = 0; i < most.length; i++) net.drawWidth[i] = Math.min(net.drawWidth[i], most[i]);
    }

    /** Neighbouring regions' maps by region coordinates. */
    public interface Regions { RegionMaps at(int rx, int rz); }

    /**
     * Switch for comparing: near a corner a neighbour's word on a river between this region and a third one doesn't count (G1.9.41). The third
     * region lies diagonal to that neighbour and never asks it, so this region drew the river to the border and nobody took it on: a stub, mostly
     * of one cell (seed 42 (106479,57230), flow 36). The third region's own word on that border still counts.
     */
    public static volatile boolean OWN_BORDERS = true;

    /**
     * The region's river marks plus the rivers that come in over its borders (G1.5.5.24). Each region marks rivers from its
     * own sources, and a source further upstream than its margin is never seen: a river crossing a border stopped dead there,
     * or began from nothing on the other side (102 of 187 crossings). Here every river of a side neighbour (its own marks)
     * that leaves the neighbour's cells into this region's, or runs in this region's cells, is marked too and followed down
     * this region's own receivers to the next river, lake or the sea. Uses only the finished maps of the region and its four
     * side neighbours, never a network, so it is the same whichever region is built first.
     */
    public static byte[] borderRivers(RegionMaps m, Regions nb) {
        return borderRivers(m, nb, null, null);
    }

    /** As above, with the plan rivers wherever they have water ({@link #planFlow}). */
    public static byte[] borderRivers(RegionMaps m, Regions nb, Trunk trunk, float[] planFlow) {
        byte[] rv = m.river.clone();
        int in = m.inner;
        for (int d = 0; d < 4; d++) {
            RegionMaps o = nb.at(m.rx + (d == 0 ? 1 : d == 1 ? -1 : 0), m.rz + (d == 2 ? 1 : d == 3 ? -1 : 0));
            for (int c = 0; c < o.n * o.n; c++) {
                if (o.river[c] == 0 || o.height[c] <= 0 || o.receiver[c] < 0) continue;
                int gi = o.globalI(c), gj = o.globalJ(c), r = o.receiver[c];
                boolean ownHere = Math.floorDiv(gi, in) == m.rx && Math.floorDiv(gj, in) == m.rz;
                boolean intoHere = Math.floorDiv(o.globalI(r), in) == m.rx && Math.floorDiv(o.globalJ(r), in) == m.rz;
                // Only where it crosses: the neighbour's streams from its own sources inside this region's cells are
                // this region's to make (importing them all doubled the small streams along the border, with thin dams).
                if (ownHere == intoHere) continue;
                int far = ownHere ? r : c, fx = Math.floorDiv(o.globalI(far), in), fz = Math.floorDiv(o.globalJ(far), in);
                if (OWN_BORDERS && (fx != o.rx || fz != o.rz) && (fx == m.rx || fz == m.rz)) continue;
                // From the cell and from the neighbour's receiver: this region's receivers may take another way.
                trace(m, rv, gi, gj);
                trace(m, rv, o.globalI(r), o.globalJ(r));
            }
        }
        if (trunk != null) for (int c : trunk.cells) if (planFlow[c] >= Trunk.DRY_FLOW && !m.isLake(c) && m.receiver[c] >= 0) rv[c] = 1;
        return rv;
    }

    /**
     * The water in each plan river cell, agreed with the neighbours (G1.5.5.33); infinite where nobody knows it, since water
     * comes in over the edge of every region that has the cell. Side streams near a grid's edge drain differently in the region
     * next to it, so one region had a river (flow 315) where the other had a dry valley (71). Of the regions that see all of a cell's
     * water the one with the most counts. That uses only the finished maps, so every region that has the cell says the same.
     * A region diagonally opposite is only asked for if a plan river runs through the corner they share.
     */
    public static float[] planFlow(RegionMaps m, Trunk trunk, Regions nb) {
        float[] flow = new float[m.n * m.n];
        java.util.Arrays.fill(flow, Float.NEGATIVE_INFINITY);
        boolean[] shared = new boolean[flow.length];
        for (int d = 0; d < 9; d++) {
            int dx = d % 3 - 1, dz = d / 3 - 1;
            if (nb == null && d != 4) continue;
            RegionMaps o = null;
            boolean[] unknown = null;
            for (int c : trunk.cells) {
                int i = c % m.n - dx * m.inner, j = c / m.n - dz * m.inner;
                if (i < 1 || j < 1 || i >= m.n - 1 || j >= m.n - 1) continue; // the outermost cells drain nowhere
                if (o == null) {
                    o = d == 4 ? m : nb.at(m.rx + dx, m.rz + dz);
                    unknown = Trunk.unknownFlow(o);
                }
                int q = j * m.n + i;
                if (!unknown[q]) flow[c] = Math.max(flow[c], o.flow[q]);
                shared[c] |= d != 4;
            }
        }
        // Past what the neighbours see, a river goes on with the water it had there and what this region adds.
        float[] above = new float[flow.length];
        java.util.Arrays.fill(above, Float.NEGATIVE_INFINITY);
        for (int c : trunk.cells) {
            if (flow[c] == Float.NEGATIVE_INFINITY) flow[c] = !shared[c] && above[c] > Float.NEGATIVE_INFINITY ? above[c] : Float.POSITIVE_INFINITY;
            else if (!shared[c] && above[c] < Float.POSITIVE_INFINITY) flow[c] = Math.max(flow[c], above[c]);
            int r = trunk.next[c];
            if (r >= 0 && (m.height[c] > 0 || m.receiver[c] >= 0)) above[r] = Math.max(above[r], flow[c] + Math.max(0, m.flow[r] - m.flow[c]));
        }
        return flow;
    }

    /** Marks global cell (gi, gj) and the cells below it as river, down to the next river, lake or the sea. */
    private static void trace(RegionMaps m, byte[] rv, int gi, int gj) {
        int li = gi - (m.rx * m.inner - m.margin), lj = gj - (m.rz * m.inner - m.margin);
        if (li < 0 || lj < 0 || li >= m.n || lj >= m.n) return;
        int s = lj * m.n + li;
        for (int q = s, steps = 0; q >= 0 && steps < 4096; steps++) {
            if (m.height[q] <= 0 || m.isLake(q) && q != s) break;
            if (rv[q] != 0 && q != s) break;
            if (!m.isLake(q)) rv[q] = 1;
            q = m.receiver[q];
        }
    }

    /** A river passes under a lake at most this much below its surface. */
    public static volatile double LAKE_PASS = 0;
    /** A river up to this much below the lake it runs into is held up to the lake's surface (see {@link #backwater}). */
    public static volatile double BACKWATER = 8;

    /**
     * A lake holds the river running into it up to its own surface. A river even 0.2 below the lake otherwise rounds to a
     * block lower, and the lake stood as a ledge across open water where the two meet (seed 8675309 (40633,38717),
     * G1.5.5.21). One dip in the ground before the lake used to hold the river 5 blocks low all the way through it, as
     * pools beside the lake (seed 8675309 (1391,7582), G1.5.5.19). Plan rivers too: held up only inside the lake, the lower
     * level just before it still ran on through the lake and out of it (seed -2581685313789953974 (11848,-561), G1.5.5.29).
     */
    private static void backwater(RiverNetwork net, int[] next, double[] cap, double[] lakeLevel) {
        int kp = PIECES + 1;
        for (int e = 0; e < next.length; e++) {
            double lake = Double.NaN;
            for (int j = next[e], steps = 0; j >= 0 && steps < 64 && Double.isNaN(lake) && net.plan[j] == net.plan[e]; steps++) {
                for (int k = 0; k < kp && Double.isNaN(lake); k++) lake = lakeLevel[j * kp + k];
                j = next[j];
            }
            for (int k = kp - 1; k >= 0; k--) {
                int i = e * kp + k;
                if (!Double.isNaN(lakeLevel[i])) lake = lakeLevel[i];
                if (cap[i] < lake && cap[i] >= lake - BACKWATER) cap[i] = lake;
            }
        }
    }

    /** A lake's outlet falls by at most this much per block from the lake's surface, over the first {@link #OUTLET_DROP} blocks of height. */
    public static volatile double OUTLET_SLOPE = 1.0 / 24, OUTLET_DROP = 4;

    /** A river leaving a lake a few blocks below it comes down block by block along its course, not all at the lake's edge. */
    private static void outlets(RiverNetwork net, int[] next, double[] cap, double[] len, double[] lakeLevel, double[] lakeBeside) {
        int kp = PIECES + 1;
        for (int e = 0; e < next.length; e++) {
            for (int k = 0; k < PIECES; k++) {
                double lake = lakeLevel[e * kp + k];
                if (Double.isNaN(lake) || !Double.isNaN(lakeLevel[e * kp + k + 1])) continue;
                double level = lake;
                // A plan river can be up to BACKWATER below the lake it is held up to, and nothing else limits its slope.
                double drop = net.plan[e] ? BACKWATER : OUTLET_DROP;
                for (int j = e, q = k; j >= 0 && net.plan[j] == net.plan[e]; ) {
                    level -= len[j * PIECES + q] * OUTLET_SLOPE;
                    int i = j * kp + q + 1;
                    if (!Double.isNaN(lakeLevel[i]) || cap[i] >= level || cap[i] < lake - drop) break;
                    if (lakeBeside[i] < lake - 0.5) break; // passing a lower lake: no higher above it than it has to be
                    cap[i] = level;
                    if (++q == PIECES) {
                        j = next[j];
                        q = 0;
                        if (j >= 0 && net.plan[j] == net.plan[e]) cap[j * kp] = Math.max(cap[j * kp], level);
                    }
                }
            }
        }
    }

    /**
     * No stream runs lower than the plan river it ends in (levels never rise downstream, so one low point would bring it
     * in below the river): its ground already drains to that river, only the caps beside a steep river can be lower.
     */
    private static void streamsStayAbove(RiverNetwork net, Trunk trunk, int[] next, double[] cap) {
        int kp = PIECES + 1;
        for (int e = 0; e < next.length; e++) {
            if (trunk.next[net.cellOfEdge[e]] >= 0) continue;
            int j = next[e];
            for (int steps = 0; j >= 0 && !trunk.is(net.cellOfEdge[j]) && steps < 4096; steps++) j = next[j];
            if (j < 0 || !trunk.is(net.cellOfEdge[j])) continue;
            double l = Math.max(trunk.level[net.cellOfEdge[j]], net.plan[j] ? cap[j * kp] : 0); // held up to a lake: see backwater
            for (int k = 0; k < kp; k++) cap[e * kp + k] = Math.max(cap[e * kp + k], l);
        }
    }

    /** A plan river goes on for at most this many cells past the last land cell, while there is land on its way. */
    private static final int MOUTH_CELLS = 4;

    /**
     * The first cells of the sea on a plan river's way, where the drawn ground still stands above the water: a cell a little
     * under sea level counts as the sea and ended the river, a few blocks of sand short of it (seed 8675309 (-4223,5015),
     * G1.5.5.2.5). Gives them the plan river's next cell and its water, so they get edges too; pieces out in the sea aren't
     * drawn (the chunk sampler leaves them out).
     *
     * @return per cell: the river's flow in such a cell, else 0
     */
    private static float[] mouths(RegionMaps m, Trunk trunk, byte[] rv, Rivers.Ground ground, int[] down, float[] planFlow) {
        float[] flow = new float[m.n * m.n];
        for (int s : trunk.cells) {
            if (!isEdge(m, rv, s) || trunk.next[s] != m.receiver[s] || planFlow[s] < Trunk.DRY_FLOW) continue;
            for (int c = trunk.next[s], k = 0; k < MOUTH_CELLS && m.height[c] <= 0 && m.receiver[c] < 0 && !m.isLake(c); k++) {
                int r = trunk.next[c];
                if (r < 0 || !landBetween(ground, trunk.x(c), trunk.z(c), trunk.x(r), trunk.z(r))) break;
                down[c] = r;
                flow[c] = Math.max(flow[c], Math.max(m.flow[s], m.flow[c]));
                planFlow[c] = Math.max(planFlow[c], planFlow[s]);
                planFlow[r] = Math.max(planFlow[r], planFlow[s]);
                c = r;
            }
        }
        return flow;
    }

    /** Whether the ground between two points reaches sea level; a block of leeway for the chunk sampler's small bumps. */
    private static boolean landBetween(Rivers.Ground ground, double ax, double az, double bx, double bz) {
        for (int k = 0; k <= 2 * PIECES; k++) {
            double t = k / (2.0 * PIECES);
            if (ground.at(ax + (bx - ax) * t, az + (bz - az) * t) > -1) return true;
        }
        return false;
    }

    /** Whether the way from cell c to cell r is a stretch of one plan river's own path. */
    private static boolean alongPlan(Trunk trunk, int c, int r) {
        return trunk.next[c] == r && trunk.segment[c] == trunk.segment[r] && trunk.at[r] > trunk.at[c];
    }

    /** Moves the ends of a path (cell c to cell r) that lie on the trunk onto the plan river; the points between follow. */
    private static void toTrunk(double[] p, Trunk trunk, int c, int r) {
        int q = p.length / 2 - 1;
        // Between two cells of one plan river the edge follows the plan river's own path, not the chord between the
        // cell points (which cut every bend within a cell: 6-7% of the length and water on lowland rivers).
        if (alongPlan(trunk, c, r)) {
            double[] sp = trunk.segments.get(trunk.segment[c]).path();
            for (int k = 0; k <= q; k++) {
                double pos = trunk.at[c] + (trunk.at[r] - trunk.at[c]) * k / q;
                int i = Math.min(ContinentalPlan.PIECES - 1, (int) pos);
                double f = pos - i;
                p[2 * k] = sp[2 * i] + (sp[2 * i + 2] - sp[2 * i]) * f;
                p[2 * k + 1] = sp[2 * i + 1] + (sp[2 * i + 3] - sp[2 * i + 1]) * f;
            }
            return;
        }
        double dax = 0, daz = 0, dbx = 0, dbz = 0;
        if (trunk.is(c)) { dax = trunk.x(c) - p[0]; daz = trunk.z(c) - p[1]; }
        if (trunk.is(r)) { dbx = trunk.x(r) - p[2 * q]; dbz = trunk.z(r) - p[2 * q + 1]; }
        for (int k = 0; k <= q; k++) {
            double t = (double) k / q;
            p[2 * k] += dax + (dbx - dax) * t;
            p[2 * k + 1] += daz + (dbz - daz) * t;
        }
    }

    /**
     * Per edge: its point (1 to {@link #PIECES} - 1) at the lip of a giant fall ({@link GiantFalls}), or 0. Such an edge follows the plan's
     * path exactly, with that point on the lip.
     */
    private static int[] giantFalls(RegionMaps m, RiverNetwork net, Trunk trunk) {
        int[] at = new int[net.edges()];
        double lip = GiantFalls.AT * ContinentalPlan.CARVE_STEP;
        for (int e = 0; e < at.length; e++) {
            int c = net.cellOfEdge[e], r = net.down[c];
            if (trunk.next[c] != r || trunk.segment[c] != trunk.segment[r]) continue;
            ContinentalPlan.Segment sg = trunk.segments.get(trunk.segment[c]);
            double a = trunk.at[c], b = trunk.at[r];
            if (sg.fall() == null || !(a < lip && b >= lip)) continue;
            b = Math.max(b, lip + 0.01);
            int k0 = (int) Grid.clamp(Math.round(PIECES * (lip - a) / (b - a)), 1, PIECES - 1);
            at[e] = k0;
            for (int k = 0; k <= PIECES; k++) {
                double pos = k <= k0 ? a + (lip - a) * k / k0 : lip + (b - lip) * (k - k0) / (PIECES - k0), f = pos - Math.min(ContinentalPlan.PIECES - 1, (int) pos);
                int i = 2 * Math.min(ContinentalPlan.PIECES - 1, (int) pos), o = 2 * (e * (PIECES + 1) + k);
                for (int q = 0; q < 2; q++) net.path[o + q] = sg.path()[i + q] + (sg.path()[i + 2 + q] - sg.path()[i + q]) * f;
            }
        }
        return at;
    }

    /** Smoothing passes over the river paths (0: sharp bends at the nodes). Two keep node bends over 40 degrees under 10%. */
    public static volatile int SMOOTH_PASSES = 2;

    /** The main river into each edge's start node: the upstream edge with the most flow, or -1 (source, lake outlet). */
    public static int[] mainUpstream(RegionMaps m, RiverNetwork net) {
        int[] up = new int[net.edges()];
        java.util.Arrays.fill(up, -1);
        for (int e = 0; e < up.length; e++) {
            int c = net.cellOfEdge[e], d = net.edgeOfCell[net.down[c]];
            if (d < 0) continue;
            if (up[d] < 0 || m.flow[c] > m.flow[net.cellOfEdge[up[d]]]) up[d] = e;
        }
        return up;
    }

    /**
     * Smooths the paths through the nodes. Every node snaps to the valley floor on its own (up to 12 blocks), so two
     * river cells met at a sharp bend. Each point moves toward the middle of its neighbours along the main river in each
     * pass; smaller rivers keep meeting it at the moved node. Sources, lakes' outlets and river ends stay in place, and so do
     * stretches along a plan river's path, which is smooth already: they lost 3.6% of their length to it (G1.5.5.2.5).
     */
    private static void smoothNodes(RegionMaps m, RiverNetwork net, Trunk trunk) {
        int edges = net.edges(), kp = PIECES + 1;
        int[] up = mainUpstream(m, net);
        double[] p = net.path;
        for (int pass = 0; pass < SMOOTH_PASSES; pass++) {
            double[] q = p.clone();
            for (int e = 0; e < edges; e++) {
                int o = e * 2 * kp;
                int c = net.cellOfEdge[e];
                boolean planned = trunk != null && alongPlan(trunk, c, net.down[c]);
                for (int a = 0; a < 2; a++) {
                    for (int k = 1; k < PIECES && !planned; k++) q[o + 2 * k + a] = (p[o + 2 * k - 2 + a] + 2 * p[o + 2 * k + a] + p[o + 2 * k + 2 + a]) / 4;
                    if (up[e] >= 0 && (trunk == null || !trunk.is(net.cellOfEdge[e]))) q[o + a] = (p[up[e] * 2 * kp + 2 * (PIECES - 1) + a] + 2 * p[o + a] + p[o + 2 + a]) / 4;
                }
            }
            for (int e = 0; e < edges; e++) {
                int d = net.edgeOfCell[net.down[net.cellOfEdge[e]]];
                if (d < 0) continue;
                int end = e * 2 * kp + 2 * PIECES;
                q[end] = q[d * 2 * kp];
                q[end + 1] = q[d * 2 * kp + 1];
            }
            System.arraycopy(q, 0, p, 0, q.length);
        }
    }

    private static double cellHalfWidth(RegionMaps m, Trunk trunk, float[] planFlow, Rivers.Ground ground, int c, double x, double z, double ux, double uz) {
        // A plan river is as wide as planned, but no wider than the water it has would make it.
        if (trunk != null && trunk.is(c) && planFlow[c] >= Trunk.DRY_FLOW) return Math.min(trunk.halfWidth(c), Hydrology.riverWidth(planFlow[c]) / 2);
        return Math.min(halfWidth(m, c), Rivers.valleyFloorHalfWidth(ground, x, z, ux, uz));
    }

    /** Channel half-width of a river cell: from its flow, narrower where the river is steep. */
    public static double halfWidth(RegionMaps m, int c) {
        int r = m.receiver[c];
        double hw = Hydrology.riverWidth(m.flow[c]) / 2;
        if (r < 0) return hw;
        double dist = Math.hypot(m.globalI(r) - m.globalI(c), m.globalJ(r) - m.globalJ(c)) * m.cellSize;
        double gradient = Math.max(0, m.height[c] - m.height[r]) / dist;
        return Math.max(1.5, hw * Grid.clamp(1.2 - gradient, 0.3, 1));
    }

    /** The edge a river continues in from receiver cell r, following receivers through lake cells (or -1). */
    private static int nextThroughLakes(RegionMaps m, RiverNetwork net, int r) {
        for (int steps = 0; r >= 0 && steps < 4096; steps++) {
            if (net.edgeOfCell[r] >= 0) return net.edgeOfCell[r];
            if (!m.isLake(r)) return -1;
            r = m.receiver[r];
        }
        return -1;
    }

    /** Channels are drawn up to this much wider than their half-width (ragged banks). */
    static final double EDGE_WIDEN = 1.3;

    double width(int e, int k) {
        return halfWidth[2 * e] + (halfWidth[2 * e + 1] - halfWidth[2 * e]) * k / PIECES;
    }

    /** Height of a river bank above the water level, e blocks from the channel edge (the chunk sampler's valley side). */
    public static double bankRise(double e) {
        e = Math.max(0, e);
        return e * 0.5 + e * e / 80;
    }

    /** A lake this shallow (blocks) over the ground doesn't carry a river across by itself. */
    private static final double CROSSING_DEPTH = 1;

    /**
     * Lake cells a river has to cut a channel through: on a river's way, and the straight way to the next cell is not all
     * under the lake. A river stops where a lake begins, but a lake of one or two cells is mostly ground above its level,
     * and so is the rim before an outlet: the land left there stood as a dam across the river (seed 8675309
     * (41089,38636), G1.5.5.23.1). Open water needs no channel.
     */
    private static boolean[] lakeCrossings(RegionMaps m, float[] lakes, byte[] rv, Rivers.Ground ground) {
        int cells = m.n * m.n, cs = m.cellSize;
        boolean[] seen = new boolean[cells], out = new boolean[cells];
        for (int s = 0; s < cells; s++) {
            if (!isEdge(m, rv, s)) continue;
            for (int c = m.receiver[s]; c >= 0 && m.isLake(c) && !seen[c]; c = m.receiver[c]) {
                seen[c] = true;
                int r = m.receiver[c];
                if (r < 0 || m.height[c] <= 0) break;
                double ax = (m.globalI(c) + 0.5) * cs, az = (m.globalJ(c) + 0.5) * cs;
                double bx = (m.globalI(r) + 0.5) * cs, bz = (m.globalJ(r) + 0.5) * cs;
                for (int k = 0; k <= 2 * PIECES && !out[c]; k++) {
                    double t = k / (2.0 * PIECES);
                    out[c] = ground.at(ax + (bx - ax) * t, az + (bz - az) * t) > lakes[c] - CROSSING_DEPTH;
                }
            }
        }
        return out;
    }

    /** Switch for tests: a river leaving a lake over its dry edge is let go where the lake's water ends (G1.9.41). */
    public static volatile boolean LAKE_LETS_GO = true;

    /**
     * The last point of a crossing (see {@link #lakeCrossings}) over the lake's own water, or 0: up to there the lake holds the river at its level.
     * It held the whole cell, whose path can run on over the edge of a hillside: the river stood 12 blocks above the ground there and
     * then dropped 24 over 7 (seed 42 (23569,11263)). Past the water it cuts down through the rim like any stream.
     */
    private static int lastInLake(RegionMaps m, float[] lakes, Rivers.Ground ground, double[] p) {
        for (int k = PIECES - 1; k > 0; k--) {
            double lake = lakeAt(m, lakes, p[2 * k], p[2 * k + 1]);
            if (!Double.isNaN(lake) && ground.at(p[2 * k], p[2 * k + 1]) < lake) return k;
        }
        return 0;
    }

    /** The sea has no receivers; a plan river's cell in a pocket under sea level has one ({@link Drainage#throughPockets}), and its river goes on through it. */
    private static boolean isEdge(RegionMaps m, byte[] rv, int c) {
        return rv[c] != 0 && m.receiver[c] >= 0;
    }

    /** Highest lake surface among the 4 cells around a block (as the chunk sampler draws lakes), or NaN. */
    static double lakeAt(RegionMaps m, float[] lakes, double x, double z) {
        double gx = x / m.cellSize - 0.5, gz = z / m.cellSize - 0.5;
        int i0 = (int) Math.floor(gx) - m.rx * m.inner + m.margin, j0 = (int) Math.floor(gz) - m.rz * m.inner + m.margin;
        double s = Double.NaN;
        for (int dj = 0; dj <= 1; dj++) {
            for (int di = 0; di <= 1; di++) {
                int i = i0 + di, j = j0 + dj;
                if (i < 0 || j < 0 || i >= m.n || j >= m.n) continue;
                float v = lakes[j * m.n + i];
                if (!Float.isNaN(v) && (Double.isNaN(s) || v > s)) s = v;
            }
        }
        return s;
    }
}
