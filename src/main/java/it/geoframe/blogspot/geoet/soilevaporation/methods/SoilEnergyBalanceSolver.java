package it.geoframe.blogspot.geoet.soilevaporation.methods;

/**
 * Signed hourly soil-surface energy balance.  This solver deliberately has no
 * dependency on the legacy FAO-PM radiation proxy: callers supply physically
 * explicit SW and LW terms and receive a signed latent heat flux.
 */
public final class SoilEnergyBalanceSolver {

    /**
     * Arm 8a switch: apply the soil free-convection floor on the unstable side only, without
     * any Louis correction.  An instance field rather than a further solve() argument; the
     * default false reproduces every earlier result bit for bit.
     */
    public boolean freeConvectionOneSided = false;

    /**
     * The phase of the evaporating surface.  It selects BOTH the saturation vapour
     * pressure and the latent heat, from one place, so the two can never disagree:
     * the value the bisection closes the balance with is the value reported in
     * Result.latentHeatUsed and therefore the value the caller must divide by to
     * obtain a mass.  LIQUID reproduces the historical behaviour exactly.
     */
    public enum SurfacePhase {
        /** Water: Tetens over water, latent heat of vaporisation. */
        LIQUID(2.45e6, 17.27, 237.3),
        /** Ice or snow: Tetens over ice, latent heat of sublimation. */
        ICE(2.834e6, 21.8745584, 265.5);
        /** J kg-1. */
        public final double latentHeat;
        private final double a, b;
        SurfacePhase(double latentHeat, double a, double b) {
            this.latentHeat = latentHeat; this.a = a; this.b = b;
        }
        /**
         * Tetens form with the Murray (1967) coefficient pair, of which the water
         * branch (17.27, 237.3) is the one already used by this solver.  The two
         * branches are exactly equal at the melting point, so switching phase there
         * changes the latent heat and the mass conversion but not the vapour pressure.
         */
        public double saturationVapourPressure(double tK) {
            final double tc = tK - 273.15;
            return 610.8 * Math.exp(a * tc / (tc + b));
        }
    }
    /**
     * The thin evaporative layer's state as the surface energy balance needs to see it:
     * beta from CLM eq. (5.76) and the mass supply rate, both fixed for the model step.
     * The derived resistances are NOT carried here - rBeta is a pure function of beta and
     * the step-constant R0, and rMass depends on q*(Ts), so both are computed inside the
     * solve where the trial temperature is known.
     */
    public static final class Supply {
        public final double beta, massSupplyRate;
        public Supply(double beta, double massSupplyRate) {
            this.beta = beta; this.massSupplyRate = massSupplyRate;
        }
    }

    /**
     * Commit 8: stability correction of the aerodynamic resistance, evaluated at the TRIAL
     * surface temperature inside the bisection.  The neutral resistance the caller passes
     * is divided by the Louis (1979) factor F(Ri_b(Ts)); H, LE, the supply annotation and
     * the reported fluxes all go through {@link #raAt}, so the balance that is closed and
     * the fluxes that are reported use one and the same resistance.  null = off, which
     * reproduces every earlier path bit for bit.
     */
    public static final class Stability {
        /**
         * z_u - d: height of the wind reference above the displacement plane, m, and the
         * wind there, m s-1; z_t - d: height of the temperature reference, m.  The bulk
         * Richardson number is formed over the layer [0, z_t] with the wind INTERPOLATED to
         * z_t along the neutral logarithmic profile, u(z_t) = u(z_u) ln(z_t/z_0m)/ln(z_u/z_0m),
         * so the temperature difference and the wind shear belong to the same layer.  The
         * first version (2026-09-22, arms met8A/B/C) used z_u with the 2 m temperature,
         * which mixes two layers; with z_u = 10 m, z_t = 2 m and z_0m = 0.0024 m that
         * over-stated Ri by a factor of about 3.2.
         */
        public final double height, wind, heightTemperature, windAtTemperatureHeight;
        /** ln(z_u/z_0m) and ln(z_t/z_0m) of the neutral profile, von Karman constant, stable-side Ri cap. */
        public final double logMomentum, logMomentumTemperature, vonKarman, richardsonCap;
        /**
         * true: correct the STABLE side only and leave the unstable side to the existing
         * free-convection floor (max of forced and Nu = 0.15 Ra^1/3).  Measured 2004-2020 at
         * IT-NiG: the full Louis form removed the snow-covered H bias (-22.7 to -0.7 W m-2)
         * but its unstable branch over summer bare ground raised H bias from +0.5 to +42 W m-2,
         * so the two sides are offered separately.
         */
        public final boolean stableSideOnly;
        public Stability(double height, double wind, double logMomentum, double vonKarman,
                double richardsonCap) {
            this(height, wind, height, logMomentum, vonKarman, richardsonCap, false);
        }
        public Stability(double height, double wind, double logMomentum, double vonKarman,
                double richardsonCap, boolean stableSideOnly) {
            this(height, wind, height, logMomentum, vonKarman, richardsonCap, stableSideOnly);
        }
        /**
         * @param height            z_u - d, m
         * @param wind              u(z_u), m s-1
         * @param heightTemperature z_t - d, m; equal to height reproduces the single-layer form
         * @param logMomentum       ln((z_u - d)/z_0m)
         */
        public Stability(double height, double wind, double heightTemperature, double logMomentum,
                double vonKarman, double richardsonCap, boolean stableSideOnly) {
            this.stableSideOnly = stableSideOnly;
            if (!(height > 0.0) || !(wind > 0.0) || !(logMomentum > 0.0) || !(vonKarman > 0.0))
                throw new IllegalArgumentException("stability correction needs positive height, wind, log-profile and k");
            if (!(heightTemperature > 0.0) || heightTemperature > height)
                throw new IllegalArgumentException("temperature reference height must be positive and not above the wind reference height");
            this.heightTemperature = heightTemperature;
            // ln(z_t/z_0m) = ln(z_u/z_0m) - ln(z_u/z_t); positive whenever z_t > z_0m, which the
            // roughness check in SurfaceAerodynamicResistance.evaluate already guarantees for z_u.
            this.logMomentumTemperature = logMomentum - Math.log(height / heightTemperature);
            if (!(this.logMomentumTemperature > 0.0))
                throw new IllegalArgumentException("temperature reference height lies inside the roughness length");
            this.windAtTemperatureHeight = wind * this.logMomentumTemperature / logMomentum;
            if (!(richardsonCap > 0.0) || richardsonCap > 0.2)
                throw new IllegalArgumentException("richardsonCap must lie in (0, 0.2] to keep the "
                        + "surface energy balance monotonic in the surface temperature; got " + richardsonCap);
            this.height = height; this.wind = wind; this.logMomentum = logMomentum;
            this.vonKarman = vonKarman; this.richardsonCap = richardsonCap;
        }
        double richardson(double ts, double ta) {
            return SurfaceAerodynamicResistance.bulkRichardson(heightTemperature, windAtTemperatureHeight, ta, ts);
        }
        double factor(double ts, double ta) {
            final double ri = richardson(ts, ta);
            if (stableSideOnly && ri < 0.0) return 1.0;
            return SurfaceAerodynamicResistance.louisStabilityFactor(ri, logMomentumTemperature, vonKarman, richardsonCap);
        }
    }
    /** The resistance actually used at a trial temperature: neutral / F, or neutral when off. */
    private static double raAt(Stability stab, double ts, double ta, double raNeutral) {
        return (stab == null) ? raNeutral : raNeutral / stab.factor(ts, ta);
    }

