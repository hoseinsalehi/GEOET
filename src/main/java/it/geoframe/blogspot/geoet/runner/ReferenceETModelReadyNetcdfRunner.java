package it.geoframe.blogspot.geoet.runner;

import it.geoframe.blogspot.geoet.data.Parameters;
import it.geoframe.blogspot.geoet.data.ProblemQuantities;
import it.geoframe.blogspot.geoet.inout.InputTimeSeries;
import it.geoframe.blogspot.geoet.penmanmonteithfao.PenmanMonteithFAOPotentialETSolverMain;
import it.geoframe.blogspot.geoet.priestleytaylor.PriestleyTaylorPotentialETSolverMain;
import it.geoframe.blogspot.geoet.transpiration.methods.PressureMethods;
import java.io.OutputStream;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.joda.time.DateTime;
import org.joda.time.DateTimeZone;
import org.joda.time.LocalDateTime;
import ucar.ma2.Array;
import ucar.ma2.ArrayFloat;
import ucar.ma2.ArrayInt;
import ucar.ma2.DataType;
import ucar.ma2.Index;
import ucar.nc2.Attribute;
import ucar.nc2.Dimension;
import ucar.nc2.NetcdfFile;
import ucar.nc2.NetcdfFileWriter;
import ucar.nc2.NetcdfFiles;
import ucar.nc2.Variable;

public class ReferenceETModelReadyNetcdfRunner {

    private static final float FILL = -9999.0f;

    private static final String[] INPUT_NAMES = {
        "air_temperature",
        "wind_velocity",
        "relative_humidity",
        "net_radiation",
        "atmospheric_pressure",
        "soil_heat_flux",
        "canopy_height"
    };

    public static void main(String[] rawArgs) throws Exception {
        Args args = Args.parse(rawArgs);
        run(args);
    }

    public static void run(Args args) throws Exception {
        NetcdfFile nc = NetcdfFiles.open(args.input);
        NetcdfFileWriter writer = null;
        PrintStream originalOut = System.out;
        try {
            int timeLen = dimension(nc, "time");
            int cellLen = dimension(nc, "cell");
            int year = args.year != null ? args.year : yearFromPath(args.input);
            DateTime start = args.startDate != null ? args.startDate : new DateTime(year, 1, 1, 0, 0, DateTimeZone.UTC);
            Map<String, Variable> variables = requireVariables(nc, args);
            StaticCells staticCells = readStaticCells(nc, cellLen);

            writer = createWriter(args.output, timeLen, cellLen, start, args);
            OutputVars out = OutputVars.find(writer);
            writeTimeAndCells(writer, out, timeLen, staticCells.cellIds, args.timeStepMinutes);

            if (args.quietModelOutput) {
                System.setOut(new PrintStream(OutputStream.nullOutputStream()));
            }

            int blockSize = Math.min(args.cellBlock, cellLen);
            for (int c0 = 0; c0 < cellLen; c0 += blockSize) {
                int count = Math.min(blockSize, cellLen - c0);
                DynamicBlock block = DynamicBlock.read(variables, timeLen, c0, count);
                ArrayFloat.D2 et = new ArrayFloat.D2(timeLen, count);
                ArrayFloat.D2 flux = new ArrayFloat.D2(timeLen, count);

                for (int c = 0; c < count; c++) {
                    int cell = c0 + c;
                    for (int t = 0; t < timeLen; t++) {
                        Result result = runOne(block, t, c, staticCells, cell,
                                start.plusMinutes(args.timeStepMinutes * t), args);
                        et.set(t, c, (float) result.evapoTranspiration);
                        flux.set(t, c, (float) result.fluxEvapoTranspiration);
                    }
                }

                System.setOut(originalOut);
                writeBlock(writer, out, c0, et, flux);
                System.err.printf("wrote cells %d-%d of %d%n", c0, c0 + count - 1, cellLen);
                if (args.quietModelOutput) {
                    System.setOut(new PrintStream(OutputStream.nullOutputStream()));
                }
            }
        } finally {
            System.setOut(originalOut);
            if (writer != null) {
                writer.close();
            }
            nc.close();
        }
    }

