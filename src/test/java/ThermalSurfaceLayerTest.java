import it.geoframe.blogspot.geoet.soilevaporation.methods.SoilEnergyBalanceSolver;

/**
 * Numerical tests for the prognostic surface heat capacity.  Nothing here asserts a
 * physical outcome; every test is about the equation and the solver's contract.
 */
import static org.junit.Assert.assertEquals;
import org.junit.Test;

public final class ThermalSurfaceLayerTest {

    private static int failures = 0;

    private static void check(String name, boolean ok, double value) {
        System.out.printf("%-62s %s %14.8f%n", name, ok ? "PASS" : "FAIL", value);
        if (!ok) failures++;
    }

    private static SoilEnergyBalanceSolver.Result run(double sw, double ta, double ca,
            double tsPrev, double conductance, double tg) {
        return new SoilEnergyBalanceSolver().solve(sw, 330.0, ta, 1200.0, 101325.0, 1.5,
                104.0, 100.0, 40.0, 0.96, false, false, conductance, tg, ca, tsPrev, 3600.0);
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
        final double ta = 293.15, tg = 291.0, cond = 3.0;

        // 1. Zero capacity reproduces the non-capacitive solve BIT FOR BIT, and so does a
        //    non-finite previous temperature: both are the controls the runs rely on.
        SoilEnergyBalanceSolver.Result base = run(300.0, ta, Double.NaN, Double.NaN, cond, tg);
        SoilEnergyBalanceSolver.Result zero = run(300.0, ta, 0.0, 290.0, cond, tg);
        SoilEnergyBalanceSolver.Result cold = run(300.0, ta, 1.0e5, Double.NaN, cond, tg);
        check("zero capacity reproduces the non-capacitive solve",
                zero.temperatureK == base.temperatureK && zero.storageFlux == 0.0,
                zero.temperatureK - base.temperatureK);
        check("no previous temperature reproduces it too",
                cold.temperatureK == base.temperatureK && cold.storageFlux == 0.0,
                cold.temperatureK - base.temperatureK);

        // 2. The storage term is exactly C_A (Ts - Ts_prev) / dt at the solution.
        final double ca = 1.0e5, tsPrev = 290.0;
        SoilEnergyBalanceSolver.Result r = run(300.0, ta, ca, tsPrev, cond, tg);
        final double expected = ca * (r.temperatureK - tsPrev) / 3600.0;
        check("storage flux equals C_A dT/dt at the solution",
                Math.abs(r.storageFlux - expected) < 1.0e-9, r.storageFlux - expected);

        // 3. The closed identity, which is what the system residual now assembles.
        final double closure = r.netRadiation - r.groundFlux - r.sensibleHeat - r.latentHeat
                - r.storageFlux;
        check("Rn - G - H - LE - storage closes", Math.abs(closure) < 0.02, closure);

        // 4. Monotone in the capacity: a larger capacity pulls the solution toward the
        //    previous temperature and never past it.  This is the behaviour the backward
        //    Euler form is chosen for, and it is what a sign error in the term would break.
        double previous = base.temperatureK;
        boolean monotone = true, bracketed = true;
        for (double c : new double[]{1.0e3, 1.0e4, 5.0e4, 1.0e5, 5.0e5, 1.0e6, 1.0e7, 1.0e8}) {
            SoilEnergyBalanceSolver.Result x = run(300.0, ta, c, tsPrev, cond, tg);
            if (!(x.temperatureK <= previous + 1.0e-9)) monotone = false;
            if (!(x.temperatureK >= tsPrev - 1.0e-6)) bracketed = false;
            previous = x.temperatureK;
        }
        check("solution decreases monotonically with capacity", monotone, previous);
        check("solution never overshoots the previous temperature", bracketed, previous - tsPrev);

        // 5. Monotone in the previous temperature, with a coefficient below one: the surface
        //    remembers, it does not simply copy.
        SoilEnergyBalanceSolver.Result lo = run(300.0, ta, ca, 285.0, cond, tg);
        SoilEnergyBalanceSolver.Result hi = run(300.0, ta, ca, 295.0, cond, tg);
        final double gain = (hi.temperatureK - lo.temperatureK) / 10.0;
        check("solution increases with the previous temperature, gain in (0,1)",
                gain > 0.0 && gain < 1.0, gain);

        // 6. The bracket holds over a wide sweep: every combination must converge with a
        //    residual inside the solver's own tolerance, including capacities far outside
        //    anything physical and a surface driven hard in both directions.
        double worst = 0.0;
        for (double sw : new double[]{0.0, 50.0, 300.0, 900.0}) {
            for (double tAir : new double[]{253.15, 273.15, 293.15, 313.15}) {
                for (double c : new double[]{0.0, 3.0e4, 1.25e5, 2.5e5, 1.0e7}) {
                    for (double prev : new double[]{tAir - 20.0, tAir, tAir + 20.0}) {
                        SoilEnergyBalanceSolver.Result s = run(sw, tAir, c, prev, cond, tAir - 2.0);
                        final double res = s.netRadiation - s.groundFlux - s.sensibleHeat
                                - s.latentHeat - s.storageFlux;
                        worst = Math.max(worst, Math.abs(res));
                    }
                }
            }
        }
        check("240 bracket cases all converge and close", worst < 0.02, worst);

        System.out.println(failures == 0 ? "\nALL TESTS PASSED" : "\n" + failures + " FAILED");
    }
}
