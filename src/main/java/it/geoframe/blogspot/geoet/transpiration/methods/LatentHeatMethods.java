package it.geoframe.blogspot.geoet.transpiration.methods;
import static java.lang.Math.pow;
import static java.lang.Math.sqrt;

import oms3.annotations.Author;
import oms3.annotations.License;

import it.geoframe.blogspot.geoet.data.Parameters;
import it.geoframe.blogspot.geoet.data.ProblemQuantities;

import static java.lang.Math.PI;

@Author(name = "Concetta D'Amato, Michele Bottazzi and Riccardo Rigon", contact = "concetta.damato@unitn.it")
@License("General Public License Version 3 (GPLv3)")

public class LatentHeatMethods {
	
	private double thermalDiffusivity;
	private double binaryDiffusionCoefficient;
	private double ratio;
	private double lewisNumber;
	private double throatResistance;
	private double constantTerm;
	private double vapourResistance;
	private double molarStomatalConductance;
	private double stomatalConductance;
	private double boundaryLayerConductance;
	private double totalConductance;
	private double molarTotalConductance;
	private double latentHeatTransferCoefficient;
	private double latentHeatFlux;
	
	
	public double computeLatentHeatTransferCoefficient (double airTemperature, double atmosphericPressure, int leafStomaSide,double convectiveTransferCoefficient,
		double airSpecificHeat, double airDensity, double molarGasConstant, double molarVolume, double waterMolarMass, double latentHeatEvaporation, 
		double poreDensity,	double poreArea, double poreDepth, double poreRadius) {
				
		// Notation from Schymanski & Or, 2017
		
		// alpha_a
		thermalDiffusivity = 1.32 * pow(10,-7) * airTemperature - 1.73 * pow(10,-5);
		// D_va
		binaryDiffusionCoefficient = 1.49 * pow(10,-7) * airTemperature - 1.96 * pow(10,-5);
		// k_dv
		ratio = binaryDiffusionCoefficient/molarVolume;
		// N_Le
		lewisNumber = thermalDiffusivity/binaryDiffusionCoefficient;
		// r_sp
		throatResistance = poreDepth/(poreArea*ratio*poreDensity);
		
		constantTerm= 1/(4*poreRadius) - 1/(PI * (1/sqrt(poreDensity)));
		// r_vs
		vapourResistance = constantTerm * 1/(ratio * poreDensity);
		// g_sw,mol
		molarStomatalConductance = 1/(throatResistance + vapourResistance);
		// g_sw
		stomatalConductance = molarStomatalConductance * (molarGasConstant * airTemperature)/atmosphericPressure  ;
		//System.out.println(stomatalConductance);
		// g_bw
		boundaryLayerConductance = leafStomaSide*convectiveTransferCoefficient/(airSpecificHeat*airDensity*pow(lewisNumber,0.66));
		// g_tw
		Parameters parameters = Parameters.getInstance();
		String mode = normalizeMode(parameters.leafResistanceMode);

		// Nighttime stomatal-conductance factor: applied to the STOMATAL term only,
		// at night, for tiles that reach this transpiration pathway (vegetated).
		// Reducing stomatal conductance by nightFactor is expressed as multiplying
		// the conductance (legacy_multiplier) or, equivalently, dividing the stomatal
		// resistance (explicit_pft). A factor of exactly 1.0, or any non-finite or
		// out-of-(0,1) value, is a no-op and preserves the baseline arithmetic.
		// Boundary-layer conductance is left untouched, so daytime behaviour is
		// unchanged from the unmodified model.
		boolean applyNight = parameters.isNight
				&& Double.isFinite(parameters.nightStomatalFactor)
				&& parameters.nightStomatalFactor > 0.0
				&& parameters.nightStomatalFactor < 1.0;
		double nightFactor = applyNight ? parameters.nightStomatalFactor : 1.0;

		double multiplier = 1.0;
		if ("explicit_pft".equals(mode)) {
			// r_s: explicit leaf-level minimum stomatal resistance (per-PFT), placed
			// in series with the dynamic boundary-layer resistance r_b = 1/g_bw.
			double rStomatal = parameters.minimumStomatalResistanceSM;
			if (!Double.isFinite(rStomatal) || rStomatal <= 0.0) {
				throw new IllegalArgumentException(
						"explicit_pft mode requires minimum stomatal resistance > 0 s m-1");
			}
			// Lower stomatal conductance <=> raise stomatal resistance.
			rStomatal /= nightFactor;
			totalConductance = conductanceFromSeriesResistance(rStomatal, boundaryLayerConductance);
			stomatalConductance = 1.0 / rStomatal;
		} else {
			stomatalConductance *= nightFactor;
			// Deliberately unguarded, reproducing the original arithmetic: when
			// boundaryLayerConductance == 0 (calm air) the IEEE-754 limit
			// 1/(1/gs + 1/0) = 1/(finite + Inf) = 0 gives zero conductance, i.e. no
			// transpiration that timestep. Throwing here would break run-time parity
			// with the baseline for every unchanged legacy class.
			totalConductance = 1/ ((1/stomatalConductance) + (1/boundaryLayerConductance));
			double leafResistanceMultiplier = parameters.leafResistanceMultiplier;
			if (Double.isFinite(leafResistanceMultiplier) && leafResistanceMultiplier > 0) {
				totalConductance = totalConductance / leafResistanceMultiplier;
				multiplier = leafResistanceMultiplier;
			}
		}
		// g_tw,mol
		molarTotalConductance = totalConductance*40;
		// c_E
		latentHeatTransferCoefficient = (waterMolarMass * latentHeatEvaporation * molarTotalConductance) / atmosphericPressure;
		// Commit 9: publish the pieces so the leaf energy balance can put the stress on the
		// stomatal resistance alone.  Nothing above changed; this only records.
		ProblemQuantities q = ProblemQuantities.getInstance();
		q.leafStomatalResistance = 1.0 / stomatalConductance;
		q.leafBoundaryLayerConductance = boundaryLayerConductance;
		q.latentCoefficientPerConductance = (waterMolarMass * latentHeatEvaporation * 40.0) / (atmosphericPressure * multiplier);
		return latentHeatTransferCoefficient;	
		}
	/** Validate the leaf-resistance mode; null defaults to explicit_pft. */
	static String normalizeMode(String mode) {
		String normalized = (mode == null) ? "explicit_pft" : mode.trim().toLowerCase();
		if (!"explicit_pft".equals(normalized) && !"legacy_multiplier".equals(normalized)) {
			throw new IllegalArgumentException(
					"leafResistanceMode must be explicit_pft or legacy_multiplier");
		}
		return normalized;
	}

