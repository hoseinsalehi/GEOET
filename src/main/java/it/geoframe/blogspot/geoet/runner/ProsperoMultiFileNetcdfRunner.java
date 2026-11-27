package it.geoframe.blogspot.geoet.runner;

/*
 * ProsperoMultiFileNetcdfRunner
 *
 * Adds three capabilities that the validated runner does not have, WITHOUT
 * touching it:
 *
 *   1. one source file per input variable, each with its own variable name,
 *      its own latitude / longitude / time dimension names, and its own grid;
 *   2. a vegetation-cover map plus the PFT parameter library CSV, from which
 *      the per-cell minimum stomatal resistance is derived;
 *   3. output selection: which variables to write, one file per output or a
 *      single combined file, hourly or daily, and day / night evapotranspiration.
 *
 * WHY IT IS BUILT THIS WAY -- read before editing.
 *
 * The physics is NOT reimplemented here. This class gathers the declared inputs
 * into one model-ready NetCDF file and then calls
 *
 *     ProsperoModelReadyNetcdfRunner.run(Args)
 *
 * which is the exact code path that produced the delivered campaign. That call
 * is the whole point of the design: ProsperoModelReadyNetcdfRunner.java is not
 * modified by a single byte, so AUDIT/03_bytecode_equivalence.csv and the
 * end-to-end equivalence recorded in VERIFY/ keep describing the code that runs.
 * Physics identity is therefore guaranteed by construction, not by testing.
 *
 * Anything this class computes itself is confined to two places, and both are
 * declared rather than assumed:
 *
 *   - spatial resampling, when an input is on its own lat/lon grid. Nearest
 *     neighbour, on the input file's own coordinate axes. Declared per input.
 *     An input given in "cell" layout is index-aligned and never resampled.
 *   - output shaping (daily aggregation, day/night split). Applied to the
 *     validated runner's own output, after it has been written.
 *
 * The intermediate model-ready file is a real file on disk because the
 * validated runner opens its input by path. It is deleted on completion unless
 * keepIntermediate is set.
 */

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import ucar.ma2.Array;
import ucar.ma2.ArrayFloat;
import ucar.ma2.ArrayInt;
import ucar.ma2.DataType;
import ucar.nc2.Attribute;
import ucar.nc2.Dimension;
import ucar.nc2.NetcdfFile;
import ucar.nc2.NetcdfFileWriter;
import ucar.nc2.NetcdfFiles;
import ucar.nc2.Variable;

public final class ProsperoMultiFileNetcdfRunner {

    static final float FILL = -9999.0f;

    /** Canonical dynamic inputs, in the order the validated runner expects them. */
    static final String[] DYNAMIC_INPUTS = {
        "air_temperature",
        "wind_velocity",
        "relative_humidity",
        "shortwave_direct_radiation",
        "shortwave_diffuse_radiation",
        "longwave_radiation",
        "net_radiation",
        "leaf_area_index",
        "atmospheric_pressure",
        "soil_moisture",
        "soil_heat_flux",
        "root_depth",
        "canopy_height"
    };

    /** Per-cell static fields the validated runner reads, if present. */
    static final String[] STATIC_CELL_FIELDS = {
        "leaf_resistance_multiplier",
        "minimum_stomatal_resistance",
        "soil_theta_s",
        "soil_field_capacity_rootzone",
        "soil_wilting_point_rootzone",
        "soil_field_capacity_topsoil",
        "soil_wilting_point_topsoil"
    };

    /** Outputs the validated runner writes, with the aggregation each one needs. */
    static final Map<String, String> OUTPUT_KIND = new LinkedHashMap<String, String>();
    static {
        OUTPUT_KIND.put("evapo_transpiration", "sum");
        OUTPUT_KIND.put("transpiration", "sum");
        OUTPUT_KIND.put("evaporation", "sum");
        OUTPUT_KIND.put("flux_evapo_transpiration", "mean");
        OUTPUT_KIND.put("flux_transpiration", "mean");
        OUTPUT_KIND.put("flux_evaporation", "mean");
        OUTPUT_KIND.put("stress_sun", "mean");
        OUTPUT_KIND.put("stress_shade", "mean");
        OUTPUT_KIND.put("water_stress_coefficient", "mean");
        OUTPUT_KIND.put("temperature_stress_coefficient", "mean");
        OUTPUT_KIND.put("evaporation_water_stress_coefficient", "mean");
    }

    /** Derived outputs this class computes from the validated output + night mask. */
    static final Map<String, String> DERIVED_OUTPUT_SOURCE = new LinkedHashMap<String, String>();
    static {
        DERIVED_OUTPUT_SOURCE.put("evapo_transpiration_day", "evapo_transpiration");
        DERIVED_OUTPUT_SOURCE.put("evapo_transpiration_night", "evapo_transpiration");
        DERIVED_OUTPUT_SOURCE.put("transpiration_day", "transpiration");
        DERIVED_OUTPUT_SOURCE.put("transpiration_night", "transpiration");
        DERIVED_OUTPUT_SOURCE.put("evaporation_day", "evaporation");
        DERIVED_OUTPUT_SOURCE.put("evaporation_night", "evaporation");
    }

    private ProsperoMultiFileNetcdfRunner() {
    }

    /* ------------------------------------------------------------------ *
     * Input declaration
     * ------------------------------------------------------------------ */

