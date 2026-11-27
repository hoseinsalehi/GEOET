package it.geoframe.blogspot.geoet.data;


import static java.lang.Math.pow;
import oms3.annotations.Author;
import oms3.annotations.Description;
import oms3.annotations.In;
import oms3.annotations.License;
import oms3.annotations.Unit;

@Author(name = "Concetta D'Amato and Riccardo Rigon", contact = "concetta.damato@unitn.it")
@License("General Public License Version 3 (GPLv3)")

public class Parameters {
	
	private static Parameters uniqueInstance;

	public static Parameters getInstance() {
		if (uniqueInstance == null) {
			uniqueInstance = new Parameters();
		}
		return uniqueInstance;
	}
	
	
	
	public double airSpecificHeat = 1010; // J kg-1 K-1
	public double airDensity = 1.2690;
	public double boltzmannConstant = 1.38066*pow(10,-23);
	public double criticalReynoldsNumber = 3000; 	//fixed
	public double gravityConstant = 9.80665;
	public double latentHeatEvaporation = 2.45*pow(10,6); // J/kg
	public double massAirMolecule = 29*1.66054*pow(10,-27);
	public double molarGasConstant = 8.314472;
	public double molarVolume = 0.023;
	public double prandtlNumber = 0.71; 			// fixed
	public double stefanBoltzmannConstant = 5.670373 * pow(10,-8); 
	public double waterMolarMass = 0.018;
	
	
	@Description("The air temperature default value in case of missing data.")
	@In
	@Unit("K")
	public double defaultAirTemperature = 15.0+273.15;
	  
	@Description("The wind default value in case of missing data.")
	@In
	@Unit("m s-1")
	public double defaultWindVelocity = 0.5;
	
	@Description("The humidity default value in case of missing data.")
	@In
	@Unit("%")
	public double defaultRelativeHumidity = 70.0;
		
	@Description("The short wave radiation default value in case of missing data.")
	@In
	@Unit("W m-2")
	public double defaultShortWaveRadiationDirect = 0.0;
	
	@Description("The atmospheric pressure default value in case of missing data.")
	@In
	@Unit("Pa")
	public double defaultAtmosphericPressure = 101325.0;
	
	@Description("The soilflux default value in case of missing data.")
	@In
	@Unit("W m-2")
	public double defaultSoilFlux = 0.0;
	
	@Description("The leaf area index default value in case of missing data.")
	@In
	@Unit("m2 m-2")
	public double defaultLeafAreaIndex = 1.0;
		
	@Description("Default soil moisture.")
	@In
	@Unit("m3 m-3")
	public double defaultSoilMoisture = 0.20;
	
	@In
	public double defaultStress = 1;

	@Description("Production mode for leaf resistance. explicit_pft: build total conductance from minimumStomatalResistanceSM in series with the boundary-layer resistance r_b. legacy_multiplier: retain the former multiplier on total conductance.")
	@In
	public String leafResistanceMode = "explicit_pft";

	@Description("Minimum leaf-level stomatal resistance under favorable conditions. Overridden per plant functional type by the runner from PFT_PARAMETER_LIBRARY.")
	@In
	@Unit("s m-1")
	public double minimumStomatalResistanceSM = 100.0;

	@Description("Multiplier for effective leaf resistance; values greater than 1 reduce latent conductance. Used only when leafResistanceMode = legacy_multiplier.")
	@In
	@Unit("-")
	public double leafResistanceMultiplier = 1.0;

	@Description("Nighttime stomatal-conductance factor in (0,1). When isNight is true the stomatal term only is multiplied by this factor; the boundary-layer term is untouched, so daytime arithmetic is unchanged. Values of 1.0 or outside (0,1) are a no-op. Set by the runner from --night-stomatal-factor together with the SWdown night gate.")
	@In
	@Unit("-")
	public double nightStomatalFactor = 1.0;

	@Description("True when the current timestep is nighttime (SWdown <= --night-shortwave-threshold).")
	@In
	public boolean isNight = false;
	
	@Description("Coefficient Cp eq. Penman-Monteith FAO equal to 900 in the case of a daily time step and equal to 37 in the case of a hourly time step")
	public double Cp = 900; 
	
	@Description("Coefficient Cd eq. Penman-Monteith FAO equal to 0.34")
	public double Cd = 0.34; 
	
	@Description("Coefficient alpha eq. Priestley-Taylor")
	public double alpha = 1.26; 
	
	@Description("extinction coefficient for diffuse and scattered diffuse PAR k'Pd")
	public double diffuseExtinctionCoefficient = 0.719;