    public static final class Result {
        public final double temperatureK, netRadiation, sensibleHeat, latentHeat, residual;
        /**
         * Commit 8 diagnostics of the converged state: the aerodynamic resistance the
         * balance actually used (equals the neutral input when the correction is off), the
         * bulk Richardson number and the Louis factor at the solved temperature.  NaN
         * Richardson / factor 1.0 when the correction is off.
         */
        public double aerodynamicResistanceUsed = Double.NaN;
        public double bulkRichardson = Double.NaN;
        public double stabilityFactor = 1.0;
        /**
         * Extra series resistance the supply limitation contributed at the SOLVED surface
         * temperature, s m-1; zero when the option is off or the surface is condensing.
         * Set after construction because it is a diagnostic of the converged state, not an
         * input to it.  supplyMassLimited records which of the two limits governed.
         */
        public double supplyResistance = 0.0;
        public double supplyBeta = 1.0;
        public boolean supplyMassLimited = false;
        /**
         * Energy left over when the surface is held at the melting point, in W m-2,
         * positive when the surplus would melt.  Zero unless the snow-surface
         * diagnostic is active AND the free solve wanted a surface above 0 C, so a
         * run with the diagnostic off carries an identical zero in every hour.
         * The surface budget with this term reads rn - G - H - LE - meltEnergy = 0,
         * which is why residual is exactly zero whenever meltEnergy is non-zero:
         * the surplus is accounted, not discarded.
         */
        public final double meltEnergy;
        /**
         * The ground heat flux this solve actually used, W m-2, positive downward.
         * Reported so that the value inside the balance, the value written to the
         * output and the value subtracted in the system residual are one quantity
         * by construction rather than by coincidence.  With a prescribed G it is
         * exactly the value the caller supplied, so no existing number changes.
         */
        public final double groundFlux;
        /**
         * Heat stored in the surface layer this step, W m-2, positive when the layer
         * is warming and therefore absorbing energy.  Zero unless a finite positive
         * areal heat capacity AND a finite previous surface temperature were both
         * supplied, so a run without the prognostic layer carries an identical zero
         * in every hour.  The budget with this term reads
         * rn - G - H - LE - storageFlux - meltEnergy = 0.  It is NOT part of the
         * ground heat flux and must never be added to it.
         */
        public final double storageFlux;
        /**
         * Temperature of the node BELOW the solved surface, in K.  With the snow branch
         * active the solved surface is the snow surface and this is the snow base, which
         * is also the soil surface; without it the two coincide and this equals
         * temperatureK.  It is the quantity that carries over as the next step's
         * previous surface temperature.
         */
        public final double baseTemperatureK;
        /**
         * Heat flux through the snowpack, W m-2, positive downward:
         * (temperatureK - baseTemperatureK) / snowResistance.  It is an INTERNAL flux -
         * by construction it equals groundFlux + storageFlux, so the system energy
         * identity is unchanged by the snow branch.  Zero when the branch is inactive.
         */
        public final double packFlux;
        /**
         * The latent heat, J kg-1, actually used to build latentHeat.  The caller MUST
         * divide by this value, not by a constant of its own, or the reported mass and
         * the reported energy will disagree by the ratio of the two latent heats -
         * 15.7 per cent between sublimation and vaporisation, and invisible to any
         * energy-closure check.
         */
        public final double latentHeatUsed;
        /**
         * Heat stored in the snowpack this step, W m-2, positive when the pack is
         * warming.  Exactly 0.0 unless the layered pack of Experiment 3B is active, so
         * every earlier arm carries an identical zero.  With the pack active the
         * identity is packFlux - snowBottomFlux = snowStorageFlux, and the surface
         * budget reads rn - packFlux - h - le - melt = residual, so this term is a
         * SINK of the system budget exactly as the surface-layer storage is.
         */
        public final double snowStorageFlux;
        /**
         * Flux out of the base of the snowpack into the soil surface, W m-2.  Equals
         * groundFlux + storageFlux by construction.  NaN when no layered pack is active.
         */
        public final double snowBottomFlux;
        /** End-of-step layer temperatures of the pack, K, top first; null when inactive. */
        public final double[] snowProfile;
        /** Sub-steps the pack solve used inside this model step; 0 when inactive. */
        public final int snowSubSteps;
        public final int iterations;
        Result(double ts, double rn, double h, double le, double residual, int iterations) {
            this(ts,rn,h,le,residual,0.0,Double.NaN,iterations);
        }
        Result(double ts, double rn, double h, double le, double residual, double meltEnergy, int iterations) {
            this(ts,rn,h,le,residual,meltEnergy,Double.NaN,iterations);
        }
        Result(double ts, double rn, double h, double le, double residual, double meltEnergy,
                double groundFlux, int iterations) {
            this(ts,rn,h,le,residual,meltEnergy,groundFlux,0.0,iterations);
        }
        Result(double ts, double rn, double h, double le, double residual, double meltEnergy,
                double groundFlux, double storageFlux, int iterations) {
            this(ts,rn,h,le,residual,meltEnergy,groundFlux,storageFlux,ts,0.0,
                    SurfacePhase.LIQUID.latentHeat,iterations);
        }
        Result(double ts, double rn, double h, double le, double residual, double meltEnergy,
                double groundFlux, double storageFlux, double baseTemperatureK, double packFlux,
                double latentHeatUsed, int iterations) {
            this(ts,rn,h,le,residual,meltEnergy,groundFlux,storageFlux,baseTemperatureK,packFlux,
                    latentHeatUsed,0.0,Double.NaN,null,0,iterations);
        }
        Result(double ts, double rn, double h, double le, double residual, double meltEnergy,
                double groundFlux, double storageFlux, double baseTemperatureK, double packFlux,
                double latentHeatUsed, double snowStorageFlux, double snowBottomFlux,
                double[] snowProfile, int snowSubSteps, int iterations) {
            this.temperatureK=ts; this.netRadiation=rn; this.sensibleHeat=h;
            this.latentHeat=le; this.residual=residual; this.meltEnergy=meltEnergy;
            this.groundFlux=groundFlux; this.storageFlux=storageFlux;
            this.baseTemperatureK=baseTemperatureK; this.packFlux=packFlux;
            this.latentHeatUsed=latentHeatUsed; this.snowStorageFlux=snowStorageFlux;
            this.snowBottomFlux=snowBottomFlux; this.snowProfile=snowProfile;
            this.snowSubSteps=snowSubSteps; this.iterations=iterations;
        }
    }

