package it.geoframe.blogspot.geoet.data;

import org.joda.time.DateTime;

import oms3.annotations.Author;
import oms3.annotations.Description;
import oms3.annotations.License;
import oms3.annotations.Unit;

@Author(name = "Concetta D'Amato and Riccardo Rigon", contact = "concetta.damato@unitn.it")
@License("General Public License Version 3 (GPLv3)")

public class ProblemQuantities {
	
	private static ProblemQuantities uniqueInstance;

	public static ProblemQuantities getInstance() {
		if (uniqueInstance == null) {
			uniqueInstance = new ProblemQuantities();
		}
		return uniqueInstance;
	}
	
	public double areaCanopySun;
	public double areaCanopyShade;
	public double convectiveTransferCoefficient;
	public double delta;
	
	public double evaporation;
	public double fluxEvaporation;
	/** Unclipped hourly PM soil-water flux; negative values denote condensation potential. */
	public double evaporationRaw;
	public double condensationPotential;
	
	public double transpiration;
	public double fluxTranspiration;
	
	public double evapoTranspiration;
	public double fluxEvapoTranspiration;
	
	public double evapoTranspirationPT;
	public double fluxEvapoTranspirationPT;
	
	public double evapoTranspirationPM;
	public double evapoTranspirationPMdaily;
	public double fluxEvapoTranspirationPM;
	
	
	/*
	 * Observed broadband blue-sky albedo for the current cell and time step, set by
	 * the runner from the dynamic input "surface_albedo".  NaN when unavailable, in
	 * which case the shortwave reflection correction is skipped for that step.
	 */
	public double surfaceAlbedo = Double.NaN;
	public double incidentSolarRadiationSoil;
	public double latentHeatTransferCoefficient;
	/**
	 * Commit 9: the pieces of latentHeatTransferCoefficient kept apart so that the stress can
	 * be applied to the stomatal one alone inside the leaf energy balance.
	 * leafStomatalResistance is r_s after the night factor (and, in legacy_multiplier mode,
	 * with the multiplier folded into latentCoefficientPerConductance), s m-1;
	 * leafBoundaryLayerConductance is g_b, m s-1; latentCoefficientPerConductance is the
	 * factor that turns a total conductance in m s-1 into the coefficient, so that
	 * latentHeatTransferCoefficient == latentCoefficientPerConductance / (r_s + 1/g_b).
	 */
	public double leafStomatalResistance = Double.NaN;
	public double leafBoundaryLayerConductance = Double.NaN;
	public double latentCoefficientPerConductance = Double.NaN;
	/** Canopy aerodynamic resistance pieces (only set when canopyAerodynamicResistance is on). */
	public double canopyAeroNeutralResistance = Double.NaN;   // s m-1
	public double canopyAeroLogMomentum = Double.NaN;         // ln((z-d)/z0)
	public double canopyAeroHeightAboveDisplacement = Double.NaN; // z-d, m
	public double canopyAeroWind = Double.NaN;               // wind at z, m s-1
	public double canopyAeroLeafArea = Double.NaN;           // LAI, m2 m-2
	public double netLong;
	public double radFactorSun;
	public double radFactorShade;
	public double saturationVaporPressure;
	public double sensibleHeatTransferCoefficient;
	public double shortwaveCanopySun;
	public double shortwaveCanopyShade;
	public double solarElevationAngle;
	public double stressRadiationSun;
	public double stressRadiationShade;
	public double stressTemperature;
	public double stressVPD;
	public double stressWater;
	public double evaporationStressWater=1;
	
	public double longwaveCanopySun;
	public double longwaveCanopyShade;
	public double absorbedRadiationCanopySun;
	public double absorbedRadiationCanopyShade;
	public double deltaTemperatureSun;
	public double deltaTemperatureShade;
	public double leafRadiativeFeedbackSun;
	public double leafRadiativeFeedbackShade;
	
	public double rootDepth;
	public double canopyHeight;
	
	public double vaporPressure;
	public double vapourPressureDeficit;
	public double vaporPressureDew;
	public double windInCanopy;
	public double windSoil;
	