	/**
	 * Minimum sine solar elevation for a separate sunlit-leaf partition.  At
	 * very low positive elevations, the analytic sunlit LAI tends to zero while
	 * finite short-wave forcing remains, which makes the linearised leaf-
	 * temperature equation ill-conditioned.  Zero preserves the legacy path.
	 */
	public double lowSunSineThreshold = 0.0;

	/**
	 * Offset from UTC, in hours, of the clock on which the input dates are written,
	 * used only to place solar noon.  The netCDF runner builds every date in UTC, so the
	 * correct value there is 0.0.  1.0 reproduces the historical CET placement, which put
	 * the model sun one hour late with respect to UTC forcing.
	 */
	public double solarClockUtcOffsetHours = 0.0;

	/*
	 * Physical ceiling, in W m-2, on the direct-beam irradiance measured normal
	 * to the beam.  The canopy partition contains k_b = 0.5 / sin(elevation),
	 * so the pair (direct short-wave on a horizontal surface, sin(elevation))
	 * implies a beam-normal irradiance of directSW / sin(elevation).  When the
	 * forcing's short-wave and the model's instantaneous solar geometry are not
	 * mutually consistent - an hourly-mean direct short-wave paired with an
	 * instantaneous near-zero elevation, for example - that implied irradiance
	 * can exceed the solar constant by more than an order of magnitude, and the
	 * absorbed radiation per unit sunlit leaf area diverges with it.  When this
	 * ceiling is finite, the elevation used by the CANOPY partition is raised to
	 * the smallest value consistent with it; the soil budget keeps the original
	 * geometry, so no energy is created or destroyed.  NaN, the default,
	 * disables the correction and reproduces the historical path exactly.
	 */
	public double maxBeamNormalIrradiance = Double.NaN;

	/*
	 * Buoyancy-driven (free) convection for the leaf sensible-heat exchange.
	 * SensibleHeatMethods computes only the forced-convection plate correlation
	 * (Incropera; laminar branch 0.664 Re^0.5 Pr^0.33), so the transfer
	 * coefficient vanishes with the wind and nothing bounds the leaf-air
	 * temperature difference.  A real leaf switches to free convection at low
	 * wind, with Nu = 0.54 Ra^0.25 for the laminar plate; because that grows as
	 * dT^0.25 it is self-limiting.  Schymanski & Or (2017), the source the
	 * convective coefficient is taken from, includes both regimes.  When true,
	 * the sensible coefficient inside the leaf solver becomes the larger of the
	 * forced and free values, evaluated at each trial temperature.  The latent
	 * coefficient is left unchanged: it carries the stomatal resistance in
	 * series with the boundary layer and is therefore far less sensitive to it,
	 * and keeping the change to one term makes its effect attributable.  False,
	 * the default, reproduces the historical path exactly.
	 */
	public boolean freeConvectionSensibleHeat = false;

	/**
	 * 2026-11-18.  Canopy-to-reference-height aerodynamic resistance r_a in series with
	 * the leaf resistances of the nonlinear leaf energy balance.  Neutral form
	 * r_a = ln((z-d)/z0)^2 / (k^2 u), z0 = 0.1 h, d = 0.67 h, z = h + 10 m (forcing wind
	 * taken 10 m above the canopy top), z0h = z0m because the leaf boundary layer is
	 * already explicit; Louis (1979) stability on the bulk Richardson number between the
	 * trial leaf temperature and the air, capped at stabilityRichardsonCap.  Per unit leaf
	 * area the series term is LAI * r_a, so the canopy-level conductance is
	 * LAI/(r_leaf + LAI r_a).  False, the default, reproduces the historical path exactly.
	 */
	public boolean canopyAerodynamicResistance = false;