	/** Guarded parallel combination of two conductances (both must be > 0). */
	public static double combineConductances(double stomatalConductance,
			double boundaryLayerConductance) {
		if (!(stomatalConductance > 0.0) || !(boundaryLayerConductance > 0.0)) {
			throw new IllegalArgumentException("conductances must be > 0");
		}
		return 1.0 / (1.0 / stomatalConductance + 1.0 / boundaryLayerConductance);
	}

	/**
	 * Apply the explicit stomatal resistance r_s first, then add the dynamic leaf
	 * boundary-layer resistance r_b = 1/g_bw, i.e. g_tw = 1/(r_s + r_b).
	 *
	 * r_s must be a real positive resistance -- that is the point of explicit_pft
	 * mode. g_bw may legitimately be 0 in calm air: then r_b = 1/0 = +Inf and
	 * 1/(r_s + Inf) = 0, i.e. no transpiration that timestep, the same IEEE-754
	 * limit the legacy path takes. Only r_s is guarded; a zero g_bw is allowed to
	 * flow through the arithmetic exactly as in the baseline.
	 */
	public static double conductanceFromSeriesResistance(double stomatalResistance,
			double boundaryLayerConductance) {
		if (!(stomatalResistance > 0.0) || Double.isNaN(boundaryLayerConductance)) {
			throw new IllegalArgumentException(
					"explicit_pft requires stomatal resistance > 0 and non-NaN boundary conductance");
		}
		double boundaryLayerResistance = 1.0 / boundaryLayerConductance;
		return 1.0 / (stomatalResistance + boundaryLayerResistance);
	}

	public double computeLatentHeatFlux(double delta, double leafTemperature, double airTemperature, double latentHeatTransferCoefficient, double vaporPressure, double saturationVaporPressure) {
		 // Computation of the latent heat flux from leaf [J m-2 s-1]
		//double latentHeatFlux = (sensibleHeatTransferCoefficient* (delta * (leafTemperature - airTemperature) + saturationVaporPressure - vaporPressure))/(sensibleHeatTransferCoefficient/latentHeatTransferCoefficient);
		
		latentHeatFlux = (latentHeatTransferCoefficient* (delta * (leafTemperature - airTemperature) + saturationVaporPressure - vaporPressure));
		
		return latentHeatFlux;	
	}
	}
