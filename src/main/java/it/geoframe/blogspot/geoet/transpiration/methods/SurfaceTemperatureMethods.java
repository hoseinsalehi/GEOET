package it.geoframe.blogspot.geoet.transpiration.methods;

import static java.lang.Math.pow;

import it.geoframe.blogspot.geoet.data.Parameters;
import it.geoframe.blogspot.geoet.data.ProblemQuantities;
import it.geoframe.blogspot.geoet.transpiration.data.Leaf;
import oms3.annotations.Author;
import oms3.annotations.License;

@Author(name = "Concetta D'Amato, Michele Bottazzi and Riccardo Rigon", contact = "concetta.damato@unitn.it")
@License("General Public License Version 3 (GPLv3)")

public class SurfaceTemperatureMethods {
	
	private double surfaceTemperature1;
	private double surfaceTemperature2;
	private double surfaceTemperature;
	private double deltaTemperature;
	
	private ProblemQuantities variables;
	private Leaf leafparameters;		
	private Parameters parameters;
	
	

	public double computeSurfaceTemperature(double shortWaveRadiation, double residual, double sensibleHeatTransferCoefficient, double airTemperature, double surfaceArea, double stress, double latentHeatTransferCoefficient,
	    		double delta, double vaporPressure, double saturationVaporPressure, int	side, double longWaveRadiation){
	    	// A sunlit/shaded sub-canopy can have zero area. Its temperature is
	    	// undefined, but returning air temperature keeps diagnostics finite and
	    	// contributes no flux because all downstream terms are area-weighted.
	    	if (!(surfaceArea > 0.0) || !Double.isFinite(surfaceArea)) return airTemperature;
	    	// Linearise the radiative sink about leaf emission at air temperature,
	    	// not the incoming sky longwave flux. Keep the area factor in both terms.
	    	leafparameters = Leaf.getInstance();
	    	parameters = Parameters.getInstance();
	    	double leafEmission = leafparameters.longWaveEmittance
	    			* parameters.stefanBoltzmannConstant * pow(airTemperature, 4);

	    	surfaceTemperature1 = (shortWaveRadiation - residual + sensibleHeatTransferCoefficient * airTemperature * surfaceArea +
	    							stress * latentHeatTransferCoefficient*(delta * airTemperature + vaporPressure - saturationVaporPressure) * surfaceArea + side * leafEmission * 4 * surfaceArea);
	    	
	    	surfaceTemperature2 =(1/(sensibleHeatTransferCoefficient*surfaceArea + stress*latentHeatTransferCoefficient * delta *surfaceArea + side * leafEmission / airTemperature * 4 * surfaceArea));
    	
    	surfaceTemperature = surfaceTemperature1*surfaceTemperature2;
    	
		return surfaceTemperature;}

	/** Exact Stefan--Boltzmann counterpart of the legacy linearised leaf solve.
	 * The longwave reference remains air temperature in this first extension, so
	 * enabling it isolates nonlinearity from any future sky-longwave formulation. */
	public double computeNonlinearSurfaceTemperature(double shortWaveRadiation, double longwaveDown,
			double sensibleHeatTransferCoefficient, double airTemperature, double surfaceArea,
			double stress, double latentHeatTransferCoefficient, double delta,
			double vaporPressure, double saturationVaporPressure, int side) {
		if (!(surfaceArea > 0.0) || !Double.isFinite(surfaceArea)) return airTemperature;
		leafparameters = Leaf.getInstance(); parameters = Parameters.getInstance();
		double lo = airTemperature - 80.0, hi = airTemperature + 100.0;
		for (int i=0; i<100; i++) {
			double t = 0.5*(lo+hi);
			// Top surface receives prescribed sky Ldown; bottom surface receives the
			// air-temperature environmental approximation. Both sides emit eps*sigma*T4.
			double incoming = surfaceArea*leafparameters.longWaveEmittance
					*(longwaveDown + parameters.stefanBoltzmannConstant*pow(airTemperature,4));
			double emitted = surfaceArea*side*leafparameters.longWaveEmittance
					*parameters.stefanBoltzmannConstant*pow(t,4);
			double sensible = surfaceArea*sensibleHeatTransferCoefficient*(t-airTemperature);
			double latent = surfaceArea*stress*latentHeatTransferCoefficient
					*(delta*(t-airTemperature) + saturationVaporPressure-vaporPressure);
			double f = shortWaveRadiation + incoming - emitted - sensible - latent;
			if (f > 0.0) lo=t; else hi=t;
		}
		return 0.5*(lo+hi);
	}
	
	
	
	
	
	public double computeDeltaLeafTemperature(double absorbedRadiation, double residual, double airTemperature, double canopyArea, double stress, double atmosphericPressure){
    		
		leafparameters = Leaf.getInstance();
		parameters = Parameters.getInstance();
		variables = ProblemQuantities.getInstance();
		
		surfaceTemperature1= absorbedRadiation -leafparameters.leafSide*canopyArea*(leafparameters.longWaveEmittance * parameters.stefanBoltzmannConstant*pow (airTemperature, 4)) -2*parameters.latentHeatEvaporation*stress*canopyArea*0.622/atmosphericPressure*(variables.saturationVaporPressure-variables.vaporPressure)-residual;
		
		surfaceTemperature2=1/(leafparameters.leafSide*canopyArea*(leafparameters.longWaveEmittance * parameters.stefanBoltzmannConstant*pow (airTemperature, 3)) + 2*variables.convectiveTransferCoefficient*canopyArea + 2*parameters.latentHeatEvaporation*stress*canopyArea*0.622/atmosphericPressure*variables.delta);
		
    	deltaTemperature = surfaceTemperature1*surfaceTemperature2;
    	
    	return deltaTemperature;
    	
	}


}
