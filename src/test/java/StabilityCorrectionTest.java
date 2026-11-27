import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import org.junit.Test;
import it.geoframe.blogspot.geoet.soilevaporation.methods.SoilEnergyBalanceSolver;
import it.geoframe.blogspot.geoet.soilevaporation.methods.SoilEnergyBalanceSolver.SurfacePhase;
import it.geoframe.blogspot.geoet.soilevaporation.methods.SurfaceAerodynamicResistance;

/**
 * Commit 8: Louis (1979) stability correction of the exposed-surface aerodynamic
 * resistance.  Four properties are checked, each stated in the SKILL of the change:
 * the neutral limit reproduces the uncorrected model, the stable branch is capped,
 * the sensible heat flux stays monotonic in the surface temperature (the cap's
 * numerical purpose), and the solver closes its balance with the corrected resistance.
 */
public final class StabilityCorrectionTest {

    private static final double K = 0.41, Z = 10.0, LOGM = Math.log(10.0 / 0.0024), CAP = 0.2;

    @Test
    public void neutralLimitIsExactlyOne() {
        assertEquals(1.0, SurfaceAerodynamicResistance.louisStabilityFactor(0.0, LOGM, K, CAP), 0.0);
        assertEquals(1.0, SurfaceAerodynamicResistance.louisStabilityFactor(Double.NaN, LOGM, K, CAP), 0.0);
        // continuous through zero from both sides
        assertEquals(1.0, SurfaceAerodynamicResistance.louisStabilityFactor(1e-9, LOGM, K, CAP), 1e-7);
        assertEquals(1.0, SurfaceAerodynamicResistance.louisStabilityFactor(-1e-9, LOGM, K, CAP), 1e-4);
    }

    @Test
    public void stableBranchIsLouisAndCapped() {
        double f01 = SurfaceAerodynamicResistance.louisStabilityFactor(0.1, LOGM, K, CAP);
        assertEquals(1.0 / Math.pow(1.0 + 4.7 * 0.1, 2), f01, 1e-12);
        double fCap = 1.0 / Math.pow(1.0 + 4.7 * CAP, 2);
        assertEquals(fCap, SurfaceAerodynamicResistance.louisStabilityFactor(0.2, LOGM, K, CAP), 1e-12);
        assertEquals(fCap, SurfaceAerodynamicResistance.louisStabilityFactor(5.0, LOGM, K, CAP), 1e-12);
        assertEquals(fCap, SurfaceAerodynamicResistance.louisStabilityFactor(70.0, LOGM, K, CAP), 1e-12);
        // unstable side enhances transfer
        assertTrue(SurfaceAerodynamicResistance.louisStabilityFactor(-1.0, LOGM, K, CAP) > 1.0);
    }

    @Test
    public void sensibleHeatIsMonotonicInSurfaceTemperature() {
        // H(Ts) = rho cp (Ts - Ta) F(Ri(Ts)) / ra0 must be strictly increasing in Ts over the
        // whole bisection bracket, for calm and windy cases, or the balance may have two roots.
        final double ta = 268.15, ra0 = 500.0;
        for (double u : new double[] {0.1, 0.5, 1.0, 3.0, 8.0}) {
            double prev = Double.NEGATIVE_INFINITY;
            for (double ts = ta - 60.0; ts <= ta + 60.0; ts += 0.05) {
                double ri = SurfaceAerodynamicResistance.bulkRichardson(Z, u, ta, ts);
                double f = SurfaceAerodynamicResistance.louisStabilityFactor(ri, LOGM, K, CAP);
                double h = (ts - ta) * f / ra0;
                assertTrue("H not increasing at u=" + u + " Ts=" + ts, h > prev);
                prev = h;
            }
        }
    }

    @Test
    public void richardsonUsesTheTemperatureLayerWithInterpolatedWind() {
        // z_u = 10 m, z_t = 2 m, z_0m = 0.0024 m: the wind at 2 m is u10 ln(2/z0)/ln(10/z0)
        // and Ri is formed over [0, 2 m]; against the single-layer form at 10 m the ratio is
        // (2/10) / (ln(2/z0)/ln(10/z0))^2 = 0.307.
        final double u10 = 2.0, ta = 268.15, ts = 264.15;
        SoilEnergyBalanceSolver.Stability one = new SoilEnergyBalanceSolver.Stability(Z, u10, LOGM, K, CAP);
        SoilEnergyBalanceSolver.Stability two = new SoilEnergyBalanceSolver.Stability(Z, u10, 2.0, LOGM, K, CAP, false);
        double logT = Math.log(2.0 / 0.0024);
        assertEquals(u10 * logT / LOGM, two.windAtTemperatureHeight, 1e-12);
        double riOne = SurfaceAerodynamicResistance.bulkRichardson(Z, u10, ta, ts);
        double riTwo = SurfaceAerodynamicResistance.bulkRichardson(2.0, two.windAtTemperatureHeight, ta, ts);
        assertEquals(0.2 / Math.pow(logT / LOGM, 2), riTwo / riOne, 1e-9);
        assertTrue(riTwo < riOne);
        // and the solver sees the two-layer number, not the single-layer one
        SoilEnergyBalanceSolver.Result r = run(two);
        assertTrue(r.bulkRichardson > 0.0 && Double.isFinite(r.stabilityFactor));
        try { new SoilEnergyBalanceSolver.Stability(Z, u10, 12.0, LOGM, K, CAP, false); assertTrue("z_t above z_u must be refused", false); }
        catch (IllegalArgumentException expected) { }
    }