	/**
	 * Adds a buoyancy term to the SOIL-surface sensible-heat coefficient.  False
	 * reproduces existing behaviour exactly.
	 *
	 * The soil branch has the same structural defect the leaf branch had.  Its
	 * coefficient is rho*cp/ra with ra = 208/u, the FAO-56 aerodynamic resistance of
	 * the clipped-grass reference surface, so it is pure forced convection and goes
	 * to a floor as the wind vanishes: the caller clamps u at 0.1 m/s, pinning ra at
	 * 2080 s/m and the coefficient at 0.579 W m-2 K-1.  Measured from the model's own
	 * output over 2013, the effective coefficient falls from 3.14 W m-2 K-1 near
	 * thermal equilibrium to 0.81 at a soil-air difference of 50 to 70 K, while the
	 * net radiation it must shed rises to 388 W m-2 - which at that coefficient needs
	 * 481 K.  The solved surface temperature then ran from -59.1 to +81.5 C.
	 *
	 * The buoyancy term grows with the temperature difference and is therefore
	 * self-limiting, which is why it bounds the solution where a forced-convection
	 * coefficient cannot.  For a horizontal surface the turbulent law Nu = 0.15
	 * Ra^(1/3) makes h = k*Nu/L INDEPENDENT of the characteristic length, because
	 * Ra scales as L^3 and the cube root cancels it exactly - so unlike the leaf this
	 * introduces no length parameter at all.  Combined with forced convection by the
	 * same max() convention already used for the leaf.
	 *
	 * The term grows as |Ts-Ta|^(1/3), so the sensible flux grows as |Ts-Ta|^(4/3)
	 * and the balance stays monotone in Ts: the bisection remains valid.  Stable and
	 * unstable stratification are treated symmetrically through |Ts-Ta|, which
	 * overstates the nocturnal stable case; that is a documented simplification.
	 */
	public boolean freeConvectionSoilSensibleHeat = false;

	/**
	 * Holds the OPEN-WATER skin at air temperature and lets a diagnosed storage flux
	 * close the surface budget.  False reproduces existing behaviour exactly.
	 *
	 * A water tile has no branch of its own: the runner assigns
	 * evaporationOpenWater = soil.evaporation, so a lake is solved as a soil surface.
	 * The latent term is already right - the runner withholds soil_theta_s for a water
	 * tile so the Sellers resistance never fires and the surface resistance is exactly
	 * zero, and the measured latent share is the highest of any land-cover class.
	 * What is missing is HEAT STORAGE.  The G term handed to the solver is the soil
	 * heat flux read from the forcing, capped near 209 W m-2 over 2013, so on water
	 * cells in the hours with a surface above 40 C only 26 per cent of a 468 W m-2 load
	 * is stored and 74 per cent has to leave through the surface, driving the skin to a
	 * median 44.3 C and a maximum 63.2 C.  A water body absorbs the daytime load into
	 * its heat capacity and the skin barely warms.
	 *
	 * With this option a water tile is not solved by bisection at all.  The skin is set
	 * to air temperature, so sensible heat is exactly zero by construction; the latent
	 * flux is the free-surface rate at that temperature; and the remainder of the net
	 * radiation is reported as storage.  The surface budget then closes identically
	 * rather than approximately.  This is the infinite-heat-capacity limit: it needs no
	 * water depth, and it will understate the diurnal skin range, which a slab model
	 * with a prescribed depth would capture.  Stated as a limitation, not hidden.
	 */
	public boolean openWaterSkinAtAirTemperature = false;

	/**
	 * Lower bound on the total Jarvis stress factor, as a fraction of the unstressed
	 * value.  Zero reproduces existing behaviour exactly.
	 *
	 * The stress factors multiply, so any one of them reaching zero drives the whole
	 * product to zero and the latent term of the leaf energy balance vanishes.  A leaf
	 * with the full radiative load and no latent sink can only shed energy by radiation
	 * and convection, and the solved temperature then reaches values no C3 foliage
	 * survives.  Measured on the 300-cell sample for 2013 with the observed soil
	 * moisture restored: 10,811 daylight hours with a sunlit leaf above 45 C, 2,461
	 * above 50 C, maximum 59.6 C.
	 *
	 * A real leaf has no such state.  The cuticle conducts water vapour even with the
	 * stomata fully closed, so the conductance has a floor and the latent sink never
	 * reaches zero.  Reported cuticular conductances are one to two orders of magnitude
	 * below maximum stomatal conductance, which puts the floor at a few per cent; the
	 * exact fraction is a parameter here rather than a hard-coded constant because it
	 * varies by species and has NOT been taken from any source in this project.
	 *
	 * Applied at the single point where the solver forms the effective stress, so the
	 * balance the bisection solves and the latent flux it reports cannot disagree.
	 * Note the floor applies to the whole product, including the radiation factor, so
	 * it also permits nocturnal cuticular loss - which is real, and is reported
	 * separately rather than suppressed.
	 */
	public double cuticularStressFloor = 0.0;

	/**
	 * Commit 9.  Where the Jarvis stress factor f acts.  Historically (false) it multiplies
	 * the WHOLE leaf-to-air latent transfer coefficient, i.e. the series combination of the
	 * stomatal and the boundary-layer conductance, so a stressed leaf also has a "closed"
	 * boundary layer.  Jarvis (1976) defines f on the stomatal conductance alone:
	 * g_s = f g_s,max, and the total conductance is then 1/(r_s/f + r_b).  With r_s = 100
	 * and r_b = 30 s m-1 the historical form under-predicts transpiration by 11.5 per cent
	 * at f = 0.5 and 18.5 per cent at f = 0.2.  true applies f to r_s only; false keeps the
	 * historical result bit for bit.  Requires the nonlinear leaf energy balance.
	 */
	@In
	public boolean stressOnStomatalConductance = false;

