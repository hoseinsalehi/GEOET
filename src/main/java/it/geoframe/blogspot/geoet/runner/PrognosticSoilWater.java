package it.geoframe.blogspot.geoet.runner;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;

/**
 * Prognostic root-zone water balance for one cell.
 *
 * <p>The baseline forcing prescribes {@code soil_moisture} from a satellite product. Because that
 * field is imposed from outside, the root-zone reservoir is never drained or refilled by the model,
 * and root depth cancels out of the FAO-56 stress expression: the depletion and the total available
 * water are both proportional to the root depth, so their ratio — and therefore the stress
 * coefficient — is independent of it. Root depth can only matter once the reservoir it sizes is
 * actually integrated in time. This class does that integration.
 *
 * <p>State is the root-zone mean volumetric water content. Storage is recomputed from the current
 * root depth at every step, so a growing root zone is assumed to explore soil at the same water
 * content rather than to dilute the existing store.
 *
 * <p>Hourly step, all fluxes in mm:
 * <ol>
 *   <li>Precipitation is snowfall when a snowpack is present or air temperature is below freezing,
 *       and rainfall otherwise. Snowfall does not infiltrate.</li>
 *   <li>A decrease in the prescribed snow water equivalent is melt. It is accumulated and released
 *       with a linear reservoir of time constant {@code meltTauHours}, because the snow product is
 *       daily and would otherwise deliver a whole day of melt in a single hour.</li>
 *   <li>Infiltration is rainfall plus released melt.</li>
 *   <li>Evapotranspiration of the previous step is removed (explicit Euler; the current step's
 *       evapotranspiration is not yet known because the stress that produces it is what this
 *       balance feeds).</li>
 *   <li>Storage above saturation becomes saturation-excess runoff.</li>
 *   <li>Storage above field capacity drains with a linear reservoir of time constant
 *       {@code drainageTauHours}.</li>
 *   <li>Storage is floored at {@code residualFraction} of the wilting point. Water taken by the
 *       floor is accumulated separately as an unclosed residual rather than silently discarded.</li>
 * </ol>
 */
final class PrognosticSoilWater {

    static final String HEADER =
            "cell,theta,pending_melt_mm,previous_swe_mm,steps,storage_start_mm,storage_end_mm,"
            + "precip_mm,snowfall_mm,melt_mm,infiltration_mm,et_mm,drainage_mm,runoff_mm,"
            + "floor_residual_mm,depth_change_mm";

    double theta = Double.NaN;
    double pendingMelt;
    double previousSwe = Double.NaN;

    private double storageStart = Double.NaN;
    private double storageEnd;
    private double sumPrecip, sumSnowfall, sumMelt, sumInfiltration, sumEt, sumDrainage, sumRunoff,
            sumFloorResidual;
    private double previousCapacity = Double.NaN;
    private double depthChange;
    private int steps;

    boolean initialised() {
        return Double.isFinite(theta);
    }

    void initialise(double thetaInit) {
        theta = thetaInit;
    }

    /**
     * Advance one hourly step and return the updated root-zone water content.
     *
     * @param precipitation      mm in this hour; non-finite is treated as zero
     * @param snowWaterEquivalent prescribed pack, mm; non-finite disables the snow terms
     * @param airTemperature     K
     * @param evapoTranspiration mm removed in the previous step
     * @param fieldCapacity      m3 m-3
     * @param wiltingPoint       m3 m-3
     * @param saturation         m3 m-3
     * @param reservoirDepth     m, thickness of the soil column the balance is written over.
     *                           This is deliberately NOT the same quantity as the seasonally
     *                           growing root depth: with reservoir-depth-mode=root the caller
     *                           passes the dynamic root depth and the reservoir shrinks with it,
     *                           which drives the bucket to 40 mm at the cells whose root depth
     *                           follows a growth curve and makes theta hyper-responsive. With
     *                           mode=mature the caller passes the per-cell mature depth, so the
     *                           soil column is a fixed physical property and only uptake is
     *                           seasonal.
     */
    double step(double precipitation, double snowWaterEquivalent, double airTemperature,
            double evapoTranspiration, double fieldCapacity, double wiltingPoint, double saturation,
            double reservoirDepth, double drainageTauHours, double meltTauHours, double snowThreshold,
            double residualFraction) {

        double zr = Math.max(Math.abs(reservoirDepth), 0.05);
        double capacity = 1000.0 * zr;
        double storage = theta * capacity;
        if (!Double.isFinite(storageStart)) {
            storageStart = storage;
        }
        if (Double.isFinite(previousCapacity) && previousCapacity != capacity) {
            // Water content is the state, so a change in column thickness changes storage with
            // no water crossing a boundary. Accumulate it so the flux ledger still closes.
            depthChange += theta * (capacity - previousCapacity);
        }
        previousCapacity = capacity;

        double precip = Double.isFinite(precipitation) && precipitation > 0.0 ? precipitation : 0.0;
        boolean pack = Double.isFinite(snowWaterEquivalent) && snowWaterEquivalent > snowThreshold;
        boolean freezing = Double.isFinite(airTemperature) && airTemperature < 273.15;
        double snowfall = (pack || freezing) ? precip : 0.0;
        double rainfall = precip - snowfall;

        if (Double.isFinite(snowWaterEquivalent)) {
            if (Double.isFinite(previousSwe) && previousSwe > snowWaterEquivalent) {
                pendingMelt += previousSwe - snowWaterEquivalent;
            }
            previousSwe = snowWaterEquivalent;
        }
        double melt = pendingMelt / Math.max(meltTauHours, 1.0);
        pendingMelt -= melt;

        double infiltration = rainfall + melt;
        double et = Double.isFinite(evapoTranspiration) && evapoTranspiration > 0.0
                ? evapoTranspiration : 0.0;
        storage += infiltration - et;

        double storageSaturated = saturation * capacity;
        double runoff = 0.0;
        if (Double.isFinite(storageSaturated) && storage > storageSaturated) {
            runoff = storage - storageSaturated;
            storage = storageSaturated;
        }

        double storageFieldCapacity = fieldCapacity * capacity;
        double drainage = 0.0;
        if (storage > storageFieldCapacity) {
            drainage = (storage - storageFieldCapacity) / Math.max(drainageTauHours, 1.0);
            storage -= drainage;
        }

        double storageFloor = residualFraction * wiltingPoint * capacity;
        double floorResidual = 0.0;
        if (storage < storageFloor) {
            floorResidual = storageFloor - storage;
            storage = storageFloor;
        }

        theta = storage / capacity;
        storageEnd = storage;
        sumPrecip += precip;
        sumSnowfall += snowfall;
        sumMelt += melt;
        sumInfiltration += infiltration;
        sumEt += et;
        sumDrainage += drainage;
        sumRunoff += runoff;
        sumFloorResidual += floorResidual;
        steps++;
        return theta;
    }

