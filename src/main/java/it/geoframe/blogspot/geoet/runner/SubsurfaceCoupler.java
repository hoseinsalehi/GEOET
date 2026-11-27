package it.geoframe.blogspot.geoet.runner;

import org.joda.time.DateTime;

/**
 * Hour-by-hour coupling of the surface model to an external subsurface model (2026-11-17), e.g. WHETGEO-1D
 * with BrokerGEO in GEOSPACE-1D. The runner loops cell-outer and time-inner; for every cell-hour it asks the
 * coupler for the soil moisture BEFORE solving the surface and hands it the fluxes AFTER. The subsurface model
 * therefore advances one hour per call of {@link #fluxes}, and the surface sees the soil state of the previous
 * hour (explicit, one-step-lagged coupling, as in GEOSPACE-1D).
 *
 * When no coupler is installed, or {@link #soilMoisture} returns null for a cell, the runner is unchanged.
 */
public interface SubsurfaceCoupler {

    /** {theta of the evaporating surface layer, theta of the root zone} in m3 m-3, or null if the cell is not coupled. */
    double[] soilMoisture(int sourceCell, DateTime date);

    /** Surface fluxes of the cell-hour just solved, mm per time step (negative = condensation). */
    void fluxes(int sourceCell, DateTime date, double evaporation, double transpiration, double evapoTranspiration);
}