    private static final double SIGMA = 5.670374419e-8;

    /*
     * Diagnostic counters.  Counting only: nothing here feeds back into any flux,
     * so every written value is unchanged.  Three things are worth knowing about a
     * bisection whose bracket is widened rather than reported.
     *
     *   solves      - how many surface solves were attempted
     *   expansions  - how often the initial Ta +/- 60 K bracket did NOT contain a
     *                 root and the loop widened it (up to Ta +/- 220 K)
     *   unconverged - how often the 80 bisections ended with |balance| still above
     *                 the 0.01 W m-2 tolerance, i.e. the returned temperature is
     *                 not a solution of the balance to that tolerance
     *
     * worstUnconvergedResidual keeps the largest such |balance|, so an unconverged
     * solve can be told from a merely slow one.
     */
    private static long solveCount=0L, expansionCount=0L, unconvergedCount=0L;
    private static double worstUnconverged=0.0, widestBracketK=0.0;
    /*
     * Snow-surface cap counters.  capCount is how often the free solve wanted a
     * surface above the melting point while the cap was active; highestCappedK is
     * the warmest such free solution, which says how far the snow-unaware balance
     * was from the melting point; worstCapSurplus is the largest |meltEnergy|.
     * All three stay at zero when the diagnostic is off.
     */
    private static long capCount=0L;
    private static double worstCapSurplus=0.0, highestCappedK=0.0;
    static final double MELTING_POINT_K=273.15;
    public static long soilSolveCount(){return solveCount;}
    public static long soilBracketExpansionCount(){return expansionCount;}
    public static long soilUnconvergedCount(){return unconvergedCount;}
    public static double soilWorstUnconvergedResidual(){return worstUnconverged;}
    public static double soilWidestBracketK(){return widestBracketK;}
    public static long soilSnowCapCount(){return capCount;}
    public static double soilWorstCapSurplus(){return worstCapSurplus;}
    public static double soilHighestCappedTemperatureK(){return highestCappedK;}
    public static void resetSoilDiagnostics(){
        solveCount=0L; expansionCount=0L; unconvergedCount=0L;
        worstUnconverged=0.0; widestBracketK=0.0;
        capCount=0L; worstCapSurplus=0.0; highestCappedK=0.0;
    }

    /**
     * Solves Rn - G - H - LE = 0 using bisection.  G is positive downward;
     * H and LE are positive upward. Negative LE is condensation.
     */
    public Result solve(double shortwaveSoil, double longwaveDownSoil, double airTemperatureK,
            double vapourPressurePa, double pressurePa, double windSoil, double aerodynamicResistance,
            double surfaceResistance, double soilHeatFlux, double soilEmissivity) {
        return solve(shortwaveSoil, longwaveDownSoil, airTemperatureK, vapourPressurePa, pressurePa,
                windSoil, aerodynamicResistance, surfaceResistance, soilHeatFlux, soilEmissivity, false);
    }

    /** @param freeConvection add the buoyancy term; false reproduces the historical result. */
    public Result solve(double shortwaveSoil, double longwaveDownSoil, double airTemperatureK,
            double vapourPressurePa, double pressurePa, double windSoil, double aerodynamicResistance,
            double surfaceResistance, double soilHeatFlux, double soilEmissivity, boolean freeConvection) {
        return solve(shortwaveSoil, longwaveDownSoil, airTemperatureK, vapourPressurePa, pressurePa,
                windSoil, aerodynamicResistance, surfaceResistance, soilHeatFlux, soilEmissivity,
                freeConvection, false);
    }

