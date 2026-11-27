package it.geoframe.blogspot.geoet.inout;

import org.joda.time.DateTime;

import oms3.annotations.Author;
import oms3.annotations.Description;
import oms3.annotations.In;
import oms3.annotations.Keywords;
import oms3.annotations.Label;
import oms3.annotations.License;
import oms3.annotations.Name;
import oms3.annotations.Status;
import oms3.annotations.Unit;
@Description("")
@Author(name = "Concetta D'Amato and Riccardo Rigon", contact = "concetta.damato@unitn.it")
@Keywords("Reading input")
@Label("")
@Name("")
@Status(Status.CERTIFIED)
@License("General Public License Version 3 (GPLv3)")
public class InputTimeSeries {
	
	private static InputTimeSeries uniqueInstance;

	public static InputTimeSeries getInstance() {
		if (uniqueInstance == null) {
		uniqueInstance = new InputTimeSeries();
	}
	return uniqueInstance;
	}
	public double airTemperature;
	
	public double airTemperatureC;
	
	public double leafAreaIndex;
	
	public double rootDepth;
	
	public double canopyHeight;
	
	public double shortWaveRadiationDirect;
	
	public double shortWaveRadiationDiffuse;
	
	public double longWaveRadiation;
	
	public double netRadiation;
	
	public double windVelocity;
	
	public double atmosphericPressure;
	
	public double relativeHumidity;
	
	public double soilFlux;
	
	public double soilMoisture;
	/** Root-zone soil moisture [m3 m-3] for the transpiration stress when supplied (e.g. by WHETGEO);
	 *  NaN = not supplied, the transpiration stress then reads soilMoisture as before. */
	public double rootZoneSoilMoisture = Double.NaN;

	/** Soil temperature at the conduction reference depth, K.  NaN when the
	 *  conductive ground-heat-flux option is off. */
	public double soilReferenceTemperature = Double.NaN;

	/** Bulk thermal conductivity of the surface-to-reference layer, W m-1 K-1,
	 *  when it is supplied as a time-varying field.  NaN means the static
	 *  per-cell value stands. */
	public double soilThermalConductivityDynamic = Double.NaN;
	/**
	 * Snowpack thermal resistance d_snow / k_snow, m2 K W-1, prepared OUTSIDE the model
	 * from the snow water equivalent by way of a density and a conductivity
	 * parameterisation.  Nothing in this code converts snow water equivalent to a depth
	 * or a conductivity; the model consumes the resistance only.
	 *
	 * <p>This field also carries the diagnostic activation mask: a finite positive value
	 * means the surface is snow-covered this hour and the snow branch is used; missing or
	 * non-positive means bare ground.  The distinction between "no snow" and "no data" is
	 * therefore made by whoever writes the field, which is the same division of
	 * responsibility as the conductive ground heat flux.
	 */
	public double snowThermalResistance = Double.NaN;

	/**
	 * Snow water equivalent, kg m-2 (mm).  Carried for the layered pack of Experiment 3B,
	 * which needs the pack's MASS: in mass coordinate the only other property it needs is
	 * the product k rho = SWE / R_snow, so the density never enters the model.  NaN where
	 * the forcing has none.
	 */
	public double snowWaterEquivalent = Double.NaN;

	/** Forcing wind speed BEFORE any reference-height conversion [m s-1], with the height
	 *  at which it was measured.  The legacy path converts windVelocity to its 2 m
	 *  grass-profile equivalent in place; the roughness-based path must not see that
	 *  value, because a grass wind profile above a snow surface is exactly one of the two
	 *  errors it exists to remove. */
	public double windVelocityNative = Double.NaN;

	/** Measurement height of windVelocityNative [m]; NaN when undeclared. */
	public double windMeasurementHeight = Double.NaN;

	/** Volumetric heat capacity of the surface layer, J m-3 K-1; optional and time-varying. */
	public double soilVolumetricHeatCapacityDynamic = Double.NaN;
	
	public DateTime date; 
	
	//public String rootType;
	
	@Description("The elevation of the centroid.")
	@In
	@Unit("m")
	public double elevation;
	
	@Description("The latitude of the centroid.")
	@In
	@Unit("°")
	public double latitude;
	
	@Description("The longitude of the centroid.")
	@In
	@Unit("°")
	public double longitude;
	
	public int time;
	
	public int ID;
	
	@Description("z coordinate read from grid NetCDF file.")
	@Unit("m")
	public double[] z;
	
	@Description("Vector of Initial Condition for root density")
	@Unit("-")
	public double[] rootDensityIC;
	
	public double growthRateRoot;
	
	public double g1;
	
	public double assimilationRate;
	
	//@Description("Switch that defines if it is hourly.")
	//@In
	//public boolean doHourly = true;
}
