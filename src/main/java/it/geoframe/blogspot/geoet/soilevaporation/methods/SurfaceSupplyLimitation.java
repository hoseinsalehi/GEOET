package it.geoframe.blogspot.geoet.soilevaporation.methods;

/**
 * Supply limitation on soil evaporation: a thin evaporative layer whose water content
 * throttles the vapour pathway, expressed as a series resistance so that it acts INSIDE
 * the surface energy balance rather than as a multiplier applied after it.
 *
 * <p>Two limits act, and they are different kinds of object.
 *
 * <p><b>The soil-dryness limit</b> is CLM 4.5 Technical Note eq. (5.76), after Sakaguchi
 * and Zeng (2009), driven by the top layer's water content against THAT LAYER's own field
 * capacity:
 *
 * <pre>
 *   beta = 1                                         if theta1 &gt;= thetaFc, or condensing
 *   beta = 0.25 [ 1 - cos(pi * theta1/thetaFc) ]^2   otherwise,  0.01 &lt;= ratio &lt;= 1
 * </pre>
 *
 * CLM applies beta as a factor on the flux (eq. 5.67).  Because beta is a function of
 * theta1/thetaFc and NOTHING ELSE - it carries no atmospheric demand, unlike the Lehmann
 * efficiency, which contains the potential rate and would double-count the demand the
 * solver computes for itself - the factor converts exactly into a series resistance on the
 * model's own total wet-surface resistance R0 = ra + rWet:
 *
 * <pre>
 *   E = beta * rho * dq / R0   ==   rho * dq / (R0 + rBeta),    rBeta = R0 (1 - beta)/beta
 * </pre>
 *
 * <p><b>The mass limit</b> is a hard conservation constraint, not a second stress
 * function.  The evaporated depth cannot exceed the water in the layer including this
 * step's recharge, so the two limits combine as a MINIMUM OF FLUXES, which is a MAXIMUM OF
 * RESISTANCES:
 *
 * <pre>
 *   Jtarget = min( beta * Jwet , Jmass )
 *   rMass   = max( 0 , rho * dq(Ts) / Jmass - R0 )
 *   rExtra  = max( rBeta , rMass )          NEVER rBeta + rMass
 * </pre>
 *
 * Summing them is a real over-limitation, and it is not a small one.  The error peaks
 * where the two resistances are comparable, because summing then roughly doubles the extra
 * resistance: the flux ratio is (R0+r)/(R0+2r), which tends to ONE HALF as r grows, and is
 * already 0.5146 at rBeta = rMass = 5000 s m-1.  Measured 31.3 % low in the flux at the
 * worst case tested (beta = 0.5235, Jmass = 8e-6, where rBeta = 273 and rMass = 300) and
 * 27.1 % low at beta = 0.31 with rBeta = 668 and rMass = 1500.  It is also invisible to any
 * test that exercises one limit at a time.  {@link #combinedResistance} is therefore the
 * only way this class exposes the pair.
 *
 * <p>Two consequences the caller must respect.  {@code rBeta} is CONSTANT within a model
 * step, because beta depends only on the layer's water content; {@code rMass} is NOT,
 * because it contains q*(Ts), so it has to be re-evaluated at every bisection trial.  And
 * in the mass-limited branch the latent flux is exactly {@code L * Jmass} and independent
 * of the surface temperature, since R0 + rMass = rho*dq/Jmass identically - which is both
 * the physically correct saturation and the monotonicity the bisection needs.
 *
 * <p>Condensation is exempt from both limits: dry soil must still be able to receive dew
 * or frost.  CLM's own eq. (5.76) carries the same exemption in its
 * {@code q_atm - q_soil &gt; 0} branch.  The caller must return that water to the layer.
 *
 * <p>Pure functions, no state.  Exercised directly by SupplyLimitationTest.
 */
public final class SurfaceSupplyLimitation {

	private SurfaceSupplyLimitation() {
	}

	/**
	 * Finite stand-in for an infinite resistance, following the pattern the frost gate
	 * already uses: the balance function must stay finite so the bisection keeps a
	 * bracket.  Large enough that the latent pathway is negligible against any R0 the
	 * model produces, which is at most a few thousand s m-1.
	 */
	public static final double MAX_SUPPLY_RESISTANCE = 1.0e8;

	/** CLM's lower bound on theta1/thetaFc; below it the curve is evaluated at 0.01. */
	public static final double MINIMUM_SATURATION_RATIO = 0.01;

