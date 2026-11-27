package it.geoframe.blogspot.geoet.transpiration.methods;

import it.geoframe.blogspot.geoet.data.Parameters;
import it.geoframe.blogspot.geoet.data.ProblemQuantities;
import it.geoframe.blogspot.geoet.transpiration.data.Leaf;
import it.geoframe.blogspot.geoet.transpiration.methods.PressureMethods;

/** Opt-in, self-consistent leaf energy balance. Legacy code remains unchanged. */
public final class NonlinearLeafEnergyBalanceSolver {
    /** All fluxes are canopy-area weighted W m-2; netLongwave is loss (out minus in). */
    public static final class Result { public final double temperature, latent, sensible, netLongwave, residual;
        /** True when the fixed bisection bracket did not contain a root, so {@code temperature}
         *  is a bracket endpoint rather than a solution and {@code residual} is left unclosed.
         *  Diagnostic only: the returned values are unchanged by this flag. */
        public final boolean bracketFailed;
        Result(double t,double le,double h,double lw,double r){this(t,le,h,lw,r,false);}
        Result(double t,double le,double h,double lw,double r,boolean bf){
            temperature=t;latent=le;sensible=h;netLongwave=lw;residual=r;bracketFailed=bf;} }

    /**
     * Bracket-failure diagnostics.  The bisection below runs over a FIXED interval
     * [ta-80, ta+100].  When the root lies outside it the loop converges to an endpoint
     * and the returned residual is left unclosed, silently — measured 2026-09-07 as up to
     * 46.6 W m-2 in 13 hours out of 105,120 cell-hours, always with leaf minus air
     * temperature of +86 to +100 K and a positive residual.  Mechanism: sensible, latent
     * and longwave exchange all scale with leaf area while the shortwave source does not,
     * so at a very small sunlit fraction (0.02-0.04, i.e. ~3250 W m-2 per unit leaf area
     * against ~296 in normal hours) no temperature inside the bracket can dissipate it.
     *
     * These counters do NOT change any returned value.  Widening the bracket would close
     * the budget at a leaf ~100 K above air, which is closure with unphysical physics; the
     * real fix belongs in the shortwave-to-sunlit-area allocation and needs its own
     * controlled experiment.  Until then the condition is at least reported instead of
     * being silent.  Compare SoilEnergyBalanceSolver, which expands its bracket and throws.
     */
    private static final java.util.concurrent.atomic.AtomicLong BRACKET_FAILURES =
            new java.util.concurrent.atomic.AtomicLong();
    private static volatile double worstUnclosedResidual = 0.0;

