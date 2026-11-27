import it.geoframe.blogspot.geoet.soilevaporation.methods.SoilEnergyBalanceSolver;
import it.geoframe.blogspot.geoet.soilevaporation.methods.SoilEnergyBalanceSolver.SurfacePhase;

/**
 * Numerical tests for the Experiment 3A snow branch: a non-capacitive snow surface
 * over a pure pack resistance, with the Commit 3 thermal state as the pack base.
 * Nothing here asserts a physical outcome about snow; every test is about the
 * equation, the two limits, and the solver's contract on the latent heat.
 */
import static org.junit.Assert.assertEquals;
import org.junit.Test;

public final class SnowBranchTest {

    private static int failures = 0;

    private static void check(String name, boolean ok, double value) {
        System.out.printf("%-66s %s %16.10f%n", name, ok ? "PASS" : "FAIL", value);
        if (!ok) failures++;
    }

    /** One solve with everything but the pack held fixed. */
    private static SoilEnergyBalanceSolver.Result run(double sw, double ta, double ca,
            double tsPrev, double cond, double tg, double rSnow, SurfacePhase phase,
            boolean cap, boolean liquidAtMelt, double eps, double rs) {
        return new SoilEnergyBalanceSolver().solve(sw, 330.0, ta, 400.0, 101325.0, 1.5,
                104.0, rs, 40.0, eps, false, cap, cond, tg, ca, tsPrev, 3600.0,
                rSnow, phase, liquidAtMelt);
    }

    public static void main(String[] args) {
        runChecks();
        if (failures > 0) System.exit(1);
    }

    /** JUnit entry point: the same checks, reported through the JUnit runner. */
    @Test
    public void allChecksPass() {
        failures = 0;
        runChecks();
        assertEquals(name() + ": failed checks", 0, failures);
    }

    private String name() { return getClass().getSimpleName(); }

