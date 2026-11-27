package it.geoframe.blogspot.geoet.soilevaporation.methods;

/**
 * Neutral aerodynamic transfer resistance for an EXPOSED ground or snow surface, using
 * CLM-derived surface roughness parameters and the Zilitinkevich thermal roughness
 * relation.  Deliberately NOT called "the CLM formulation": CLM uses a von Karman
 * constant of 0.4 whereas this class defaults to 0.41, so that under FAO-56 reference
 * parameters it reproduces the legacy 208/u constant it replaces.
 *
 * <p>The resistance is CLM 4.5 Technical Note eq. (5.56) with every stability function
 * set to zero:
 *
 * <pre>
 *   r_ah = ln((z_m - d)/z_0m) * ln((z_h - d)/z_0h) / (k^2 u(z_m))
 * </pre>
 *
 * with TWO reference heights, z_m for momentum and z_h for heat, as eq. (5.56) is
 * written.  That is not a refinement: the aerodynamic resistance is the resistance from
 * the surface to a STATED height and grows with it, so pairing the resistance with the
 * height at which the air temperature was measured is part of the definition, not an
 * option.  Writing k u* = k^2 u(z_m)/ln((z_m - d)/z_0m) makes this explicit:
 * r_ah = ln((z_h - d)/z_0h)/(k u*), in which u* is height-invariant and the height
 * dependence sits entirely in the numerator.
 *
 * <p>The thermal roughness is CLM 4.5 eq. (5.79), attributed there to Zilitinkevich
 * (1970) and adopted by Zeng and Dickinson (1998):
 *
 * <pre>
 *   z_0h = z_0w = z_0m * exp(-a (u* z_0m / nu)^0.45)
 * </pre>
 *
 * with a = 0.13 and nu = 1.5e-5 m2 s-1.  In the neutral case there is NO iteration to
 * perform: u* depends on z_0m and the stability functions only, never on z_0h, so the
 * three-pass sweep CLM prescribes (Tech Note p. 87) collapses to a single closed-form
 * pass.  The moment stability is introduced the sweep must come back with it.
 *
 * <p>Momentum roughness lengths and the zero displacement height are CLM 4.5, section
 * 5.2, in the text immediately preceding eq. (5.79): 0.01 m for soil, glaciers and
 * wetland, 0.0024 m for snow-covered surfaces, d = 0 for both.  They are supplied by the
 * caller from the declared parameter table, not hard-coded here.
 *
 * <p>Pure functions only, no state: everything here is exercised directly by
 * AerodynamicResistanceTest.
 */
public final class SurfaceAerodynamicResistance {

	private SurfaceAerodynamicResistance() {
	}

	/** Result of one evaluation, carried so the caller can write the diagnosis out. */
	public static final class Result {
		/** Momentum roughness length actually used [m]. */
		public final double roughnessMomentum;
		/** Thermal roughness length from eq. (5.79) [m]. */
		public final double roughnessHeat;
		/** Friction velocity [m s-1]. */
		public final double frictionVelocity;
		/** Aerodynamic resistance to heat and vapour transfer [s m-1], NEUTRAL stratification. */
		public final double resistance;
		/** ln((z_m - d)/z_0m) and ln((z_h - d)/z_0h), kept for the stability correction. */
		public final double logMomentum, logHeat;

		Result(double roughnessMomentum, double roughnessHeat, double frictionVelocity,
				double resistance) {
			this(roughnessMomentum, roughnessHeat, frictionVelocity, resistance, Double.NaN, Double.NaN);
		}
		Result(double roughnessMomentum, double roughnessHeat, double frictionVelocity,
				double resistance, double logMomentum, double logHeat) {
			this.logMomentum = logMomentum;
			this.logHeat = logHeat;
			this.roughnessMomentum = roughnessMomentum;
			this.roughnessHeat = roughnessHeat;
			this.frictionVelocity = frictionVelocity;
			this.resistance = resistance;
		}
	}

	/**
	 * Neutral friction velocity, CLM eq. (5.55) with the stability functions zeroed.
	 * Independent of the thermal roughness, which is what removes the circularity.
	 */
	public static double frictionVelocity(double wind, double momentumHeight,
			double displacementHeight, double roughnessMomentum, double vonKarman) {
		final double logM = Math.log((momentumHeight - displacementHeight) / roughnessMomentum);
		return vonKarman * wind / logM;
	}

