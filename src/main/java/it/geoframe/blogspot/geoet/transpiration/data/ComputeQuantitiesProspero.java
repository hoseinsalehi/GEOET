/*
 * GNU GPL v3 License
 *
 * Copyright 2019 Niccolo` Tubini
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package it.geoframe.blogspot.geoet.transpiration.data;
import org.joda.time.DateTime;
import it.geoframe.blogspot.geoet.data.Parameters;
import it.geoframe.blogspot.geoet.data.ProblemQuantities;
import it.geoframe.blogspot.geoet.data.WindProfile;
import it.geoframe.blogspot.geoet.radiation.methods.RadiationMethod;
import it.geoframe.blogspot.geoet.transpiration.methods.*;
import oms3.annotations.Author;
import oms3.annotations.Bibliography;
import oms3.annotations.Description;
import oms3.annotations.Documentation;
import oms3.annotations.Keywords;
import oms3.annotations.License;

@Description("This class compute some of the quantities to solve the Prospero model.")
@Documentation("")
@Author(name = "Concetta D'Amato, Michele Bottazzi and Riccardo Rigon", contact = "concetta.damato@unitn.it")
@Keywords("")
@Bibliography("")
@License("General Public License Version 3 (GPLv3)")


public class ComputeQuantitiesProspero {
	
	private Leaf leafparameters;
	private Parameters parameters;
	private ProblemQuantities variables;
	SensibleHeatMethods sensibleHeat 	= new SensibleHeatMethods();
	LatentHeatMethods latentHeat 		= new LatentHeatMethods();
	PressureMethods pressure 			= new PressureMethods(); 
	RadiationMethod radiationMethods 	= new RadiationMethod();
	SolarGeometry solarGeometry 		= new SolarGeometry();
	
	
	public void computeQuantitiesProspero(double windVelocity, double canopyHeight, double airTemperature, double relativeHumidity, double atmosphericPressure, DateTime date, double latitude, double longitude, 
				double time, double leafAreaIndex, String typeOfCanopy, double shortWaveRadiationDirect, double shortWaveRadiationDiffuse, double netRadiation) {
		
		
		leafparameters = Leaf.getInstance();
		parameters = Parameters.getInstance();
		variables = ProblemQuantities.getInstance();
		
		
		////////// WIND
		WindProfile windVelocityProfile = new WindProfile();
		variables.windInCanopy = windVelocityProfile.computeWindProfile(windVelocity, canopyHeight);
		variables.windSoil = windVelocityProfile.computeWindProfile(windVelocity, 0.2);

		////////// Compute the saturation pressure
		variables.saturationVaporPressure = pressure.computeSaturationVaporPressure(airTemperature, parameters.waterMolarMass, parameters.latentHeatEvaporation, parameters.molarGasConstant);			
		
		////////// Compute the actual vapour pressure and the vapour pressure deficit
		variables.vaporPressure = pressure.computeVaporPressure(relativeHumidity, variables.saturationVaporPressure);	
		variables.vaporPressureDew = pressure.computeVapourPressureDewPoint(airTemperature);		
		variables.vapourPressureDeficit = pressure.computeVapourPressureDeficit(variables.vaporPressure, variables.saturationVaporPressure);
		
		////////// Compute the delta
		variables.delta = pressure.computeDelta(airTemperature, parameters.waterMolarMass, parameters.latentHeatEvaporation, parameters.molarGasConstant);			
		
		////////// Compute the convective transfer coefficient - hc
		variables.convectiveTransferCoefficient = sensibleHeat.computeConvectiveTransferCoefficient(airTemperature, variables.windInCanopy, leafparameters.leafLength, parameters.criticalReynoldsNumber, parameters.prandtlNumber);
		
		////////// Compute the sensible transfer coefficient - cH
		variables.sensibleHeatTransferCoefficient = sensibleHeat.computeSensibleHeatTransferCoefficient(variables.convectiveTransferCoefficient, leafparameters.leafSide);
		
		////////// Compute the latent transfer coefficient - cE
		variables.latentHeatTransferCoefficient = latentHeat.computeLatentHeatTransferCoefficient(airTemperature, atmosphericPressure, leafparameters.leafStomaSide, variables.convectiveTransferCoefficient, parameters.airSpecificHeat,
				parameters.airDensity, parameters.molarGasConstant, parameters.molarVolume, parameters.waterMolarMass, parameters.latentHeatEvaporation, leafparameters.poreDensity, leafparameters.poreArea, leafparameters.poreDepth, leafparameters.poreRadius);			

		
		if (parameters.canopyAerodynamicResistance) {
			final double h = Math.max(canopyHeight, 0.05);
			final double z0 = 0.1 * h, d = 0.67 * h, z = h + 10.0;
			// the runner hands the wind at 2 m (FAO eq. 47 from the 10 m forcing); undo it
			final double u10 = Math.max(0.5, windVelocity * Math.log(67.8 * 10.0 - 5.42) / 4.87);
			final double logM = Math.log((z - d) / z0);
			final double k = parameters.vonKarmanConstant;
			variables.canopyAeroLogMomentum = logM;
			variables.canopyAeroHeightAboveDisplacement = z - d;
			variables.canopyAeroWind = u10;
			variables.canopyAeroNeutralResistance = logM * logM / (k * k * u10);
			variables.canopyAeroLeafArea = Math.max(0.0, leafAreaIndex);
		}

		// RADIATION SUN
		variables.solarElevationAngle = solarGeometry.getSolarElevationAngle(date, latitude,longitude,time,
				parameters.solarClockUtcOffsetHours);
		/*
		 * The direct-beam canopy partition contains k_b = 0.5 / sin(elevation).
		 * At a positive but near-zero elevation, a finite hourly direct-SW forcing
		 * therefore assigns finite energy to an asymptotically zero sunlit LAI and
		 * produces an unphysical leaf temperature.  Do not discard that forcing or
		 * move it wholesale to the shaded leaf: for this unresolved horizon interval
		 * represent the same total SW as diffuse radiation in the canopy partition.
		 * The soil budget below still uses the original direct + diffuse total, so
		 * energy is conserved. A threshold of zero preserves historical behaviour.
		 */
		double directForCanopy = shortWaveRadiationDirect;
		double diffuseForCanopy = shortWaveRadiationDiffuse;
		if (parameters.lowSunSineThreshold > 0.0
				&& variables.solarElevationAngle > 0.0
				&& variables.solarElevationAngle < parameters.lowSunSineThreshold) {
			diffuseForCanopy += directForCanopy;
			directForCanopy = 0.0;
		}
		/*
		 * Beam-geometry consistency for the canopy partition only.  directSW /
		 * sin(elevation) is the direct-beam irradiance normal to the beam; it
		 * cannot exceed the solar constant.  Where the forcing and the model's
		 * instantaneous geometry imply more, the pair is inconsistent, and the
		 * canopy partition uses the smallest elevation that is consistent with
		 * the forcing instead of the instantaneous one.  k_b = 0.5/sin then
		 * stays finite, so the absorbed radiation per unit sunlit leaf area
		 * stays finite too.  The soil budget below is untouched and still uses
		 * the original direct + diffuse total, so energy is conserved.  A NaN
		 * ceiling disables this and preserves historical behaviour exactly.
		 */
		double elevationForCanopy = variables.solarElevationAngle;
		if (!Double.isNaN(parameters.maxBeamNormalIrradiance)
				&& parameters.maxBeamNormalIrradiance > 0.0
				&& directForCanopy > 0.0
				&& variables.solarElevationAngle > 0.0) {
			double minimumConsistentSine =
					Math.min(1.0, directForCanopy / parameters.maxBeamNormalIrradiance);
			elevationForCanopy = Math.max(elevationForCanopy, minimumConsistentSine);
		}
		variables.shortwaveCanopySun = radiationMethods.computeAbsorbedRadiationSunlit(leafAreaIndex, elevationForCanopy, directForCanopy*2.1, diffuseForCanopy*2.1);
		
		if (variables.shortwaveCanopySun == 0 && directForCanopy == 0 && diffuseForCanopy == 0 ) {
			variables.shortwaveCanopySun=0;}
		else { 
			variables.radFactorSun = (directForCanopy*2.1 + diffuseForCanopy*2.1)/ variables.shortwaveCanopySun;
			variables.shortwaveCanopySun = (directForCanopy+diffuseForCanopy)/variables.radFactorSun;
		}
		// Compute the area in sunlight
		// Same elevation as the absorbed-radiation calls above: the sunlit area
		// and the radiation assigned to it must come from one geometry.
		variables.areaCanopySun = radiationMethods.computeSunlitLeafAreaIndex(typeOfCanopy,leafAreaIndex, elevationForCanopy);

		
		
		

		// RADIATION SHADOW
		variables.shortwaveCanopyShade = radiationMethods.computeAbsorbedRadiationShadow(leafAreaIndex, elevationForCanopy, directForCanopy*2.1, diffuseForCanopy*2.1);
		
		if (variables.shortwaveCanopyShade == 0 && directForCanopy == 0 && diffuseForCanopy == 0 ) {
			variables.shortwaveCanopyShade=0;}
		
		else { 
			variables.radFactorShade = (directForCanopy*2.1 + diffuseForCanopy*2.1)/ variables.shortwaveCanopyShade;
			variables.shortwaveCanopyShade = (directForCanopy+diffuseForCanopy)/variables.radFactorShade;
			}
		
		
		
		if (variables.solarElevationAngle <0) {
			variables.shortwaveCanopySun=0;
			variables.shortwaveCanopyShade=0;
			variables.areaCanopySun=0;
		 }
		
		
		
		
		
			// Compute the area in shadow
			variables.areaCanopyShade = leafAreaIndex - variables.areaCanopySun;
		/*
		 * Soil short-wave closure must be spectral.  The historic path inferred a
		 * positive "netLong" term from SW_direct - net_radiation and subtracted it
		 * from the short-wave reaching soil.  In production forcing net_radiation
		 * can be a chain carrier rather than physical Rn, and the soil energy solver
		 * already treats down- and up-welling longwave explicitly.  Mixing that
		 * inferred longwave loss into the SW budget both double-counts LW and makes
		 * soil energy depend on the carrier convention.  Retain the diagnostic only;
		 * the actual soil SW is incoming SW minus canopy-absorbed SW.
		 */
			variables.netLong = shortWaveRadiationDirect-netRadiation;
		variables.netLong=(variables.netLong<0)?0:variables.netLong;

		variables.incidentSolarRadiationSoil = shortWaveRadiationDirect + shortWaveRadiationDiffuse - variables.shortwaveCanopySun - variables.shortwaveCanopyShade;
		variables.incidentSolarRadiationSoil=(variables.incidentSolarRadiationSoil<0)?0:variables.incidentSolarRadiationSoil;
		
		if (variables.solarElevationAngle <0) {
			variables.incidentSolarRadiationSoil=0;
		 }

			/*
			 * SHORTWAVE REFLECTION.
			 *
			 * Without this correction the surface system absorbs essentially all
			 * incoming shortwave.  The canopy absorption above uses the Ryu et al.
			 * (2011) PAR scattering coefficients applied to broadband SW (leaf
			 * scattering 0.2, diffuse canopy reflection 0.036, hence ~92 % absorbed),
			 * and the remainder is assigned to the soil as a pure residual, which
			 * conflates transmission with reflection because the soil has no albedo.
			 * Model system albedo is then ~1 % against 11-22 % measured at the ICOS
			 * towers, an excess absorption of 40-85 W m-2 in July.
			 *
			 * Both absorbed streams are scaled by (1 - albedo).  Because
			 * incidentSolarRadiationSoil is the residual of the incoming total minus
			 * canopy absorption, the two scalings together are exactly equivalent to
			 * reflecting albedo * SW_in at the top of the canopy while leaving the
			 * model's own canopy/soil vertical distribution unchanged.
			 *
			 * Documented approximations: the reflected stream is treated as lost at
			 * the top rather than partly re-intercepted by the canopy from below, and
			 * the sunlit/shaded split keeps its PAR-band shape.
			 */
			if (parameters.useObservedAlbedo
					&& !Double.isNaN(variables.surfaceAlbedo)
					&& variables.surfaceAlbedo >= 0.0
					&& variables.surfaceAlbedo < 1.0) {
				double absorbedFraction = 1.0 - variables.surfaceAlbedo;
				variables.shortwaveCanopySun *= absorbedFraction;
				variables.shortwaveCanopyShade *= absorbedFraction;
				variables.incidentSolarRadiationSoil *= absorbedFraction;
			}
		
						
	}
	
}