	/**
	 * CLM 4.5 eq. (5.76).  Returns 1 at or above field capacity and whenever the vapour
	 * gradient points towards the surface.
	 *
	 * @param layerWaterContent  theta1 of the thin evaporative layer, m3 m-3
	 * @param layerFieldCapacity thetaFc of the SAME layer, m3 m-3
	 * @param condensing         true when q*(Ts) - q(air) &lt;= 0
	 */
	public static double beta(double layerWaterContent, double layerFieldCapacity,
			boolean condensing) {
		if (condensing) return 1.0;
		if (!Double.isFinite(layerWaterContent) || !Double.isFinite(layerFieldCapacity)
				|| !(layerFieldCapacity > 0.0)) {
			return 1.0;
		}
		if (layerWaterContent >= layerFieldCapacity) return 1.0;
		final double ratio = Math.max(MINIMUM_SATURATION_RATIO,
				Math.min(1.0, layerWaterContent / layerFieldCapacity));
		final double f = 1.0 - Math.cos(Math.PI * ratio);
		return 0.25 * f * f;
	}

	/**
	 * The series resistance equivalent to applying beta as a factor on the flux computed
	 * with the total wet-surface resistance R0.  Constant within a model step.
	 *
	 * @param totalWetResistance R0 = ra + rWet, s m-1
	 */
	public static double resistanceFromBeta(double totalWetResistance, double beta) {
		if (!(beta > 0.0)) return MAX_SUPPLY_RESISTANCE;
		if (beta >= 1.0) return 0.0;
		return Math.min(MAX_SUPPLY_RESISTANCE, totalWetResistance * (1.0 - beta) / beta);
	}

	/**
	 * Maximum supply rate from the layer's own mass, kg m-2 s-1.  This step's recharge is
	 * included deliberately: stating the limit on the start-of-step storage alone would
	 * reintroduce the one-step explicit lag that makes rain falling in this hour
	 * unevaporable in this hour, which is the defect this experiment exists to remove.
	 *
	 * @param storageMm         S_e at the start of the step, mm, equivalently kg m-2
	 * @param rechargeMmPerStep water entering the layer during this step, mm
	 * @param timeStepSeconds   dt, s
	 */
	public static double massSupplyRate(double storageMm, double rechargeMmPerStep,
			double timeStepSeconds) {
		if (!(timeStepSeconds > 0.0)) {
			throw new IllegalArgumentException("Time step must be positive: " + timeStepSeconds);
		}
		return (Math.max(0.0, storageMm) + Math.max(0.0, rechargeMmPerStep)) / timeStepSeconds;
	}

	/**
	 * The series resistance that saturates the latent flux at the mass supply rate.
	 * Contains q*(Ts) through {@code specificHumidityDeficit}, so it MUST be recomputed at
	 * every bisection trial.  Returns zero when the constraint is inactive.
	 *
	 * @param totalWetResistance      R0, s m-1
	 * @param airDensity              rho, kg m-3
	 * @param specificHumidityDeficit q*(Ts) - q(air), kg kg-1; non-positive means condensing
	 * @param massSupplyRate          Jmass, kg m-2 s-1
	 */
	public static double resistanceFromMass(double totalWetResistance, double airDensity,
			double specificHumidityDeficit, double massSupplyRate) {
		if (specificHumidityDeficit <= 0.0) return 0.0;
		if (!(massSupplyRate > 0.0)) return MAX_SUPPLY_RESISTANCE;
		final double r = airDensity * specificHumidityDeficit / massSupplyRate
				- totalWetResistance;
		return Math.min(MAX_SUPPLY_RESISTANCE, Math.max(0.0, r));
	}

	/**
	 * The ONLY sanctioned way to combine the two limits: the maximum of the resistances,
	 * which is identically the minimum of the fluxes.  Adding them instead under-predicts
	 * the flux by 31.3 % at the worst case tested, and tends towards a factor of two as
	 * both resistances grow comparable and large - see the class comment.
	 *
	 * <p>Condensation bypasses both, so a dry surface can still receive dew or frost at
	 * the unrestricted rate.
	 */
	public static double combinedResistance(double resistanceFromBeta,
			double resistanceFromMass, boolean condensing) {
		if (condensing) return 0.0;
		return Math.min(MAX_SUPPLY_RESISTANCE,
				Math.max(Math.max(0.0, resistanceFromBeta), Math.max(0.0, resistanceFromMass)));
	}

	/**
	 * End-of-step storage, mm.  Evaporation is subtracted and condensation ADDED, because
	 * water deposited on the surface has to enter the layer or the scheme loses the water
	 * it just gained.  The caller must assert that the result is non-negative: that
	 * assertion IS the statement of the mass constraint, and {@link #massSupplyRate} is
	 * how the constraint enters the resistance.
	 *
	 * @param latentHeatFlux     W m-2, positive away from the surface
	 * @param latentHeatOfChange J kg-1 actually used by the solver for this phase
	 */
	public static double updatedStorage(double storageMm, double rechargeMmPerStep,
			double latentHeatFlux, double latentHeatOfChange, double timeStepSeconds) {
		if (!(latentHeatOfChange > 0.0)) {
			throw new IllegalArgumentException(
					"Latent heat of phase change must be positive: " + latentHeatOfChange);
		}
		final double evaporatedMm = latentHeatFlux / latentHeatOfChange * timeStepSeconds;
		return Math.max(0.0, storageMm) + Math.max(0.0, rechargeMmPerStep) - evaporatedMm;
	}
}