    private static Result runOne(DynamicBlock block, int t, int c, StaticCells staticCells, int cell,
            DateTime date, Args args) throws Exception {
        InputTimeSeries input = InputTimeSeries.getInstance();
        ProblemQuantities quantities = ProblemQuantities.getInstance();
        Parameters parameters = Parameters.getInstance();
        PressureMethods pressure = new PressureMethods();

        input.ID = staticCells.cellIds[cell];
        input.time = args.timeStepMinutes * 60;
        input.elevation = staticCells.elevation[cell];
        input.latitude = Math.toRadians(staticCells.latitude[cell]);
        input.longitude = Math.toRadians(staticCells.longitude[cell]);
        input.airTemperature = defaultIfMissing(
                args.inputValue("air_temperature", block, t, c), parameters.defaultAirTemperature);
        input.windVelocity = defaultIfMissing(
                args.inputValue("wind_velocity", block, t, c), parameters.defaultWindVelocity);
        if (input.windVelocity == 0) {
            input.windVelocity = parameters.defaultWindVelocity;
        }
        input.relativeHumidity = defaultIfMissing(
                args.inputValue("relative_humidity", block, t, c), parameters.defaultRelativeHumidity);
        input.netRadiation = defaultIfMissing(
                args.inputValue("net_radiation", block, t, c), args.defaultNetRadiation);
        input.atmosphericPressure = args.inputValue("atmospheric_pressure", block, t, c);
        if (isMissing(input.atmosphericPressure)) {
            input.atmosphericPressure = pressure.computePressure(
                    parameters.defaultAtmosphericPressure,
                    parameters.massAirMolecule,
                    parameters.gravityConstant,
                    input.elevation,
                    parameters.boltzmannConstant,
                    input.airTemperature);
        }
        input.soilFlux = defaultIfMissing(
                args.inputValue("soil_heat_flux", block, t, c), parameters.defaultSoilFlux);

        double canopyHeight = args.inputValue("canopy_height", block, t, c);
        quantities.canopyHeight = defaultIfMissing(canopyHeight, args.canopyHeight);
        quantities.date = date;

        if (args.isPriestleyTaylor()) {
            PriestleyTaylorPotentialETSolverMain pt = new PriestleyTaylorPotentialETSolverMain();
            pt.alpha = args.alpha;
            pt.soilFluxParameterDay = args.soilFluxParameterDay;
            pt.soilFluxParameterNight = args.soilFluxParameterNight;
            pt.defaultSoilFlux = args.defaultSoilFlux;
            pt.process();
            return new Result(quantities.evapoTranspirationPT, quantities.fluxEvapoTranspirationPT);
        }

        PenmanMonteithFAOPotentialETSolverMain fao = new PenmanMonteithFAOPotentialETSolverMain();
        fao.soilFluxParameterDay = args.soilFluxParameterDay;
        fao.soilFluxParameterNight = args.soilFluxParameterNight;
        fao.defaultSoilFlux = args.defaultSoilFlux;
        fao.process();
        return new Result(quantities.evapoTranspirationPM, quantities.fluxEvapoTranspirationPM);
    }

    private static boolean isMissing(double value) {
        return value <= -9000.0 || Double.isNaN(value);
    }

    private static double defaultIfMissing(double value, double defaultValue) {
        return isMissing(value) ? defaultValue : value;
    }

