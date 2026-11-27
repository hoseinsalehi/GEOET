package it.geoframe.blogspot.geoet.soilevaporation.methods;

/**
 * Transient heat storage in a layered snowpack — Experiment 3B.
 *
 * <p>The pack is discretised into {@code N} layers of thickness {@code dz[i]}, top first,
 * with node temperatures at the layer centres.  Backward Euler in time makes the system
 * linear in the unknown node temperatures for a prescribed surface temperature, and the
 * system is tridiagonal, so it is solved by the Thomas algorithm.
 *
 * <p><b>Why the solution is returned in affine form.</b>  The surface energy balance is
 * closed by a bisection on the surface temperature {@code ts}, and every trial value of
 * {@code ts} needs the flux into the pack.  Because backward Euler is linear, the whole
 * profile is an affine function of {@code ts}:
 *
 * <pre>    T_i(ts) = a_i + b_i ts</pre>
 *
 * so two tridiagonal solves per timestep — one for the constant part, one for the
 * coefficient of {@code ts} — let the bisection evaluate the top flux in constant time.
 * This is not an approximation: it is the exact solution of the same linear system the
 * bisection would otherwise re-solve at every trial.
 *
 * <p><b>The discretisation conserves energy by construction.</b>  Interface conductances
 * are harmonic in the half-thicknesses, the top boundary sees {@code ts} across
 * {@code dz[0]/2} and the bottom node sees the base temperature across
 * {@code dz[N-1]/2}, so the series sum of all the resistances is exactly
 * {@code sum(dz)/k = d_snow/k = R_snow}.  With every capacity set to zero the layered
 * solve therefore reproduces the Experiment 3A pure resistance exactly, which is what
 * makes 3A a limiting case of 3B rather than a different model.
 *
 * <p><b>Nothing in this class is calibrated.</b>  The density comes from Jonas et al.
 * (2009) and the conductivity from Calonne et al. (2011) through the data-preparation
 * chain outside the model; the specific heat of ice is supplied by the caller.  The
 * grid is chosen from the diurnal damping depth, which is a numerical-resolution
 * decision, never a capacity.
 */
public final class SnowPackThermalState {

    /** Maximum number of layers; the design fixes twelve. */
    public static final int MAX_LAYERS = 12;
    /** Minimum number of layers, so that a gradient stays representable in a thin pack. */
    public static final int MIN_LAYERS = 3;

    /** Layer MASS in kg m-2 (mm of water equivalent), top first.  Never null, never empty. */
    public final double[] dm;
    /** Layer temperature in K, top first, at the layer centres. */
    public final double[] temperature;

    public SnowPackThermalState(double[] dm, double[] temperature) {
        if (dm == null || temperature == null || dm.length != temperature.length || dm.length < 1) {
            throw new IllegalArgumentException("snow pack grid and profile must be non-empty and equal length");
        }
        this.dm = dm.clone();
        this.temperature = temperature.clone();
    }

    public int layers() { return dm.length; }

    /** Total mass of the pack, kg m-2, which is the snow water equivalent in mm. */
    public double mass() {
        double d = 0.0;
        for (double v : dm) d += v;
        return d;
    }

    /** Heat content relative to 0 K, J m-2, for a given specific heat of ice. */
    public double enthalpy(double specificHeat) {
        double h = 0.0;
        for (int i = 0; i < dm.length; i++) h += specificHeat * dm[i] * temperature[i];
        return h;
    }

    /**
     * The diurnal damping scale expressed as MASS, kg m-2:
     * {@code m_d = rho d_d = sqrt(2 k rho / (c_s omega))}.  The product {@code k rho} is
     * all the pack physics needs, and it is fixed by two quantities the forcing already
     * carries, {@code k rho = SWE / R_snow}, so the density itself never enters the
     * model.  It stays outside, in the data-preparation chain that produced R_snow.
     */
    public static double dampingMass(double conductivityDensity, double specificHeat) {
        final double omega = 2.0 * Math.PI / 86400.0;
        return Math.sqrt(2.0 * conductivityDensity / (specificHeat * omega));
    }

    /** {@code k rho = SWE / R_snow}, W kg m-4 K-1: the only pack property the solve needs. */
    public static double conductivityDensity(double snowWaterEquivalent, double resistance) {
        return snowWaterEquivalent / resistance;
    }