    private void writeRow(Writer writer, int cell) throws IOException {
        writer.write(String.format(Locale.ROOT,
                "%d,%.6f,%.6f,%.6f,%d,%.4f,%.4f,%.4f,%.4f,%.4f,%.4f,%.4f,%.4f,%.4f,%.6f,%.4f%n",
                cell, theta, pendingMelt, Double.isFinite(previousSwe) ? previousSwe : -9999.0,
                steps, Double.isFinite(storageStart) ? storageStart : -9999.0, storageEnd,
                sumPrecip, sumSnowfall, sumMelt, sumInfiltration, sumEt, sumDrainage, sumRunoff,
                sumFloorResidual, depthChange));
    }

    /** Write per-cell end state and the flux totals accumulated over this invocation. */
    static void save(String file, PrognosticSoilWater[] states) throws IOException {
        if (file == null || file.trim().isEmpty()) {
            return;
        }
        Path path = Paths.get(file.trim());
        if (path.getParent() != null) {
            Files.createDirectories(path.getParent());
        }
        try (Writer writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
            writer.write(HEADER);
            writer.write("\n");
            for (int cell = 0; cell < states.length; cell++) {
                if (states[cell] != null && states[cell].initialised()) {
                    states[cell].writeRow(writer, cell);
                }
            }
        }
    }

    /**
     * Read carry-over state written by a previous invocation. Cells absent from the file are left
     * uninitialised and will be initialised from the prescribed soil moisture at their first step.
     */
    static PrognosticSoilWater[] load(String file, int cellLen) throws IOException {
        PrognosticSoilWater[] states = new PrognosticSoilWater[cellLen];
        for (int cell = 0; cell < cellLen; cell++) {
            states[cell] = new PrognosticSoilWater();
        }
        if (file == null || file.trim().isEmpty()) {
            return states;
        }
        Path path = Paths.get(file.trim());
        if (!Files.isReadable(path)) {
            throw new IllegalArgumentException("Unreadable prognostic soil water state file: " + path);
        }
        try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#") || line.startsWith("cell,")) {
                    continue;
                }
                String[] parts = line.split(",", -1);
                if (parts.length < 4) {
                    throw new IllegalArgumentException("Invalid prognostic state row: " + line);
                }
                int cell = Integer.parseInt(parts[0].trim());
                if (cell < 0 || cell >= cellLen) {
                    throw new IllegalArgumentException("Prognostic state cell out of range: " + line);
                }
                double thetaInit = Double.parseDouble(parts[1].trim());
                if (!Double.isFinite(thetaInit) || thetaInit <= 0.0 || thetaInit > 1.0) {
                    throw new IllegalArgumentException("Prognostic state theta out of range: " + line);
                }
                states[cell].theta = thetaInit;
                states[cell].pendingMelt = Double.parseDouble(parts[2].trim());
                double swe = Double.parseDouble(parts[3].trim());
                states[cell].previousSwe = swe <= -9998.0 ? Double.NaN : swe;
            }
        }
        return states;
    }
}
