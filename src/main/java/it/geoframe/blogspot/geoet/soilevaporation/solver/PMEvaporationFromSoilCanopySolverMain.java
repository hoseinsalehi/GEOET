package it.geoframe.blogspot.geoet.soilevaporation.solver;

import oms3.annotations.Author;
import oms3.annotations.Description;
import oms3.annotations.Execute;
import oms3.annotations.In;
import oms3.annotations.Keywords;
import oms3.annotations.Label;
import oms3.annotations.License;
import oms3.annotations.Name;
import oms3.annotations.Out;
import oms3.annotations.Status;
import oms3.annotations.Unit;
import it.geoframe.blogspot.geoet.data.Parameters;
import it.geoframe.blogspot.geoet.data.ProblemQuantities;
import it.geoframe.blogspot.geoet.data.WindProfile;
import it.geoframe.blogspot.geoet.soilevaporation.methods.SoilEnergyBalanceSolver;

//import java.util.Arrays;

import it.geoframe.blogspot.geoet.inout.*;
//import it.geoframe.blogspot.geoet.prospero.data.*;
import it.geoframe.blogspot.geoet.penmanmonteithfao.*;


@Description("The Penman Monteith model for computing actual evaporation from soil considering the radiation incident the soil from the Prospero model")

@Author(name = "Concetta D'Amato and Riccardo Rigon", contact = "concetta.damato@unitn.it")
@Keywords("Evaporation from soil")
@Label("")
@Name("")
@Status(Status.CERTIFIED)
@License("General Public License Version 3 (GPLv3)")
public class PMEvaporationFromSoilCanopySolverMain {
	
	@Description("Water stress factor for the Evaporation layer")
	@In
	@Unit("-")
	public double evaporationStressWater;

	@Description("Multiplier for effective soil evaporation resistance; values greater than 1 reduce soil evaporation.")
	@In
	@Unit("-")
	public double soilEvaporationResistanceMultiplier = 1.0;

	@Description("If true, add a Sellers (1992) soil-surface resistance r_ss = exp(8.206 - 4.255*theta/thetaS) to the PM denominator.")
	@In
	public boolean useSellersSoilResistance = false;

	@Description("How Sellers resistance enters the PM denominator: replacement or additive.")
	@In
	public String sellersResistanceCoupling = "replacement";

	@Description("Saturated soil water content (porosity) for the cell; used only when useSellersSoilResistance is true.")
	@In
	@Unit("-")
	public double soilThetaSaturation = -9999.0;

	/**
	 * Experiment 5 master switch.  Off reproduces Commit 6 bitwise: no Supply object is
	 * built and the solver takes the overload that passes null.
	 *
	 * <p>What this adds in its default form is ONE thing, and it is a conservation
	 * statement rather than a parameterisation: the latent flux may not remove more water
	 * in a step than the evaporating surface layer holds.  Prospero already limits soil
	 * evaporation by supply through the Sellers resistance above, so an efficiency stacked
	 * on top of that would count the drying twice.
	 */
	@Description("Bound the soil latent flux by the water the evaporating surface layer can supply.")
	@In
	public boolean supplyLimitedSoilEvaporation = false;

	/**
	 * Arm 5A: the CLM 4.5 eq. (5.76) efficiency REPLACES the Sellers resistance, so the two
	 * sourced supply laws can be compared like for like.  Measured at the six validation
	 * cells, beta alone passes 1.55 to 2.79 times as much soil evaporation as Sellers alone,
	 * because the median relative saturation there is only 0.44 to 0.60.
	 */
	@Description("Use the CLM beta efficiency INSTEAD of the Sellers surface resistance (arm 5A).")
	@In
	public boolean supplyBetaReplacesSellers = false;

	/**
	 * Arm 5C, present only so that a known error can be measured and reported.  Sellers and
	 * beta together double-count the drying: at IT-Arz the product of the two reductions is
	 * 0.178, an 82 per cent cut in soil evaporation, which is the magnitude for which the
	 * Lehmann-Or route was rejected.  Never enable this in a production run.
	 */
	@Description("Permit the demonstrably wrong stacked form, Sellers AND beta together (arm 5C).")
	@In
	public boolean allowStackedSupplyLimitation = false;

	/**
	 * Thickness of the evaporating surface layer, m.  A declared discretisation choice with
	 * a citation, CLM 4.5 Table 6.1 layer one, and NOT a physical property of the soil.  It
	 * enters only the mass bound and the storage timescale; beta is thickness-free because
	 * it is a function of a water CONTENT ratio.
	 */
	@Description("Thickness of the evaporating surface layer, m; a declared discretisation choice.")
	@In
	@Unit("m")
	public double surfaceEvaporativeLayerThickness = 0.0175;

	@Description("Topsoil field capacity for the cell, m3 m-3; the denominator of the CLM beta.")
	@In
	@Unit("-")
	public double soilFieldCapacityTopsoil = -9999.0;

	@Description("Topsoil wilting point for the cell, m3 m-3; lower bound of the evaporable water when supplyAboveWiltingPoint is true.")
	@In
	@Unit("-")
	public double soilWiltingPointTopsoil = Double.NaN;

	@Description("v1.0.1: count only the water above the topsoil wilting point as available to soil evaporation, the same lower bound below which the soil column (WHETGEO-1D) does not release water. False reproduces v1.0.")
	@In
	public boolean supplyAboveWiltingPoint = false;

	@Description("Depth of the soil-temperature reference used by the conduction term, m.")
	@In
	@Unit("m")
	public double soilReferenceDepth = Double.NaN;

	@Description("Bulk thermal conductivity of the layer between the surface and the reference depth.")
	@In
	@Unit("W m-2 K-1 m")
	public double soilThermalConductivity = Double.NaN;

	/**
	 * Volumetric heat capacity of the surface layer, J m-3 K-1, static per cell.  A
	 * time-varying value on the input series wins over this, exactly as it does for the
	 * thermal conductivity.
	 */
	@In
	public double soilVolumetricHeatCapacity = Double.NaN;