    private static NetcdfFileWriter createWriter(String path, int timeLen, int cellLen, DateTime start, Args args)
            throws Exception {
        NetcdfFileWriter writer = NetcdfFileWriter.createNew(NetcdfFileWriter.Version.netcdf3, path);
        Dimension time = writer.addDimension(null, "time", timeLen);
        Dimension cell = writer.addDimension(null, "cell", cellLen);

        Variable timeVar = writer.addVariable(null, "time", DataType.INT, Arrays.asList(time));
        writer.addVariableAttribute(timeVar, new Attribute("units", "minutes since "
                + start.toString("yyyy-MM-dd HH:mm:ss") + " UTC"));
        writer.addVariableAttribute(timeVar, new Attribute("calendar", "gregorian"));

        Variable cellVar = writer.addVariable(null, "cell_id", DataType.INT, Arrays.asList(cell));
        writer.addVariableAttribute(cellVar, new Attribute("long_name", "cell id"));

        addOutput(writer, "evapo_transpiration", "mm time-1", args.modelLongName() + " evapotranspiration", time, cell);
        addOutput(writer, "flux_evapo_transpiration", "W m-2", args.modelLongName() + " latent heat flux", time, cell);

        writer.addGroupAttribute(null, new Attribute("title", args.modelLongName() + " NetCDF output"));
        writer.addGroupAttribute(null, new Attribute("source", "ReferenceETModelReadyNetcdfRunner"));
        writer.addGroupAttribute(null, new Attribute("reference_model", args.model));
        writer.addGroupAttribute(null, new Attribute("time_step_minutes", args.timeStepMinutes));
        writer.addGroupAttribute(null, new Attribute("soil_flux_parameter_day", args.soilFluxParameterDay));
        writer.addGroupAttribute(null, new Attribute("soil_flux_parameter_night", args.soilFluxParameterNight));
        if (args.isPriestleyTaylor()) {
            writer.addGroupAttribute(null, new Attribute("alpha", args.alpha));
        }
        writer.create();
        return writer;
    }

    private static void addOutput(NetcdfFileWriter writer, String name, String units, String longName,
            Dimension time, Dimension cell) {
        Variable variable = writer.addVariable(null, name, DataType.FLOAT, Arrays.asList(time, cell));
        writer.addVariableAttribute(variable, new Attribute("units", units));
        writer.addVariableAttribute(variable, new Attribute("long_name", longName));
        writer.addVariableAttribute(variable, new Attribute("_FillValue", FILL));
    }

    private static void writeTimeAndCells(NetcdfFileWriter writer, OutputVars vars, int timeLen, int[] cellIds,
            int timeStepMinutes) throws Exception {
        ArrayInt.D1 time = new ArrayInt.D1(timeLen, false);
        for (int i = 0; i < timeLen; i++) {
            time.set(i, i * timeStepMinutes);
        }
        ArrayInt.D1 cells = new ArrayInt.D1(cellIds.length, false);
        for (int i = 0; i < cellIds.length; i++) {
            cells.set(i, cellIds[i]);
        }
        writer.write(vars.time, time);
        writer.write(vars.cellId, cells);
    }

    private static void writeBlock(NetcdfFileWriter writer, OutputVars out, int c0, ArrayFloat.D2 et,
            ArrayFloat.D2 flux) throws Exception {
        int[] origin = {0, c0};
        writer.write(out.evapoTranspiration, origin, et);
        writer.write(out.fluxEvapoTranspiration, origin, flux);
    }

    private static int dimension(NetcdfFile nc, String name) {
        Dimension dimension = nc.findDimension(name);
        if (dimension == null) {
            throw new IllegalArgumentException("Missing dimension: " + name);
        }
        return dimension.getLength();
    }

    private static Map<String, Variable> requireVariables(NetcdfFile nc, Args args) {
        Map<String, Variable> out = new HashMap<>();
        for (String name : INPUT_NAMES) {
            if (!args.isDynamicInput(name)) {
                continue;
            }
            Variable variable = nc.findVariable(name);
            if (variable == null) {
                if ("soil_heat_flux".equals(name) || "canopy_height".equals(name)) {
                    continue;
                }
                throw new IllegalArgumentException("Missing required dynamic variable: " + name);
            }
            out.put(name, variable);
        }
        return out;
    }

    private static StaticCells readStaticCells(NetcdfFile nc, int cellLen) throws Exception {
        int[] cellIds = readInt1d(nc.findVariable("cell_id"), cellLen);
        double[] elevation = readDouble1d(requiredAny(nc, "elevation_m", "elevation"), cellLen);
        double[] latitude = readDouble1d(requiredAny(nc, "latitude", "lat_wgs84"), cellLen);
        double[] longitude = readDouble1d(requiredAny(nc, "longitude", "lon_wgs84"), cellLen);
        return new StaticCells(cellIds, elevation, latitude, longitude);
    }