    /**
     * @param snowCap when true AND the free solve returns a surface above the melting
     *        point, the surface is held at 0 C and the surplus is returned as
     *        Result.meltEnergy instead of raising the temperature.  This is a
     *        DIAGNOSTIC: it does not decrement any snow store, and it is the caller's
     *        responsibility to carry meltEnergy into the system budget.  Capping the
     *        temperature alone would delete that energy - the same defect class as the
     *        post-solve frost and snow gates - so the surplus is made explicit here,
     *        computed from the SAME rn, H and LE helpers the bisection uses, which is
     *        why the returned residual is exactly zero rather than merely small.
     *        false reproduces the historical result in every hour.
     */
    public Result solve(double shortwaveSoil, double longwaveDownSoil, double airTemperatureK,
            double vapourPressurePa, double pressurePa, double windSoil, double aerodynamicResistance,
            double surfaceResistance, double soilHeatFlux, double soilEmissivity, boolean freeConvection,
            boolean snowCap) {
        return solve(shortwaveSoil, longwaveDownSoil, airTemperatureK, vapourPressurePa, pressurePa,
                windSoil, aerodynamicResistance, surfaceResistance, soilHeatFlux, soilEmissivity,
                freeConvection, snowCap, Double.NaN, Double.NaN);
    }
    /**
     * As above, with an optional conduction term.  groundConductance = K/L in
     * W m-2 K-1 and groundReferenceK the soil temperature at the reference depth.
     * Both NaN reproduces the prescribed-flux solve exactly.
     */
    public Result solve(double shortwaveSoil, double longwaveDownSoil, double airTemperatureK,
            double vapourPressurePa, double pressurePa, double windSoil, double aerodynamicResistance,
            double surfaceResistance, double soilHeatFlux, double soilEmissivity, boolean freeConvection,
            boolean snowCap, double groundConductance, double groundReferenceK) {
        return solve(shortwaveSoil, longwaveDownSoil, airTemperatureK, vapourPressurePa, pressurePa,
                windSoil, aerodynamicResistance, surfaceResistance, soilHeatFlux, soilEmissivity,
                freeConvection, snowCap, groundConductance, groundReferenceK,
                Double.NaN, Double.NaN, Double.NaN);
    }

    /**
     * As above, with an optional prognostic surface heat capacity.
     *
     * <p>Backward Euler, fully implicit: the storage term is evaluated at the trial
     * temperature inside the bisection, exactly as the conduction term is, so the
     * balance the solver closes and the fluxes it reports are one calculation.  The
     * term enters as an additional sink,
     * {@code arealHeatCapacity * (Ts - previousSurfaceK) / timeStepSeconds}, which is
     * monotonically increasing in Ts and therefore STRENGTHENS the monotonicity the
     * bisection relies on rather than merely preserving it.
     *
     * <p>Any of the three arguments non-finite, or a non-positive capacity, reproduces
     * the non-capacitive solve bit for bit: the storage term is then exactly 0.0 and
     * the same expression is evaluated.
     *
     * @param arealHeatCapacity C_A = C_v d, J m-2 K-1
     * @param previousSurfaceK  the surface temperature at the end of the previous step, K
     * @param timeStepSeconds   the model step, s
     */
    public Result solve(double shortwaveSoil, double longwaveDownSoil, double airTemperatureK,
            double vapourPressurePa, double pressurePa, double windSoil, double aerodynamicResistance,
            double surfaceResistance, double soilHeatFlux, double soilEmissivity, boolean freeConvection,
            boolean snowCap, double groundConductance, double groundReferenceK,
            double arealHeatCapacity, double previousSurfaceK, double timeStepSeconds) {
        return solve(shortwaveSoil, longwaveDownSoil, airTemperatureK, vapourPressurePa, pressurePa,
                windSoil, aerodynamicResistance, surfaceResistance, soilHeatFlux, soilEmissivity,
                freeConvection, snowCap, groundConductance, groundReferenceK,
                arealHeatCapacity, previousSurfaceK, timeStepSeconds,
                Double.NaN, SurfacePhase.LIQUID, false);
    }

    /**
     * As above, with an optional snowpack thermal resistance between the solved
     * surface and the node below it, and an explicit surface phase.
     *
     * <p>With {@code snowResistance} finite and positive the solved scalar is the SNOW
     * SURFACE temperature and the node below is the snow base, which is also the soil
     * surface.  The base equation - backward Euler on the base heat capacity, with the
     * pack flux as its source and the conduction to the reference depth as its sink -
     * is LINEAR in the base temperature and is therefore eliminated exactly:
     *
     * <pre>
     *   C_A (Tb - Tb_prev)/dt = (Ts - Tb)/R - C_s (Tb - Tg)
     *   =&gt;  Tb = (C_A Tb_prev/dt + C_s Tg + Ts/R) / (C_A/dt + C_s + 1/R)
     * </pre>
     *
     * so the surface balance stays a SCALAR equation in Ts and the existing bisection
     * is untouched.  No operator splitting, no outer iteration.
     *
     * <p>Two limits of the PACK ELEMENT are exact rather than approximate, and both are
     * tested.  {@code snowResistance} → 0 makes the eliminated pack flux tend to
     * {@code C_A (Ts - Tb_prev)/dt + C_s (Ts - Tg)}, which is the existing sink, so the
     * SOLVE reduces to the non-snow one whenever the boundary physics is also in soil
     * mode - LIQUID phase, the soil surface resistance and emissivity, no melting-point
     * cap.  It is a thermal limit on the pack, NOT a reproduction of the snow-free solve
     * in general: with the snow boundary conditions active the same vanishing resistance
     * gives a different surface temperature, and the test suite measures that difference
     * rather than assuming it away.
     *
     * <p>{@code snowResistance} → ∞ drives the pack flux and the ground flux to zero and
     * decouples the ground.  The base then sits exactly at {@code groundReferenceK} only
     * when there is NO base heat capacity; with a capacity it relaxes towards it over one
     * step, tending to
     * {@code (C_A Tb_prev/dt + C_s Tg) / (C_A/dt + C_s)}, which is a weighted mean of its
     * previous value and the reference temperature.
     *
     * <p>The snow branch REQUIRES the conductive ground heat flux: a pack resistance in
     * series with a prescribed flux has no meaning, so a non-finite conductance with a
     * positive resistance throws rather than silently mixing the two formulations.
     *
     * @param snowResistance d_snow / k_snow, m2 K W-1; NaN or non-positive = no pack
     * @param phase          the evaporating surface's phase, which fixes both the
     *                       saturation vapour pressure and the latent heat
     * @param liquidAtMelt   sensitivity switch: when the surface is held at the melting
     *                       point AND there is a melt surplus, re-evaluate the vapour
     *                       exchange as liquid water.  Changes those hours only.
     */
    public Result solve(double shortwaveSoil, double longwaveDownSoil, double airTemperatureK,
            double vapourPressurePa, double pressurePa, double windSoil, double aerodynamicResistance,
            double surfaceResistance, double soilHeatFlux, double soilEmissivity, boolean freeConvection,
            boolean snowCap, double groundConductance, double groundReferenceK,
            double arealHeatCapacity, double previousSurfaceK, double timeStepSeconds,
            double snowResistance, SurfacePhase phase, boolean liquidAtMelt) {
        return solve(shortwaveSoil, longwaveDownSoil, airTemperatureK, vapourPressurePa, pressurePa,
                windSoil, aerodynamicResistance, surfaceResistance, soilHeatFlux, soilEmissivity,
                freeConvection, snowCap, groundConductance, groundReferenceK, arealHeatCapacity,
                previousSurfaceK, timeStepSeconds, snowResistance, phase, liquidAtMelt, null, 0.0, 0.0);
    }