	/**
	 * Surface temperature at the end of the previous step for THIS cell and THIS tile,
	 * K.  Non-finite means no state was carried, which is a cold start: the step is
	 * solved stationary and the storage flux is exactly zero, so the first hour of a
	 * cold-started run contains no spurious pulse.
	 */
	@In
	public double previousSurfaceTemperature = Double.NaN;
	/**
	 * Layer masses of the snowpack carried in from the previous timestep, kg m-2, top
	 * first; null when there is no carried pack.  With
	 * {@link #previousSnowLayerTemperature} this is the whole 3B state.
	 */
	public double[] previousSnowLayerMass = null;
	/** Layer temperatures carried in from the previous timestep, K, top first; null when none. */
	public double[] previousSnowLayerTemperature = null;

	@Description("If true, keep the negative (condensation) part of the raw soil evaporation instead of clamping it to zero, so dew and frost deposition enter the flux and the soil branch of the system energy balance closes.")
	@In
	public boolean allowSoilCondensation = false;

	@Description("If true, suppress soil evaporation when the AIR temperature is at or below 0 C. The trigger is input.airTemperatureC, NOT the solved soil surface temperature: the two differ often, so the set of gated hours is not the set of hours with frozen ground, and any description of this option in a methods section must say air temperature. Measured on the 300-cell sample for 2013: the gate changes 315,057 of the 315,057 cell-hours with air at or below 0 C and exactly zero hours above it. With frostGatePreSolve the suppression is applied by raising the surface resistance before the soil energy balance is solved, so energy is re-partitioned rather than deleted.")
	@In
	public boolean frostGateSoilEvaporation = false;

	@Description("If true, the frost gate removes the latent pathway BEFORE the soil energy balance is solved, by raising the surface resistance, so the solver re-partitions the energy into sensible heat and longwave emission. The default (false) keeps the historical post-solve path, which zeroes the flux after the solve and therefore leaves that energy in no term at all: measured 2026-09-07 as a system energy residual of up to 99 W m-2 RMS and 539 W m-2 peak on cold, high-elevation, bare and open-water cells, with a strongly positive mean, while soilEnergyResidual stayed at numerical precision. Same defect class as the post-solve snow gate.")
	@In
	public boolean frostGatePreSolve = false;

	/** Surface resistance standing in for a frozen, evaporation-free surface. Large
	 *  enough that latent heat is negligible against ra (which is at most ~2080 s/m),
	 *  finite so that the bisection balance stays well defined. */
	private static final double FROST_GATE_SURFACE_RESISTANCE = 1.0e8;

	public boolean useSoilEnergyBalance = false;

	/** True when this tile is open water; set by the runner from the tile kind. */
	public boolean openWaterTile = false;

	/** True when this tile is the non-vegetated (bare) class; set by the runner from the
	 *  tile kind.  Note that in the accepted configuration urbanZeroTileFallback is
	 *  false, so urban cells carry NO tiles at all and cannot reach this flag. */
	public boolean bareTile = false;

	/** True for the sealed urban tile (2026-11-20): no soil, evaporation only from the surface-water
	 *  store urbanStoreMm, roughness urbanRoughnessMomentum, conduction through urbanThermalConductivity. */
	public boolean urbanTile = false;
	/** Water on the sealed surface available this step, mm (carried store + this hour's rain). */
	public double urbanStoreMm = 0.0;
	/** Momentum roughness length of the sealed tile, m. */
	public double urbanRoughnessMomentum = 0.5;
	/** Bulk thermal conductivity of the paved layer above the reference depth, W m-1 K-1. */
	public double urbanThermalConductivity = 1.1;

	@Description("Multiplier on the under-canopy soil-surface wind speed (windSoil) used only inside this solver; values below 1 weaken aerodynamic transfer from the soil surface and reduce under-canopy soil evaporation. Does not affect bare-soil or open-water evaporation, transpiration, or the meteorological wind forcing.")
	@In
	@Unit("-")
	public double underCanopySoilWindFactor = 1.0;
	
	//@In
	//public boolean useEvaporationWaterStress=false;
	
	//@In public double canopyHeight;
	
	//@In public String typeOfCanopy;
	
	
	double nullValue = -9999.0;
	
	
	
	@In 
	public boolean  doProcess4;
	
	@Out 
	public boolean  doProcess5;

	
	@Description("The Evaporation.")
	@Unit("mm h-1")
	@Out
	public double evaporation;
	
	/*@Description("The Transpiration.")
	@Unit("mm h-1")
	@Out
	public double transpiration;*/
	
	


	
	// METHODS FROM CLASSES		
	PenmanMonteithFAOModel soilevaporation 		= new PenmanMonteithFAOModel();
	WindProfile windAtSoil = new WindProfile();