    private static Variable requiredAny(NetcdfFile nc, String... names) {
        for (String name : names) {
            Variable variable = nc.findVariable(name);
            if (variable != null) {
                return variable;
            }
        }
        throw new IllegalArgumentException("Missing one of: " + String.join(", ", names));
    }

    private static int[] readInt1d(Variable variable, int len) throws Exception {
        int[] values = new int[len];
        if (variable == null) {
            for (int i = 0; i < len; i++) {
                values[i] = i;
            }
            return values;
        }
        Array data = variable.read(new int[] {0}, new int[] {len});
        Index index = data.getIndex();
        for (int i = 0; i < len; i++) {
            values[i] = data.getInt(index.set(i));
        }
        return values;
    }

    private static double[] readDouble1d(Variable variable, int len) throws Exception {
        double[] values = new double[len];
        Array data = variable.read(new int[] {0}, new int[] {len});
        Index index = data.getIndex();
        for (int i = 0; i < len; i++) {
            values[i] = data.getDouble(index.set(i));
        }
        return values;
    }

    private static int yearFromPath(String path) {
        Matcher matcher = Pattern.compile("(\\d{4})").matcher(path);
        int year = -1;
        while (matcher.find()) {
            year = Integer.parseInt(matcher.group(1));
        }
        if (year < 0) {
            throw new IllegalArgumentException("Cannot infer year from filename. Pass --year.");
        }
        return year;
    }

    private static final class DynamicBlock {
        private final Map<String, Array> data;

        private DynamicBlock(Map<String, Array> data) {
            this.data = data;
        }

        static DynamicBlock read(Map<String, Variable> variables, int timeLen, int c0, int count) throws Exception {
            Map<String, Array> data = new HashMap<>();
            int[] origin = {0, c0};
            int[] shape = {timeLen, count};
            for (Map.Entry<String, Variable> entry : variables.entrySet()) {
                data.put(entry.getKey(), entry.getValue().read(origin, shape));
            }
            return new DynamicBlock(data);
        }

        double getOrDefault(String name, int t, int c, double defaultValue) {
            Array values = data.get(name);
            if (values == null) {
                return defaultValue;
            }
            double value = values.getDouble(values.getIndex().set(t, c));
            return value <= -9000.0 || Double.isNaN(value) ? defaultValue : value;
        }
    }

    private static final class StaticCells {
        final int[] cellIds;
        final double[] elevation;
        final double[] latitude;
        final double[] longitude;

        StaticCells(int[] cellIds, double[] elevation, double[] latitude, double[] longitude) {
            this.cellIds = cellIds;
            this.elevation = elevation;
            this.latitude = latitude;
            this.longitude = longitude;
        }
    }

    private static final class OutputVars {
        final Variable time;
        final Variable cellId;
        final Variable evapoTranspiration;
        final Variable fluxEvapoTranspiration;

        private OutputVars(NetcdfFileWriter writer) {
            time = writer.findVariable("time");
            cellId = writer.findVariable("cell_id");
            evapoTranspiration = writer.findVariable("evapo_transpiration");
            fluxEvapoTranspiration = writer.findVariable("flux_evapo_transpiration");
        }

        static OutputVars find(NetcdfFileWriter writer) {
            return new OutputVars(writer);
        }
    }

    private static final class Result {
        final double evapoTranspiration;
        final double fluxEvapoTranspiration;

        Result(double evapoTranspiration, double fluxEvapoTranspiration) {
            this.evapoTranspiration = evapoTranspiration;
            this.fluxEvapoTranspiration = fluxEvapoTranspiration;
        }
    }

