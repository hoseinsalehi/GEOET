package it.geoframe.blogspot.geoet.transpiration.methods;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import it.geoframe.blogspot.geoet.data.Parameters;

public class NonlinearLeafEnergyBalanceSolverTest {
    private static final double TA = 293.15;
    private static final double AREA = 1.0;
    private static final double CH = 12.0;
    private static final double CE = 0.02;
    private final Parameters parameters = Parameters.getInstance();
    private final NonlinearLeafEnergyBalanceSolver solver = new NonlinearLeafEnergyBalanceSolver();

    private double saturation(double temperature) {
        return new PressureMethods().computeSaturationVaporPressure(temperature,
                parameters.waterMolarMass, parameters.latentHeatEvaporation,
                parameters.molarGasConstant);
    }

    private double airEquivalentLongwave() {
        return parameters.stefanBoltzmannConstant * Math.pow(TA, 4);
    }

    @Test
    public void closesResidualForRepresentativeForcing() {
        NonlinearLeafEnergyBalanceSolver.Result result = solver.solve(180.0, 360.0, TA,
                AREA, 0.8, CH, CE, 1400.0, 2);
        assertTrue(Math.abs(result.residual) < 1e-6);
    }

    @Test
    public void equilibriumReturnsAirTemperatureAndZeroFluxes() {
        double eAir = saturation(TA);
        NonlinearLeafEnergyBalanceSolver.Result result = solver.solve(0.0,
                airEquivalentLongwave(), TA, AREA, 1.0, CH, CE, eAir, 2);
        assertEquals(TA, result.temperature, 1e-6);
        assertEquals(0.0, result.sensible, 1e-6);
        assertEquals(0.0, result.latent, 1e-6);
        assertTrue(Math.abs(result.residual) < 1e-6);
    }

    @Test
    public void additionalShortwaveWarmsTheLeaf() {
        double eAir = saturation(TA) - 400.0;
        NonlinearLeafEnergyBalanceSolver.Result dark = solver.solve(0.0,
                airEquivalentLongwave(), TA, AREA, 1.0, CH, CE, eAir, 2);
        NonlinearLeafEnergyBalanceSolver.Result lit = solver.solve(200.0,
                airEquivalentLongwave(), TA, AREA, 1.0, CH, CE, eAir, 2);
        assertTrue(lit.temperature > dark.temperature);
        assertTrue(Math.abs(dark.residual) < 1e-6);
        assertTrue(Math.abs(lit.residual) < 1e-6);
    }
}