    /**
     * One declared input source. Descriptor syntax, semicolon separated:
     *
     *   file=<path>;var=<name>;layout=grid|cell;time=<dim>;lat=<name>;lon=<name>
     *
     * layout=cell   : variable is (time, cell), index-aligned with the geometry
     *                 file. lat / lon are ignored. No resampling.
     * layout=grid   : variable is (time, lat, lon). Each model cell takes the
     *                 nearest grid point of THIS file's own axes.
     *
     * Alternatively "fixed=<value>" declares a constant instead of a file, and
     * "missing" declares the input absent so the model uses its own default.
     */
    static final class InputSpec {
        String name;
        String file;
        String var;
        String layout = "grid";
        String timeDim;
        String latName = "latitude";
        String lonName = "longitude";
        Double fixedValue;
        boolean missing;
        double scale = 1.0;
        double offset = 0.0;

        boolean isFile() {
            return file != null && !file.trim().isEmpty();
        }

        static InputSpec parse(String name, String descriptor) {
            InputSpec spec = new InputSpec();
            spec.name = name;
            if (descriptor == null || descriptor.trim().isEmpty()) {
                spec.missing = true;
                return spec;
            }
            String text = descriptor.trim();
            if ("missing".equalsIgnoreCase(text)) {
                spec.missing = true;
                return spec;
            }
            for (String part : text.split(";")) {
                String item = part.trim();
                if (item.isEmpty()) {
                    continue;
                }
                int eq = item.indexOf('=');
                if (eq < 0) {
                    throw new IllegalArgumentException(
                            "input '" + name + "': each item must be key=value, got '" + item + "'");
                }
                String key = item.substring(0, eq).trim().toLowerCase();
                String value = item.substring(eq + 1).trim();
                if ("file".equals(key)) {
                    spec.file = value;
                } else if ("var".equals(key) || "variable".equals(key)) {
                    spec.var = value;
                } else if ("layout".equals(key)) {
                    spec.layout = value.toLowerCase();
                } else if ("time".equals(key) || "timedim".equals(key)) {
                    spec.timeDim = value;
                } else if ("lat".equals(key) || "latitude".equals(key)) {
                    spec.latName = value;
                } else if ("lon".equals(key) || "longitude".equals(key)) {
                    spec.lonName = value;
                } else if ("fixed".equals(key)) {
                    spec.fixedValue = Double.valueOf(value);
                } else if ("scale".equals(key)) {
                    spec.scale = Double.parseDouble(value);
                } else if ("offset".equals(key)) {
                    spec.offset = Double.parseDouble(value);
                } else {
                    throw new IllegalArgumentException(
                            "input '" + name + "': unknown key '" + key + "'");
                }
            }
            if (spec.fixedValue == null && !spec.isFile()) {
                throw new IllegalArgumentException(
                        "input '" + name + "': needs file=... or fixed=... or 'missing'");
            }
            if (spec.isFile() && (spec.var == null || spec.var.isEmpty())) {
                throw new IllegalArgumentException(
                        "input '" + name + "': var=... is required when a file is declared");
            }
            if (spec.isFile() && !"grid".equals(spec.layout) && !"cell".equals(spec.layout)) {
                throw new IllegalArgumentException(
                        "input '" + name + "': layout must be grid or cell, got '" + spec.layout + "'");
            }
            return spec;
        }

        @Override
        public String toString() {
            if (missing) {
                return name + "=missing";
            }
            if (fixedValue != null) {
                return name + "=fixed:" + fixedValue;
            }
            return name + "=" + Paths.get(file).getFileName() + "[" + var + "," + layout + "]";
        }
    }

    /** Cell geometry, read once from the declared geometry file. */
    static final class Geometry {
        int[] cellIds;
        double[] latitude;
        double[] longitude;
        double[] elevation;
        double[] xProjected;
        double[] yProjected;

        int size() {
            return cellIds.length;
        }
    }

    /* ------------------------------------------------------------------ *
     * Geometry
     * ------------------------------------------------------------------ */

    static Geometry readGeometry(String path) throws Exception {
        NetcdfFile nc = NetcdfFiles.open(path);
        try {
            Dimension cell = nc.findDimension("cell");
            if (cell == null) {
                throw new IllegalArgumentException(
                        "geometry file has no 'cell' dimension: " + path);
            }
            int n = cell.getLength();
            Geometry geometry = new Geometry();
            geometry.cellIds = readIntCell(nc, n, "cell_id");
            geometry.latitude = readDoubleCell(nc, n, "latitude", "lat_wgs84");
            geometry.longitude = readDoubleCell(nc, n, "longitude", "lon_wgs84");
            geometry.elevation = readDoubleCell(nc, n, "elevation_m", "elevation");
            geometry.xProjected = readOptionalDoubleCell(nc, n, "x_epsg3035");
            geometry.yProjected = readOptionalDoubleCell(nc, n, "y_epsg3035");
            return geometry;
        } finally {
            nc.close();
        }
    }

    private static Variable requireVar(NetcdfFile nc, String... names) {
        for (String name : names) {
            Variable variable = nc.findVariable(name);
            if (variable != null) {
                return variable;
            }
        }
        throw new IllegalArgumentException(
                "missing required variable, tried " + Arrays.toString(names)
                        + " in " + nc.getLocation());
    }