    /**
     * Grid in mass coordinate for a pack of the given mass, following the rule fixed in
     * the design: {@code N = clamp(ceil(mass / (m_d/4)), MIN_LAYERS, MAX_LAYERS)}; at the
     * maximum a geometric grid whose first layer is {@code m_d/4} spans the full mass,
     * below it a uniform grid, which then satisfies {@code dm <= m_d/4}.
     */
    public static double[] buildGrid(double mass, double dampingMass) {
        if (!(mass > 0.0) || !(dampingMass > 0.0)) {
            throw new IllegalArgumentException("snow pack mass and damping mass must be positive");
        }
        final double target = dampingMass / 4.0;
        // ceil, not floor: with floor the uniform spacing mass/N can exceed the target,
        // which is the one thing the rule exists to prevent.  Caught by the grid control.
        int n = (int) Math.ceil(mass / target - 1e-12);
        if (n < MIN_LAYERS) n = MIN_LAYERS;
        if (n > MAX_LAYERS) n = MAX_LAYERS;
        final double[] dm = new double[n];
        if (n < MAX_LAYERS) {
            final double u = mass / n;
            for (int i = 0; i < n; i++) dm[i] = u;
            return dm;
        }
        final double r = geometricRatio(mass, target, n);
        double s = 0.0;
        for (int i = 0; i < n; i++) { dm[i] = target * Math.pow(r, i); s += dm[i]; }
        final double scale = mass / s;             // remove the root-find residual exactly
        for (int i = 0; i < n; i++) dm[i] *= scale;
        return dm;
    }

    /** Growth ratio r with first*(r^n - 1)/(r - 1) = total, by bisection.  r >= 1. */
    private static double geometricRatio(double total, double first, int n) {
        if (first * n >= total) return 1.0;
        double lo = 1.0, hi = 4.0;
        for (int it = 0; it < 200; it++) {
            final double mid = 0.5 * (lo + hi);
            final double s = (Math.abs(mid - 1.0) < 1e-12) ? first * n
                    : first * (Math.pow(mid, n) - 1.0) / (mid - 1.0);
            if (s < total) lo = mid; else hi = mid;
        }
        return 0.5 * (lo + hi);
    }

    /** Outcome of a mass-coordinate remap: the new profile and the enthalpy that crossed. */
    public static final class Remap {
        public final double[] temperature;
        /** Enthalpy of mass added at the top, J m-2; zero unless the pack gained mass. */
        public final double enthalpyAdded;
        /** Enthalpy of mass removed from the top, J m-2; zero unless the pack lost mass. */
        public final double enthalpyRemoved;
        Remap(double[] t, double added, double removed) {
            this.temperature = t; this.enthalpyAdded = added; this.enthalpyRemoved = removed;
        }
    }

    /**
     * Remap a profile onto a new mass grid.
     *
     * <p>The grid IS the mass coordinate, so this is a plain overlap average in it and
     * enthalpy is conserved by construction whenever the mass is unchanged — including
     * when the Jonas density changes and the pack's geometric depth changes with it,
     * which is the case a depth-weighted remap gets wrong by 25 per cent.
     *
     * <p>Three cases fall out of the same operation:
     *
     * <pre>
     *   mass unchanged, grid changed   H_new = H_old
     *   mass added    (SWE rises)      H_new = H_old + H_added
     *   mass removed  (SWE falls)      H_new = H_old - H_removed
     * </pre>
     *
     * Added mass is placed at the TOP, because that is where snow arrives, and the old
     * profile is pushed down; removed mass is taken from the top and its enthalpy is
     * returned so the caller can account for it.
     *
     * @param freshTemperature temperature assigned to mass the pack did not have before;
     *                         the design makes this the current top-layer temperature
     */
    public static Remap remapByMass(double[] dmOld, double[] tOld, double[] dmNew,
            double specificHeat, double freshTemperature) {
        final int nOld = dmOld.length, nNew = dmNew.length;
        final double[] eOld = new double[nOld + 1];
        for (int i = 0; i < nOld; i++) eOld[i + 1] = eOld[i] + dmOld[i];
        final double[] eNew = new double[nNew + 1];
        for (int j = 0; j < nNew; j++) eNew[j + 1] = eNew[j] + dmNew[j];
        final double shift = eNew[nNew] - eOld[nOld];   // > 0 added at the top

        double added = 0.0, removed = 0.0;
        final double[] tNew = new double[nNew];
        for (int j = 0; j < nNew; j++) {
            double acc = 0.0, w = 0.0;
            if (shift > 0.0) {
                final double ov = Math.min(eNew[j + 1], shift) - Math.max(eNew[j], 0.0);
                if (ov > 0.0) { acc += ov * freshTemperature; w += ov; added += specificHeat * ov * freshTemperature; }
            }
            for (int i = 0; i < nOld; i++) {
                final double lo = eOld[i] + shift, hi = eOld[i + 1] + shift;
                final double ov = Math.min(eNew[j + 1], hi) - Math.max(eNew[j], lo);
                if (ov > 0.0) { acc += ov * tOld[i]; w += ov; }
            }
            tNew[j] = (w > 0.0) ? acc / w : freshTemperature;
        }
        if (shift < 0.0) {
            final double cut = -shift;
            for (int i = 0; i < nOld; i++) {
                final double ov = Math.min(eOld[i + 1], cut) - Math.max(eOld[i], 0.0);
                if (ov > 0.0) removed += specificHeat * ov * tOld[i];
            }
        }
        return new Remap(tNew, added, removed);
    }