	private Parameters parameters;	
	private ProblemQuantities variables;
	private InputTimeSeries input;
	
	
	@Execute
	public void process() throws Exception {
		System.out.print("\n\nStart PMEvaporationFromSoilSolverMain");

		parameters = Parameters.getInstance();
		variables = ProblemQuantities.getInstance();
		input = InputTimeSeries.getInstance();
		
		input.airTemperatureC = input.airTemperature - 273.15;
				
//////////// Evaporation from Soil //////////////////

		variables.windSoil = windAtSoil.computeWindProfile(input.windVelocity, 0.2);

			// Under-canopy soil wind factor: scales ONLY the soil-surface wind seen by this
			// under-canopy solver. variables.windSoil (the shared singleton) is left untouched,
			// and the bare-soil solver recomputes windSoil independently, so bare-soil and
			// open-water evaporation are unaffected. Default 1.0 => no-op.
			// Vegetated-only by construction: this runner routes bare-soil and open-water
			// tiles (LAI==0) through this same solver, so gate on input.leafAreaIndex>0 to
			// leave bare-soil / open-water evaporation byte-identical to baseline.
			double windFactor = (Double.isFinite(underCanopySoilWindFactor) && underCanopySoilWindFactor > 0.0
					&& input.leafAreaIndex > 0.0)
					? underCanopySoilWindFactor : 1.0;
			double windSoilEffective = variables.windSoil * windFactor;

        //soilevaporation.setNumber(input.airTemperatureC, input.atmosphericPressure, variables.incidentSolarRadiationSoil, input.relativeHumidity, input.soilFlux, variables.windSoil);
		//variables.fluxEvaporation = soilevaporation.doET(variables.windSoil, variables.incidentSolarRadiationSoil)* parameters.latentHeatEvaporation / 86400 * evaporationStressWater; // --> W/m2
		//variables.evaporation = variables.fluxEvaporation * (input.time / parameters.latentHeatEvaporation); // --> mm/time
		
		double evaporationResistanceMultiplier = (soilEvaporationResistanceMultiplier > 0)
				? soilEvaporationResistanceMultiplier : 1.0;

		// Sellers (1992) soil-surface resistance: r_ss = exp(8.206 - 4.255 * theta/thetaS) [s/m],
		// added to the PM denominator via doETWithSurfaceResistance. thetaS comes from the
		// per-cell van Genuchten saturated water content read by the runner.
		double soilSurfaceResistance = 0.0;
		// Arm 5A replaces this law with the CLM efficiency, so it must be SUPPRESSED rather
		// than left in place: the two are alternative statements of the same physics and
		// running both is the documented 5C error.
		final boolean sellersActive = useSellersSoilResistance && soilThetaSaturation > 0.0
				&& !(supplyLimitedSoilEvaporation && supplyBetaReplacesSellers);
		if (sellersActive) {
			soilSurfaceResistance = computeSellersSurfaceResistance(input.soilMoisture, soilThetaSaturation);
		}
		// Written out from here on.  See ProblemQuantities.soilSurfaceResistance for why.
		// MISSING rather than zero when arm 5A has replaced the law: a reader plotting a
		// column of zeros would otherwise read them as a saturated soil, which is the one
		// other way this resistance can be small.
		variables.soilSurfaceResistance = sellersActive ? soilSurfaceResistance : Double.NaN;

		variables.evaporationRaw = soilevaporation.doETWithSurfaceResistanceRaw(
				windSoilEffective, variables.incidentSolarRadiationSoil, soilSurfaceResistance,
				sellersResistanceCoupling)
				* evaporationStressWater / evaporationResistanceMultiplier; // --> mm/time
		variables.condensationPotential = Math.max(0.0, -variables.evaporationRaw);
		// allowSoilCondensation keeps the negative part.  The clamp is the soil branch
		// of system_energy_balance_residual: the solver returns a latent heat that the
		// surface RECEIVES, and discarding it removes that energy from the budget
		// without giving it to any other term.  Keeping it makes the flux negative,
		// which is dew or frost deposition and is what the towers measure at night.
		variables.evaporation = allowSoilCondensation
			? variables.evaporationRaw : Math.max(0.0, variables.evaporationRaw);
		// Reset every timestep: ProblemQuantities is reused, so a stale melt term from
		// a previous hour would otherwise be carried into the system budget.
		variables.soilMeltEnergy = 0.0;
		// ProblemQuantities is a reused singleton: reset the ground heat flux every
		// timestep for the same reason soilMeltEnergy is reset above.  The prescribed
		// forcing value is the correct default - it is what the solver is handed, and
		// it is what the legacy non-energy-balance path uses.
		variables.soilStorageFlux = input.soilFlux;
		variables.soilSurfaceMinusReference = Double.NaN;
		variables.soilGroundConductance = Double.NaN;
		// Reset for the same reason as soilMeltEnergy above: ProblemQuantities is reused.
		variables.soilSurfaceHeatStorage = Double.NaN;
		// Experiment 5 diagnostics, reset for the same reason: they are written only inside
		// the energy-balance branch, so a stale value from a previous cell-tile would
		// otherwise be recorded against this one.
		variables.soilSupplyResistance = Double.NaN;
		variables.soilSupplyBeta = Double.NaN;
		variables.soilSupplyStorage = Double.NaN;
		variables.soilSupplyMassLimited = Double.NaN;
		variables.soilSurfaceTemperaturePrevious = Double.NaN;
		// Snow-branch diagnostics, reset every timestep for the same reason.  All four
		// stay missing wherever the branch is inactive, which is how the output records
		// the diagnostic activation mask.
		variables.snowSurfaceTemperature = Double.NaN;
		// Experiment 3B diagnostics, reset for the same reason.  The two ARRAYS matter
		// most: a stale profile left on the singleton would be stored against the next
		// cell-tile's key and silently become its carried state.
		variables.snowStorageFlux = Double.NaN;
		variables.snowBaseHeatFlux = Double.NaN;
		variables.snowLayerCount = Double.NaN;
		variables.snowSubSteps = Double.NaN;
		variables.snowEnthalpy = Double.NaN;
		variables.snowLayerMass = null;
		variables.snowLayerTemperature = null;
		variables.snowPackHeatFlux = Double.NaN;
		variables.snowThermalResistanceUsed = Double.NaN;
		variables.snowLatentHeatFlux = Double.NaN;
		// Commit 8 diagnostics, reset for the same reason.
		variables.surfaceAerodynamicResistanceNeutral = Double.NaN;
		variables.surfaceBulkRichardson = Double.NaN;
		variables.surfaceStabilityFactor = Double.NaN;
		variables.snowSublimationMm = Double.NaN;
		variables.soilLatentHeatUsed = parameters.latentHeatEvaporation;
		// Conduction term, off unless the option is on AND the cell carries both a
		// finite conductivity and a positive reference depth.  NaN conductance makes
		// the solver fall back to the prescribed flux, so a partially supplied cell
		// keeps the legacy behaviour rather than silently using half a formulation.
		double groundConductance = Double.NaN;
		double groundReferenceK = Double.NaN;
		// A time-varying conductivity wins over the static per-cell value, so a
		// moisture-dependent parameterisation can be evaluated outside the model and
		// supplied hour by hour without changing anything here.
		final double conductivity = urbanTile ? urbanThermalConductivity : Double.isFinite(input.soilThermalConductivityDynamic)
				? input.soilThermalConductivityDynamic : soilThermalConductivity;
		if (parameters.conductiveGroundHeatFlux && useSoilEnergyBalance && !openWaterTile) {
			final boolean haveK = Double.isFinite(conductivity) && conductivity > 0.0;
			final boolean haveL = Double.isFinite(soilReferenceDepth) && soilReferenceDepth > 0.0;
			final boolean haveTg = Double.isFinite(input.soilReferenceTemperature);
			/*
			 * The two STATIC fields are the declaration: a cell carrying a conductivity
			 * and a reference depth is one the author of the static input decided to run
			 * conductively.  A cell without them stays on the prescribed flux, and says
			 * so in the output - soil_ground_conductance is written as missing there, so
			 * which cells are conductive is visible in every file rather than inferred.
			 * This is needed, not a convenience: the observation network is heterogeneous
			 * (no month has a measured soil temperature at all six validation towers), so
			 * a run that demanded every cell be conductive could not be made at all.
			 *
			 * What must never be silent is a cell that WAS declared conductive losing its
			 * driver, because that is a gap inside the experiment rather than a decision
			 * about its scope.  That case is fatal under strict mode.
			 */
			if (haveK && haveL && haveTg) {
				groundConductance = conductivity / soilReferenceDepth;
				groundReferenceK = input.soilReferenceTemperature;
				variables.soilGroundConductance = groundConductance;
			} else if (haveK && haveL && parameters.conductiveGroundHeatFluxStrict) {
				throw new IllegalStateException("conductive ground heat flux: this cell carries a "
						+ "thermal conductivity (" + conductivity + " W m-1 K-1) and a reference "
						+ "depth (" + soilReferenceDepth + " m), so it is declared conductive, but "
						+ "its reference temperature is " + input.soilReferenceTemperature
						+ ". Supply the missing hours, restrict the run to the period the "
						+ "measurement covers, or set conductiveGroundHeatFluxStrict=false for an "
						+ "explicitly mixed diagnostic run.");
			}
		}
		/*
		 * Prognostic surface heat capacity.  Like the conduction term, the STATIC field is
		 * the declaration: a cell carrying a volumetric heat capacity, with a thickness
		 * configured on the run, is one that integrates its surface temperature.  A cold
		 * start - no previous temperature - leaves the capacity out of this step entirely,
		 * so the storage flux is exactly 0.0 and the first hour reproduces the stationary
		 * solve rather than emitting a pulse against an invented starting temperature.
		 */
		double arealHeatCapacity = Double.NaN;
		if (parameters.prognosticSurfaceTemperature && useSoilEnergyBalance && !openWaterTile) {
			final double cv = Double.isFinite(input.soilVolumetricHeatCapacityDynamic)
					? input.soilVolumetricHeatCapacityDynamic : soilVolumetricHeatCapacity;
			final double d = parameters.surfaceThermalLayerThickness;
			if (!Double.isFinite(cv)) {
				/*
				 * Fail rather than run without the capacity.  A missing C_v would silently
				 * reproduce the non-capacitive solve while the output attributes claimed the
				 * prognostic surface was on, which is the worst of both: no new physics and
				 * no way to tell from the file.  An explicit zero is still allowed, because
				 * that is the control that proves the new term is the only difference.
				 */
				throw new IllegalStateException("prognostic surface temperature is on but this "
						+ "cell has no volumetric heat capacity: supply "
						+ "soil_volumetric_heat_capacity as a static field or "
						+ "soil_volumetric_heat_capacity_dynamic as a time-varying one. Pass an "
						+ "explicit zero for the zero-capacity control.");
			}
			if (cv > 0.0 && Double.isFinite(d) && d > 0.0
					&& Double.isFinite(previousSurfaceTemperature)) {
				arealHeatCapacity = cv * d;
				variables.soilSurfaceTemperaturePrevious = previousSurfaceTemperature;
			}
		}
		if (useSoilEnergyBalance) {
			// Pre-solve frost gate: remove the latent pathway INSIDE the solve by raising the
				// surface resistance, so the solver re-partitions the energy into sensible heat
				// and longwave emission instead of the flux being deleted afterwards.
				// Diagnostic snow activation: the branch is used only where the master switch
			// is on AND the forcing supplies a finite positive resistance for this
			// cell-hour.  Nothing here converts snow water equivalent into a depth: the
			// mask and the resistance arrive together in one field.
			// The pack resistance is in SERIES with the soil conduction, so the snow branch
			// can only run where conduction is declared for the cell-hour.  That is the
			// same two-level guard the conduction itself uses: a cell without the
			// declaration stays on the legacy path.  Under the strict default the
			// contradiction - snow declared where conduction is not - is fatal, because
			// silently running a soil branch under a declared snowpack is exactly the
			// defect the branch exists to remove.
			final boolean snowDeclared = parameters.snowSurfaceBranch
					&& Double.isFinite(input.snowThermalResistance)
					&& input.snowThermalResistance > 0.0
					&& !openWaterTile;
			final boolean conductionAvailable = Double.isFinite(groundConductance)
					&& groundConductance > 0.0 && Double.isFinite(groundReferenceK);
			if (snowDeclared && !conductionAvailable && parameters.snowSurfaceBranchStrict) {
				throw new IllegalStateException(String.format(
						"snow_thermal_resistance = %.6g m2 K W-1 was supplied for this cell-hour "
						+ "but the conductive ground heat flux is not available here "
						+ "(conductance %s, reference temperature %s). The pack resistance is in "
						+ "series with the soil conduction, so the snow branch cannot run. Either "
						+ "supply the conduction declaration for every snow-covered cell, or pass "
						+ "--snow-surface-branch-strict false to leave such cells on the soil "
						+ "branch - in which case snow_thermal_resistance is written as missing "
						+ "there, so the output records that the branch did not run.",
						input.snowThermalResistance,
						Double.isFinite(groundConductance) ? String.format("%.4g", groundConductance) : "missing",
						Double.isFinite(groundReferenceK) ? String.format("%.4g", groundReferenceK) : "missing"));
			}
			final boolean snowBranch = snowDeclared && conductionAvailable;
			final double snowResistance = snowBranch ? input.snowThermalResistance : Double.NaN;
			// A snow surface is a free ice surface: the only resistance is aerodynamic.
			// The frost gate is the ALTERNATIVE treatment of the same flux - it removes
			// the latent pathway by raising this resistance - so applying both would
			// delete the sublimation the branch exists to compute.  Where the branch is
			// active the gate is therefore suppressed, and the phase does the work.
			double gatedSurfaceResistance = snowBranch
					? 0.0
					: ((frostGatePreSolve && frostGateSoilEvaporation && input.airTemperatureC <= 0.0)
						? FROST_GATE_SURFACE_RESISTANCE : soilSurfaceResistance);
			// Sealed surface: free water while the store holds any, no latent pathway when it is
			// dry (the same finite blocking resistance the frost gate uses).
			if (urbanTile && !snowBranch) {
				gatedSurfaceResistance = (urbanStoreMm > 0.0 && gatedSurfaceResistance < FROST_GATE_SURFACE_RESISTANCE)
						? 0.0 : FROST_GATE_SURFACE_RESISTANCE;
			}
				double tc = 0.5 * (variables.leafTemperatureSun + variables.leafTemperatureShade);
			if (!Double.isFinite(tc) || tc < 150.0) tc = input.airTemperature;
			double tau = Math.exp(-0.5 * Math.max(0.0, input.leafAreaIndex));
			double lw = tau * input.longWaveRadiation + (1.0 - tau) * 0.96 * parameters.stefanBoltzmannConstant * Math.pow(tc, 4);
			// Consistency repair, off by default.  The two lines above use a
			// transmissivity exp(-0.5*LAI), an emissivity 0.96 and a simple mean of the
			// leaf temperatures, none of which match the convention the canopy itself
			// radiates with - see Parameters.consistentCanopySoilLongwave for the
			// measured 69.66 W m-2 that is lost between the layers as a result.  When
			// the option is on, the stream is rebuilt from the SAME bulk emissivity,
			// the SAME leaf emittance and the SAME leaf-area weighting the canopy uses,
			// so that what the soil receives is exactly what the canopy emitted
			// downward.  The fourth power is area-weighted, not the temperature,
			// because only that makes the residual identically zero.
			if (parameters.consistentCanopySoilLongwave && parameters.useCanopyLongwaveAttenuation) {
				final double laiLw = variables.areaCanopySun + variables.areaCanopyShade;
				final double tSun = variables.leafTemperatureSun;
				final double tShade = variables.leafTemperatureShade;
				if (laiLw > 0.0 && Double.isFinite(tSun) && Double.isFinite(tShade)
						&& tSun > 150.0 && tShade > 150.0) {
					final double epsCanopy =
							1.0 - Math.exp(-parameters.longwaveExtinctionCoefficient * laiLw);
					final double t4Weighted =
							(variables.areaCanopySun * Math.pow(tSun, 4)
							+ variables.areaCanopyShade * Math.pow(tShade, 4)) / laiLw;
					tau = 1.0 - epsCanopy;
					lw = tau * input.longWaveRadiation
							+ epsCanopy * it.geoframe.blogspot.geoet.transpiration.data.Leaf.getInstance().longWaveEmittance
							* parameters.stefanBoltzmannConstant * t4Weighted;
				}
			}
			// 208/u is the FAO-56 aerodynamic resistance of the clipped-grass reference
			// surface and expects the REFERENCE wind, not a 0.2 m value; see
			// Parameters.soilResistanceAtReferenceWind for the measured consequence.  The
			// wind handed to the solver itself is deliberately left as windSoilEffective:
			// the solver never reads that argument (its coefficient helper takes only ra),
			// so this is the single lever, and keeping the argument unchanged makes the
			// control exact.  The under-canopy factor is applied to both forms so that
			// attenuation is preserved either way.
			final double raWind = parameters.soilResistanceAtReferenceWind
					? input.windVelocity * windFactor
					: windSoilEffective;
			double ra = 208.0 / Math.max(0.1, raWind);
			variables.aerodynamicRegime = 0.0;
			variables.surfaceRoughnessMomentum = Double.NaN;
			variables.surfaceRoughnessHeat = Double.NaN;
			variables.surfaceFrictionVelocity = Double.NaN;
			SoilEnergyBalanceSolver.Stability stability = null;
			/*
			 * ROUGHNESS-BASED AERODYNAMIC RESISTANCE FOR AN EXPOSED SURFACE.
			 *
			 * Scope is deliberately narrow.  An exposed surface is a bare tile, or a
			 * vegetated tile whose canopy the snow has BURIED - the burial test is in
			 * mass, so no snow density enters here.  Open water keeps the legacy
			 * resistance even though its latent flux reads ra (see the prescribed-skin
			 * branch below), because water roughness is a sea-state problem and a third
			 * formulation; an unburied canopy keeps it because the correct law there is a
			 * ground-to-canopy-air resistance, which needs a canopy air node this model
			 * does not have.  Both exclusions are visible in aerodynamicRegime = 0.
			 */
			if (parameters.roughnessAerodynamicResistance && !openWaterTile) {
				final boolean buriedCanopy = it.geoframe.blogspot.geoet.soilevaporation.methods
						.SurfaceAerodynamicResistance.canopyBuried(input.snowWaterEquivalent,
								input.canopyHeight, parameters.snowBurialDensityCeiling);
				final boolean exposed = bareTile || urbanTile || buriedCanopy;
				final boolean snowSurface = buriedCanopy
						|| (Double.isFinite(input.snowWaterEquivalent)
								&& input.snowWaterEquivalent > 0.0);
				if (exposed) {
					final double zM = Double.isFinite(input.windMeasurementHeight)
							&& input.windMeasurementHeight > 0.0
									? input.windMeasurementHeight
									: parameters.airTemperatureReferenceHeight;
					final double roughness = snowSurface
							? parameters.groundRoughnessMomentumSnow
							: (urbanTile ? urbanRoughnessMomentum : parameters.groundRoughnessMomentumSoil);
					final double nativeWind = Double.isFinite(input.windVelocityNative)
							&& input.windVelocityNative > 0.0
									? input.windVelocityNative
									: input.windVelocity;
					final it.geoframe.blogspot.geoet.soilevaporation.methods
							.SurfaceAerodynamicResistance.Result aero =
							it.geoframe.blogspot.geoet.soilevaporation.methods
									.SurfaceAerodynamicResistance.evaluate(
											Math.max(0.1, nativeWind * windFactor), zM,
											parameters.airTemperatureReferenceHeight,
											parameters.groundDisplacementHeight, roughness,
											parameters.vonKarmanConstant,
											parameters.roughnessSublayerCoefficient,
											parameters.airKinematicViscosity,
											parameters.roughnessMinimumHeightRatio);
					ra = aero.resistance;
					variables.surfaceRoughnessMomentum = aero.roughnessMomentum;
					variables.surfaceRoughnessHeat = aero.roughnessHeat;
					variables.surfaceFrictionVelocity = aero.frictionVelocity;
					variables.aerodynamicRegime = snowSurface ? 2.0 : 1.0;
					/*
					 * Commit 8.  The correction rides on the similarity-theory resistance only:
					 * it needs the log profile (aero.logMomentum) and the wind at a known
					 * height, both of which exist here and nowhere else in the model.
					 */
					if (parameters.stabilityCorrection) {
						// Wind at z_u (the forcing's own height), temperature at z_t (the 2 m
						// reference): the two heights enter the Richardson number explicitly.
						stability = new SoilEnergyBalanceSolver.Stability(
								zM - parameters.groundDisplacementHeight,
								Math.max(0.1, nativeWind * windFactor),
								parameters.airTemperatureReferenceHeight - parameters.groundDisplacementHeight,
								aero.logMomentum,
								parameters.vonKarmanConstant, parameters.stabilityRichardsonCap,
								parameters.stabilityStableSideOnly);
					}
				}
			}
			variables.surfaceAerodynamicResistance = ra;
			variables.surfaceAerodynamicResistanceNeutral = ra;
			// The cap is offered to the solver only when the diagnostic is on AND the
			// forcing says this cell is snow-covered this hour.  An open-water tile is
			// excluded below by its own prescribed-skin branch, which takes precedence.
			// With the snow branch active the melting-point cap is always offered: a snow
			// surface cannot exceed 0 C, and the existing mechanism already routes the
			// surplus to an explicit melt term that closes the budget.
			final boolean snowCap = (parameters.snowSurfaceEnergyDiagnostic
					&& parameters.snowSurfaceActive) || snowBranch;
			// ICE throughout the snow branch, which fixes the saturation vapour pressure
			// over ice and the latent heat of sublimation from one place.  LIQUID
			// reproduces every historical run.
			final SoilEnergyBalanceSolver.SurfacePhase surfacePhase = snowBranch
					? SoilEnergyBalanceSolver.SurfacePhase.ICE
					: SoilEnergyBalanceSolver.SurfacePhase.LIQUID;
			final double surfaceEmissivity = snowBranch ? parameters.snowEmissivity : 0.96;
			final boolean liquidAtMelt = snowBranch && parameters.snowMeltSurfaceLiquid;
			// Experiment 3B: the pack becomes a layered transient medium.  Everything it
			// needs is already here - the mass from the forcing SWE and the single
			// product k rho = SWE / R_snow - so no density and no new forcing field
			// enter the model.  With the option off, pack stays null and the call below
			// is the Experiment 3A call unchanged.
			it.geoframe.blogspot.geoet.soilevaporation.methods.SnowPackThermalState pack = null;
			double snowConductivityDensity = 0.0;
			double snowFreshEnthalpy = 0.0, snowRemovedEnthalpy = 0.0;
			if (snowBranch && parameters.snowHeatStorage) {
				final double swe = input.snowWaterEquivalent;
				if (!(Double.isFinite(swe) && swe > 0.0)) {
					throw new IllegalStateException(String.format(java.util.Locale.ROOT,
							"--snow-heat-storage needs the pack MASS and the forcing gave a snow "
							+ "water equivalent of %s where a thermal resistance of %.4g was "
							+ "supplied. The layered pack is solved in mass coordinate, so the "
							+ "two must be present together.", String.valueOf(swe), snowResistance));
				}
				snowConductivityDensity = it.geoframe.blogspot.geoet.soilevaporation.methods
						.SnowPackThermalState.conductivityDensity(swe, snowResistance);
				final double dampingMass = it.geoframe.blogspot.geoet.soilevaporation.methods
						.SnowPackThermalState.dampingMass(snowConductivityDensity,
								parameters.snowSpecificHeat > 0.0 ? parameters.snowSpecificHeat : 2100.0);
				final double[] grid = it.geoframe.blogspot.geoet.soilevaporation.methods
						.SnowPackThermalState.buildGrid(swe, dampingMass);
				final double[] profile;
				if (previousSnowLayerMass != null && previousSnowLayerTemperature != null
						&& previousSnowLayerMass.length > 0) {
					// Fresh mass enters at the current top-layer temperature: the model has
					// no information about the falling snow and its own surface is the only
					// proxy that needs no new input.
					final it.geoframe.blogspot.geoet.soilevaporation.methods.SnowPackThermalState.Remap rm =
							it.geoframe.blogspot.geoet.soilevaporation.methods.SnowPackThermalState.remapByMass(
									previousSnowLayerMass, previousSnowLayerTemperature, grid,
									parameters.snowSpecificHeat, previousSnowLayerTemperature[0]);
					profile = rm.temperature;
					snowFreshEnthalpy = rm.enthalpyAdded;
					snowRemovedEnthalpy = rm.enthalpyRemoved;
				} else {
					// Cold start, declared: an isothermal pack at the air temperature capped
					// at the melting point.  A pack whose time constant is about fifty days
					// takes that long to forget it, which is why the state is chained.
					profile = new double[grid.length];
					java.util.Arrays.fill(profile, Math.min(input.airTemperature, 273.15));
				}
				pack = new it.geoframe.blogspot.geoet.soilevaporation.methods
						.SnowPackThermalState(grid, profile);
			}
			// Experiment 5.  beta is a function of the topsoil water content alone, so it is
			// constant within the step and is evaluated once, here.  The mass bound is the
			// water the evaporating layer holds; the resistance it implies is NOT constant
			// within the step, because it contains q*(Ts), and the solver therefore
			// re-evaluates it at every bisection trial.  The two are combined as a maximum
			// of resistances and never as a sum - summing under-predicts the flux by about
			// a third where they are comparable.
			//
			// Excluded, deliberately: open water, which has its own prescribed-skin branch
			// and no soil layer, and the snow branch, whose sublimation is limited by the
			// pack and not by the water content of the soil beneath it.
			SoilEnergyBalanceSolver.Supply supply = null;
			if (urbanTile && !snowBranch) {
				// The sealed surface can evaporate at most the water lying on it.
				supply = new SoilEnergyBalanceSolver.Supply(1.0,
						it.geoframe.blogspot.geoet.soilevaporation.methods.SurfaceSupplyLimitation
								.massSupplyRate(Math.max(0.0, urbanStoreMm), 0.0, input.time));
				variables.soilSupplyBeta = 1.0;
				variables.soilSupplyStorage = urbanStoreMm;
			} else if (supplyLimitedSoilEvaporation && !openWaterTile && !snowBranch) {
				final double thetaCapped = (Double.isFinite(soilThetaSaturation)
						&& soilThetaSaturation > 0.0)
								? Math.min(input.soilMoisture, soilThetaSaturation)
								: input.soilMoisture;
				final double lowerBound = (supplyAboveWiltingPoint && Double.isFinite(soilWiltingPointTopsoil)
						&& soilWiltingPointTopsoil > 0.0) ? soilWiltingPointTopsoil : 0.0;
				final double storageMm = 1000.0 * Math.max(thetaCapped - lowerBound, 0.0)
						* surfaceEvaporativeLayerThickness;
				// beta enters only in arms 5A and 5C.  In the accepted configuration it is
				// exactly one and the supply limitation is the mass bound alone.
				final boolean betaActive = supplyBetaReplacesSellers || allowStackedSupplyLimitation;
				if (betaActive && !(Double.isFinite(soilFieldCapacityTopsoil)
						&& soilFieldCapacityTopsoil > 0.0)) {
					throw new IllegalStateException(String.format(java.util.Locale.ROOT,
							"the CLM beta efficiency needs a topsoil field capacity and the "
							+ "forcing gave %s. beta is a function of theta/theta_fc, so "
							+ "without it there is nothing to normalise by.",
							String.valueOf(soilFieldCapacityTopsoil)));
				}
				final double beta = betaActive
						? it.geoframe.blogspot.geoet.soilevaporation.methods.SurfaceSupplyLimitation
								.beta(thetaCapped, soilFieldCapacityTopsoil, false)
						: 1.0;
				supply = new SoilEnergyBalanceSolver.Supply(beta,
						it.geoframe.blogspot.geoet.soilevaporation.methods.SurfaceSupplyLimitation
								.massSupplyRate(storageMm, 0.0, input.time));
				variables.soilSupplyBeta = beta;
				variables.soilSupplyStorage = storageMm;
			}
			final SoilEnergyBalanceSolver solver = new SoilEnergyBalanceSolver();
			solver.freeConvectionOneSided = parameters.freeConvectionOneSided;
			SoilEnergyBalanceSolver.Result eb = solver.solve(variables.incidentSolarRadiationSoil, lw, input.airTemperature, variables.vaporPressure, input.atmosphericPressure, windSoilEffective, ra, gatedSurfaceResistance, input.soilFlux, surfaceEmissivity, parameters.freeConvectionSoilSensibleHeat, snowCap, groundConductance, groundReferenceK, arealHeatCapacity, previousSurfaceTemperature, input.time, snowResistance, surfacePhase, liquidAtMelt, pack, parameters.snowSpecificHeat, snowConductivityDensity, supply, stability);
			if (supply != null) {
				variables.soilSupplyResistance = eb.supplyResistance;
				variables.soilSupplyMassLimited = eb.supplyMassLimited ? 1.0 : 0.0;
			}
			if (stability != null) {
				// surface_aerodynamic_resistance keeps its meaning - the resistance the
				// balance USED - so with the correction on it becomes the corrected value at
				// the solved temperature; the neutral input is written alongside.
				variables.surfaceAerodynamicResistance = eb.aerodynamicResistanceUsed;
				variables.surfaceBulkRichardson = eb.bulkRichardson;
				variables.surfaceStabilityFactor = eb.stabilityFactor;
			}
			if (parameters.openWaterSkinAtAirTemperature && openWaterTile) {
				// Prescribed skin: Ts = Ta, so sensible heat is exactly zero and the latent
				// flux is the free-surface rate at air temperature.  Storage takes the rest,
				// so the surface budget closes identically.  gatedSurfaceResistance is used
				// unchanged, which is zero for a water tile and non-zero only if the frost
				// gate has fired - the one case where a frozen surface should not evaporate.
				final double ta = input.airTemperature;
				final double rho = input.atmosphericPressure / (287.05 * ta);
				final double lv = parameters.latentHeatEvaporation;
				final double esTa = 610.8 * Math.exp(17.27 * (ta - 273.15) / (ta - 273.15 + 237.3));
				final double p0 = input.atmosphericPressure;
				final double qs = 0.622 * esTa / Math.max(1.0, p0 - 0.378 * esTa);
				final double qa = 0.622 * variables.vaporPressure
						/ Math.max(1.0, p0 - 0.378 * variables.vaporPressure);
				final double le = rho * lv * (qs - qa) / (Math.max(1.0, ra) + gatedSurfaceResistance);
				final double lwUp = 0.96 * parameters.stefanBoltzmannConstant * Math.pow(ta, 4);
				final double rn = variables.incidentSolarRadiationSoil + lw - lwUp;
				variables.soilTemperature = ta;
				variables.soilNetRadiation = rn;
				variables.soilSensibleHeat = 0.0;
				variables.soilStorageFlux = rn - le;
				variables.soilEnergyResidual = 0.0;
				variables.evaporationRaw = le * input.time / lv;
				variables.condensationPotential = Math.max(0.0, -variables.evaporationRaw);
				variables.evaporation = allowSoilCondensation
					? variables.evaporationRaw : Math.max(0.0, variables.evaporationRaw);
			} else {
			variables.soilStorageFlux = eb.groundFlux;
			if (Double.isFinite(arealHeatCapacity)) {
				variables.soilSurfaceHeatStorage = eb.storageFlux;
			}
			if (Double.isFinite(groundReferenceK)) {
				variables.soilSurfaceMinusReference = eb.temperatureK - groundReferenceK;
			}
			// SINGLE SOURCE OF TRUTH for the latent heat: the mass is derived with the
			// value the solver actually used, not with a constant of this class.  Using
			// parameters.latentHeatEvaporation here while the solver sublimated would
			// leave the energy budget closed and the mass 15.7 per cent too large, with
			// no residual to reveal it.
			variables.soilLatentHeatUsed = eb.latentHeatUsed;
			variables.evaporationRaw = eb.latentHeat * input.time / eb.latentHeatUsed;
			// soil_surface_temperature keeps its meaning: the SOIL surface, which is the
			// snow base when there is a pack and the solved surface when there is not.
			variables.soilTemperature=eb.baseTemperatureK;
			variables.soilNetRadiation=eb.netRadiation;
			variables.soilSensibleHeat=eb.sensibleHeat; variables.soilEnergyResidual=eb.residual;
			variables.soilMeltEnergy=eb.meltEnergy;
			if (snowBranch) {
				variables.snowSurfaceTemperature = eb.temperatureK;
				variables.snowPackHeatFlux = eb.packFlux;
				variables.snowThermalResistanceUsed = snowResistance;
				variables.snowLatentHeatFlux = eb.latentHeat;
				// Commit 8 mass diagnostic.  Nothing is decremented: the branch's latent flux is
				// expressed as the water it would move, so that together with the existing
				// soil_melt_water_equivalent the model's sublimation and melt can be set against
				// the change of the forcing snow water equivalent month by month.
				variables.snowSublimationMm = eb.latentHeat * input.time / eb.latentHeatUsed;
			}
			if (pack != null && eb.snowProfile != null) {
				variables.snowStorageFlux = eb.snowStorageFlux;
				variables.snowBaseHeatFlux = eb.snowBottomFlux;
				variables.snowLayerCount = eb.snowProfile.length;
				variables.snowSubSteps = eb.snowSubSteps;
				variables.snowLayerMass = pack.dm.clone();
				variables.snowLayerTemperature = eb.snowProfile.clone();
				double h = 0.0;
				for (int li = 0; li < pack.dm.length; li++) {
					h += parameters.snowSpecificHeat * pack.dm[li] * eb.snowProfile[li];
				}
				variables.snowEnthalpy = h;
			}
			variables.condensationPotential = Math.max(0.0, -variables.evaporationRaw);
			variables.evaporation = allowSoilCondensation
				? variables.evaporationRaw : Math.max(0.0, variables.evaporationRaw);
			}
		}

		// Frost gate: no bare-soil evaporation when the air is freezing.
		// The historical path zeroes the flux HERE, after the solve, which leaves that energy
			// in no term at all and is the frost-gate branch of system_energy_balance_residual.
			// When the pre-solve variant has already removed the latent pathway inside the
			// solve, this clamp must not fire as well: the solver has returned a
			// self-consistent, evaporation-free balance, and deleting anything from it would
			// re-open the very gap the pre-solve variant closes.
			if (frostGateSoilEvaporation && input.airTemperatureC <= 0.0
					&& !(frostGatePreSolve && useSoilEnergyBalance)) {
			variables.evaporation = 0.0;
		}
		// The same latent heat closes the round trip.  soilLatentHeatUsed is set to
		// parameters.latentHeatEvaporation at the top of every timestep, so every path
		// that does not reach the snow branch is unchanged.
		final double latentHeatForMass = Double.isFinite(variables.soilLatentHeatUsed)
				? variables.soilLatentHeatUsed : parameters.latentHeatEvaporation;
		variables.fluxEvaporation = variables.evaporation * latentHeatForMass / input.time; // --> W/m2

		if (!allowSoilCondensation) {
			variables.evaporation = (variables.evaporation<0)?0:variables.evaporation;
			variables.fluxEvaporation = (variables.fluxEvaporation<0)?0:variables.fluxEvaporation;
		}
		
		evaporation = variables.evaporation;
		
		//System.out.println("\nflux evaporation is  = "+ variables.fluxEvaporation);
		System.out.printf("\nflux evaporation = %.5f %n", variables.fluxEvaporation);
		
		if (input.airTemperature == nullValue) {
			System.out.printf("\nAir temperature is null");
			variables.evapoTranspiration = nullValue;}
			
		if (Double.isNaN(variables.evaporation)) {variables.evaporation = 0;}  
		
		System.out.print("\nEnd PMEvaporationFromSoilSolverMain");
	}

	public static double computeSellersSurfaceResistance(double soilMoisture, double thetaSaturation) {
		if (!Double.isFinite(soilMoisture) || !Double.isFinite(thetaSaturation) || thetaSaturation <= 0.0) {
			throw new IllegalArgumentException("Sellers resistance requires finite theta and thetaS > 0");
		}
		double relativeSaturation = soilMoisture / thetaSaturation;
		if (relativeSaturation < 0.0) { relativeSaturation = 0.0; }
		if (relativeSaturation > 1.0) { relativeSaturation = 1.0; }
		return Math.exp(8.206 - 4.255 * relativeSaturation);
	}
	
}