    /**
     * Experiment 3B overload: the pack is resolved as a layered transient medium instead
     * of a single resistance.  With {@code pack == null} this is the Experiment 3A path
     * unchanged, bit for bit, which is why every earlier arm keeps its numbers.
     *
     * <p>The layered system is linear in the trial surface temperature, so it is solved
     * once per model step in affine form and the bisection then evaluates the flux into
     * the pack in constant time.  The flux handed to the surface balance is the
     * step-averaged top flux, which is the only choice that satisfies
     * {@code topFlux - bottomFlux = dH/dt} exactly and is in any case the right quantity
     * for an hourly budget.
     *
     * @param pack             layer grid and profile at the START of the step
     * @param snowSpecificHeat        specific heat of ice, J kg-1 K-1.  NOT a volumetric
     *                                heat capacity: the pack solver works in MASS
     *                                coordinate, so no snow density enters it.
     * @param snowConductivityDensity the PRODUCT k rho, W kg m-4 K-1, equal to
     *                                SWE / R_snow.  NOT a thermal conductivity.  Passing a
     *                                conductivity here is wrong by a factor of the density,
     *                                about 250, and the compiler cannot catch it because
     *                                both are doubles.
     */
    public Result solve(double shortwaveSoil, double longwaveDownSoil, double airTemperatureK,
            double vapourPressurePa, double pressurePa, double windSoil, double aerodynamicResistance,
            double surfaceResistance, double soilHeatFlux, double soilEmissivity, boolean freeConvection,
            boolean snowCap, double groundConductance, double groundReferenceK,
            double arealHeatCapacity, double previousSurfaceK, double timeStepSeconds,
            double snowResistance, SurfacePhase phase, boolean liquidAtMelt,
            SnowPackThermalState pack, double snowSpecificHeat,
            double snowConductivityDensity) {
        return solve(shortwaveSoil, longwaveDownSoil, airTemperatureK, vapourPressurePa,
                pressurePa, windSoil, aerodynamicResistance, surfaceResistance, soilHeatFlux,
                soilEmissivity, freeConvection, snowCap, groundConductance, groundReferenceK,
                arealHeatCapacity, previousSurfaceK, timeStepSeconds, snowResistance, phase,
                liquidAtMelt, pack, snowSpecificHeat, snowConductivityDensity, null);
    }

    /**
     * As above, with the thin evaporative layer's supply limitation acting as a series
     * resistance INSIDE the balance.  supply = null reproduces every earlier path exactly
     * and by construction, since the only use of it is inside {@link #supplyExtra}, which
     * returns zero for a null argument.
     */
    public Result solve(double shortwaveSoil, double longwaveDownSoil, double airTemperatureK,
            double vapourPressurePa, double pressurePa, double windSoil, double aerodynamicResistance,
            double surfaceResistance, double soilHeatFlux, double soilEmissivity, boolean freeConvection,
            boolean snowCap, double groundConductance, double groundReferenceK,
            double arealHeatCapacity, double previousSurfaceK, double timeStepSeconds,
            double snowResistance, SurfacePhase phase, boolean liquidAtMelt,
            SnowPackThermalState pack, double snowSpecificHeat,
            double snowConductivityDensity, Supply supply) {
        return solve(shortwaveSoil, longwaveDownSoil, airTemperatureK, vapourPressurePa,
                pressurePa, windSoil, aerodynamicResistance, surfaceResistance, soilHeatFlux,
                soilEmissivity, freeConvection, snowCap, groundConductance, groundReferenceK,
                arealHeatCapacity, previousSurfaceK, timeStepSeconds, snowResistance, phase,
                liquidAtMelt, pack, snowSpecificHeat, snowConductivityDensity, supply, null);
    }