	/**
	 * Set for the current cell-hour when the snow gate fires in its pre-solve
	 * variant.  false reproduces existing behaviour exactly.
	 *
	 * The pre-solve gate used to work by zeroing ProsperoSolverMain.stressSun and
	 * stressShade before the canopy solve.  That stopped working when the stomatal
	 * coupling was added: with --stomatal-temperature-at-leaf-temperature the leaf
	 * solver REBUILDS the stress from stressRadiation * stressWater * stressVPD and
	 * a temperature factor evaluated at the leaf, so the zeroed scalar is discarded
	 * and the gate becomes a silent no-op.  Measured on the 300-cell sample for
	 * 2013: the pre-solve gate with coupling on reproduced the gate-off run to the
	 * last digit.  The flag is therefore read at the single point where the solver
	 * decides the stress actually used, so the gate cannot be defeated by any
	 * later reconstruction.  It returns 0 rather than the cuticular floor: a
	 * snow-covered canopy has no cuticular pathway to the air either.
	 */
	public boolean snowGateSuppressesLatent = false;

	/*
	 * SNOW-SURFACE ENERGY DIAGNOSTIC.  Snow reaches the physics in exactly one
	 * other place - snowGateSuppressesLatent above, which removes the LEAF latent
	 * pathway.  The surface branch has no knowledge of snow at all: it solves a
	 * soil-surface energy balance underneath whatever snow the forcing carries.
	 * Measured on the six validation cells over 2004-2020, on the 6,936 IT-Tor
	 * analysed daytime hours with a snow water equivalent of 20 mm or more (mean
	 * 414 mm), the solved soil-surface temperature averages 19.96 C and reaches
	 * 47.01 C, above 0 C in 98.1 percent of them, while the tower measures a
	 * sensible heat flux of -8.8 W m-2 in February and -3.8 in March against the
	 * model's +42.1 and +76.0.
	 *
	 * When this flag is true AND snowSurfaceActive has been set for the timestep,
	 * a solve that wants a surface above 0 C is held at 0 C and the surplus is
	 * returned as an explicit melt term, which the caller carries into the system
	 * budget.  Capping the temperature alone would delete that energy, the same
	 * defect class as the post-solve frost and snow gates.
	 *
	 * This is a DIAGNOSTIC and is named as one: no snow store is decremented, no
	 * snow albedo is imposed, and the canopy branch is untouched, so the grassland
	 * and forest cases stay distinguishable.  Default false reproduces the
	 * historical result in every hour.
	 */
	public boolean snowSurfaceEnergyDiagnostic = false;

	/** Set per timestep from the forcing snow water equivalent; gates the cap above. */
	public boolean snowSurfaceActive = false;

	/*
	 * SOIL AERODYNAMIC RESISTANCE AT THE REFERENCE WIND.
	 *
	 * The soil surface resistance to heat and vapour transfer is built as
	 *   ra = 208 / u
	 * which is the FAO-56 aerodynamic resistance of the clipped-grass reference
	 * surface and is DEFINED FOR THE 2 m WIND - the same convention documented for
	 * freeConvectionSoilSensibleHeat above.  The caller, however, hands it the wind
	 * already scaled DOWN to 0.2 m by FAO-56 eq.47, whose factor at that height is
	 * log(67.8*0.2 - 5.42)/4.87 = 0.4306.  Two formulations with incompatible height
	 * conventions are therefore chained, and the soil resistance comes out
	 *   1 / 0.4306 = 2.323
	 * times larger than its own convention intends.  Measured over 2004-2020 on the
	 * analysed daytime hours of the baseline configuration, with the forcing wind
	 * passed through unconverted: at IT-Tor (n = 26,128) the mean resistance is
	 * 293.2 s/m under the convention against 669.2 s/m as coded, a ratio of means of
	 * 2.282, while the mean of the per-hour ratios is 2.314; at IT-TrF (n = 25,216)
	 * 317.8 against 715.7, a ratio of means of 2.252 and a mean per-hour ratio of
	 * 2.307.  Both statistics fall just short of the exact algebraic 2.323 because
	 * the max(0.1, u) clamp binds on the 0.2 m wind in 1.88 and 3.33 per cent of
	 * those hours respectively while never binding on the reference wind, so the
	 * per-hour ratio is not constant and the two statistics are not interchangeable.
	 *
	 * An inflated ra suppresses BOTH soil sensible heat and soil latent heat, since
	 * the solver's forced coefficient is rho*cp/ra and its latent flux carries
	 * (ra + rs) in the denominator.  It therefore bites hardest exactly where the
	 * leaf area is small or zero and the whole latent flux leaves through the surface
	 * branch, which is the winter and spring regime at the grassland tower.
	 *
	 * When true, ra is formed from the reference wind the formula expects instead of
	 * the 0.2 m value.  The 0.2 m wind is left in place everywhere else, including the
	 * argument passed to the solver, so nothing but this one resistance changes.  The
	 * under-canopy wind factor is still applied, so that attenuation is preserved.
	 * Default false reproduces the historical result in every hour.
	 */
	public boolean soilResistanceAtReferenceWind = false;