	/**
	 * Thermal (and vapour) roughness length, CLM eq. (5.79) / Zilitinkevich (1970).
	 * Monotonically decreasing in the roughness Reynolds number and tending to z_0m as
	 * that number tends to zero, both of which the test asserts.
	 */
	public static double thermalRoughness(double roughnessMomentum, double frictionVelocity,
			double sublayerCoefficient, double kinematicViscosity) {
		final double reynolds = frictionVelocity * roughnessMomentum / kinematicViscosity;
		return roughnessMomentum
				* Math.exp(-sublayerCoefficient * Math.pow(reynolds, 0.45));
	}

	/**
	 * The full neutral evaluation.  Refuses rather than returning a non-positive or
	 * infinite logarithm: a roughness length at or above the reference height is not a
	 * small numerical inconvenience, it means the surface description and the reference
	 * height are inconsistent, and silently clamping it would hide that.
	 *
	 * @param wind              wind speed at momentumHeight [m s-1], the NATIVE forcing
	 *                          wind - never a value already converted to another height
	 * @param momentumHeight    height of the wind measurement [m]
	 * @param heatHeight        height of the air temperature and humidity [m]
	 * @param displacementHeight zero-plane displacement [m]; 0 for exposed ground
	 * @param roughnessMomentum momentum roughness length of the surface [m]
	 */
	public static Result evaluate(double wind, double momentumHeight, double heatHeight,
			double displacementHeight, double roughnessMomentum, double vonKarman,
			double sublayerCoefficient, double kinematicViscosity,
			double minimumHeightRatio) {
		if (!(roughnessMomentum > 0.0) || !Double.isFinite(roughnessMomentum)) {
			throw new IllegalArgumentException(
					"Momentum roughness length must be positive and finite: " + roughnessMomentum);
		}
		if (!(wind > 0.0) || !Double.isFinite(wind)) {
			throw new IllegalArgumentException("Wind speed must be positive and finite: " + wind);
		}
		final double zM = momentumHeight - displacementHeight;
		final double zH = heatHeight - displacementHeight;
		if (!(zM > 0.0) || !(zH > 0.0)) {
			throw new IllegalArgumentException(String.format(
					"Reference heights must exceed the displacement height: z_m=%.4g, z_h=%.4g, d=%.4g",
					momentumHeight, heatHeight, displacementHeight));
		}
		if (zM / roughnessMomentum < minimumHeightRatio) {
			throw new IllegalArgumentException(String.format(
					"Momentum reference height %.4g m is only %.4g roughness lengths above a "
							+ "surface with z_0m = %.4g m; the logarithmic profile is not defined "
							+ "there and the minimum declared ratio is %.4g.",
					momentumHeight, zM / roughnessMomentum, roughnessMomentum, minimumHeightRatio));
		}
		final double logM = Math.log(zM / roughnessMomentum);
		final double uStar = vonKarman * wind / logM;
		final double roughnessHeat = thermalRoughness(roughnessMomentum, uStar,
				sublayerCoefficient, kinematicViscosity);
		if (zH / roughnessHeat < minimumHeightRatio) {
			throw new IllegalArgumentException(String.format(
					"Heat reference height %.4g m is only %.4g thermal roughness lengths above "
							+ "the surface (z_0h = %.4g m); minimum declared ratio is %.4g.",
					heatHeight, zH / roughnessHeat, roughnessHeat, minimumHeightRatio));
		}
		final double logH = Math.log(zH / roughnessHeat);
		final double resistance = logM * logH / (vonKarman * vonKarman * wind);
		return new Result(roughnessMomentum, roughnessHeat, uStar, resistance, logM, logH);
	}

	/**
	 * The FAO-56 reference-crop resistance obtained by feeding this general formula the
	 * reference surface's own description: 0.12 m clipped grass, d = 2h/3,
	 * z_0m = 0.123 h, z_0h = 0.1 z_0m, both reference heights at 2 m.  Returns r_a * u,
	 * which is 207.7 and is where the legacy constant 208 comes from.  The legacy
	 * constant is the ROUNDED value, so the identity gate is an agreement to about
	 * 0.15 per cent, not a bitwise equality - bitwise is demanded only of the option-off
	 * path.
	 */
	public static double faoReferenceResistanceTimesWind(double vonKarman) {
		final double height = 0.12;
		final double displacement = 2.0 * height / 3.0;
		final double roughnessMomentum = 0.123 * height;
		final double roughnessHeat = 0.1 * roughnessMomentum;
		final double zM = 2.0 - displacement;
		return Math.log(zM / roughnessMomentum) * Math.log(zM / roughnessHeat)
				/ (vonKarman * vonKarman);
	}