    /**
     * Commit 8 overload: as above with the stability correction of the aerodynamic
     * resistance.  {@code stability == null} reproduces every earlier path exactly, since
     * {@link #raAt} then returns the neutral resistance unchanged.
     */
    public Result solve(double shortwaveSoil, double longwaveDownSoil, double airTemperatureK,
            double vapourPressurePa, double pressurePa, double windSoil, double aerodynamicResistance,
            double surfaceResistance, double soilHeatFlux, double soilEmissivity, boolean freeConvection,
            boolean snowCap, double groundConductance, double groundReferenceK,
            double arealHeatCapacity, double previousSurfaceK, double timeStepSeconds,
            double snowResistance, SurfacePhase phase, boolean liquidAtMelt,
            SnowPackThermalState pack, double snowSpecificHeat,
            double snowConductivityDensity, Supply supply, Stability stability) {
        final SnowPackThermalState.Affine aff = (pack == null) ? null
                : pack.solveAffine(snowSpecificHeat, snowConductivityDensity, timeStepSeconds,
                        groundConductance,
                        groundReferenceK, soilHeatFlux, arealHeatCapacity, previousSurfaceK);
        if (!(airTemperatureK > 150.0) || !(pressurePa > 0.0) || !Double.isFinite(vapourPressurePa))
            throw new IllegalArgumentException("invalid soil-energy meteorology");
        final double ra=Math.max(1.0,aerodynamicResistance);
        final double rs=Math.max(0.0,surfaceResistance);
        final double rho=pressurePa/(287.05*airTemperatureK);
        final SurfacePhase ph = (phase == null) ? SurfacePhase.LIQUID : phase;
        final boolean resistancePack = Double.isFinite(snowResistance) && snowResistance > 0.0;
        if ((resistancePack || aff != null) && !(Double.isFinite(groundConductance) && groundConductance > 0.0
                && Double.isFinite(groundReferenceK))) {
            throw new IllegalArgumentException(
                    "snow thermal resistance supplied without a conductive ground heat flux: "
                    + "a pack resistance in series with a prescribed flux is not a formulation. "
                    + "Enable --conductive-ground-heat-flux for snow-covered cells.");
        }
        final double cp=1004.0, lv=ph.latentHeat, eps=Math.min(1.0,Math.max(0.8,soilEmissivity));
        double lo=Math.max(150.0,airTemperatureK-60.0), hi=airTemperatureK+60.0, mid=airTemperatureK;
        double fLo=balance(ph,freeConvection,lo,shortwaveSoil,longwaveDownSoil,airTemperatureK,vapourPressurePa,pressurePa,rho,cp,lv,ra,rs,sink(lo,soilHeatFlux,groundConductance,groundReferenceK,arealHeatCapacity,previousSurfaceK,timeStepSeconds,snowResistance,aff),eps,supply,stability,freeConvectionOneSided);
        double fHi=balance(ph,freeConvection,hi,shortwaveSoil,longwaveDownSoil,airTemperatureK,vapourPressurePa,pressurePa,rho,cp,lv,ra,rs,sink(hi,soilHeatFlux,groundConductance,groundReferenceK,arealHeatCapacity,previousSurfaceK,timeStepSeconds,snowResistance,aff),eps,supply,stability,freeConvectionOneSided);
        solveCount++;
        final double lo0=lo, hi0=hi;
        for (int expand=0; fLo*fHi>0.0 && expand<4; expand++) {
            lo=Math.max(120.0, lo-40.0); hi+=40.0;
            fLo=balance(ph,freeConvection,lo,shortwaveSoil,longwaveDownSoil,airTemperatureK,vapourPressurePa,pressurePa,rho,cp,lv,ra,rs,sink(lo,soilHeatFlux,groundConductance,groundReferenceK,arealHeatCapacity,previousSurfaceK,timeStepSeconds,snowResistance,aff),eps,supply,stability,freeConvectionOneSided);
            fHi=balance(ph,freeConvection,hi,shortwaveSoil,longwaveDownSoil,airTemperatureK,vapourPressurePa,pressurePa,rho,cp,lv,ra,rs,sink(hi,soilHeatFlux,groundConductance,groundReferenceK,arealHeatCapacity,previousSurfaceK,timeStepSeconds,snowResistance,aff),eps,supply,stability,freeConvectionOneSided);
        }
        if (lo<lo0 || hi>hi0) {
            expansionCount++;
            widestBracketK=Math.max(widestBracketK, 0.5*(hi-lo));
        }
        if (fLo*fHi>0.0) throw new IllegalStateException("soil-energy bracket does not contain a root");
        int n=0; double fLast=Double.NaN;
        for (; n<80; n++) { mid=0.5*(lo+hi); double f=balance(ph,freeConvection,mid,shortwaveSoil,longwaveDownSoil,airTemperatureK,vapourPressurePa,pressurePa,rho,cp,lv,ra,rs,sink(mid,soilHeatFlux,groundConductance,groundReferenceK,arealHeatCapacity,previousSurfaceK,timeStepSeconds,snowResistance,aff),eps,supply,stability,freeConvectionOneSided);
            fLast=f;
            if (Math.abs(f)<0.01) break; if (fLo*f<=0.0) {hi=mid;fHi=f;} else {lo=mid;fLo=f;} }
        if (Double.isFinite(fLast) && Math.abs(fLast)>=0.01) {
            unconvergedCount++;
            worstUnconverged=Math.max(worstUnconverged, Math.abs(fLast));
        }
        if (snowCap && mid > MELTING_POINT_K) {
            // Hold the surface at the melting point and re-evaluate the SAME balance
            // there.  Whatever the budget then fails to close by is the surplus that a
            // real snowpack would spend on melting, so it is returned as an explicit
            // term rather than being absorbed by a warmer surface or dropped.
            final double tm=MELTING_POINT_K;
            final double lwUpM=eps*SIGMA*Math.pow(tm,4);
            final double rnM=shortwaveSoil+longwaveDownSoil-lwUpM;
            final double raM=raAt(stability,tm,airTemperatureK,ra);
            final double hM=coefficient(freeConvection,tm,airTemperatureK,rho,cp,raM,stability,freeConvectionOneSided)*(tm-airTemperatureK);
            // Sensitivity: a melting surface may be wet, in which case the vapour
            // exchange is with liquid water.  The phase is switched HERE only, so
            // sub-freezing hours are untouched and the effect of the wet-snow
            // assumption is exactly the hours in which it is made.  At the melting
            // point the two saturation branches are equal, so the whole difference
            // comes through the latent heat and the mass conversion.
            final SurfacePhase phM = liquidAtMelt ? SurfacePhase.LIQUID : ph;
            final double lvM = phM.latentHeat;
            final double leM=latentFlux(phM,tm,pressurePa,vapourPressurePa,rho,lvM,raM,rs,supply);
            final double tbM=(aff!=null)?aff.baseTemperature(tm)
                    :baseTemperature(tm,groundConductance,groundReferenceK,
                    arealHeatCapacity,previousSurfaceK,timeStepSeconds,snowResistance);
            final double gM=(aff!=null)?aff.groundFlux(tm)
                    :groundFlux(tbM,soilHeatFlux,groundConductance,groundReferenceK);
            final double sM=storageFlux(tbM,arealHeatCapacity,previousSurfaceK,timeStepSeconds);
            final double pkM=(aff!=null)?aff.topFlux(tm):(resistancePack?(tm-tbM)/snowResistance:0.0);
            final double botM=(aff!=null)?aff.bottomFlux(tm):Double.NaN;
            final double stoM=(aff!=null)?(pkM-botM):0.0;
            final double sinkM=(aff!=null)?pkM:(gM+sM);
            final double qm=rnM-sinkM-hM-leM;
            capCount++;
            worstCapSurplus=Math.max(worstCapSurplus,Math.abs(qm));
            highestCappedK=Math.max(highestCappedK,mid);
            final Result capped = new Result(tm,rnM,hM,leM,rnM-sinkM-hM-leM-qm,qm,gM,sM,tbM,pkM,lvM,
                    stoM,botM,profile(aff,tm),(aff!=null)?aff.subSteps:0,n+1);
            annotateSupply(capped,supply,phM,tm,pressurePa,vapourPressurePa,rho,raM,rs);
            annotateStability(capped,stability,tm,airTemperatureK,raM);
            return capped;
        }
        double lwUp=eps*SIGMA*Math.pow(mid,4), rn=shortwaveSoil+longwaveDownSoil-lwUp;
        final double raS=raAt(stability,mid,airTemperatureK,ra);
        double h=coefficient(freeConvection,mid,airTemperatureK,rho,cp,raS,stability,freeConvectionOneSided)*(mid-airTemperatureK);
        double le=latentFlux(ph,mid,pressurePa,vapourPressurePa,rho,lv,raS,rs,supply);
        final double tb=(aff!=null)?aff.baseTemperature(mid)
                :baseTemperature(mid,groundConductance,groundReferenceK,
                arealHeatCapacity,previousSurfaceK,timeStepSeconds,snowResistance);
        final double gSolved=(aff!=null)?aff.groundFlux(mid)
                :groundFlux(tb,soilHeatFlux,groundConductance,groundReferenceK);
        final double sSolved=storageFlux(tb,arealHeatCapacity,previousSurfaceK,timeStepSeconds);
        final double pk=(aff!=null)?aff.topFlux(mid):(resistancePack?(mid-tb)/snowResistance:0.0);
        final double bot=(aff!=null)?aff.bottomFlux(mid):Double.NaN;
        final double sto=(aff!=null)?(pk-bot):0.0;
        final double sinkSolved=(aff!=null)?pk:(gSolved+sSolved);
        final Result solved = new Result(mid,rn,h,le,rn-sinkSolved-h-le,0.0,gSolved,sSolved,tb,pk,lv,
                sto,bot,profile(aff,mid),(aff!=null)?aff.subSteps:0,n+1);
        annotateSupply(solved,supply,ph,mid,pressurePa,vapourPressurePa,rho,raS,rs);
        annotateStability(solved,stability,mid,airTemperatureK,raS);
        return solved;
    }

