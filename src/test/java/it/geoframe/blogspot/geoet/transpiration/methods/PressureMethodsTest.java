package it.geoframe.blogspot.geoet.transpiration.methods;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import it.geoframe.blogspot.geoet.data.ProblemQuantities;
import it.geoframe.blogspot.geoet.stressfactor.methods.EnvironmentalStress;

/** Regression tests for the VPD quantity used by the optional VPD stress. */
public class PressureMethodsTest {

    private static final double AIR_TEMPERATURE_K = 293.15;
    private static final double WATER_MOLAR_MASS = 0.018;
    private static final double LATENT_HEAT_EVAPORATION = 2.45e6;
    private static final double GAS_CONSTANT = 8.314;

    @Test
    public void vpdIsZeroAtSaturation() {
        PressureMethods pressure = new PressureMethods();
        double saturation = pressure.computeSaturationVaporPressure(
                AIR_TEMPERATURE_K, WATER_MOLAR_MASS, LATENT_HEAT_EVAPORATION, GAS_CONSTANT);

        assertEquals(0.0, pressure.computeVapourPressureDeficit(saturation, saturation), 1e-12);
    }

    @Test
    public void vpdIncreasesAsRelativeHumidityFalls() {
        PressureMethods pressure = new PressureMethods();
        double saturation = pressure.computeSaturationVaporPressure(
                AIR_TEMPERATURE_K, WATER_MOLAR_MASS, LATENT_HEAT_EVAPORATION, GAS_CONSTANT);
        double vpdAt80 = pressure.computeVapourPressureDeficit(0.80 * saturation, saturation);
        double vpdAt40 = pressure.computeVapourPressureDeficit(0.40 * saturation, saturation);

        assertTrue(vpdAt80 > 0.0);
        assertTrue(vpdAt40 > vpdAt80);
    }

    @Test
    public void vpdStressDeclinesAsTrueVpdIncreases() {
        ProblemQuantities quantities = ProblemQuantities.getInstance();
        EnvironmentalStress stress = new EnvironmentalStress();

        quantities.vapourPressureDeficit = 0.0;
        double saturatedAirStress = stress.computeVapourPressureStress(AIR_TEMPERATURE_K, 5.0);
        quantities.vapourPressureDeficit = 2.0;
        double dryAirStress = stress.computeVapourPressureStress(AIR_TEMPERATURE_K, 5.0);

        assertEquals(1.0, saturatedAirStress, 1e-12);
        assertTrue(dryAirStress < saturatedAirStress);
    }
}