	/**
	 * Replace the prescribed ground heat flux with a conduction term evaluated
	 * inside the surface solve, G_down = (K/L) * (Ts - Tg), with Tg the measured
	 * soil temperature at depth L.  Default off, which keeps the prescribed
	 * fraction of net radiation and reproduces the frozen model exactly.
	 */
	/**
	 * Master switch for the snow branch.  False reproduces every historical run bit for
	 * bit: the branch is reached only where this is true AND the forcing supplies a
	 * finite positive snow thermal resistance for the cell-hour.
	 */
	public boolean snowSurfaceBranch = false;
	/**
	 * When true (the default) a cell-hour that declares a snow resistance without a
	 * conductive ground heat flux is fatal.  False leaves such cells on the soil branch
	 * and writes the snow diagnostics as missing, so the output shows where the branch
	 * did not run.
	 */
	public boolean snowSurfaceBranchStrict = true;
	/** True for the cell-hour currently being solved; set by the runner from the forcing. */
	public boolean snowBranchActive = false;
	/** The resistance for the cell-hour being solved, m2 K W-1; NaN when inactive. */
	public double snowThermalResistance = Double.NaN;
	/**
	 * Longwave emissivity of a snow surface.  The solver clamps emissivity to [0.8, 1.0],
	 * so this is passed at the call site instead of the soil's 0.96.
	 */
	public double snowEmissivity = 0.99;
	/**
	 * Sensitivity switch, default off: treat the vapour exchange at a MELTING snow
	 * surface as liquid water rather than ice.  It changes only the hours in which the
	 * surface is held at the melting point with a melt surplus, so the effect of the
	 * wet-snow assumption is exactly the hours in which it is made.  Sub-freezing hours
	 * stay on ice and the latent heat of sublimation either way.
	 */
	public boolean snowMeltSurfaceLiquid = false;

	/**
	 * Experiment 3B: resolve the pack as a layered transient medium that stores heat,
	 * instead of the pure resistance of Experiment 3A.  False reproduces 3A bit for bit.
	 * Requires the snow branch; on its own it does nothing.
	 */
	public boolean snowHeatStorage = false;
	/**
	 * Specific heat of ice, J kg-1 K-1.  The ONE new number the model receives for 3B.
	 * Setting it to zero recovers Experiment 3A, which is the limiting-case control.
	 */
	public double snowSpecificHeat = 2100.0;

	@Description("If true, the aerodynamic resistance of an EXPOSED ground or snow surface "
			+ "is computed from the surface's own roughness by the neutral logarithmic law, "
			+ "CLM 4.5 Tech Note eq. (5.56) with the stability functions zeroed, instead of the "
			+ "legacy 208/u.  208/u is not a generic resistance: it is the resistance of the "
			+ "FAO-56 reference crop, 0.12 m clipped grass with d = 2h/3, z_0m = 0.123h and "
			+ "z_0h = 0.1 z_0m at 2 m, and substituting those into the general law returns "
			+ "207.7, which is where the constant comes from.  With the option ON the legacy "
			+ "FAO-56 eq. 47 wind-height conversion is BYPASSED for this path and the native "
			+ "forcing wind is used at its own measurement height, because converting a 10 m "
			+ "wind to 2 m over grass and then applying a snow resistance to it places a grass "
			+ "wind profile above a snow surface.  Default false: legacy behaviour.")
	@In
	public boolean roughnessAerodynamicResistance = false;

	@Description("Momentum roughness length of exposed bare ground [m].  CLM 4.5 Tech Note, "
			+ "section 5.2, text immediately preceding eq. (5.79): 0.01 m for soil, glaciers "
			+ "and wetland.")
	@In
	@Unit("m")
	public double groundRoughnessMomentumSoil = 0.01;