    /**
     * Sensible-heat coefficient, the single point where forced and free convection
     * are combined.  Both the balance the bisection solves and the flux reported in
     * the Result go through here, so the two cannot disagree.
     */
    private static double coefficient(boolean freeConvection,double ts,double ta,double rho,double cp,double ra) {
        return coefficient(freeConvection,ts,ta,rho,cp,ra,null);
    }
    /**
     * With the stability correction active the free-convection floor is applied on the
     * UNSTABLE side only.  Nu = 0.15 Ra^(1/3) describes a horizontal surface heated from
     * below; over a surface colder than the air buoyancy suppresses turbulence, and that
     * suppression is exactly what the Louis stable branch represents.  Keeping the floor
     * there would let the free term override the corrected resistance whenever
     * |Ts - Ta| is a few kelvin, which is the case the correction exists for.  With the
     * correction off the historical symmetric floor is kept, bit for bit.
     */
    private static double coefficient(boolean freeConvection,double ts,double ta,double rho,double cp,double ra,Stability stab) {
        return coefficient(freeConvection,ts,ta,rho,cp,ra,stab,false);
    }
    /**
     * @param oneSided the free-convection floor acts only when the surface is warmer than the
     *        air (arm 8a: this switch alone, no Louis correction).  A Stability object implies
     *        it, since the Louis stable branch and a symmetric floor cannot coexist.
     */
    private static double coefficient(boolean freeConvection,double ts,double ta,double rho,double cp,double ra,Stability stab,boolean oneSided) {
        final double forced=rho*cp/ra;
        if (!freeConvection) return forced;
        if ((stab!=null || oneSided) && ts<ta) return forced;
        final double dT=Math.abs(ts-ta);
        if (!(dT>0.0) || !(ta>0.0)) return forced;
        final double k=6.84e-5*ta+5.62e-3;          // same fits as SensibleHeatMethods
        final double nu=9.0e-8*ta-1.13e-5;
        if (!(nu>0.0)) return forced;
        // Nu = 0.15 Ra^(1/3) for a horizontal surface; the characteristic length
        // cancels between Ra ~ L^3 and h = k Nu / L, so none appears here.
        final double rayleighOverL3=9.81*dT/(ta*nu*nu)*0.71;
        if (!(rayleighOverL3>0.0)) return forced;
        final double free=0.15*k*Math.cbrt(rayleighOverL3);
        return Math.max(forced,free);
    }
    /**
     * Ground heat flux at a trial surface temperature, positive downward.  With a
     * finite positive conductance and a finite reference temperature this is the
     * conduction term K/L * (Ts - Tg); otherwise the caller's prescribed value is
     * returned unchanged, so the legacy path is bit-identical.
     */
    private static double groundFlux(double ts,double prescribed,double conductance,double referenceK) {
        return (Double.isFinite(conductance) && conductance>0.0 && Double.isFinite(referenceK))
                ? conductance*(ts-referenceK) : prescribed;
    }

    /**
     * Heat stored in the surface layer at a trial temperature, W m-2, positive when
     * the layer warms.  Exactly 0.0 unless a finite positive capacity and a finite
     * previous temperature and a positive step were all supplied.
     */
    private static double storageFlux(double ts,double arealHeatCapacity,double previousSurfaceK,
            double timeStepSeconds) {
        return (Double.isFinite(arealHeatCapacity) && arealHeatCapacity>0.0
                && Double.isFinite(previousSurfaceK) && timeStepSeconds>0.0)
                ? arealHeatCapacity*(ts-previousSurfaceK)/timeStepSeconds : 0.0;
    }

