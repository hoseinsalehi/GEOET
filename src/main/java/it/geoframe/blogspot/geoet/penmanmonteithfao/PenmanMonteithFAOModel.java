package it.geoframe.blogspot.geoet.penmanmonteithfao;

import it.geoframe.blogspot.geoet.data.Parameters;
import it.geoframe.blogspot.geoet.inout.InputTimeSeries;

//import static java.lang.Math.pow;
//
//import java.util.HashMap;
//import java.util.LinkedHashMap;
//import java.util.Set;
//import java.util.Map.Entry;
//
//import org.jgrasstools.gears.libs.modules.JGTConstants;
//import org.joda.time.DateTime;
//import org.joda.time.format.DateTimeFormatter;
//
//import com.vividsolutions.jts.geom.Coordinate;

import oms3.annotations.Author;
import oms3.annotations.Description;
import oms3.annotations.Keywords;
import oms3.annotations.Label;
import oms3.annotations.License;
import oms3.annotations.Name;
import oms3.annotations.Status;
@Description("Calculates evapotranspiration at hourly timestep using FAO Penman-Monteith equation")
@Author(name = "Concetta D'Amato, Michele Bottazzi, Giuseppe Formetta, Marialaura Bancheri, Silvia Franceschi Andrea Antonello and Riccardo Rigon", contact = "concetta.damato@unitn.it")
@Keywords("evapotraspiration, hydrology")
@Label("")
@Name("ptet")
@Status(Status.CERTIFIED)
@License("General Public License Version 3 (GPLv3)")
public class PenmanMonteithFAOModel {
	private static final double KILO_PASCAL_PER_PASCAL = 0.001;
	private static final double MEGA_JOULE_PER_JOULE = 1E-6;
	private static final int DAILY_SECONDS = 86400;
	private static final int HOURLY_SECONDS = 3600;
	private static final double HOURLY_CP = 37.0;
	private static final double PSYCHROMETRIC_COEFFICIENT = 0.665 * 0.001;

	private final Parameters parameters = Parameters.getInstance();
	private final InputTimeSeries input = InputTimeSeries.getInstance();

	public double doET(double windAtZ, double radiation) {
		return doETWithSurfaceResistance(windAtZ, radiation, 0.0);
	}

	/**
	 * FAO Penman-Monteith with an explicit bulk surface (soil) resistance added to the
	 * denominator. With ra = 208/u, the resistance ratio rs/ra = surfaceResistance*u/208,
	 * so the denominator becomes delta + gamma*(1 + Cd*u + surfaceResistance*u/208).
	 * Passing surfaceResistance = 0 reproduces doET() exactly.
	 */
	public double doETWithSurfaceResistance(double windAtZ, double radiation, double surfaceResistance) {
		return doETWithSurfaceResistance(windAtZ, radiation, surfaceResistance, "additive");
	}

	/**
	 * Evaluates an explicit soil-surface resistance using one of two diagnostic
	 * couplings. "additive" preserves the first Sellers patch and adds rs/ra to
	 * the FAO reference-crop term. "replacement" replaces the implicit FAO
	 * reference-crop surface resistance with the supplied soil resistance.
	 * A non-positive resistance always reproduces the original doET behaviour.
	 */
	public double doETWithSurfaceResistance(double windAtZ, double radiation,
			double surfaceResistance, String couplingMode) {
		return Math.max(0.0, doETWithSurfaceResistanceRaw(windAtZ, radiation, surfaceResistance, couplingMode));
	}

	/**
	 * Signed PM soil-water flux in mm per model timestep.  A negative value is
	 * a condensation potential; callers that model evaporation-only may clip it.
	 */
	public double doETWithSurfaceResistanceRaw(double windAtZ, double radiation,
			double surfaceResistance, String couplingMode) {
		final int time = input.time;
		final double airTemperatureC = input.airTemperatureC;
		final double temperatureDeltaBase = airTemperatureC + 237.3;
		final double expDelta = (17.27 * airTemperatureC) / temperatureDeltaBase;
		final double saturationVaporPressure = 0.6108 * Math.exp(expDelta);
		final double delta = 4098.0 * saturationVaporPressure / (temperatureDeltaBase * temperatureDeltaBase);

		final double atmosphericPressure = input.atmosphericPressure * KILO_PASCAL_PER_PASCAL;
		final double psychrometricConstant = PSYCHROMETRIC_COEFFICIENT * atmosphericPressure;
		final double vaporPressure = saturationVaporPressure * input.relativeHumidity * 0.01;

		final double timeToMegaJoule = time * MEGA_JOULE_PER_JOULE;
		final double netRadiation = radiation * timeToMegaJoule;
		final double soilHeatFlux = input.soilFlux * timeToMegaJoule;
		final double cp = (time == HOURLY_SECONDS) ? HOURLY_CP : parameters.Cp;

		final double numerator = 0.408 * delta * (netRadiation - soilHeatFlux)
				+ (cp * psychrometricConstant * windAtZ * (saturationVaporPressure - vaporPressure))
				/ (airTemperatureC + 273.0);
		final boolean hasSurfaceResistance = surfaceResistance > 0.0;
		final double surfaceResistanceRatio = hasSurfaceResistance
				? surfaceResistance * windAtZ / 208.0 : 0.0;
		final String normalizedMode = couplingMode == null
				? "additive" : couplingMode.trim().toLowerCase();
		if (!"additive".equals(normalizedMode) && !"replacement".equals(normalizedMode)) {
			throw new IllegalArgumentException("Unknown surface-resistance coupling: " + couplingMode);
		}
		final double resistanceTerm;
		if (hasSurfaceResistance && "replacement".equals(normalizedMode)) {
			resistanceTerm = surfaceResistanceRatio;
		} else {
			resistanceTerm = parameters.Cd * windAtZ + surfaceResistanceRatio;
		}
		final double denominator = delta
				+ psychrometricConstant * (1.0 + resistanceTerm);
		double result = numerator / denominator;

		if (time != DAILY_SECONDS && time != HOURLY_SECONDS) {
			result *= time / (double) DAILY_SECONDS;
		}
		return result;
	}
}
	