	@Description("Momentum roughness length of an exposed snow surface [m].  CLM 4.5 as "
			+ "above: 0.0024 m for snow-covered surfaces.  Noah-MP Tech Note v0.2 eq. (2-6) "
			+ "uses 0.002 m and is the declared sensitivity - but Noah-MP also sets "
			+ "z_0h = z_0m, so that value must be used with the Zilitinkevich relation "
			+ "retained, never as a Noah-MP configuration.")
	@In
	@Unit("m")
	public double groundRoughnessMomentumSnow = 0.0024;

	@Description("Zero-plane displacement height for an exposed ground surface [m].  CLM 4.5 "
			+ "states d = 0 explicitly for these surfaces.")
	@In
	@Unit("m")
	public double groundDisplacementHeight = 0.0;

	@Description("von Karman constant used by the roughness-based resistance.  Kept at 0.41, "
			+ "NOT CLM's 0.4, so that under FAO-56 reference parameters the general law returns "
			+ "207.7 and therefore agrees with the legacy constant 208 to 0.162 per cent; that "
			+ "agreement is the only exact control the formulation has.  0.40 is the declared "
			+ "sensitivity and changes the resistance by 5.0 per cent.")
	@In
	@Unit("-")
	public double vonKarmanConstant = 0.41;

	@Description("Prefactor a of the interfacial-sublayer relation z_0h = z_0m exp(-a Re*^0.45), "
			+ "CLM 4.5 eq. (5.79), attributed there to Zilitinkevich (1970) and adopted by Zeng "
			+ "and Dickinson (1998).  The same prefactor and the same 0.45 exponent appear in "
			+ "CLM eq. (5.119) for the under-canopy bare transfer coefficient: they are two faces "
			+ "of one relation.")
	@In
	@Unit("-")
	public double roughnessSublayerCoefficient = 0.13;

	@Description("Kinematic viscosity of air used in the roughness Reynolds number [m2 s-1].  "
			+ "CLM 4.5 eqs. (5.79) and (5.119) hold it constant with no temperature dependence.")
	@In
	@Unit("m2 s-1")
	public double airKinematicViscosity = 1.5e-5;

	@Description("Height at which the forcing air temperature and humidity are valid [m].  "
			+ "CLM eq. (5.56) carries SEPARATE reference heights for momentum and heat, and this "
			+ "is the heat one.  The aerodynamic resistance is the resistance from the surface to "
			+ "a stated height and grows with it, so this is part of the definition and not a "
			+ "refinement.  DECLARED, not measured: the forcing records no reference height for "
			+ "air temperature and none exists anywhere else in the model, but the source variable "
			+ "is a screen-level reanalysis temperature, so 2 m is the defensible default.")
	@In
	@Unit("m")
	public double airTemperatureReferenceHeight = 2.0;

	@Description("Minimum admissible ratio of reference height to roughness length.  Below it "
			+ "the logarithmic profile is not defined and the evaluation is REFUSED rather than "
			+ "clamped, because a roughness length approaching the reference height means the "
			+ "surface description and the reference height are inconsistent.")
	@In
	@Unit("-")
	public double roughnessMinimumHeightRatio = 10.0;

	/**
	 * Commit 8.  Stability correction of the exposed-surface aerodynamic resistance,
	 * Louis (1979) on the bulk Richardson number between the surface and the wind
	 * reference height, evaluated at the trial surface temperature inside the soil/snow
	 * energy balance.  Off reproduces Commit 7 bit for bit.  Applied only where the
	 * roughness-based resistance is (aerodynamicRegime 1 or 2): the FAO 208/u resistance
	 * of the under-canopy path is not a similarity-theory resistance and has no Ri.
	 */
	@In
	public boolean stabilityCorrection = false;

	/** Stable-side cap on the bulk Richardson number; must be in (0, 0.2] for monotonicity. */
	@In
	@Unit("-")
	public double stabilityRichardsonCap = 0.2;

	/** Arm 8a: soil free-convection floor on the unstable side (Ts > Ta) only, no Louis correction. */
	@In
	public boolean freeConvectionOneSided = false;

	/** Apply the Louis correction on the stable side only; unstable side keeps the free-convection floor. */
	@In
	public boolean stabilityStableSideOnly = false;

	@Description("Snow density ceiling [kg m-3] used ONLY by the canopy-burial test, which is "
			+ "written in mass so that no snow density enters the model - the same reason the "
			+ "pack solver works in mass coordinate.  A canopy of height h is buried when "
			+ "SWE >= ceiling * h.  Evaluating with the HIGHEST admissible density makes the test "
			+ "conservative: it can only fail to declare exposure, never declare it wrongly.  "
			+ "600 kg m-3 is Jonas, Marty and Magnusson's own stated upper density bound.")
	@In
	@Unit("kg m-3")
	public double snowBurialDensityCeiling = 600.0;

