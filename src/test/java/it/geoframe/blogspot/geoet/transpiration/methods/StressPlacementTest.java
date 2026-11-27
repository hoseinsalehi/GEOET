package it.geoframe.blogspot.geoet.transpiration.methods;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import org.junit.Test;
import it.geoframe.blogspot.geoet.data.Parameters;
import it.geoframe.blogspot.geoet.data.ProblemQuantities;
import it.geoframe.blogspot.geoet.transpiration.data.Leaf;

/**
 * Commit 9: the Jarvis stress acts on the stomatal conductance alone.
 * Checks the algebra of latentCoefficient against the two closed forms and the
 * closure of the leaf energy balance under the new placement.
 */
public final class StressPlacementTest {

    /** Publish leaf conductances as LatentHeatMethods would for r_s = 100, r_b = 30 s m-1. */
    private static double publish(double rs, double rb, double k) {
        ProblemQuantities q = ProblemQuantities.getInstance();
        q.leafStomatalResistance = rs;
        q.leafBoundaryLayerConductance = 1.0 / rb;
        q.latentCoefficientPerConductance = k;
        return k / (rs + rb);          // the historical ce
    }

    @Test
    public void flagOffIsTheHistoricalProduct() {
        Parameters p = Parameters.getInstance();
        p.stressOnStomatalConductance = false;
        double ce = publish(100.0, 30.0, 1.0e6);
        for (double f : new double[] {0.0, 0.2, 0.5, 1.0})
            assertEquals(f * ce, NonlinearLeafEnergyBalanceSolver.latentCoefficient(f, ce, p), 0.0);
    }

    @Test
    public void flagOnPutsTheStressOnTheStomatalResistance() {
        Parameters p = Parameters.getInstance();
        p.stressOnStomatalConductance = true;
        try {
            final double rs = 100.0, rb = 30.0, k = 1.0e6;
            double ce = publish(rs, rb, k);
            // f = 1 reproduces ce; f = 0 gives exactly zero
            assertEquals(ce, NonlinearLeafEnergyBalanceSolver.latentCoefficient(1.0, ce, p), 1e-12 * ce);
            assertEquals(0.0, NonlinearLeafEnergyBalanceSolver.latentCoefficient(0.0, ce, p), 0.0);
            // the analytic ratio new/historical = (rs + rb) / (rs + f rb) ... expressed via the two forms
            double[] fs = {0.8, 0.5, 0.3, 0.2, 0.1};
            double[] expectedPct = {4.6, 11.5, 16.2, 18.5, 20.8};   // historical UNDER-prediction, from the review
            for (int i = 0; i < fs.length; i++) {
                double f = fs[i];
                double neu = NonlinearLeafEnergyBalanceSolver.latentCoefficient(f, ce, p);
                double old = f * ce;
                assertEquals(k / (rs / f + rb), neu, 1e-9);
                double pct = 100.0 * (1.0 - old / neu);
                assertEquals("f=" + f, expectedPct[i], pct, 0.1);
                assertTrue(neu > old);
            }
        } finally {
            p.stressOnStomatalConductance = false;
        }
    }

    @Test
    public void leafBalanceClosesUnderTheNewPlacement() {
        Parameters p = Parameters.getInstance();
        Leaf.getInstance();
        boolean saved = p.stressOnStomatalConductance;
        p.stressOnStomatalConductance = true;
        try {
            double ce = publish(100.0, 30.0, 1.0e6);
            NonlinearLeafEnergyBalanceSolver s = new NonlinearLeafEnergyBalanceSolver();
            // sunlit leaf area 1.5, 400 W m-2 absorbed, 300 K air, e_air 1500 Pa, ch 40 W m-2 K-1
            NonlinearLeafEnergyBalanceSolver.Result on = s.solve(400.0, 350.0, 300.0, 1.5, 1.5, 0.5, Double.NaN, 40.0, ce, 1500.0, 2);
            p.stressOnStomatalConductance = false;
            NonlinearLeafEnergyBalanceSolver.Result off = s.solve(400.0, 350.0, 300.0, 1.5, 1.5, 0.5, Double.NaN, 40.0, ce, 1500.0, 2);
            assertEquals(0.0, on.residual, 0.05);
            assertTrue("more transpiration with the stress on r_s only", on.latent > off.latent);
            assertTrue("hence a cooler leaf", on.temperature < off.temperature);
            assertTrue(!on.bracketFailed);
        } finally {
            p.stressOnStomatalConductance = saved;
        }
    }
}