	/**
	 * Canopy burial test, expressed in MASS so that no snow density is needed inside the
	 * model - the same reason the Commit 5 pack solver works in mass coordinate.  A
	 * canopy of height h is buried when the snow depth exceeds it, that is when
	 * SWE / rho >= h.  Evaluating the test with the HIGHEST admissible density makes it
	 * conservative: it can only fail to declare exposure, never declare it wrongly.
	 * The ceiling is Jonas, Marty and Magnusson's own stated upper density bound.
	 *
	 * @param snowWaterEquivalent [kg m-2], equivalently mm
	 * @param canopyHeight        [m], the RAW forcing canopy height, not a floored value
	 * @param densityCeiling      [kg m-3]
	 */
	/**
	 * Bulk Richardson number of the surface layer between the surface and the wind
	 * reference height, Louis (1979) eq. (10) with the surface as the lower level:
	 * <pre>  Ri_b = g z (T_a - T_s) / (T_a u^2)  </pre>
	 * positive for a STABLE layer (surface colder than the air, the snow-at-night case),
	 * negative for an unstable one.  Potential temperature is approximated by temperature
	 * over the few metres involved, and the humidity contribution to buoyancy is neglected;
	 * both are the usual simplifications at this height and are stated in the attribute
	 * {@code stability_source}.
	 *
	 * @param height          z - d, the wind reference height above the displacement plane, m
	 * @param wind            wind speed at that height, m s-1 (floored by the caller)
	 * @param airTemperatureK air temperature, K
	 * @param surfaceK        trial or solved surface temperature, K
	 */
	public static double bulkRichardson(double height, double wind, double airTemperatureK,
			double surfaceK) {
		return 9.81 * height * (airTemperatureK - surfaceK) / (airTemperatureK * wind * wind);
	}

	/**
	 * Louis (1979) stability function F_h for the HEAT transfer coefficient, so that the
	 * corrected resistance is {@code r_a = r_a,neutral / F}.  Boundary-Layer Meteorology
	 * 17, 187-202, eqs. (14)-(15):
	 * <pre>
	 *   stable   (Ri &gt; 0):  F = 1 / (1 + 2b Ri)^2,            2b = 9.4  (i.e. (1 + 4.7 Ri)^-2)
	 *   unstable (Ri &lt; 0):  F = 1 - b Ri / (1 + c |Ri|^1/2),  b = 9.4,
	 *                        c = 5.3 b a^2 (z/z_0)^1/2,  a^2 = k^2 / ln(z/z_0)^2
	 * </pre>
	 * Louis wrote the scheme for z_0h = z_0m; here it multiplies a neutral resistance that
	 * already carries the two roughness lengths through logM and logH, and a^2 and
	 * z/z_0 in c are formed from the momentum log, which is the common practical use.
	 *
	 * <p>The stable branch is evaluated at {@code min(Ri, richardsonCap)}.  The cap does two
	 * things.  Physically it is the critical Richardson number beyond which the Louis form
	 * has no observational support (turbulence does not vanish; Beljaars and Holtslag 1991).
	 * Numerically it guarantees the sensible heat flux stays MONOTONIC in the surface
	 * temperature: with x = T_a - T_s and H proportional to -x/(1 + 4.7 Ri(x))^2, the
	 * derivative changes sign at 4.7 Ri = 1, i.e. Ri = 0.213, so any cap at or below
	 * 0.2 keeps the surface energy balance a single-root problem for the bisection.  The
	 * default cap is 0.2 and the runner refuses a larger one for that reason.
	 *
	 * @return F in (0, ∞); exactly 1.0 at Ri = 0, which reproduces the neutral resistance
	 */
	public static double louisStabilityFactor(double richardson, double logMomentum,
			double vonKarman, double richardsonCap) {
		if (!Double.isFinite(richardson) || richardson == 0.0) return 1.0;
		final double b = 9.4;
		if (richardson > 0.0) {
			final double ri = Math.min(richardson, richardsonCap);
			final double d = 1.0 + 0.5 * b * ri;
			return 1.0 / (d * d);
		}
		final double a2 = (vonKarman * vonKarman) / (logMomentum * logMomentum);
		final double zOverZ0 = Math.exp(logMomentum);
		final double c = 5.3 * b * a2 * Math.sqrt(zOverZ0);
		return 1.0 - b * richardson / (1.0 + c * Math.sqrt(-richardson));
	}

	public static boolean canopyBuried(double snowWaterEquivalent, double canopyHeight,
			double densityCeiling) {
		if (!Double.isFinite(snowWaterEquivalent) || snowWaterEquivalent <= 0.0) return false;
		if (!Double.isFinite(canopyHeight) || canopyHeight <= 0.0) return true;
		return snowWaterEquivalent >= densityCeiling * canopyHeight;
	}
}