	public boolean conductiveGroundHeatFlux = false;

	/**
	 * When the conduction term is on, refuse to run a cell whose reference
	 * temperature, reference depth or thermal conductivity is missing, instead of
	 * quietly leaving that cell on the prescribed flux.  A silent fallback would
	 * let a run come out half conductive and half legacy while every diagnostic
	 * still looked healthy.  Set false only for an explicit mixed diagnostic.
	 */
	public boolean conductiveGroundHeatFluxStrict = true;

	/** Give the soil surface a heat capacity and integrate its temperature in time. */
	public boolean prognosticSurfaceTemperature = false;

	/**
	 * Effective lumped thermal-layer thickness, m.  The heat capacity of a layer of
	 * this thickness is lumped onto the single surface temperature that the radiation,
	 * the sensible and the latent flux all see, so this is a reduced-order surface
	 * layer and not a spatially resolved soil slab.  That is why the conduction
	 * distance stays the reference depth rather than becoming reference depth minus
	 * half of this.  No default: required when the option is on, so a thickness is
	 * always a deliberate choice rather than an inherited one.
	 */
	public double surfaceThermalLayerThickness = Double.NaN;

	/*
	 * Evaluate the Jarvis temperature factor of the stomatal response at the LEAF
	 * temperature instead of the air temperature.  As shipped, EnvironmentalStress
	 * .computeTemperatureStress is called with the air temperature, while the leaf
	 * energy balance simultaneously solves for a leaf temperature that can be tens
	 * of kelvin higher: the two coupled equations then use different temperatures
	 * for the same leaf.  The consequence is self-reinforcing - cold air drives the
	 * factor to zero, transpiration switches off, the leaf heats, and the factor
	 * still sees the cold air, so it never re-opens.  The stomatal aperture of a
	 * leaf is set by conditions at the leaf, so air temperature is a proxy that is
	 * adequate only for a well-coupled leaf - which is exactly the assumption that
	 * fails here.  Which temperature the source formulation of this Jarvis factor
	 * intended has NOT been checked against the paper and is not claimed here.
	 * When true, the factor is recomputed at each
	 * trial leaf temperature inside the solver and multiplied by the other Jarvis
	 * factors, which makes the coupling self-limiting.  False, the default,
	 * reproduces the historical path exactly.
	 *
	 * jarvisTl / jarvisT0 / jarvisTh are mirrored by the runner from the values it
	 * gives the stress solver, so the two evaluations cannot diverge.  They are in
	 * degrees Celsius, as EnvironmentalStress expects.
	 */
	public boolean stomatalTemperatureAtLeafTemperature = false;
	public double jarvisTl = Double.NaN;
	public double jarvisT0 = Double.NaN;
	public double jarvisTh = Double.NaN;

	/*
	 * When true, the shortwave reaching the surface system is reduced by an observed
	 * broadband albedo (MCD43A3 blue-sky) supplied as the dynamic input
	 * "surface_albedo".  The canopy scattering coefficients in Leaf are the Ryu et
	 * al. (2011) PAR coefficients (leaf scattering 0.2, diffuse canopy reflection
	 * 0.036); applied to broadband shortwave they make the canopy absorb ~92 % of
	 * incoming SW, and the residual is handed to the soil, which has no albedo at
	 * all.  The resulting system albedo is ~1 % against 11-22 % measured at the
	 * ICOS towers.  This flag removes the reflected stream at the top of the
	 * canopy while preserving the model's own canopy/soil vertical distribution.
	 */
	public boolean useObservedAlbedo = false;

	/** Optional exact Stefan--Boltzmann leaf-temperature solve. False preserves legacy linearisation. */
	public boolean useNonlinearLeafEnergyBalance = false;

	/**
	 * Canopy longwave attenuation with depth.  The exact leaf energy balance
	 * scales longwave exchange by leaf area, which for a multi-layer canopy
	 * lets every unit of leaf area see the unattenuated sky.  When this switch
	 * is on, the radiating area of the canopy is capped at the bulk canopy
	 * emissivity 1 - exp(-k * LAI) and split between the sunlit and shaded
	 * classes in proportion to their leaf areas.  Convective and latent
	 * exchange keep the full leaf area; only longwave is attenuated.
	 * Default false reproduces the legacy behaviour exactly.
	 */
	public boolean useCanopyLongwaveAttenuation = false;