    @Test
    public void capAboveCriticalIsRefused() {
        try {
            new SoilEnergyBalanceSolver.Stability(Z, 1.0, LOGM, K, 0.25);
            assertTrue("a cap above 0.2 must be refused", false);
        } catch (IllegalArgumentException expected) { }
    }

    private static SoilEnergyBalanceSolver.Result run(SoilEnergyBalanceSolver.Stability st) {
        return run(st, true);
    }
    private static SoilEnergyBalanceSolver.Result run(SoilEnergyBalanceSolver.Stability st, boolean freeConvection) {
        // snow surface at night: no shortwave, cold air, conductive ground, ICE phase, cap on
        return new SoilEnergyBalanceSolver().solve(0.0, 230.0, 268.15, 300.0, 90000.0, 1.0,
                400.0, 0.0, 0.0, 0.99, freeConvection, true, 3.0, 272.0, Double.NaN, Double.NaN, 3600.0,
                0.5, SurfacePhase.ICE, false, null, 2100.0, 0.0, null, st);
    }

    @Test
    public void hugeWindReproducesTheUncorrectedSolve() {
        // Pure resistance path (free-convection floor off), so the only difference the
        // correction can make is F, and u = 1e6 m s-1 makes |Ri| ~ 1e-12, F = 1.
        SoilEnergyBalanceSolver.Result off = run(null, false);
        SoilEnergyBalanceSolver.Result on = run(new SoilEnergyBalanceSolver.Stability(Z, 1.0e6, LOGM, K, CAP), false);
        assertEquals(off.temperatureK, on.temperatureK, 1e-6);
        assertEquals(off.sensibleHeat, on.sensibleHeat, 1e-6);
        assertEquals(off.latentHeat, on.latentHeat, 1e-6);
        assertEquals(400.0, on.aerodynamicResistanceUsed, 1e-6);
        assertEquals(1.0, on.stabilityFactor, 1e-9);
    }

    @Test
    public void freeConvectionFloorIsSuppressedOnTheStableSideOnly() {
        // Stable case (surface colder than air).  With the correction on, the symmetric
        // Nu = 0.15 Ra^(1/3) floor must not act, so the free-convection solve equals the
        // forced-only solve once F = 1 (huge wind).
        SoilEnergyBalanceSolver.Stability st = new SoilEnergyBalanceSolver.Stability(Z, 1.0e6, LOGM, K, CAP);
        SoilEnergyBalanceSolver.Result free = run(st, true), forced = run(st, false);
        assertTrue("stable test case", free.temperatureK < 268.15);
        assertEquals(forced.temperatureK, free.temperatureK, 1e-6);
        assertEquals(forced.sensibleHeat, free.sensibleHeat, 1e-6);
        // and with the correction OFF the historical symmetric floor still acts (legacy kept)
        SoilEnergyBalanceSolver.Result legacyFree = run(null, true), legacyForced = run(null, false);
        assertTrue(Math.abs(legacyFree.sensibleHeat - legacyForced.sensibleHeat) > 1.0);
    }

    @Test
    public void calmStableNightUsesTheCappedResistanceAndCloses() {
        SoilEnergyBalanceSolver.Result off = run(null);
        SoilEnergyBalanceSolver.Result on = run(new SoilEnergyBalanceSolver.Stability(Z, 0.5, LOGM, K, CAP));
        assertTrue("surface colder than air", on.temperatureK < 268.15);
        assertTrue("stable", on.bulkRichardson > 0.0);
        double fExpected = SurfaceAerodynamicResistance.louisStabilityFactor(on.bulkRichardson, LOGM, K, CAP);
        assertEquals(fExpected, on.stabilityFactor, 1e-12);
        assertEquals(400.0 / fExpected, on.aerodynamicResistanceUsed, 1e-9);
        // the reported fluxes are the ones the balance closed with
        assertEquals(0.0, on.residual, 0.01);
        // less downward sensible heat than the neutral solve, so the surface is colder
        assertTrue(Math.abs(on.sensibleHeat) < Math.abs(off.sensibleHeat));
        assertTrue(on.temperatureK < off.temperatureK);
    }
}