    /**
     * The total sink the balance subtracts at a trial temperature: conduction into the
     * soil below plus storage in the surface layer.  They are summed only here, inside
     * the root find; they are reported separately, and soil_surface_heat_storage_flux
     * is never part of the ground heat flux.
     */
    private static double sink(double ts,double prescribed,double conductance,double referenceK,
            double arealHeatCapacity,double previousSurfaceK,double timeStepSeconds,
            double snowResistance,SnowPackThermalState.Affine aff) {
        // With a layered pack the surface's sink is the step-averaged flux INTO the pack,
        // which already contains the ground flux, the soil-layer storage and the pack's
        // own storage.  Adding them separately would double-count.
        if (aff != null) return aff.topFlux(ts);
        final double tb=baseTemperature(ts,conductance,referenceK,arealHeatCapacity,
                previousSurfaceK,timeStepSeconds,snowResistance);
        return groundFlux(tb,prescribed,conductance,referenceK)
                + storageFlux(tb,arealHeatCapacity,previousSurfaceK,timeStepSeconds);
    }

    /**
     * Temperature of the node below the solved surface.  Without a pack it IS the
     * solved surface, and the expression returns {@code ts} unchanged so every
     * historical call reproduces bit for bit.  With a pack it is the exact solution
     * of the linear base equation documented on the solve overload.
     */
    private static double baseTemperature(double ts,double conductance,double referenceK,
            double arealHeatCapacity,double previousSurfaceK,double timeStepSeconds,
            double snowResistance) {
        if (!(Double.isFinite(snowResistance) && snowResistance > 0.0)) return ts;
        final boolean haveCapacity = Double.isFinite(arealHeatCapacity) && arealHeatCapacity > 0.0
                && Double.isFinite(previousSurfaceK) && timeStepSeconds > 0.0;
        final double cOverDt = haveCapacity ? arealHeatCapacity / timeStepSeconds : 0.0;
        final double cs = conductance;
        final double denom = cOverDt + cs + 1.0 / snowResistance;
        final double numer = (haveCapacity ? cOverDt * previousSurfaceK : 0.0)
                + cs * referenceK + ts / snowResistance;
        return numer / denom;
    }

    private static double balance(SurfacePhase ph,boolean freeConvection,double ts,double sw,double lwd,double ta,double ea,double p,double rho,double cp,double lv,double ra,double rs,double g,double eps,Supply supply,Stability stab,boolean oneSided) {
        final double raT=raAt(stab,ts,ta,ra);
        double rn=sw+lwd-eps*SIGMA*Math.pow(ts,4);
        double h=coefficient(freeConvection,ts,ta,rho,cp,raT,stab,oneSided)*(ts-ta);
        double le=latentFlux(ph,ts,p,ea,rho,lv,raT,rs,supply);
        return rn-g-h-le;
    }
    /** End-of-step layer temperatures at the solved surface temperature; null when inactive. */
    private static double[] profile(SnowPackThermalState.Affine aff, double ts) {
        if (aff == null) return null;
        final double[] p = new double[aff.tConst.length];
        for (int i = 0; i < p.length; i++) p[i] = aff.temperature(i, ts);
        return p;
    }

    /**
     * Extra series resistance from the supply limitation at a trial surface temperature.
     * The ONLY place the two limits are combined, so the max-not-sum rule cannot be got
     * wrong in one of several copies of the formula.
     *
     * <p>rBeta is a pure function of beta and R0, both constant within the step, so it is
     * recomputed here for clarity rather than because it changes; rMass contains
     * q*(Ts) - q(air) and genuinely must be recomputed at every trial.
     */
    /**
     * Records, at the CONVERGED surface temperature, what the supply limitation actually
     * did and which limit governed - so no result is read without knowing whether the
     * dryness curve or the mass constraint produced it.
     */
    private static void annotateSupply(Result r, Supply supply, SurfacePhase ph, double ts,
            double p, double ea, double rho, double ra, double rs) {
        if (supply == null) return;
        final double dq = specificHumidity(ph.saturationVapourPressure(ts), p)
                - specificHumidity(ea, p);
        final double r0 = ra + rs;
        final double rBeta = SurfaceSupplyLimitation.resistanceFromBeta(r0, supply.beta);
        final double rMass = SurfaceSupplyLimitation.resistanceFromMass(r0, rho, dq,
                supply.massSupplyRate);
        r.supplyBeta = supply.beta;
        r.supplyResistance = SurfaceSupplyLimitation.combinedResistance(rBeta, rMass, dq <= 0.0);
        r.supplyMassLimited = (dq > 0.0) && (rMass > rBeta);
    }

    /** Records the resistance, Richardson number and Louis factor at the converged temperature. */
    private static void annotateStability(Result r, Stability stab, double ts, double ta, double raUsed) {
        r.aerodynamicResistanceUsed = raUsed;
        if (stab == null) return;
        r.bulkRichardson = stab.richardson(ts, ta);
        r.stabilityFactor = stab.factor(ts, ta);
    }

    private static double supplyExtra(Supply supply, double r0, double rho, double dq) {
        if (supply == null) return 0.0;
        final double rBeta = SurfaceSupplyLimitation.resistanceFromBeta(r0, supply.beta);
        final double rMass = SurfaceSupplyLimitation.resistanceFromMass(r0, rho, dq,
                supply.massSupplyRate);
        return SurfaceSupplyLimitation.combinedResistance(rBeta, rMass, dq <= 0.0);
    }

    /**
     * The latent heat flux at a trial surface temperature, with the supply limitation in
     * series.  Single implementation on purpose: the bisection, the melting-point branch
     * and the reported flux must all see the same resistance or the returned residual is
     * not the residual of the reported fluxes.
     */
    private static double latentFlux(SurfacePhase ph, double ts, double p, double ea,
            double rho, double lv, double ra, double rs, Supply supply) {
        final double dq = specificHumidity(ph.saturationVapourPressure(ts), p)
                - specificHumidity(ea, p);
        final double r0 = ra + rs;
        return rho * lv * dq / (r0 + supplyExtra(supply, r0, rho, dq));
    }

    private static double specificHumidity(double e,double p) { return 0.622 * e / Math.max(1.0, p - 0.378 * e); }
}
