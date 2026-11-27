/*
 * GNU GPL v3 License
 *
 * Copyright 2019 Concetta D'Amato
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
package it.geoframe.blogspot.geoet.stressfactor.solver;
import oms3.annotations.Author;
import oms3.annotations.Description;
import oms3.annotations.Documentation;
import oms3.annotations.Execute;
import oms3.annotations.In;
import oms3.annotations.License;
import oms3.annotations.Out;
import oms3.annotations.Unit;
import it.geoframe.blogspot.geoet.data.ProblemQuantities;
import it.geoframe.blogspot.geoet.inout.InputTimeSeries;
import it.geoframe.blogspot.geoet.stressfactor.methods.EnvironmentalStress;
import it.geoframe.blogspot.geoet.stressfactor.methods.FaoWaterStress;

@Description("This class is used to compute Prospero stress factors according to Macfarlane et al. (2004)"
		+ "with the water stress factor based on the soil moisture proposed by FAO approach (Allen,1986)")
@Documentation("")
@Author(name = "Concetta D'Amato and Riccardo Rigon", contact = "concetta.damato@unitn.it")
@License("General Public License Version 3 (GPLv3)")


public class ProsperoPMStressFactorSolverMain {
	
	@Description("Wilting point")
	@In 
	@Unit ("-")
	public double waterWiltingPoint;	

	@Description("Field capacity")
	@In 
	@Unit ("-")
	public double waterFieldCapacity;
	
	@Description("Water content")
	@In 
	@Unit ("-")
	public double soilMoisture;
	
	@Description("Depth of the root.")
	@In 
	@Unit("m")
	public double rootsDepth;
	
	@Description("Evporation depth.")
	@In 
	@Unit("m")
	public double evaporationDepth;
	
	@Description("The crop coefficient.")
	@Unit("[-]")
	@In
	public double cropCoefficient = 1;
	
	@In	public double alpha;
	@In public double theta;
	@In public double VPD0;

	@In	public double T0;
	@In public double Tl;
	@In public double Th;
	
	@In public double depletionFraction;
	
	@In
	public boolean useRadiationStress = true;
	@In
	public boolean useTemperatureStress = true;
	@In
	public boolean useVDPStress = true;
	@In
	public boolean useWaterStress = true;

	/*
	 * The crop coefficient is multiplied into stressWater INSIDE the
	 * useWaterStress branch below, so switching water stress off also switches
	 * the crop coefficient off.  That makes a "water stress off" experiment two
	 * changes at once: the FAO coefficient goes to 1 AND the crop coefficient
	 * goes from its configured value to 1, which raises the total stress by
	 * 1/cropCoefficient.  Measured at IT-BFt, where the FAO coefficient is
	 * exactly 1 in every hour so the only active change is the crop
	 * coefficient: stressSun moved by up to 0.04984 and evapotranspiration by
	 * +3.8 per cent.  When this option is true the crop coefficient is applied
	 * whether or not water stress is active, so the water-stress switch becomes
	 * a single-factor change.  Default false reproduces the historical
	 * behaviour exactly.
	 */
	public boolean cropCoefficientIndependentOfWaterStress = false;

	@In
	public boolean suppressNightTranspiration = false;

	@In
	public double nightTranspirationStress = 0.0;

	/**
	 * When true, radiation stress is neutral at night. This keeps the explicit
	 * night-stomatal factor as the sole nighttime closure mechanism.
	 */
	@In
	public boolean neutralizeRadiationStressAtNight = false;

	/** Incoming short-wave threshold [W m-2] used for the night definition. */
	@In
	public double nightShortwaveThreshold = 5.0;

	@In
	public double defaultStress=1;
	
	@Description("It is needed to iterate on the date")
	int step;
	
	@Description("Stress factor for sun canopy")
	@Out
	@Unit("-")
	public double stressSun;
	
	@Description("Stress factor for shade canopy")
	@Out
	@Unit("-")
	public double stressShade;
	
	@Description("Stress factor for evaporation")
	@Out
	@Unit("-")
	public double evaporationStress=1;
	
	//@In
	//public boolean  doProcess;
	
	@In
	public boolean  doProcess2;
	
	@Out
	public boolean  doProcess3;
	/////////////////////////////////////////////////////////////////////////////

	EnvironmentalStress environmentalStress	= new EnvironmentalStress();
	FaoWaterStress faoWaterStress = new FaoWaterStress();
	
	private ProblemQuantities variables;
	private InputTimeSeries input;

	@Execute
	public void solve() {
		
		variables = ProblemQuantities.getInstance();
		input = InputTimeSeries.getInstance();
	
	
		variables.stressRadiationSun = 1;
        if (useRadiationStress == true) {
        	variables.stressRadiationSun = environmentalStress.computeRadiationStress(variables.shortwaveCanopySun*2.1, alpha, theta);
        	}
        
        variables.stressRadiationShade = 1;
	        if (useRadiationStress == true) {
	        	variables.stressRadiationShade = environmentalStress.computeRadiationStress(variables.shortwaveCanopyShade*2.1, alpha, theta);
	        	}

	        // Do not compound the explicit night stomatal gate with the radiation
	        // stress's low-/zero-light value when this option is enabled. Use the
	        // same SW-down definition and threshold as the runner's night gate.
	        boolean nightByShortwave = Double.isFinite(input.shortWaveRadiationDirect)
	        		&& Double.isFinite(input.shortWaveRadiationDiffuse)
	        		&& input.shortWaveRadiationDirect + input.shortWaveRadiationDiffuse <= nightShortwaveThreshold;
	        if (neutralizeRadiationStressAtNight && nightByShortwave) {
	        	variables.stressRadiationSun = 1.0;
	        	variables.stressRadiationShade = 1.0;
	        }

        // Nighttime stomatal closure is a baseline physiological rhythm, not an
        // optional environmental "stress" — apply it regardless of useRadiationStress.
        if (suppressNightTranspiration && variables.solarElevationAngle < 0) {
        	variables.stressRadiationSun = nightTranspirationStress;
        	variables.stressRadiationShade = nightTranspirationStress;
        }

        variables.stressTemperature = 1;
        if (useTemperatureStress == true) {
        	variables.stressTemperature = environmentalStress.computeTemperatureStress(input.airTemperature, Tl, Th, T0);
        	}

        variables.stressVPD = 1;
        if (useVDPStress == true) {
        	variables.stressVPD = environmentalStress.computeVapourPressureStress(input.airTemperature, VPD0);
        	}
          
        variables.stressWater = cropCoefficientIndependentOfWaterStress ? cropCoefficient : 1;
        if (useWaterStress == true) {
        	variables.stressWater = faoWaterStress.computeFAOWaterStress(input.soilMoisture, waterFieldCapacity, waterWiltingPoint, rootsDepth, depletionFraction) * cropCoefficient;
        	evaporationStress = faoWaterStress.computeFAOWaterStress(input.soilMoisture, waterFieldCapacity, waterWiltingPoint, evaporationDepth, depletionFraction);
        }
        	            
        stressSun = defaultStress * variables.stressRadiationSun * variables.stressTemperature * variables.stressWater * variables.stressVPD;
    
        stressShade = defaultStress * variables.stressRadiationShade * variables.stressTemperature * variables.stressWater * variables.stressVPD;
        
		//System.out.printf("\n\nStressFactorBroker Finished, G = %.5f %n", GnT[0]);
		//System.out.printf("\nGE = %.5f %n", GnE[0]);
        //System.out.println("stressSun is  = "+ stressSun);
        //System.out.println("stressShade is  = "+ stressShade);
						
		step++;
	}
}