    static void runChecks() {
        final double ta = 268.15, tg = 274.0, cond = 3.0, ca = 1.0e5, tsPrev = 272.0;

        // 1. No pack reproduces the Commit 3 solve BIT FOR BIT, with and without the
        //    surface heat capacity.  This is the control every historical run needs.
        SoilEnergyBalanceSolver.Result oldNoCa = new SoilEnergyBalanceSolver().solve(
                200.0, 330.0, ta, 400.0, 101325.0, 1.5, 104.0, 100.0, 40.0, 0.96,
                false, false, cond, tg, Double.NaN, Double.NaN, 3600.0);
        SoilEnergyBalanceSolver.Result newNoCa = run(200.0, ta, Double.NaN, Double.NaN,
                cond, tg, Double.NaN, SurfacePhase.LIQUID, false, false, 0.96, 100.0);
        check("no pack, no capacity: identical to the Commit 3 solve",
                newNoCa.temperatureK == oldNoCa.temperatureK
                        && newNoCa.groundFlux == oldNoCa.groundFlux
                        && newNoCa.latentHeat == oldNoCa.latentHeat,
                newNoCa.temperatureK - oldNoCa.temperatureK);
        SoilEnergyBalanceSolver.Result oldCa = new SoilEnergyBalanceSolver().solve(
                200.0, 330.0, ta, 400.0, 101325.0, 1.5, 104.0, 100.0, 40.0, 0.96,
                false, false, cond, tg, ca, tsPrev, 3600.0);
        SoilEnergyBalanceSolver.Result newCa = run(200.0, ta, ca, tsPrev, cond, tg,
                Double.NaN, SurfacePhase.LIQUID, false, false, 0.96, 100.0);
        check("no pack, with capacity: identical to the Commit 3 solve",
                newCa.temperatureK == oldCa.temperatureK
                        && newCa.storageFlux == oldCa.storageFlux,
                newCa.temperatureK - oldCa.temperatureK);
        check("no pack: baseTemperatureK equals the solved surface",
                newCa.baseTemperatureK == newCa.temperatureK && newCa.packFlux == 0.0,
                newCa.baseTemperatureK - newCa.temperatureK);

        // 2. The vanishing-resistance THERMAL limit.  This is a statement about the pack
        //    element alone, so the boundary physics is deliberately held in soil mode -
        //    LIQUID phase, the soil surface resistance, the soil emissivity, no cap.  With
        //    the snow boundary conditions switched on as well the solve is NOT the soil
        //    solve however small R is, and the next check measures that rather than
        //    assuming it.
        SoilEnergyBalanceSolver.Result tiny = run(200.0, ta, ca, tsPrev, cond, tg,
                1.0e-9, SurfacePhase.LIQUID, false, false, 0.96, 100.0);
        check("zero-resistance thermal limit, soil boundary: same surface T (< 1e-6 K)",
                Math.abs(tiny.temperatureK - newCa.temperatureK) < 1.0e-6,
                tiny.temperatureK - newCa.temperatureK);
        check("zero-resistance thermal limit, soil boundary: same ground flux (< 1e-3)",
                Math.abs(tiny.groundFlux - newCa.groundFlux) < 1.0e-3,
                tiny.groundFlux - newCa.groundFlux);
        // The limit is thermal, NOT a reproduction of the snow-free solve: with the snow
        // boundary physics active the same vanishing resistance gives a different surface.
        SoilEnergyBalanceSolver.Result tinyIce = run(200.0, ta, ca, tsPrev, cond, tg,
                1.0e-9, SurfacePhase.ICE, true, false, 0.99, 0.0);
        check("zero resistance with SNOW boundary physics differs from the soil solve",
                Math.abs(tinyIce.temperatureK - newCa.temperatureK) > 1.0,
                tinyIce.temperatureK - newCa.temperatureK);

        // 3. The large-resistance limit decouples the ground.  With NO base capacity the
        //    base sits exactly at the reference temperature; with a capacity it relaxes
        //    towards it over the step, which is a different statement and is checked
        //    separately below.
        SoilEnergyBalanceSolver.Result huge = run(200.0, ta, Double.NaN, Double.NaN, cond, tg,
                1.0e9, SurfacePhase.ICE, false, false, 0.99, 0.0);
        check("R -> infinity drives the pack flux to zero",
                Math.abs(huge.packFlux) < 1.0e-6, huge.packFlux);
        check("R -> infinity drives the ground flux to zero",
                Math.abs(huge.groundFlux) < 1.0e-6, huge.groundFlux);
        check("R -> infinity, ZERO base capacity: base sits at the reference temperature",
                Math.abs(huge.baseTemperatureK - tg) < 1.0e-6, huge.baseTemperatureK - tg);
        // With a base capacity the decoupled base is a weighted mean of its previous
        // value and the reference temperature - a one-step relaxation, not the reference
        // temperature itself.  The expected value is written out in full rather than
        // taken from the implementation.
        SoilEnergyBalanceSolver.Result hugeCa = run(200.0, ta, ca, tsPrev, cond, tg,
                1.0e9, SurfacePhase.ICE, false, false, 0.99, 0.0);
        final double expectedRelax = (ca * tsPrev / 3600.0 + cond * tg)
                / (ca / 3600.0 + cond);
        check("R -> infinity, WITH base capacity: base relaxes towards the reference",
                Math.abs(hugeCa.baseTemperatureK - expectedRelax) < 1.0e-6,
                hugeCa.baseTemperatureK - expectedRelax);
        check("the relaxed base is strictly between its previous value and the reference",
                (hugeCa.baseTemperatureK - tsPrev) * (hugeCa.baseTemperatureK - tg) < 0.0
                        && Math.abs(hugeCa.baseTemperatureK - tg) > 1.0e-3,
                hugeCa.baseTemperatureK - tg);

        // 4. The base identity: whatever crosses the pack leaves the base as conduction
        //    plus storage.  This is what keeps the SYSTEM budget unchanged by the branch.
        double worstBase = 0.0;
        for (double r : new double[] {0.5, 1.0, 2.0, 4.0, 8.0, 16.0}) {
            for (double c : new double[] {Double.NaN, 5.0e4, 2.0e5}) {
                SoilEnergyBalanceSolver.Result x = run(200.0, ta, c,
                        Double.isNaN(c) ? Double.NaN : tsPrev, cond, tg, r,
                        SurfacePhase.ICE, false, false, 0.99, 0.0);
                worstBase = Math.max(worstBase,
                        Math.abs(x.packFlux - (x.groundFlux + x.storageFlux)));
            }
        }
        check("pack flux equals ground flux plus base storage (18 cases)",
                worstBase < 1.0e-9, worstBase);

        // 5. The surface identity, which is what the bisection actually closed.
        double worstSurf = 0.0;
        for (double sw : new double[] {0.0, 50.0, 200.0, 500.0}) {
            for (double r : new double[] {0.5, 2.0, 8.0}) {
                SoilEnergyBalanceSolver.Result x = run(sw, ta, ca, tsPrev, cond, tg, r,
                        SurfacePhase.ICE, false, false, 0.99, 0.0);
                worstSurf = Math.max(worstSurf, Math.abs(
                        x.netRadiation - x.packFlux - x.sensibleHeat - x.latentHeat));
            }
        }
        check("surface budget closes: Rn - Gpack - H - LE (12 cases)",
                worstSurf < 0.02, worstSurf);

        // 6. The pack flux is monotonically decreasing in the resistance.
        boolean monotone = true;
        double prev = Double.POSITIVE_INFINITY, last = 0.0;
        for (double r : new double[] {0.25, 0.5, 1.0, 2.0, 4.0, 8.0, 16.0, 32.0}) {
            SoilEnergyBalanceSolver.Result x = run(400.0, ta, Double.NaN, Double.NaN,
                    cond, tg, r, SurfacePhase.ICE, false, false, 0.99, 0.0);
            if (!(x.packFlux < prev)) monotone = false;
            prev = x.packFlux; last = x.packFlux;
        }
        check("pack flux decreases monotonically over eight resistances", monotone, last);

        // 7. The phase is a single source of truth for the latent heat.
        SoilEnergyBalanceSolver.Result ice = run(200.0, ta, Double.NaN, Double.NaN,
                cond, tg, 2.0, SurfacePhase.ICE, false, false, 0.99, 0.0);
        SoilEnergyBalanceSolver.Result liq = run(200.0, ta, Double.NaN, Double.NaN,
                cond, tg, 2.0, SurfacePhase.LIQUID, false, false, 0.99, 0.0);
        check("ICE reports the latent heat of sublimation",
                ice.latentHeatUsed == 2.834e6, ice.latentHeatUsed);
        check("LIQUID reports the latent heat of vaporisation",
                liq.latentHeatUsed == 2.45e6, liq.latentHeatUsed);

        // 8. At the melting point the two saturation branches coincide, so the whole
        //    difference between the phases is the latent heat and the mass conversion.
        final double esIce = SurfacePhase.ICE.saturationVapourPressure(273.15);
        final double esLiq = SurfacePhase.LIQUID.saturationVapourPressure(273.15);
        check("saturation over ice and over water are equal at 0 C",
                esIce == esLiq, esIce - esLiq);
        final double esIceCold = SurfacePhase.ICE.saturationVapourPressure(263.15);
        final double esLiqCold = SurfacePhase.LIQUID.saturationVapourPressure(263.15);
        check("saturation over ice is below water at -10 C (ratio)",
                esIceCold < esLiqCold, esIceCold / esLiqCold);

        // 9. With the cap on, a snow surface never exceeds the melting point and the
        //    surplus is explicit rather than absorbed.
        SoilEnergyBalanceSolver.Result capped = run(900.0, 278.15, Double.NaN, Double.NaN,
                cond, tg, 4.0, SurfacePhase.ICE, true, false, 0.99, 0.0);
        check("capped snow surface sits exactly at the melting point",
                capped.temperatureK == 273.15, capped.temperatureK - 273.15);
        check("capped solve returns a positive melt surplus", capped.meltEnergy > 0.0,
                capped.meltEnergy);
        check("capped solve still closes the surface budget",
                Math.abs(capped.netRadiation - capped.packFlux - capped.sensibleHeat
                        - capped.latentHeat - capped.meltEnergy) < 1.0e-9,
                capped.netRadiation - capped.packFlux - capped.sensibleHeat
                        - capped.latentHeat - capped.meltEnergy);

        // 10. The wet-snow sensitivity changes the melting hour and nothing else.
        SoilEnergyBalanceSolver.Result wet = run(900.0, 278.15, Double.NaN, Double.NaN,
                cond, tg, 4.0, SurfacePhase.ICE, true, true, 0.99, 0.0);
        check("melt-surface-liquid switches the latent heat at a capped surface",
                wet.latentHeatUsed == 2.45e6 && capped.latentHeatUsed == 2.834e6,
                wet.latentHeatUsed - capped.latentHeatUsed);
        check("melt-surface-liquid leaves the surface temperature at the melting point",
                wet.temperatureK == capped.temperatureK, wet.temperatureK - capped.temperatureK);
        // The sub-freezing control must be a case in which the cap does NOT fire, or the
        // test proves nothing: the first attempt used 200 W m-2 with air at -5 C and a
        // resistive pack, whose free solve rises ABOVE the melting point, so the cap fired
        // and the sensitivity legitimately changed the latent heat.  Night, deep cold.
        SoilEnergyBalanceSolver.Result subFreezingIce = run(0.0, 258.15, Double.NaN,
                Double.NaN, cond, 272.0, 4.0, SurfacePhase.ICE, true, false, 0.99, 0.0);
        SoilEnergyBalanceSolver.Result subFreezingWet = run(0.0, 258.15, Double.NaN,
                Double.NaN, cond, 272.0, 4.0, SurfacePhase.ICE, true, true, 0.99, 0.0);
        check("the sub-freezing control really is below the melting point",
                subFreezingIce.temperatureK < 273.15 && subFreezingIce.meltEnergy == 0.0,
                subFreezingIce.temperatureK - 273.15);
        check("melt-surface-liquid leaves sub-freezing hours untouched",
                subFreezingIce.temperatureK == subFreezingWet.temperatureK
                        && subFreezingIce.latentHeatUsed == subFreezingWet.latentHeatUsed,
                subFreezingIce.latentHeatUsed - subFreezingWet.latentHeatUsed);

        // 11. A pack without a conductive ground heat flux is refused, not mixed.
        boolean threw = false;
        try {
            run(200.0, ta, Double.NaN, Double.NaN, Double.NaN, Double.NaN, 2.0,
                    SurfacePhase.ICE, false, false, 0.99, 0.0);
        } catch (IllegalArgumentException e) {
            threw = e.getMessage().contains("conductive ground heat flux");
        }
        check("pack without conduction throws and names the option", threw, 0.0);

        System.out.printf("%nSnowBranchTest: %s (%d failure(s))%n",
                failures == 0 ? "ALL PASS" : "FAILURES", failures);
    }

}