	public double vapourPressureDeltaSun1;
	public double vapourPressureDeltaSun2;
	public double vapourPressureDeltaShade1;
	public double vapourPressureDeltaShade2;
	
	public double leafTemperatureSun;
	public double leafTemperatureShade;
	
	public double latentHeatFluxSun;
	public double sensibleHeatFluxSun;
	
	public double latentHeatFluxShade;
	public double sensibleHeatFluxShade;
	
	public double netLongWaveRadiationSun; 
	public double netLongWaveRadiationShade;
	
	public double energyBalanceResidualSun = 0;
	public double energyBalanceResidualShade = 0;
	
	public DateTime date;
	
	public int hourOfDay;
	public boolean isLigth;
	public double soilFluxparameter;
	
	public double windAtZ; //windAtZ_AboveGroundSurface 
	
	public double windSpeedH;
	
	public double directAbsorbedRadiationReflectedSoilSunlit;
	public double directAbsorbedRadiationReflectedSoilShadow;
	public double absorbedLongwaveRadiationSunlit;
	public double absorbedLongwaveRadiationShadow;
	
	public double airEmissivity;
	public double precipitableWater;
	public double radiativeConductance;
	
	public double soilTemperature;
	public double soilNetRadiation;
	public double soilSensibleHeat;
	public double soilEnergyResidual;
	/** Storage flux actually used to close the surface budget; NaN = use the forcing soil heat flux. */
	public double soilStorageFlux = Double.NaN;
	/**
	 * Surplus energy left when the surface is held at the melting point, W m-2,
	 * positive when it would melt.  Zero unless the snow-surface diagnostic is on
	 * and fired this timestep.  It is a term of the system budget, not a residual:
	 * whoever reconstructs Rn - G - H - LE must subtract it.
	 */
	public double soilMeltEnergy = 0.0;
	/** Ts - Tg, K.  NaN unless the conductive ground-heat-flux option is on. */
	public double soilSurfaceMinusReference = Double.NaN;
	/** K/L, W m-2 K-1.  NaN unless the conductive ground-heat-flux option is on. */
	public double soilGroundConductance = Double.NaN;

	/**
	 * Heat stored in the prognostic surface layer this step, W m-2, positive when the
	 * layer warms.  Missing unless the prognostic surface temperature is on.  This is
	 * NOT part of {@link #soilStorageFlux}, which is the ground heat flux: the two are
	 * separate sinks and the closed budget is rn - G - H - LE - storage = 0.
	 */
	public double soilSurfaceHeatStorage = Double.NaN;

	/** The surface temperature carried in from the previous step, K; missing on a cold start. */
	public double soilSurfaceTemperaturePrevious = Double.NaN;

	/**
	 * Snow-surface temperature, K.  Missing unless the snow branch is active this
	 * timestep.  When it is, THIS is the temperature the surface energy balance was
	 * solved for and {@link #soilTemperature} is the snow base, i.e. the soil surface.
	 */
	public double snowSurfaceTemperature = Double.NaN;
	/**
	 * Heat flux through the snowpack, W m-2, positive downward.  An INTERNAL flux: by
	 * construction it equals soilStorageFlux + soilSurfaceHeatStorage, so it must NOT
	 * be subtracted again when reconstructing the system budget.  Missing unless the
	 * snow branch is active.
	 */
	public double snowPackHeatFlux = Double.NaN;
	/**
	 * The snowpack thermal resistance actually used, m2 K W-1.  Missing where the snow
	 * branch is inactive, which is also how the diagnostic activation mask is recorded
	 * in the output: a cell-hour with this field missing was solved as bare ground.
	 */
	public double snowThermalResistanceUsed = Double.NaN;
	/**
	 * The latent heat, J kg-1, used to build the soil/snow latent flux this timestep.
	 * The mass and the energy are both derived from it, so they cannot disagree.
	 */
	public double soilLatentHeatUsed = Double.NaN;
	/** Soil/snow latent heat flux, W m-2, reported separately when the snow branch is active. */
	public double snowLatentHeatFlux = Double.NaN;