	/**
	 * Hemispherical extinction coefficient for longwave radiation through the
	 * canopy (-).  k = 1 corresponds to randomly oriented, non-clumped leaves
	 * and is the value used by the standard bulk-emissivity closure
	 * eps_c = 1 - exp(-LAI).
	 */
	public double longwaveExtinctionCoefficient = 1.0;

	/**
	 * Make the canopy-to-soil longwave stream use the SAME attenuation
	 * convention as the canopy's own longwave exchange.
	 *
	 * <p>As it stands the two layers disagree.  The canopy radiates over the
	 * bulk-emissivity area eps_c = 1 - exp(-longwaveExtinctionCoefficient *
	 * LAI) with the leaf emittance Leaf.longWaveEmittance, while
	 * PMEvaporationFromSoilCanopySolverMain forms the soil's downwelling
	 * stream with a transmissivity exp(-0.5 * LAI) - a hard-coded literal that
	 * is neither a parameter nor recorded in the output - an emissivity of
	 * 0.96, and a SIMPLE mean of the two leaf temperatures where the canopy's
	 * own streams are area-weighted.  The result is that the canopy's downward
	 * emission and the soil's received canopy emission are different
	 * quantities, so energy is lost between the layers.</p>
	 *
	 * <p>Measured at IT-BFt over the 948 analysed winter hours of 2019-2020,
	 * with the interlayer residual solved from the model's own reported canopy
	 * total so it does not depend on any assumed sunlit/shaded split: the
	 * canopy emits 175.36 W m-2 downward while the soil receives 105.70, an
	 * unclosed residual of 69.66 W m-2 (5th to 95th percentile 28.87 to 82.21,
	 * range 3.47 to 86.69).  Over the same hours the canopy branch loses 41.42
	 * W m-2 of net longwave against a soil branch of -44.69, the total
	 * longwave radiating area is 1.2076 where a consistent surface has 1.0,
	 * and the effective radiating temperature implied by the system outgoing
	 * longwave is warmer than every surface the model solved in 91.9 per cent
	 * of those hours, by 4.44 K on average.</p>
	 *
	 * <p>When true the soil's downwelling longwave becomes
	 * (1 - eps_c) * LW_down + eps_c * Leaf.longWaveEmittance * sigma * &lt;T^4&gt;,
	 * where &lt;T^4&gt; is the leaf-area-weighted fourth power of the sunlit and
	 * shaded leaf temperatures.  The fourth power is weighted, not the
	 * temperature, because that is what makes the interlayer residual
	 * identically zero rather than merely smaller.  This is a consistency
	 * repair, not a calibration: it was implemented without reference to any
	 * skill score, and it is expected to change the winter energy balance.</p>
	 *
	 * <p>SCOPE.  This closes the DOWNWARD direction only.  The canopy's
	 * incoming stream from below is still coded as a blackbody at AIR
	 * temperature rather than the solved soil emission; measured on the same
	 * hours that makes the canopy over-receive by 7.21 W m-2 per unit area,
	 * 3.88 after area weighting, which reduces its loss and therefore acts
	 * against the excess rather than causing it.  It is left untouched so that
	 * this option remains a single-factor change.  The option also requires
	 * useCanopyLongwaveAttenuation, because without it the canopy radiates
	 * over the full leaf area and no transmissivity is defined that would be
	 * consistent with it.</p>
	 *
	 * <p>Default false reproduces the legacy behaviour exactly.</p>
	 */
	public boolean consistentCanopySoilLongwave = false;
	
	@Description("Leaf scattering coefficient for PAR σPAR")
	public double leafScatteringCoefficient = 0.2;
	
	@Description("Canopy reflectance for diffuse PAR ρcdP")
	public double canopyReflectionCoefficientDiffuse = 0.036;
	
	@Description("Soil reflectance for PAR ρsP")
	public double soilReflectance = 0.11; // Derived from [Sellers et al., 1996] except for WSA, SAV, BSV and OSH [Asner et al., 1998; Roberts et al., 1993]. 
	
	@Description("Extinction coefficient for longwave radiation k'L")
	public double extinctionCoefficientLongRadiation = 0.78; // [Goudriaan, 1977]
	
	@Description("Emissivity of the leaf ɛl")
	public double leafEmissivity = 0.98; 
	
	@Description("Emissivity of the soil ɛs")
	public double soilEmissivity = 0.94; 
	
	public double defaultRootDepth = 0.5;
	
	public double defaultCanopyHeigth = 0.3;
	
	public double defaultAssimilationRate = 0.5;
	
	
}
