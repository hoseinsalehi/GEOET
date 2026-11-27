import it.geoframe.blogspot.geoet.soilevaporation.methods.SoilEnergyBalanceSolver;

/**
 * Test cases for the conductive ground-heat-flux term (Commit 2).
 *
 * These are arithmetic and invariant checks on the solver itself: no field data
 * is used and none is implied.  The meteorology is a plain, clearly-stated set
 * of values chosen only to exercise the code path.
 *
 * Run:  java -cp <build>:. ConductiveGroundHeatFluxTest
 */
import static org.junit.Assert.assertEquals;
import org.junit.Test;

public final class ConductiveGroundHeatFluxTest {

    private static int failures = 0;

    private static void check(String name, boolean ok, String detail) {
        System.out.printf("%-58s %s   %s%n", name, ok ? "PASS" : "FAIL", detail);
        if (!ok) failures++;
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
        // Plain meteorology, stated explicitly; not measurements.
        final double sw = 300.0, lwDown = 330.0, ta = 293.15, ea = 1200.0, p = 101325.0;
        final double wind = 2.0, ra = 104.0, rs = 52.0, gPrescribed = 40.0, eps = 0.96;

        // 1. Legacy path is untouched: the new overload with NaN conduction must
        //    return exactly what the old signature returns.
        SoilEnergyBalanceSolver.Result legacy =
                new SoilEnergyBalanceSolver().solve(sw, lwDown, ta, ea, p, wind, ra, rs, gPrescribed, eps, true, false);
        SoilEnergyBalanceSolver.Result legacyExplicit =
                new SoilEnergyBalanceSolver().solve(sw, lwDown, ta, ea, p, wind, ra, rs, gPrescribed, eps, true, false,
                        Double.NaN, Double.NaN);
        check("legacy call equals NaN-conduction call, temperature",
                legacy.temperatureK == legacyExplicit.temperatureK,
                String.format("%.12f vs %.12f", legacy.temperatureK, legacyExplicit.temperatureK));
        check("legacy call reports the prescribed flux",
                legacy.groundFlux == gPrescribed,
                String.format("groundFlux %.6f, prescribed %.6f", legacy.groundFlux, gPrescribed));

        // 2. With the term on, the reported flux must equal Cs*(Ts-Tg) exactly.
        final double k = 1.2, depth = 0.35, tg = 291.0;
        final double cs = k / depth;
        SoilEnergyBalanceSolver.Result cond =
                new SoilEnergyBalanceSolver().solve(sw, lwDown, ta, ea, p, wind, ra, rs, gPrescribed, eps, true, false,
                        cs, tg);
        double expected = cs * (cond.temperatureK - tg);
        check("conductive flux equals Cs*(Ts-Tg)",
                Math.abs(cond.groundFlux - expected) < 1e-9,
                String.format("reported %.9f, recomputed %.9f", cond.groundFlux, expected));

        // 3. The budget must still close with the state-dependent term inside it.
        double residual = cond.netRadiation - cond.groundFlux - cond.sensibleHeat - cond.latentHeat;
        check("Rn - G(Ts) - H - LE closes to the solver tolerance",
                Math.abs(residual) < 0.01 && Math.abs(cond.residual) < 0.01,
                String.format("recomputed %.6f, reported %.6f", residual, cond.residual));

        // 4. Sign convention: G positive downward means a surface warmer than the
        //    reference sends heat down, and a colder surface draws it up.
        SoilEnergyBalanceSolver.Result warm =
                new SoilEnergyBalanceSolver().solve(sw, lwDown, ta, ea, p, wind, ra, rs, gPrescribed, eps, true, false,
                        cs, 280.0);
        SoilEnergyBalanceSolver.Result cold =
                new SoilEnergyBalanceSolver().solve(20.0, 280.0, 268.0, 200.0, p, wind, ra, rs, gPrescribed, eps, true, false,
                        cs, 278.0);
        check("surface above reference gives downward (positive) flux",
                warm.temperatureK > 280.0 && warm.groundFlux > 0.0,
                String.format("Ts %.2f K, Tg 280.00 K, G %.3f", warm.temperatureK, warm.groundFlux));
        check("surface below reference gives upward (negative) flux",
                cold.temperatureK < 278.0 && cold.groundFlux < 0.0,
                String.format("Ts %.2f K, Tg 278.00 K, G %.3f", cold.temperatureK, cold.groundFlux));

        // 5. A larger conductance must pull the surface towards the reference.
        SoilEnergyBalanceSolver.Result weak =
                new SoilEnergyBalanceSolver().solve(sw, lwDown, ta, ea, p, wind, ra, rs, gPrescribed, eps, true, false,
                        0.2, tg);
        SoilEnergyBalanceSolver.Result strong =
                new SoilEnergyBalanceSolver().solve(sw, lwDown, ta, ea, p, wind, ra, rs, gPrescribed, eps, true, false,
                        20.0, tg);
        check("stronger coupling brings the surface closer to the reference",
                Math.abs(strong.temperatureK - tg) < Math.abs(weak.temperatureK - tg),
                String.format("|Ts-Tg| strong %.3f K, weak %.3f K",
                        Math.abs(strong.temperatureK - tg), Math.abs(weak.temperatureK - tg)));

        // 6. A partially supplied cell must fall back, never half-apply.
        SoilEnergyBalanceSolver.Result halfA =
                new SoilEnergyBalanceSolver().solve(sw, lwDown, ta, ea, p, wind, ra, rs, gPrescribed, eps, true, false,
                        cs, Double.NaN);
        SoilEnergyBalanceSolver.Result halfB =
                new SoilEnergyBalanceSolver().solve(sw, lwDown, ta, ea, p, wind, ra, rs, gPrescribed, eps, true, false,
                        Double.NaN, tg);
        check("conductance without a reference falls back to the prescribed flux",
                halfA.groundFlux == gPrescribed, String.format("%.6f", halfA.groundFlux));
        check("reference without a conductance falls back to the prescribed flux",
                halfB.groundFlux == gPrescribed, String.format("%.6f", halfB.groundFlux));

        System.out.println(failures == 0 ? "\nALL TESTS PASSED" : "\n" + failures + " TEST(S) FAILED");
    }
}