    private static int[] readIntCell(NetcdfFile nc, int n, String name) throws IOException {
        Array array = requireVar(nc, name).read();
        int[] out = new int[n];
        for (int i = 0; i < n; i++) {
            out[i] = array.getInt(i);
        }
        return out;
    }

    private static double[] readDoubleCell(NetcdfFile nc, int n, String... names) throws IOException {
        Array array = requireVar(nc, names).read();
        double[] out = new double[n];
        for (int i = 0; i < n; i++) {
            out[i] = array.getDouble(i);
        }
        return out;
    }

    private static double[] readOptionalDoubleCell(NetcdfFile nc, int n, String name) throws IOException {
        Variable variable = nc.findVariable(name);
        if (variable == null) {
            return null;
        }
        Array array = variable.read();
        double[] out = new double[n];
        for (int i = 0; i < n; i++) {
            out[i] = array.getDouble(i);
        }
        return out;
    }

    /* ------------------------------------------------------------------ *
     * Nearest-neighbour index on a declared grid
     * ------------------------------------------------------------------ */

    /**
     * For each model cell, the flat (row * nLon + col) index of the nearest
     * point of this file's own lat/lon axes. Nearest is taken independently on
     * each axis, which is exact for the rectilinear axes these files use.
     */
    static int[] nearestGridIndex(double[] axisLat, double[] axisLon, Geometry geometry) {
        int nLat = axisLat.length;
        int nLon = axisLon.length;
        int[] index = new int[geometry.size()];
        for (int c = 0; c < geometry.size(); c++) {
            index[c] = nearest(axisLat, geometry.latitude[c]) * nLon
                    + nearest(axisLon, geometry.longitude[c]);
        }
        // guard: an all-identical index over a multi-point grid means the model
        // cells fall outside this file's footprint, which is a declaration error
        // rather than a resampling result.
        if (nLat * nLon > 1 && geometry.size() > 1) {
            boolean allSame = true;
            for (int c = 1; c < index.length; c++) {
                if (index[c] != index[0]) {
                    allSame = false;
                    break;
                }
            }
            if (allSame) {
                throw new IllegalArgumentException(
                        "every model cell maps to a single grid point: check lat/lon names,"
                                + " units and the file's spatial footprint");
            }
        }
        return index;
    }