    public static final class Args {
        String input;
        String output;
        String model = "fao";
        Integer year;
        DateTime startDate;
        int timeStepMinutes = 1440;
        int cellBlock = 512;
        double defaultNetRadiation = 200.0;
        double defaultSoilFlux = 0.0;
        double soilFluxParameterDay = 0.35;
        double soilFluxParameterNight = 0.75;
        double alpha = 1.26;
        String canopyHeightType = "fixed";
        double canopyHeight = 1.30;
        boolean quietModelOutput = true;
        final Map<String, InputOverride> inputOverrides = new HashMap<>();

        boolean isPriestleyTaylor() {
            return "pt".equals(model) || "priestley_taylor".equals(model);
        }

        String modelLongName() {
            if (isPriestleyTaylor()) {
                return "Priestley-Taylor";
            }
            return "FAO Penman-Monteith";
        }

        boolean useDynamicCanopyHeight() {
            return "dynamic".equals(canopyHeightType) || "canopyHeightGrowth".equals(canopyHeightType);
        }

        boolean isDynamicInput(String name) {
            return inputOverride(name).mode == InputMode.DYNAMIC;
        }

        double inputValue(String name, DynamicBlock block, int t, int c) {
            InputOverride override = inputOverride(name);
            if (override.mode == InputMode.FIXED) {
                return override.value;
            }
            if (override.mode == InputMode.MISSING) {
                return FILL;
            }
            return block.getOrDefault(name, t, c, FILL);
        }

        private InputOverride inputOverride(String name) {
            InputOverride override = inputOverrides.get(name);
            if (override != null) {
                return override;
            }
            if ("canopy_height".equals(name) && !useDynamicCanopyHeight()) {
                return InputOverride.fixed(canopyHeight);
            }
            if (isPriestleyTaylor() && ("wind_velocity".equals(name) || "relative_humidity".equals(name)
                    || "canopy_height".equals(name))) {
                return InputOverride.fixed(0.0);
            }
            return InputOverride.dynamic();
        }

        static Args parse(String[] rawArgs) {
            Args args = new Args();
            Map<String, String> values = keyValues(rawArgs);
            args.input = required(values, "--input");
            args.output = required(values, "--output");
            args.model = canonicalModel(values.getOrDefault("--model", args.model));
            args.year = values.containsKey("--year") ? Integer.parseInt(values.get("--year")) : null;
            args.startDate = values.containsKey("--start-date") ? parseStartDate(values.get("--start-date")) : null;
            args.timeStepMinutes = intValue(values, "--time-step-minutes", args.timeStepMinutes);
            args.cellBlock = intValue(values, "--cell-block", args.cellBlock);
            args.defaultNetRadiation = doubleValue(values, "--default-net-radiation", args.defaultNetRadiation);
            args.defaultSoilFlux = doubleValue(values, "--default-soil-flux", args.defaultSoilFlux);
            args.soilFluxParameterDay = doubleValue(values, "--soil-flux-parameter-day", args.soilFluxParameterDay);
            args.soilFluxParameterNight = doubleValue(values, "--soil-flux-parameter-night", args.soilFluxParameterNight);
            args.alpha = doubleValue(values, "--alpha", args.alpha);
            args.canopyHeightType = values.getOrDefault("--canopy-height-type", args.canopyHeightType);
            args.canopyHeight = doubleValue(values, "--canopy-height", args.canopyHeight);
            parseFixedInputs(values.get("--fixed-inputs"), args.inputOverrides);
            parseMissingInputs(values.get("--missing-inputs"), args.inputOverrides);
            args.quietModelOutput = boolValue(values, "--quiet-model-output", args.quietModelOutput);
            return args;
        }

        private static String canonicalModel(String model) {
            String key = model.trim().toLowerCase().replace("-", "_");
            if ("pt".equals(key) || "priestley".equals(key) || "priestley_taylor".equals(key)) {
                return "pt";
            }
            if ("pm".equals(key) || "fao".equals(key) || "penman_monteith".equals(key)
                    || "penman_monteith_fao".equals(key)) {
                return "fao";
            }
            throw new IllegalArgumentException("Unknown --model. Use pt, pm, or fao: " + model);
        }