	/**
	 * Heat stored in the snowpack this timestep, W m-2, positive when the pack warms.
	 * Missing unless the layered pack of Experiment 3B is active.  It is a SINK of the
	 * system budget in exactly the way the surface-layer storage is, and the identity is
	 * snowPackHeatFlux - snowBaseHeatFlux = snowStorageFlux.
	 */
	public double snowStorageFlux = Double.NaN;
	/** Flux out of the base of the pack into the soil surface, W m-2.  Missing without the pack. */
	public double snowBaseHeatFlux = Double.NaN;
	/** Layers the pack used this timestep; missing without the pack. */
	public double snowLayerCount = Double.NaN;
	/** Sub-steps the pack solve used inside the model step; missing without the pack. */
	public double snowSubSteps = Double.NaN;

	/** Aerodynamic resistance actually used by the soil/snow surface energy balance
	 *  [s m-1], whichever path produced it, so no result is read without it. */
	public double surfaceAerodynamicResistance = Double.NaN;

	/** Momentum roughness length used by the roughness-based path [m]; missing on the
	 *  legacy path, which has no roughness length of its own. */
	public double surfaceRoughnessMomentum = Double.NaN;

	/** Thermal roughness length from CLM eq. (5.79) [m]; missing on the legacy path. */
	public double surfaceRoughnessHeat = Double.NaN;

	/** Neutral friction velocity [m s-1]; missing on the legacy path. */
	public double surfaceFrictionVelocity = Double.NaN;

	/** Which law produced the resistance: 0 legacy 208/u, 1 exposed bare ground,
	 *  2 exposed snow.  Written every hour so the regime is never inferred. */
	public double aerodynamicRegime = Double.NaN;

	/** Commit 8: neutral resistance before the stability correction; equals the used value when off. */
	public double surfaceAerodynamicResistanceNeutral = Double.NaN;
	/** Commit 8: bulk Richardson number at the solved surface temperature; missing when the correction is off. */
	public double surfaceBulkRichardson = Double.NaN;
	/** Commit 8: Louis (1979) factor F at the solved surface temperature, r_a = r_a,neutral / F; missing when off. */
	public double surfaceStabilityFactor = Double.NaN;
	/** Commit 8 diagnostic: snow-branch latent flux as water, mm per step, positive sublimation, negative deposition. */
	public double snowSublimationMm = Double.NaN;

	/**
	 * Sellers (1992) soil surface resistance actually used this step, s m-1.  Written out
	 * because it was NOT: the whole reason the moisture limitation this model already has
	 * went unnoticed while Experiment 5 was being designed is that the quantity never
	 * appeared in an output file, and the diagnostic that looks like a stress term reads
	 * exactly one wherever `replacement` coupling moves the limitation into the resistance.
	 */
	public double soilSurfaceResistance = Double.NaN;

	/** Experiment 5 diagnostics.  Missing wherever the supply limitation is inactive. */
	public double soilSupplyResistance = Double.NaN;
	public double soilSupplyBeta = Double.NaN;
	public double soilSupplyStorage = Double.NaN;
	public double soilSupplyMassLimited = Double.NaN;
	/** Total heat content of the pack at the end of the step, J m-2.  Missing without the pack. */
	public double snowEnthalpy = Double.NaN;
	/** End-of-step layer masses, kg m-2, top first; null without the pack. */
	public double[] snowLayerMass = null;
	/** End-of-step layer temperatures, K, top first; null without the pack. */
	public double[] snowLayerTemperature = null;
	public double longRadiationFromSoil;
	
	
	public double longRadiationFromShadeLeaf;
	public double NewincidentSolarRadiationSoil;
	
	@Description("Number of control volume for domain discetrization")
	@Unit ("-")
	public int NUM_CONTROL_VOLUMES;
	
	@Description("Vector of root density")
	@Unit("-")
	public double [] rootDensity;
	
	public double sumRootDensity;
	
	public double step;
	
	@Description("Depth of the domain")
	@Unit("m")
	public double totalDepth;
	
	@Description("Depth of the root from the bottom.")
	@Unit("m")
	public double zR;
	
	public double carbonDioxideLeafConcentration;
	
	public double stressMedlyn;
	
	
	
	
}