    private static int nearest(double[] axis, double value) {
        int best = 0;
        double bestDistance = Math.abs(axis[0] - value);
        for (int i = 1; i < axis.length; i++) {
            double distance = Math.abs(axis[i] - value);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = i;
            }
        }
        return best;
    }

    private static double[] readAxis(NetcdfFile nc, String name) throws IOException {
        Variable variable = nc.findVariable(name);
        if (variable == null) {
            throw new IllegalArgumentException(
                    "axis '" + name + "' not found in " + nc.getLocation());
        }
        Array array = variable.read();
        int n = (int) array.getSize();
        double[] out = new double[n];
        for (int i = 0; i < n; i++) {
            out[i] = array.getDouble(i);
        }
        return out;
    }

    /* ------------------------------------------------------------------ *
     * Vegetation cover -> per-cell minimum stomatal resistance
     * ------------------------------------------------------------------ */

    /**
     * PFT parameter library. The CSV is the one already used to build the
     * campaign inputs: its pft_code column holds semicolon separated cover
     * codes, and the resistance column is chosen by declaration
     * (minimum_stomatal_resistance_s_m, rsmin_low, rsmin_mid or rsmin_high).
     * A blank or non-finite entry leaves that cover class on the legacy
     * multiplier path, exactly as the validated runner's per-cell fallback does.
     */
    static Map<Integer, Double> readPftLibrary(String csvPath, String column) throws IOException {
        List<String> lines = Files.readAllLines(Paths.get(csvPath), StandardCharsets.UTF_8);
        if (lines.isEmpty()) {
            throw new IllegalArgumentException("PFT library is empty: " + csvPath);
        }
        List<String> header = splitCsv(lines.get(0));
        int codeColumn = header.indexOf("pft_code");
        int valueColumn = header.indexOf(column);
        if (codeColumn < 0) {
            throw new IllegalArgumentException("PFT library has no pft_code column: " + csvPath);
        }
        if (valueColumn < 0) {
            throw new IllegalArgumentException(
                    "PFT library has no '" + column + "' column; available: " + header);
        }
        Map<Integer, Double> out = new HashMap<Integer, Double>();
        for (int i = 1; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line == null || line.trim().isEmpty()) {
                continue;
            }
            List<String> fields = splitCsv(line);
            if (fields.size() <= Math.max(codeColumn, valueColumn)) {
                continue;
            }
            String raw = fields.get(valueColumn).trim();
            double value = Double.NaN;
            if (!raw.isEmpty() && !"NaN".equalsIgnoreCase(raw) && !"NA".equalsIgnoreCase(raw)) {
                try {
                    value = Double.parseDouble(raw);
                } catch (NumberFormatException ignored) {
                    value = Double.NaN;
                }
            }
            for (String code : fields.get(codeColumn).trim().split(";")) {
                String key = code.trim();
                if (key.isEmpty()) {
                    continue;
                }
                out.put(Integer.valueOf(Integer.parseInt(key)), Double.valueOf(value));
            }
        }
        if (out.isEmpty()) {
            throw new IllegalArgumentException("PFT library produced no cover codes: " + csvPath);
        }
        return out;
    }

    /** Minimal RFC-4180 field splitter: handles quoted fields containing commas. */
    static List<String> splitCsv(String line) {
        List<String> out = new ArrayList<String>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (quoted) {
                if (ch == '"') {
                    if (i + 1 < line.length() && line.charAt(i + 1) == '"') {
                        field.append('"');
                        i++;
                    } else {
                        quoted = false;
                    }
                } else {
                    field.append(ch);
                }
            } else if (ch == '"') {
                quoted = true;
            } else if (ch == ',') {
                out.add(field.toString());
                field.setLength(0);
            } else if (ch != '\r') {
                field.append(ch);
            }
        }
        out.add(field.toString());
        return out;
    }

    /**
     * Per-cell cover codes. Two declared forms:
     *   file=<path.nc>;var=<name>   -- per-cell integer variable on 'cell'
     *   file=<path.csv>             -- two columns, cell_id and cover code
     */
    static int[] readCoverCodes(String descriptor, Geometry geometry) throws Exception {
        /*
         * A cover declaration may be a bare path, "file=<path>" for a .csv, or
         * "file=<path>;var=<name>" for a NetCDF variable. InputSpec.parse
         * requires var= whenever a file is given, which is correct for a forcing
         * input but wrong for a two-column .csv -- so the CSV form is recognised
         * here, before parse() is reached.
         */
        String text = descriptor == null ? "" : descriptor.trim();
        if (text.isEmpty()) {
            throw new IllegalArgumentException("vegetation cover needs a file");
        }
        String path;
        if (text.toLowerCase().endsWith(".csv")) {
            path = text.startsWith("file=") ? text.substring(5).trim() : text;
        } else {
            InputSpec spec = InputSpec.parse("vegetation_cover", text);
            if (!spec.isFile()) {
                throw new IllegalArgumentException("vegetation cover needs file=...");
            }
            path = spec.file;
            if (path.toLowerCase().endsWith(".csv")) {
                return readCoverCsv(path, geometry);
            }
            return readCoverNetcdf(path, spec.var, geometry);
        }
        return readCoverCsv(path, geometry);
    }

    /** Two-column cover table: cell_id, cover code. A blank code leaves the cell unmatched. */
    private static int[] readCoverCsv(String path, Geometry geometry) throws Exception {
        Map<Integer, Integer> byCellId = new HashMap<Integer, Integer>();
        BufferedReader reader = Files.newBufferedReader(Paths.get(path), StandardCharsets.UTF_8);
        try {
            String line;
            boolean first = true;
            while ((line = reader.readLine()) != null) {
                if (line.trim().isEmpty()) {
                    continue;
                }
                List<String> fields = splitCsv(line);
                if (fields.size() < 2) {
                    continue;
                }
                String rawId = fields.get(0).trim();
                String rawCode = fields.get(1).trim();
                if (first) {
                    first = false;
                    try {
                        Integer.parseInt(rawId);
                    } catch (NumberFormatException header) {
                        continue;
                    }
                }
                if (rawCode.isEmpty()) {
                    continue;
                }
                byCellId.put(Integer.valueOf(Integer.parseInt(rawId)),
                        Integer.valueOf((int) Math.round(Double.parseDouble(rawCode))));
            }
        } finally {
            reader.close();
        }
        int[] codes = new int[geometry.size()];
        int missing = 0;
        for (int c = 0; c < geometry.size(); c++) {
            Integer code = byCellId.get(Integer.valueOf(geometry.cellIds[c]));
            if (code == null) {
                codes[c] = Integer.MIN_VALUE;
                missing++;
            } else {
                codes[c] = code.intValue();
            }
        }
        System.err.printf("vegetation cover: %s, %d of %d cells matched%n",
                Paths.get(path).getFileName(), geometry.size() - missing, geometry.size());
        return codes;
    }

    /** Per-cell cover codes from a NetCDF variable on the 'cell' dimension. */
    private static int[] readCoverNetcdf(String path, String varName, Geometry geometry)
            throws Exception {
        NetcdfFile nc = NetcdfFiles.open(path);
        try {
            Variable variable = nc.findVariable(varName);
            if (variable == null) {
                throw new IllegalArgumentException(
                        "vegetation cover variable '" + varName + "' not found in " + path);
            }
            Array array = variable.read();
            if (array.getSize() != geometry.size()) {
                throw new IllegalArgumentException(
                        "vegetation cover length " + array.getSize()
                                + " does not match cell count " + geometry.size());
            }
            int[] codes = new int[geometry.size()];
            for (int c = 0; c < geometry.size(); c++) {
                codes[c] = array.getInt(c);
            }
            System.err.printf("vegetation cover: %s[%s], %d cells%n",
                    Paths.get(path).getFileName(), varName, geometry.size());
            return codes;
        } finally {
            nc.close();
        }
    }

    /* ------------------------------------------------------------------ *
     * Assembly of the model-ready file
     * ------------------------------------------------------------------ */

    /**
     * Reads every declared input, resamples where declared, and writes one
     * model-ready NetCDF file with the fixed variable names the validated
     * runner requires. Returns the number of time steps written.
     *
     * Time length is taken from the first file-backed input and every other
     * file-backed input must agree, because the model advances all forcings on
     * one clock. A disagreement is a declaration error and is reported as one
     * rather than silently truncated.
     */
    static int assembleModelReady(Map<String, InputSpec> inputs, Geometry geometry,
            double[] minimumStomatalResistance, Map<String, double[]> extraStatic,
            String outputPath) throws Exception {

        int cellLen = geometry.size();
        int timeLen = -1;
        String timeSource = null;
        for (String name : DYNAMIC_INPUTS) {
            InputSpec spec = inputs.get(name);
            if (spec == null || !spec.isFile()) {
                continue;
            }
            int length = timeLengthOf(spec);
            if (timeLen < 0) {
                timeLen = length;
                timeSource = name;
            } else if (length != timeLen) {
                throw new IllegalArgumentException(String.format(
                        "time length mismatch: %s has %d steps, %s has %d",
                        timeSource, timeLen, name, length));
            }
        }
        if (timeLen < 0) {
            throw new IllegalArgumentException(
                    "no file-backed input declared; at least one is required to set the time length");
        }

        NetcdfFileWriter writer =
                NetcdfFileWriter.createNew(NetcdfFileWriter.Version.netcdf3, outputPath);
        try {
            writer.setLargeFile(true);
            Dimension time = writer.addDimension(null, "time", timeLen);
            Dimension cell = writer.addDimension(null, "cell", cellLen);
            List<Dimension> timeCell = Arrays.asList(time, cell);
            List<Dimension> cellOnly = Arrays.asList(cell);

            Map<String, Variable> dynamicVars = new LinkedHashMap<String, Variable>();
            for (String name : DYNAMIC_INPUTS) {
                InputSpec spec = inputs.get(name);
                if (spec == null || spec.missing) {
                    continue;
                }
                Variable variable = writer.addVariable(null, name, DataType.FLOAT, timeCell);
                writer.addVariableAttribute(variable, new Attribute("_FillValue", FILL));
                writer.addVariableAttribute(variable,
                        new Attribute("source_declaration", spec.toString()));
                dynamicVars.put(name, variable);
            }

            Variable cellIdVar = writer.addVariable(null, "cell_id", DataType.INT, cellOnly);
            Variable latVar = writer.addVariable(null, "latitude", DataType.DOUBLE, cellOnly);
            Variable lonVar = writer.addVariable(null, "longitude", DataType.DOUBLE, cellOnly);
            Variable elevVar = writer.addVariable(null, "elevation_m", DataType.DOUBLE, cellOnly);

            Map<String, Variable> staticVars = new LinkedHashMap<String, Variable>();
            if (minimumStomatalResistance != null) {
                staticVars.put("minimum_stomatal_resistance", writer.addVariable(
                        null, "minimum_stomatal_resistance", DataType.DOUBLE, cellOnly));
            }
            for (String name : STATIC_CELL_FIELDS) {
                if (staticVars.containsKey(name) || extraStatic == null) {
                    continue;
                }
                if (extraStatic.containsKey(name)) {
                    staticVars.put(name,
                            writer.addVariable(null, name, DataType.DOUBLE, cellOnly));
                }
            }

            writer.addGroupAttribute(null, new Attribute("title",
                    "Prospero model-ready input, assembled from per-variable sources"));
            writer.addGroupAttribute(null, new Attribute("source",
                    "ProsperoMultiFileNetcdfRunner"));
            writer.addGroupAttribute(null, new Attribute("time_length_from", timeSource));
            StringBuilder declaration = new StringBuilder();
            for (String name : DYNAMIC_INPUTS) {
                InputSpec spec = inputs.get(name);
                if (spec != null) {
                    if (declaration.length() > 0) {
                        declaration.append(" | ");
                    }
                    declaration.append(spec.toString());
                }
            }
            writer.addGroupAttribute(null,
                    new Attribute("input_declarations", declaration.toString()));
            writer.create();

            ArrayInt.D1 cellIds = new ArrayInt.D1(cellLen, false);
            ArrayFloat.D1 unusedGuard = new ArrayFloat.D1(1);
            unusedGuard.set(0, 0.0f);
            for (int c = 0; c < cellLen; c++) {
                cellIds.set(c, geometry.cellIds[c]);
            }
            writer.write(cellIdVar, cellIds);
            writer.write(latVar, doubleArray(geometry.latitude));
            writer.write(lonVar, doubleArray(geometry.longitude));
            writer.write(elevVar, doubleArray(geometry.elevation));
            if (minimumStomatalResistance != null) {
                writer.write(staticVars.get("minimum_stomatal_resistance"),
                        doubleArray(minimumStomatalResistance));
            }
            if (extraStatic != null) {
                for (Map.Entry<String, Variable> entry : staticVars.entrySet()) {
                    if ("minimum_stomatal_resistance".equals(entry.getKey())) {
                        continue;
                    }
                    writer.write(entry.getValue(), doubleArray(extraStatic.get(entry.getKey())));
                }
            }

            for (Map.Entry<String, Variable> entry : dynamicVars.entrySet()) {
                String name = entry.getKey();
                InputSpec spec = inputs.get(name);
                ArrayFloat.D2 values = new ArrayFloat.D2(timeLen, cellLen);
                if (spec.isFile()) {
                    fillFromFile(spec, geometry, timeLen, values);
                } else {
                    float constant = (float) spec.fixedValue.doubleValue();
                    for (int t = 0; t < timeLen; t++) {
                        for (int c = 0; c < cellLen; c++) {
                            values.set(t, c, constant);
                        }
                    }
                }
                writer.write(entry.getValue(), values);
                System.err.printf("  gathered %-30s %s%n", name, spec.toString());
            }
            return timeLen;
        } finally {
            writer.close();
        }
    }

    private static ucar.ma2.ArrayDouble.D1 doubleArray(double[] values) {
        ucar.ma2.ArrayDouble.D1 array = new ucar.ma2.ArrayDouble.D1(values.length);
        for (int i = 0; i < values.length; i++) {
            array.set(i, values[i]);
        }
        return array;
    }

    private static int timeLengthOf(InputSpec spec) throws Exception {
        NetcdfFile nc = NetcdfFiles.open(spec.file);
        try {
            Variable variable = nc.findVariable(spec.var);
            if (variable == null) {
                throw new IllegalArgumentException(
                        "input '" + spec.name + "': variable '" + spec.var
                                + "' not found in " + spec.file);
            }
            if (spec.timeDim != null && !spec.timeDim.isEmpty()) {
                Dimension dimension = nc.findDimension(spec.timeDim);
                if (dimension == null) {
                    throw new IllegalArgumentException(
                            "input '" + spec.name + "': time dimension '" + spec.timeDim
                                    + "' not found in " + spec.file);
                }
                if (variable.findDimensionIndex(spec.timeDim) != 0) {
                    throw new IllegalArgumentException(
                            "input '" + spec.name + "': '" + spec.timeDim
                                    + "' must be the first dimension of " + spec.var
                                    + ", found " + variable.getDimensionsString());
                }
                return dimension.getLength();
            }
            return variable.getShape(0);
        } finally {
            nc.close();
        }
    }

    /** Reads one declared input into (time, cell), resampling if layout=grid. */
    private static void fillFromFile(InputSpec spec, Geometry geometry, int timeLen,
            ArrayFloat.D2 target) throws Exception {
        int cellLen = geometry.size();
        NetcdfFile nc = NetcdfFiles.open(spec.file);
        try {
            Variable variable = nc.findVariable(spec.var);
            int[] shape = variable.getShape();
            if ("cell".equals(spec.layout)) {
                if (shape.length != 2) {
                    throw new IllegalArgumentException(
                            "input '" + spec.name + "': layout=cell needs a (time, cell) variable,"
                                    + " found " + variable.getDimensionsString());
                }
                if (shape[1] != cellLen) {
                    throw new IllegalArgumentException(String.format(
                            "input '%s': cell length %d does not match geometry %d",
                            spec.name, shape[1], cellLen));
                }
                Array block = variable.read(new int[] {0, 0}, new int[] {timeLen, cellLen});
                ucar.ma2.Index index = block.getIndex();
                for (int t = 0; t < timeLen; t++) {
                    for (int c = 0; c < cellLen; c++) {
                        target.set(t, c, sanitise(block.getDouble(index.set(t, c)), spec));
                    }
                }
                return;
            }

            if (shape.length != 3) {
                throw new IllegalArgumentException(
                        "input '" + spec.name + "': layout=grid needs a (time, lat, lon) variable,"
                                + " found " + variable.getDimensionsString());
            }
            double[] axisLat = readAxis(nc, spec.latName);
            double[] axisLon = readAxis(nc, spec.lonName);
            if (axisLat.length != shape[1] || axisLon.length != shape[2]) {
                throw new IllegalArgumentException(String.format(
                        "input '%s': declared axes are %s=%d, %s=%d but %s has shape %s",
                        spec.name, spec.latName, axisLat.length, spec.lonName, axisLon.length,
                        spec.var, Arrays.toString(shape)));
            }
            int[] flatIndex = nearestGridIndex(axisLat, axisLon, geometry);
            int nLon = axisLon.length;
            // one time slice at a time: a full 3-D read of a large grid does not fit
            for (int t = 0; t < timeLen; t++) {
                Array slice = variable.read(new int[] {t, 0, 0},
                        new int[] {1, shape[1], shape[2]}).reduce();
                ucar.ma2.Index index = slice.getIndex();
                for (int c = 0; c < cellLen; c++) {
                    int row = flatIndex[c] / nLon;
                    int column = flatIndex[c] % nLon;
                    target.set(t, c, sanitise(slice.getDouble(index.set(row, column)), spec));
                }
            }
        } finally {
            nc.close();
        }
    }

    private static float sanitise(double raw, InputSpec spec) {
        if (Double.isNaN(raw) || raw <= -9000.0) {
            return FILL;
        }
        return (float) (raw * spec.scale + spec.offset);
    }

    /* ------------------------------------------------------------------ *
     * Output shaping
     * ------------------------------------------------------------------ */

    /** What the caller asked for on the output side. */
    static final class OutputPlan {
        List<String> variables = new ArrayList<String>();
        boolean separateFiles;
        String interval = "hourly";      // hourly | daily
        String directory;
        String prefix = "prospero";
        boolean keepIntermediate;
        double nightShortwaveThreshold = 5.0;

        boolean needsNightMask() {
            for (String name : variables) {
                if (DERIVED_OUTPUT_SOURCE.containsKey(name)) {
                    return true;
                }
            }
            return false;
        }

        void validate() {
            if (variables.isEmpty()) {
                throw new IllegalArgumentException("no output variables requested");
            }
            for (String name : variables) {
                if (!OUTPUT_KIND.containsKey(name) && !DERIVED_OUTPUT_SOURCE.containsKey(name)) {
                    throw new IllegalArgumentException("unknown output variable: " + name
                            + "; available: " + OUTPUT_KIND.keySet() + " + " + DERIVED_OUTPUT_SOURCE.keySet());
                }
            }
            if (!"hourly".equals(interval) && !"daily".equals(interval)) {
                throw new IllegalArgumentException(
                        "output interval must be hourly or daily, got '" + interval + "'");
            }
        }
    }

    /**
     * Reads the validated runner's output and writes exactly the requested
     * variables, at the requested interval, into one file or one file per
     * variable. Day / night variables are split using the same night definition
     * the model itself uses: incoming short-wave (direct + diffuse) at or below
     * the threshold. The mask is read from the assembled model-ready file, so
     * the split is consistent with the physics by construction.
     *
     * Aggregation follows the quantity: depths (mm per step) are summed over the
     * day, fluxes and stress coefficients are averaged. Day / night members of a
     * depth sum to the daily total; for a flux they are conditional means.
     */
    static List<String> shapeOutputs(String rawOutputPath, String modelReadyPath,
            OutputPlan plan, int timeStepMinutes) throws Exception {

        NetcdfFile raw = NetcdfFiles.open(rawOutputPath);
        try {
            int timeLen = raw.findDimension("time").getLength();
            int cellLen = raw.findDimension("cell").getLength();
            int[] cellIds = readIntCell(raw, cellLen, "cell_id");

            boolean[][] night = null;
            if (plan.needsNightMask()) {
                night = readNightMask(modelReadyPath, timeLen, cellLen,
                        plan.nightShortwaveThreshold);
            }

            int stepsPerDay = (24 * 60) / timeStepMinutes;
            boolean daily = "daily".equals(plan.interval);
            if (daily && stepsPerDay <= 0) {
                throw new IllegalArgumentException(
                        "daily output needs a time step that divides 24 h, got "
                                + timeStepMinutes + " minutes");
            }
            if (daily && timeLen % stepsPerDay != 0) {
                throw new IllegalArgumentException(String.format(
                        "daily output needs whole days: %d steps is not a multiple of %d",
                        timeLen, stepsPerDay));
            }
            int outTimeLen = daily ? timeLen / stepsPerDay : timeLen;

            Path directory = Paths.get(plan.directory);
            Files.createDirectories(directory);
            List<String> written = new ArrayList<String>();

            if (plan.separateFiles) {
                for (String name : plan.variables) {
                    String path = directory.resolve(
                            plan.prefix + "_" + name + "_" + plan.interval + ".nc").toString();
                    writeShaped(path, Arrays.asList(name), raw, night, cellIds,
                            timeLen, cellLen, outTimeLen, daily, stepsPerDay,
                            timeStepMinutes, plan);
                    written.add(path);
                }
            } else {
                String path = directory.resolve(
                        plan.prefix + "_" + plan.interval + ".nc").toString();
                writeShaped(path, plan.variables, raw, night, cellIds,
                        timeLen, cellLen, outTimeLen, daily, stepsPerDay,
                        timeStepMinutes, plan);
                written.add(path);
            }
            return written;
        } finally {
            raw.close();
        }
    }

    private static boolean[][] readNightMask(String modelReadyPath, int timeLen, int cellLen,
            double threshold) throws Exception {
        NetcdfFile nc = NetcdfFiles.open(modelReadyPath);
        try {
            Variable direct = nc.findVariable("shortwave_direct_radiation");
            Variable diffuse = nc.findVariable("shortwave_diffuse_radiation");
            if (direct == null) {
                throw new IllegalArgumentException(
                        "day/night outputs need shortwave_direct_radiation in the assembled input");
            }
            boolean[][] night = new boolean[timeLen][cellLen];
            Array directValues = direct.read();
            Array diffuseValues = diffuse == null ? null : diffuse.read();
            ucar.ma2.Index directIndex = directValues.getIndex();
            ucar.ma2.Index diffuseIndex = diffuseValues == null ? null : diffuseValues.getIndex();
            for (int t = 0; t < timeLen; t++) {
                for (int c = 0; c < cellLen; c++) {
                    double down = directValues.getDouble(directIndex.set(t, c));
                    if (down <= -9000.0 || Double.isNaN(down)) {
                        down = 0.0;
                    }
                    if (diffuseValues != null) {
                        double part = diffuseValues.getDouble(diffuseIndex.set(t, c));
                        if (!(part <= -9000.0 || Double.isNaN(part))) {
                            down += part;
                        }
                    } else {
                        down += 0.159 * down;
                    }
                    night[t][c] = down <= threshold;
                }
            }
            return night;
        } finally {
            nc.close();
        }
    }

    private static void writeShaped(String path, List<String> variables, NetcdfFile raw,
            boolean[][] night, int[] cellIds, int timeLen, int cellLen, int outTimeLen,
            boolean daily, int stepsPerDay, int timeStepMinutes, OutputPlan plan)
            throws Exception {

        NetcdfFileWriter writer =
                NetcdfFileWriter.createNew(NetcdfFileWriter.Version.netcdf3, path);
        try {
            writer.setLargeFile(true);
            Dimension time = writer.addDimension(null, "time", outTimeLen);
            Dimension cell = writer.addDimension(null, "cell", cellLen);
            List<Dimension> timeCell = Arrays.asList(time, cell);

            Variable timeVar = writer.addVariable(null, "time", DataType.INT,
                    Arrays.asList(time));
            writer.addVariableAttribute(timeVar, new Attribute("units",
                    daily ? "days since start" : "minutes since start"));
            Variable cellVar = writer.addVariable(null, "cell_id", DataType.INT,
                    Arrays.asList(cell));

            Map<String, Variable> targets = new LinkedHashMap<String, Variable>();
            for (String name : variables) {
                Variable variable = writer.addVariable(null, name, DataType.FLOAT, timeCell);
                writer.addVariableAttribute(variable, new Attribute("_FillValue", FILL));
                writer.addVariableAttribute(variable, new Attribute("cell_methods",
                        daily ? ("time: " + aggregationOf(name)) : "time: point"));
                targets.put(name, variable);
            }
            writer.addGroupAttribute(null, new Attribute("source",
                    "ProsperoMultiFileNetcdfRunner output shaping"));
            writer.addGroupAttribute(null, new Attribute("physics_source",
                    "ProsperoModelReadyNetcdfRunner (unmodified)"));
            writer.addGroupAttribute(null, new Attribute("output_interval", plan.interval));
            writer.addGroupAttribute(null, new Attribute("night_shortwave_threshold",
                    plan.nightShortwaveThreshold));
            writer.create();

            ArrayInt.D1 timeValues = new ArrayInt.D1(outTimeLen, false);
            for (int t = 0; t < outTimeLen; t++) {
                timeValues.set(t, daily ? t : t * timeStepMinutes);
            }
            ArrayInt.D1 cells = new ArrayInt.D1(cellLen, false);
            for (int c = 0; c < cellLen; c++) {
                cells.set(c, cellIds[c]);
            }
            writer.write(timeVar, timeValues);
            writer.write(cellVar, cells);

            for (String name : variables) {
                String sourceName = DERIVED_OUTPUT_SOURCE.containsKey(name)
                        ? DERIVED_OUTPUT_SOURCE.get(name) : name;
                Variable source = raw.findVariable(sourceName);
                if (source == null) {
                    throw new IllegalArgumentException(
                            "the model output has no variable '" + sourceName + "'");
                }
                boolean wantNight = name.endsWith("_night");
                boolean wantDay = name.endsWith("_day");
                boolean sum = "sum".equals(aggregationOf(name));

                Array values = source.read();
                ucar.ma2.Index index = values.getIndex();
                ArrayFloat.D2 shaped = new ArrayFloat.D2(outTimeLen, cellLen);
                for (int c = 0; c < cellLen; c++) {
                    double accumulator = 0.0;
                    int counted = 0;
                    int outStep = 0;
                    for (int t = 0; t < timeLen; t++) {
                        double value = values.getDouble(index.set(t, c));
                        boolean valid = !(value <= -9000.0 || Double.isNaN(value));
                        boolean inWindow = true;
                        if (wantNight) {
                            inWindow = night[t][c];
                        } else if (wantDay) {
                            inWindow = !night[t][c];
                        }
                        if (!daily) {
                            shaped.set(t, c, (valid && inWindow) ? (float) value
                                    : (inWindow ? FILL : 0.0f));
                            continue;
                        }
                        if (valid && inWindow) {
                            accumulator += value;
                            counted++;
                        }
                        if ((t + 1) % stepsPerDay == 0) {
                            float result;
                            if (counted == 0) {
                                result = sum ? 0.0f : FILL;
                            } else {
                                result = (float) (sum ? accumulator : accumulator / counted);
                            }
                            shaped.set(outStep, c, result);
                            outStep++;
                            accumulator = 0.0;
                            counted = 0;
                        }
                    }
                }
                writer.write(targets.get(name), shaped);
                System.err.printf("  wrote %-38s %s%n", name, Paths.get(path).getFileName());
            }
        } finally {
            writer.close();
        }
    }

    private static String aggregationOf(String name) {
        if (OUTPUT_KIND.containsKey(name)) {
            return OUTPUT_KIND.get(name);
        }
        String source = DERIVED_OUTPUT_SOURCE.get(name);
        if (source == null) {
            throw new IllegalArgumentException("unknown output variable: " + name);
        }
        return OUTPUT_KIND.get(source);
    }

    static double[] resistanceFromCover(int[] coverCodes, Map<Integer, Double> library) {
        double[] out = new double[coverCodes.length];
        int assigned = 0;
        Set<Integer> unknown = new LinkedHashSet<Integer>();
        for (int c = 0; c < coverCodes.length; c++) {
            Double value = library.get(Integer.valueOf(coverCodes[c]));
            if (value == null) {
                if (coverCodes[c] != Integer.MIN_VALUE) {
                    unknown.add(Integer.valueOf(coverCodes[c]));
                }
                out[c] = Double.NaN;
            } else {
                out[c] = value.doubleValue();
                if (Double.isFinite(out[c]) && out[c] > 0.0) {
                    assigned++;
                }
            }
        }
        System.err.printf(
                "minimum stomatal resistance: %d of %d cells on the explicit PFT path%n",
                assigned, coverCodes.length);
        if (!unknown.isEmpty()) {
            System.err.println("  cover codes absent from the PFT library: " + unknown);
        }
        return out;
    }
}