        private static Map<String, String> keyValues(String[] rawArgs) {
            Map<String, String> out = new HashMap<>();
            List<String> args = new ArrayList<>(Arrays.asList(rawArgs));
            for (int i = 0; i < args.size(); i++) {
                String key = args.get(i);
                if (!key.startsWith("--")) {
                    throw new IllegalArgumentException("Unexpected argument: " + key);
                }
                if (i + 1 >= args.size() || args.get(i + 1).startsWith("--")) {
                    out.put(key, "true");
                } else {
                    out.put(key, args.get(++i));
                }
            }
            return out;
        }

        private static String required(Map<String, String> values, String key) {
            if (!values.containsKey(key)) {
                throw new IllegalArgumentException("Missing argument: " + key);
            }
            return values.get(key);
        }

        private static int intValue(Map<String, String> values, String key, int defaultValue) {
            return values.containsKey(key) ? Integer.parseInt(values.get(key)) : defaultValue;
        }

        private static double doubleValue(Map<String, String> values, String key, double defaultValue) {
            return values.containsKey(key) ? Double.parseDouble(values.get(key)) : defaultValue;
        }

        private static boolean boolValue(Map<String, String> values, String key, boolean defaultValue) {
            return values.containsKey(key) ? Boolean.parseBoolean(values.get(key)) : defaultValue;
        }

        private static void parseFixedInputs(String value, Map<String, InputOverride> out) {
            if (value == null || value.trim().isEmpty()) {
                return;
            }
            for (String token : value.split(",")) {
                String item = token.trim();
                if (item.isEmpty()) {
                    continue;
                }
                String[] parts = item.split("=", 2);
                if (parts.length != 2) {
                    throw new IllegalArgumentException("--fixed-inputs item must be name=value: " + item);
                }
                out.put(canonicalInputName(parts[0]), InputOverride.fixed(Double.parseDouble(parts[1])));
            }
        }

        private static void parseMissingInputs(String value, Map<String, InputOverride> out) {
            if (value == null || value.trim().isEmpty()) {
                return;
            }
            for (String token : value.split(",")) {
                String item = token.trim();
                if (!item.isEmpty()) {
                    out.put(canonicalInputName(item), InputOverride.missing());
                }
            }
        }

        private static String canonicalInputName(String name) {
            String key = name.trim().toLowerCase().replace("-", "_");
            switch (key) {
                case "temp":
                case "temperature":
                case "air_temp":
                case "airt":
                    return "air_temperature";
                case "wind":
                case "wind_speed":
                    return "wind_velocity";
                case "rh":
                case "humidity":
                    return "relative_humidity";
                case "rn":
                case "net":
                    return "net_radiation";
                case "pressure":
                    return "atmospheric_pressure";
                case "soil_flux":
                case "g":
                    return "soil_heat_flux";
                case "canopy":
                    return "canopy_height";
                default:
                    for (String inputName : INPUT_NAMES) {
                        if (inputName.equals(key)) {
                            return key;
                        }
                    }
                    throw new IllegalArgumentException("Unknown input name: " + name);
            }
        }

        private static DateTime parseStartDate(String value) {
            String normalized = value.trim().replace('T', ' ');
            if (normalized.length() == 10) {
                normalized = normalized + " 00:00";
            }
            if (normalized.length() == 16) {
                normalized = normalized + ":00";
            }
            LocalDateTime local = LocalDateTime.parse(normalized.replace(' ', 'T'));
            return local.toDateTime(DateTimeZone.UTC);
        }
    }

    private enum InputMode {
        DYNAMIC,
        FIXED,
        MISSING
    }

    private static final class InputOverride {
        final InputMode mode;
        final double value;

        private InputOverride(InputMode mode, double value) {
            this.mode = mode;
            this.value = value;
        }

        static InputOverride dynamic() {
            return new InputOverride(InputMode.DYNAMIC, Double.NaN);
        }

        static InputOverride fixed(double value) {
            return new InputOverride(InputMode.FIXED, value);
        }

        static InputOverride missing() {
            return new InputOverride(InputMode.MISSING, FILL);
        }
    }
}