    /**
     * The affine solution of the layered pack for one timestep.  Every field is a pair
     * {@code (constant, slope)} such that the quantity equals
     * {@code constant + slope * ts}.
     */
    public static final class Affine {
        public final double[] tConst, tSlope;      // layer temperatures
        public final double baseConst, baseSlope;  // temperature of the node below the pack
        /** Step-AVERAGED flux into the pack at its top, W m-2. */
        public final double topConst, topSlope;
        /** Step-AVERAGED flux out of the pack at its base, W m-2. */
        public final double bottomConst, bottomSlope;
        /** Step-AVERAGED conduction from the base node into the soil, W m-2. */
        public final double groundConst, groundSlope;
        /** Sub-steps used inside the model step, reported so the result carries its own resolution. */
        public final int subSteps;
        Affine(double[] tConst, double[] tSlope, double baseConst, double baseSlope,
               double topConst, double topSlope, double bottomConst, double bottomSlope,
               double groundConst, double groundSlope, int subSteps) {
            this.tConst = tConst; this.tSlope = tSlope;
            this.baseConst = baseConst; this.baseSlope = baseSlope;
            this.topConst = topConst; this.topSlope = topSlope;
            this.bottomConst = bottomConst; this.bottomSlope = bottomSlope;
            this.groundConst = groundConst; this.groundSlope = groundSlope;
            this.subSteps = subSteps;
        }
        public double bottomFlux(double ts) { return bottomConst + bottomSlope * ts; }
        public double groundFlux(double ts) { return groundConst + groundSlope * ts; }
        public double temperature(int i, double ts) { return tConst[i] + tSlope[i] * ts; }
        public double baseTemperature(double ts) { return baseConst + baseSlope * ts; }
        public double topFlux(double ts) { return topConst + topSlope * ts; }
    }

    /**
     * Assemble and solve the backward-Euler system for this pack over one step.
     *
     * <p>Unknowns are the {@code N} layer temperatures and the base node temperature,
     * which is the soil surface.  The base node carries the soil's own areal heat
     * capacity, exactly as in Commit 3, and conducts to the soil reference temperature
     * with {@code conductance}.  When no conductance is declared the base node instead
     * loses {@code prescribedGround} to the soil, which keeps the prescribed-flux path
     * available unchanged.
     *
     * @param rhoC               volumetric heat capacity of the snow, J m-3 K-1;
     *                           zero or negative means no storage, the 3A limit
     * @param conductivity       effective thermal conductivity of the snow, W m-1 K-1
     * @param dt                 timestep, s
     * @param conductance        soil conductance K/L, W m-2 K-1; NaN or non-positive = none
     * @param referenceK         soil reference temperature, K
     * @param prescribedGround   ground heat flux used when no conductance is declared
     * @param arealHeatCapacity  areal heat capacity of the soil thermal layer, J m-2 K-1
     * @param previousBaseK      base temperature at the previous step, K
     */
    /** Accuracy target for one sub-step: kappa dt / dm1^2 <= 0.25, kappa = k rho / c_s. */
    public static int subSteps(double specificHeat, double conductivityDensity, double dt, double dmTop) {
        if (!(specificHeat > 0.0) || !(dt > 0.0)) return 1;
        final double kappa = conductivityDensity / specificHeat;      // mass-coordinate diffusivity
        final double target = 0.25 * dmTop * dmTop / kappa;
        final int n = (int) Math.ceil(dt / target - 1e-12);
        return Math.max(1, Math.min(n, 64));
    }

