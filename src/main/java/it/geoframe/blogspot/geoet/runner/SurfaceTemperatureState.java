package it.geoframe.blogspot.geoet.runner;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Surface temperature carried between timesteps, one value per cell and per PFT class.
 *
 * <p>Why its own file rather than a column on the prognostic soil-water state: that state
 * is written one row per cell with no tile dimension, and the soil-water arm's existing
 * files are in that format. Coupling the two would put an unrelated experiment at risk for
 * no benefit, so the surface state is separate and simply does not exist when the
 * prognostic surface temperature is off.
 *
 * <p>Why the key is the PFT class NAME and not the tile index: the tile loop runs over
 * {@code tiles.pft[i]}, a position in whatever library the run was given. A library
 * reordered between two runs would silently re-attach every stored temperature to the
 * wrong tile. The class name is stable across that and readable in the file.
 *
 * <p>Validation is deliberately STRICTER than {@code PrognosticSoilWater.load}. That
 * loader allocates from the current run's cell count and then checks only that each row's
 * cell index is in range, so a file with missing rows loads silently and those cells start
 * uninitialised - harmless there, because an uninitialised water bucket is refilled from
 * the prescribed soil moisture at its first step. Here a missing pair would cold-start and
 * emit a storage pulse that looks like physics, so {@link #requireComplete} fails on it
 * unless the run has declared itself a cold start.
 */
final class SurfaceTemperatureState {

    static final String HEADER =
            "cell,pft,surface_temperature_k,steps,snow_layer_mass,snow_layer_temperature";

    private final Map<String, Double> temperature = new LinkedHashMap<String, Double>();
    /**
     * Layered snowpack carried between timesteps for Experiment 3B: the mass grid and the
     * profile on it, semicolon-separated in the state file.  The pack's time constant is
     * about fifty days, so a profile restarted from any default each month would spend the
     * month relaxing; it must be chained exactly as the surface temperature is.
     */
    private final Map<String, double[]> snowMass = new LinkedHashMap<String, double[]>();
    private final Map<String, double[]> snowTemperature = new LinkedHashMap<String, double[]>();
    private final Map<String, Integer> steps = new LinkedHashMap<String, Integer>();
    /** Urban impervious surface-water store, mm, per cell and tile (rows whose tile name ends in '#store'). */
    private final Map<String, Double> water = new LinkedHashMap<String, Double>();
    static final String STORE_SUFFIX = "#store";

    /** Carried store, mm; an absent store is an empty one (0), which emits no spurious flux. */
    double getStore(int cell, String pft) {
        final Double v = water.get(key(cell, pft + STORE_SUFFIX));
        return v == null ? 0.0 : v.doubleValue();
    }

    void putStore(int cell, String pft, double mm) {
        if (!Double.isFinite(mm)) return;
        water.put(key(cell, pft + STORE_SUFFIX), Double.valueOf(Math.max(0.0, mm)));
    }
    private final Set<String> seen = new LinkedHashSet<String>();
    private int initialisedFromColdStart = 0;
    private int droppedFromState = 0;
    private boolean coldStart = false;

    private static String key(int cell, String pft) {
        return cell + "\u0000" + pft;
    }

    /** The carried temperature for this cell and tile, or NaN when none was carried. */
    double get(int cell, String pft) {
        final String k = key(cell, pft);
        seen.add(k);
        final Double v = temperature.get(k);
        if (v == null) {
            /*
             * Fail here, at the miss, rather than after the run.  An unlisted pair would
             * start cold and emit a storage pulse that looks like physics, so the only way
             * to get one is to declare the run a cold start.  This is deliberately stricter
             * than PrognosticSoilWater.load, which allocates from the current cell count
             * and checks only that each row is in range: an uninitialised water bucket is
             * harmless because it refills from the prescribed soil moisture, an
             * uninitialised surface temperature is not.
             */
            if (!coldStart) {
                throw new IllegalStateException("surface temperature state is incomplete: cell "
                        + cell + " tile '" + pft + "' is used by this run but was not in the "
                        + "state file, so it would start cold and emit a storage pulse that is "
                        + "not physics. Supply the matching state, or pass "
                        + "--surface-temperature-cold-start to declare this run a cold start.");
            }
            initialisedFromColdStart++;
            return Double.NaN;
        }
        return v.doubleValue();
    }

    /** The carried snow layer masses for this pair, kg m-2, or null when none was carried. */
    double[] snowMass(int cell, String pft) { return snowMass.get(key(cell, pft)); }

    /** The carried snow layer temperatures for this pair, K, or null when none was carried. */
    double[] snowTemperature(int cell, String pft) { return snowTemperature.get(key(cell, pft)); }

    /**
     * Record the snowpack this step ended with.  A null or empty profile REMOVES any
     * carried pack, which is what must happen when the snow goes: leaving a stale profile
     * behind would resurrect it at the next snowfall with a temperature from months ago.
     */
    void putSnow(int cell, String pft, double[] mass, double[] profile) {
        final String k = key(cell, pft);
        if (mass == null || profile == null || mass.length == 0 || mass.length != profile.length) {
            snowMass.remove(k);
            snowTemperature.remove(k);
            return;
        }
        snowMass.put(k, mass.clone());
        snowTemperature.put(k, profile.clone());
    }

    int snowPairs() { return snowMass.size(); }

    /** Record the temperature this step ended at, to be carried into the next one. */
    void put(int cell, String pft, double surfaceTemperatureK) {
        if (!Double.isFinite(surfaceTemperatureK)) return;
        final String k = key(cell, pft);
        temperature.put(k, Double.valueOf(surfaceTemperatureK));
        final Integer n = steps.get(k);
        steps.put(k, Integer.valueOf(n == null ? 1 : n.intValue() + 1));
    }

    int coldStartedPairs() { return initialisedFromColdStart; }
    int droppedPairs() { return droppedFromState; }
    int pairs() { return temperature.size(); }

    /** Pairs that were in the file but are not used by this run; reported, never silent. */
    void noteUnused() {
        for (String k : temperature.keySet()) {
            if (!seen.contains(k)) droppedFromState++;
        }
    }

    static SurfaceTemperatureState load(String file, int cellLen, boolean coldStart)
            throws IOException {
        SurfaceTemperatureState state = new SurfaceTemperatureState();
        state.coldStart = coldStart;
        if (file == null || file.trim().isEmpty()) {
            if (!coldStart) {
                throw new IllegalArgumentException("--prognostic-surface-temperature was given "
                        + "with no --surface-state-in. Chain the previous month's state, or pass "
                        + "--surface-temperature-cold-start to declare this run a cold start.");
            }
            return state;
        }
        Path path = Paths.get(file.trim());
        if (!Files.isReadable(path)) {
            throw new IllegalArgumentException("Unreadable surface temperature state file: " + path);
        }
        try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#") || line.startsWith("cell,")) continue;
                String[] parts = line.split(",", -1);
                if (parts.length < 3) {
                    throw new IllegalArgumentException("Invalid surface state row: " + line);
                }
                int cell = Integer.parseInt(parts[0].trim());
                if (cell < 0 || cell >= cellLen) {
                    throw new IllegalArgumentException("Surface state cell out of range: " + cell
                            + " (this run has " + cellLen + " cells)");
                }
                String pft = parts[1].trim();
                double ts = Double.parseDouble(parts[2].trim());
                if (pft.endsWith(STORE_SUFFIX)) {
                    if (!Double.isFinite(ts) || ts < 0.0 || ts > 1000.0) {
                        throw new IllegalArgumentException("Urban store out of range: " + line);
                    }
                    state.water.put(key(cell, pft), Double.valueOf(ts));
                    continue;
                }
                if (!Double.isFinite(ts) || ts < 100.0 || ts > 400.0) {
                    throw new IllegalArgumentException("Surface state temperature out of range: " + line);
                }
                if (state.temperature.containsKey(key(cell, pft))) {
                    throw new IllegalArgumentException("Duplicate surface state row for cell "
                            + cell + " tile '" + pft + "': the file is ambiguous about which "
                            + "temperature to carry, so it is refused rather than resolved by "
                            + "read order.");
                }
                state.temperature.put(key(cell, pft), Double.valueOf(ts));
                if (parts.length > 3 && !parts[3].trim().isEmpty()) {
                    state.steps.put(key(cell, pft), Integer.valueOf(Integer.parseInt(parts[3].trim())));
                }
                if (parts.length > 5 && !parts[4].trim().isEmpty() && !parts[5].trim().isEmpty()) {
                    final double[] mass = parseList(parts[4].trim(), line);
                    final double[] prof = parseList(parts[5].trim(), line);
                    if (mass.length != prof.length) {
                        throw new IllegalArgumentException("Snow layer mass and temperature lists "
                                + "differ in length, so the row does not describe a pack: " + line);
                    }
                    for (int i = 0; i < mass.length; i++) {
                        if (!(mass[i] > 0.0) || !Double.isFinite(prof[i]) || prof[i] < 100.0 || prof[i] > 400.0) {
                            throw new IllegalArgumentException("Invalid snow layer in state row: " + line);
                        }
                    }
                    state.snowMass.put(key(cell, pft), mass);
                    state.snowTemperature.put(key(cell, pft), prof);
                }
            }
        }
        return state;
    }

    private static double[] parseList(String s, String line) {
        final String[] p = s.split(";", -1);
        final double[] v = new double[p.length];
        for (int i = 0; i < p.length; i++) {
            try {
                v[i] = Double.parseDouble(p[i].trim());
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Invalid snow layer list in state row: " + line);
            }
        }
        return v;
    }

    private static String formatList(double[] v) {
        if (v == null || v.length == 0) return "";
        final StringBuilder sb = new StringBuilder();
        for (int i = 0; i < v.length; i++) {
            if (i > 0) sb.append(';');
            sb.append(String.format(Locale.ROOT, "%.17g", Double.valueOf(v[i])));
        }
        return sb.toString();
    }

    void save(String file) throws IOException {
        if (file == null || file.trim().isEmpty()) return;
        Path path = Paths.get(file.trim());
        // isDirectory first: createDirectories throws FileAlreadyExistsException when the
        // parent is an existing SYMLINK to a directory, which /tmp is on macOS.
        final Path parent = path.getParent();
        if (parent != null && !Files.isDirectory(parent)) Files.createDirectories(parent);
        try (Writer writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
            writer.write(HEADER);
            writer.write("\n");
            for (Map.Entry<String, Double> e : temperature.entrySet()) {
                String[] parts = e.getKey().split("\u0000", 2);
                Integer n = steps.get(e.getKey());
                // %.17g round-trips a double exactly, so a chained run continues from the
                // temperature the previous month ended at and not from a rounded copy of it.
                writer.write(String.format(Locale.ROOT, "%s,%s,%.17g,%d,%s,%s%n",
                        parts[0], parts[1], e.getValue(), Integer.valueOf(n == null ? 0 : n.intValue()),
                        formatList(snowMass.get(e.getKey())),
                        formatList(snowTemperature.get(e.getKey()))));
            }
            for (Map.Entry<String, Double> e : water.entrySet()) {
                String[] parts = e.getKey().split("\u0000", 2);
                writer.write(String.format(Locale.ROOT, "%s,%s,%.17g,0,,%n", parts[0], parts[1], e.getValue()));
            }
        }
    }
}