    public static long bracketFailureCount(){ return BRACKET_FAILURES.get(); }
    public static double worstUnclosedResidual(){ return worstUnclosedResidual; }
    public static void resetBracketFailureDiagnostics(){
        BRACKET_FAILURES.set(0L); worstUnclosedResidual = 0.0; }
    private static synchronized void recordBracketFailure(double residual){
        double a = Math.abs(residual);
        if (a > worstUnclosedResidual) worstUnclosedResidual = a; }
    /** Legacy signature: longwave and turbulent exchange share the same leaf area. */
    public Result solve(double sw,double lwDown,double ta,double area,double stress,double ch,double ce,double eAir,int sides){
        return solve(sw,lwDown,ta,area,area,stress,ch,ce,eAir,sides);
    }
    /**
     * @param area    leaf area driving convective and latent exchange (m2 m-2)
     * @param areaLw  radiating area driving longwave exchange (m2 m-2).  Equal to
     *                {@code area} in the legacy closure; capped at the bulk canopy
     *                emissivity when canopy longwave attenuation is enabled.
     */
    public Result solve(double sw,double lwDown,double ta,double area,double areaLw,double stress,double ch,double ce,double eAir,int sides){
        return solve(sw,lwDown,ta,area,areaLw,stress,Double.NaN,ch,ce,eAir,sides);
    }
    /**
     * @param stressOther product of every Jarvis stress factor EXCEPT the temperature
     *        one, or NaN when the caller does not supply it.  Used only when
     *        {@code stomatalTemperatureAtLeafTemperature} is enabled; NaN then falls
     *        back to the scalar {@code stress}, so the historical path is exact.
     */
    public Result solve(double sw,double lwDown,double ta,double area,double areaLw,double stress,double stressOther,double ch,double ce,double eAir,int sides){
        if (!(area>0.0)) return new Result(ta,0,0,0,0);
        Parameters p=Parameters.getInstance(); Leaf leaf=Leaf.getInstance();
        double lo=ta-80, hi=ta+100;
        // Diagnostic evaluation at the two endpoints, BEFORE the loop. It does not enter the
        // iteration and does not alter lo, hi or any returned value; the bisection below is
        // byte-for-byte the original. A same-signed pair means the root is outside the
        // bracket, so the loop will converge to an endpoint instead of a solution.
        final double fLo=balance(sw,lwDown,ta,lo,area,areaLw,stress,stressOther,ch,ce,eAir,sides,p,leaf);
        final double fHi=balance(sw,lwDown,ta,hi,area,areaLw,stress,stressOther,ch,ce,eAir,sides,p,leaf);
        final boolean unbracketed = !(fLo*fHi <= 0.0);   // NaN counts as a failure
        for(int i=0;i<120;i++){double t=.5*(lo+hi); if (balance(sw,lwDown,ta,t,area,areaLw,stress,stressOther,ch,ce,eAir,sides,p,leaf)>0)lo=t;else hi=t;}
        // The reported sensible flux must use the same coefficient the balance was
        // solved with, otherwise the written residual would not be the solved one.
        double t=.5*(lo+hi); double h=area*sensibleTotal(ta,t,ch,p,leaf)*(t-ta);
        double le=latentTotal(area,ta,t,stressAt(t,stress,stressOther,p),ce,p)*(es(t,p)-eAir);
        double lw=netLongwave(lwDown,ta,t,areaLw,sides,p,leaf);
        double residual=sw-lw-h-le;
        if (unbracketed) { BRACKET_FAILURES.incrementAndGet(); recordBracketFailure(residual); }
        return new Result(t,le,h,lw,residual,unbracketed);
    }
    private static double es(double t,Parameters p){return new PressureMethods().computeSaturationVaporPressure(t,p.waterMolarMass,p.latentHeatEvaporation,p.molarGasConstant);}
    private static double netLongwave(double lwDown,double ta,double t,double a,int sides,Parameters p,Leaf l){
        double incoming=a*l.longWaveEmittance*(lwDown+p.stefanBoltzmannConstant*Math.pow(ta,4));
        double emitted=a*sides*l.longWaveEmittance*p.stefanBoltzmannConstant*Math.pow(t,4);
        return emitted-incoming;
    }
    /**
     * Stomatal stress actually used at a trial leaf temperature.  Returns the
     * scalar the caller supplied unless the leaf-temperature coupling is enabled and
     * the caller passed a finite {@code stressOther} - the product of every Jarvis
     * factor except the temperature one - in which case the temperature factor is
     * recomputed here at {@code t}, with the same arithmetic and the same NaN and
     * clamping conventions as {@link it.geoframe.blogspot.geoet.stressfactor.methods.EnvironmentalStress}.
     * Note that the temperature factor is not monotone in {@code t}: it rises to 1
     * at T0 and falls back to 0 at Th, so the latent term is not monotone either.
     * The bisection can therefore no longer be argued monotone a priori; the written
     * energy-balance residual is the check, and it is verified after every run.
     */
    private static double stressAt(double t,double stress,double stressOther,Parameters p){
        // Snow gate, pre-solve variant: suppress the latent pathway HERE, where the
        // stress actually used is decided, so the stomatal-coupling reconstruction
        // cannot discard it.  Zero, not the cuticular floor - the canopy is buried.
        if (p.snowGateSuppressesLatent) return 0.0;
        return Math.max(floor(p), stressRaw(t,stress,stressOther,p));
    }
    /** Cuticular floor on the total stress; 0 reproduces existing behaviour. */
    /**
     * Commit 9: the stressed latent transfer coefficient.  Historical form (flag off):
     * f * ce, the stress scaling the series total.  New form: the stress scales the
     * stomatal conductance only, ce(f) = K / (r_s / f + 1 / g_b), with K, r_s and g_b
     * published by LatentHeatMethods for this cell-hour.  f = 0 gives exactly 0 in both
     * forms; f = 1 gives ce in both to rounding.  The same function is used inside the
     * bisection and for the reported flux, so the balance closed and the flux reported
     * cannot disagree.
     */
    /** area * stressed coefficient, in the historical left-to-right order a*f*ce when the flag is off (bit identity). */
    private static double stressedLatent(double a, double f, double ce, Parameters p){
        return p.stressOnStomatalConductance ? a*latentCoefficient(f,ce,p) : a*f*ce;
    }
    static double latentCoefficient(double f, double ce, Parameters p){
        if (!p.stressOnStomatalConductance) return f*ce;
        if (!(f>0.0)) return 0.0;
        final ProblemQuantities q=ProblemQuantities.getInstance();
        final double rs=q.leafStomatalResistance, gb=q.leafBoundaryLayerConductance, k=q.latentCoefficientPerConductance;
        if (!(rs>0.0) || !(k>0.0))
            throw new IllegalStateException("stressOnStomatalConductance needs the leaf conductances published by LatentHeatMethods");
        if (!(gb>0.0)) return 0.0;   // calm air: the legacy arithmetic also gives zero conductance
        return k/(rs/f+1.0/gb);
    }
    private static double floor(Parameters p){
        final double f=p.cuticularStressFloor;
        return (Double.isFinite(f) && f>0.0) ? Math.min(f,1.0) : 0.0;
    }
    private static double stressRaw(double t,double stress,double stressOther,Parameters p){
        if (!p.stomatalTemperatureAtLeafTemperature) return stress;
        if (!Double.isFinite(stressOther) || stressOther<0.0) return stress;
        final double tl=p.jarvisTl, t0=p.jarvisT0, th=p.jarvisTh;
        if (!(Double.isFinite(tl)&&Double.isFinite(t0)&&Double.isFinite(th))) return stress;
        if (!(tl<t0 && t0<th)) return stress;
        // Only the RISING limb is evaluated at the leaf temperature.  Measured on the
        // 300-cell sample for 2012: evaluating the full function at the leaf drives a
        // runaway, because the factor returns to zero at Th = 45 C, which the modelled
        // leaf reaches - stomata then shut as the leaf heats, the latent sink vanishes,
        // and the leaf heats further.  Hours above 45 C went from 1,866 to 27,061 and
        // the maximum leaf temperature from 57.9 to 64.5 C.  The descending limb of a
        // Jarvis function is an empirical thermal-damage term, not a stabilising
        // control, so feeding it back into the leaf energy balance is indefensible.
        // Clamping the argument at T0 keeps the cold-limitation fix, which is the
        // inconsistency being repaired, and removes the positive feedback.
        final double tc=Math.min(t-273.15,t0);
        final double c=(th-t0)/(t0-tl);
        final double b=1.0/((t0-tl)*Math.pow(th-t0,c));
        double f=b*(tc-tl)*Math.pow(th-tc,c);
        if (Double.isNaN(f) || f<=0.0) f=0.0;
        if (f>=1.0) f=1.0;
        return stressOther*f;
    }
    /**
     * Sensible-heat transfer coefficient actually used at a trial leaf temperature.
     * Returns the forced-convection value unchanged unless free convection is enabled,
     * in which case it returns the larger of the forced value and the buoyancy-driven
     * one for a laminar plate, Nu = 0.54 Ra^0.25 with Ra = Gr Pr and
     * Gr = g |t-ta| d^3 / (ta nu^2).  The air properties use the same linear fits in
     * air temperature as SensibleHeatMethods, so the two regimes are consistent.
     * The balance stays monotone decreasing in t (the term grows as |t-ta|^1.25),
     * so the bisection below remains valid.
     */
    private static double sensibleCoefficient(double ta,double t,double ch,Parameters p,Leaf l){
        if (!p.freeConvectionSensibleHeat) return ch;
        final double d=l.leafLength;
        if (!(d>0.0) || !(ta>0.0)) return ch;
        final double k=6.84e-5*ta+5.62e-3;
        final double nu=9.0e-8*ta-1.13e-5;
        if (!(nu>0.0)) return ch;
        final double dT=Math.abs(t-ta);
        if (!(dT>0.0)) return ch;
        final double grashof=p.gravityConstant*dT*d*d*d/(ta*nu*nu);
        final double rayleigh=grashof*p.prandtlNumber;
        if (!(rayleigh>0.0)) return ch;
        final double free=k*0.54*Math.pow(rayleigh,0.25)/d*l.leafSide;
        return Math.max(ch,free);
    }
    private static double balance(double sw,double lwDown,double ta,double t,double a,double aLw,double s,double sOther,double ch,double ce,double ea,int sides,Parameters p,Leaf l){
        return sw-netLongwave(lwDown,ta,t,aLw,sides,p,l)-a*sensibleTotal(ta,t,ch,p,l)*(t-ta)-latentTotal(a,ta,t,stressAt(t,s,sOther,p),ce,p)*(es(t,p)-ea);
    }
    /** Aerodynamic resistance canopy -> reference height at trial leaf temperature t, s m-1 (NaN when off). */
    static double canopyResistance(double ta,double t,Parameters p){
        if (!p.canopyAerodynamicResistance) return Double.NaN;
        final ProblemQuantities q=ProblemQuantities.getInstance();
        final double rn=q.canopyAeroNeutralResistance;
        if (!(rn>0.0)) throw new IllegalStateException("canopyAerodynamicResistance needs ComputeQuantitiesProspero");
        final double ri=it.geoframe.blogspot.geoet.soilevaporation.methods.SurfaceAerodynamicResistance.bulkRichardson(
                q.canopyAeroHeightAboveDisplacement,q.canopyAeroWind,ta,t);
        final double f=it.geoframe.blogspot.geoet.soilevaporation.methods.SurfaceAerodynamicResistance.louisStabilityFactor(
                ri,q.canopyAeroLogMomentum,p.vonKarmanConstant,p.stabilityRichardsonCap);
        return rn/f;
    }
    /** Per-leaf sensible coefficient with the canopy resistance in series; identical to sensibleCoefficient when off. */
    private static double sensibleTotal(double ta,double t,double ch,Parameters p,Leaf l){
        final double c=sensibleCoefficient(ta,t,ch,p,l);
        if (!p.canopyAerodynamicResistance) return c;
        final double ra=canopyResistance(ta,t,p), lai=ProblemQuantities.getInstance().canopyAeroLeafArea;
        if (!(c>0.0) || !(lai>0.0)) return c;
        final double rhoCp=p.airDensity*p.airSpecificHeat;
        return rhoCp/(rhoCp/c+lai*ra);
    }
    /** area * stressed latent coefficient with the canopy resistance in series; identical to stressedLatent when off. */
    private static double latentTotal(double a,double ta,double t,double f,double ce,Parameters p){
        if (!p.canopyAerodynamicResistance) return stressedLatent(a,f,ce,p);
        final double c=p.stressOnStomatalConductance ? latentCoefficient(f,ce,p) : f*ce;
        final ProblemQuantities q=ProblemQuantities.getInstance();
        final double k=q.latentCoefficientPerConductance, lai=q.canopyAeroLeafArea;
        if (!(c>0.0) || !(k>0.0) || !(lai>0.0)) return a*c;
        final double ra=canopyResistance(ta,t,p);
        return a*k/(k/c+lai*ra);
    }
}