    /**
     * Assemble and solve the backward-Euler system over one model step, in mass
     * coordinate.  Unknowns are the layer temperatures and the base node, which is the
     * soil surface; the base node carries the soil's own areal heat capacity exactly as
     * in Commit 3 and conducts to the soil reference temperature.
     *
     * @param specificHeat         specific heat of ice, J kg-1 K-1; zero means the 3A limit
     * @param conductivityDensity  k rho = SWE / R_snow, W kg m-4 K-1
     */
    public Affine solveAffine(double specificHeat, double conductivityDensity, double dt,
            double conductance, double referenceK, double prescribedGround,
            double arealHeatCapacity, double previousBaseK) {
        final int n = dm.length;
        final int m = n + 1;
        final boolean store = Double.isFinite(specificHeat) && specificHeat > 0.0 && dt > 0.0;
        final boolean soilCond = Double.isFinite(conductance) && conductance > 0.0
                && Double.isFinite(referenceK);
        final boolean soilStore = Double.isFinite(arealHeatCapacity) && arealHeatCapacity > 0.0
                && Double.isFinite(previousBaseK) && dt > 0.0;

        final double kTop = conductivityDensity / (0.5 * dm[0]);
        final double[] kMid = new double[Math.max(n - 1, 0)];
        for (int i = 0; i < n - 1; i++) kMid[i] = conductivityDensity / (0.5 * (dm[i] + dm[i + 1]));
        final double kBot = conductivityDensity / (0.5 * dm[n - 1]);

        final int ns = subSteps(specificHeat, conductivityDensity, dt, dm[0]);
        final double dts = dt / ns;

        final double[] xC = new double[m], xS = new double[m];
        System.arraycopy(temperature, 0, xC, 0, n);
        xC[n] = soilStore ? previousBaseK : Double.NaN;

        final double[] a = new double[m], b = new double[m], c = new double[m];
        final double[] d0 = new double[m], d1 = new double[m];
        double topAccC = 0.0, topAccS = 0.0, botAccC = 0.0, botAccS = 0.0, gndAccC = 0.0, gndAccS = 0.0;
        for (int step = 0; step < ns; step++) {
            for (int i = 0; i < n; i++) {
                final double cap = store ? specificHeat * dm[i] / dts : 0.0;
                final double up = (i == 0) ? kTop : kMid[i - 1];
                final double dn = (i == n - 1) ? kBot : kMid[i];
                a[i] = (i == 0) ? 0.0 : -up;
                c[i] = -dn;
                b[i] = cap + up + dn;
                d0[i] = store ? cap * xC[i] : 0.0;
                d1[i] = (store ? cap * xS[i] : 0.0) + ((i == 0) ? kTop : 0.0);
            }
            final double capBase = soilStore ? arealHeatCapacity / dts : 0.0;
            a[n] = -kBot;
            b[n] = capBase + kBot + (soilCond ? conductance : 0.0);
            c[n] = 0.0;
            d0[n] = (soilStore ? capBase * xC[n] : 0.0)
                    + (soilCond ? conductance * referenceK : -prescribedGround);
            d1[n] = soilStore ? capBase * xS[n] : 0.0;

            final double[] y0 = thomas(a, b, c, d0);
            final double[] y1 = thomas(a, b, c, d1);
            System.arraycopy(y0, 0, xC, 0, m);
            System.arraycopy(y1, 0, xS, 0, m);
            // Boundary fluxes are accumulated over the sub-steps and returned as the
            // average over the model step.  Only the STEP-AVERAGED fluxes satisfy
            // G_top - G_bottom = dH/dt exactly; the end-of-step instantaneous fluxes do
            // not, and the surface energy balance is an hourly budget in any case.
            topAccC += -kTop * xC[0];               topAccS += kTop * (1.0 - xS[0]);
            botAccC += kBot * (xC[n - 1] - xC[n]);  botAccS += kBot * (xS[n - 1] - xS[n]);
            if (soilCond) { gndAccC += conductance * (xC[n] - referenceK); gndAccS += conductance * xS[n]; }
            else          { gndAccC += prescribedGround; }
        }
        topAccC /= ns; topAccS /= ns; botAccC /= ns; botAccS /= ns; gndAccC /= ns; gndAccS /= ns;

        final double[] tC = new double[n], tS = new double[n];
        System.arraycopy(xC, 0, tC, 0, n);
        System.arraycopy(xS, 0, tS, 0, n);
        return new Affine(tC, tS, xC[n], xS[n], topAccC, topAccS, botAccC, botAccS,
                gndAccC, gndAccS, ns);
    }

    /** Thomas algorithm for a tridiagonal system; the arrays are not modified. */
    private static double[] thomas(double[] a, double[] b, double[] c, double[] d) {
        final int n = b.length;
        final double[] cp = new double[n], dp = new double[n], x = new double[n];
        cp[0] = c[0] / b[0];
        dp[0] = d[0] / b[0];
        for (int i = 1; i < n; i++) {
            final double den = b[i] - a[i] * cp[i - 1];
            cp[i] = c[i] / den;
            dp[i] = (d[i] - a[i] * dp[i - 1]) / den;
        }
        x[n - 1] = dp[n - 1];
        for (int i = n - 2; i >= 0; i--) x[i] = dp[i] - cp[i] * x[i + 1];
        return x;
    }
}
