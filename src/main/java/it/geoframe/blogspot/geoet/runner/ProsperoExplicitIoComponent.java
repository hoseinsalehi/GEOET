package it.geoframe.blogspot.geoet.runner;

/*
 * ProsperoExplicitIoComponent
 *
 * The OMS surface of ProsperoMultiFileNetcdfRunner: every input declared
 * individually with its own file, variable name and lat/lon/time dimension
 * names; the vegetation cover map and the PFT parameter library CSV declared;
 * and the outputs declared -- which ones, one file each or combined, hourly or
 * daily, day / night split.
 *
 * The physics is untouched. This component assembles the declared inputs into a
 * model-ready file, calls the validated
 * ProsperoModelReadyNetcdfRunner.run(Args) on it, then shapes the output. See
 * the header of ProsperoMultiFileNetcdfRunner for why that structure matters.
 */

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import oms3.annotations.Author;
import oms3.annotations.Description;
import oms3.annotations.Execute;
import oms3.annotations.In;
import oms3.annotations.Keywords;
import oms3.annotations.Label;
import oms3.annotations.License;
import oms3.annotations.Out;
import oms3.annotations.Status;

@Description("Runs Prospero with every input declared individually -- its own file, variable "
        + "name and coordinate/time dimension names -- plus a declared vegetation cover map and "
        + "PFT parameter library, and declared output selection, interval and file layout. "
        + "Delegates the physics unchanged to ProsperoModelReadyNetcdfRunner.")
@Author(name = "GEOframe / GEOET")
@Keywords("Evapotranspiration, Prospero, NetCDF, multi-file input, explicit declaration")
@Label("GEOET / runner")
@Status(Status.EXPERIMENTAL)
@License("GPL v3+")
public class ProsperoExplicitIoComponent {

    /* ---------------- geometry ---------------- */

    @Description("NetCDF file defining the cell geometry: a 'cell' dimension with cell_id, "
            + "latitude, longitude and elevation_m. Any of the declared input files may serve "
            + "as this file if it already carries those variables.")
    @In
    public String geometryFile;

    /* ---------------- inputs, one declaration each ---------------- */

    /*
     * Descriptor syntax for every input below, semicolon separated:
     *
     *   file=<path>;var=<name>;layout=grid;time=<dim>;lat=<name>;lon=<name>
     *   file=<path>;var=<name>;layout=cell;time=<dim>
     *   fixed=<value>
     *   missing
     *
     * layout=grid resamples this file's own lat/lon axes to the model cells by
     * nearest neighbour. layout=cell is index-aligned with the geometry file and
     * is never resampled. scale=/offset= apply a linear unit conversion.
     */

    @Description("Air temperature. Model unit: degrees Celsius.")
    @In
    public String airTemperature;

    @Description("Wind velocity. Model unit: m/s.")
    @In
    public String windVelocity;

    @Description("Relative humidity. Model unit: percent.")
    @In
    public String relativeHumidity;

    @Description("Direct short-wave radiation. Model unit: W/m2.")
    @In
    public String shortwaveDirectRadiation;

    @Description("Diffuse short-wave radiation. Model unit: W/m2.")
    @In
    public String shortwaveDiffuseRadiation;

    @Description("Long-wave radiation. Model unit: W/m2.")
    @In
    public String longwaveRadiation;

    @Description("Net radiation. Model unit: W/m2.")
    @In
    public String netRadiation;

    @Description("Leaf area index. Dimensionless.")
    @In
    public String leafAreaIndex;

    @Description("Atmospheric pressure. Model unit: kPa.")
    @In
    public String atmosphericPressure;

    @Description("Soil moisture, volumetric. Dimensionless m3/m3.")
    @In
    public String soilMoisture;

    @Description("Soil heat flux. Model unit: W/m2.")
    @In
    public String soilHeatFlux;

    @Description("Root depth. Model unit: m, negative downwards.")
    @In
    public String rootDepth;

    @Description("Canopy height. Model unit: m.")
    @In
    public String canopyHeight;

    /* ---------------- vegetation cover and parameter library ---------------- */

    @Description("Per-cell vegetation cover codes. Either 'file=<x.nc>;var=<name>' with the "
            + "variable on the 'cell' dimension, or 'file=<x.csv>' with two columns, cell_id "
            + "and cover code. Left unset means no explicit-PFT resistance is written and the "
            + "model keeps its legacy per-cell multiplier path.")
    @In
    public String vegetationCover;

    @Description("PFT parameter library CSV. Column pft_code holds semicolon separated cover "
            + "codes; the resistance column is chosen by pftLibraryColumn. This is the table "
            + "from which the per-cell minimum stomatal resistance is derived.")
    @In
    public String pftParameterLibrary;

    @Description("Column of the PFT library to read the minimum stomatal resistance from. "
            + "Typically minimum_stomatal_resistance_s_m, or rsmin_low / rsmin_mid / rsmin_high.")
    @In
    public String pftLibraryColumn = "minimum_stomatal_resistance_s_m";

    /* ---------------- model options: pre-existing ---------------- */

    @Description("Canopy representation: multilayer or singleLayer.")
    @In
    public String typeOfCanopy = "multilayer";

    /*
     * typeOfTerrainCover is deliberately NOT exposed here. It exists only on
     * InputReaderMain, which the NetCDF path does not use, so declaring it would
     * have put a knob in the .sim that silently does nothing. Vegetation
     * behaviour on this path is set by vegetationCover + pftParameterLibrary
     * below, which do reach the physics.
     */

    @Description("Root model: rootGrowth or a constant root depth.")
    @In
    public String rootType = "rootGrowth";

    @Description("Canopy height model: canopyHeightGrowth or a constant height.")
    @In
    public String canopyHeightType = "canopyHeightGrowth";

    @Description("Constant root depth used when rootType is not rootGrowth. Metres, negative.")
    @In
    public double constantRootDepth = -0.75;

    @Description("Constant canopy height used when canopyHeightType is constant. Metres.")
    @In
    public double constantCanopyHeight = 0.12;

    @Description("Time step of the input series, minutes. 60 for hourly forcing.")
    @In
    public int timeStepMinutes = 60;

    @Description("Cells per block handed to the model at a time.")
    @In
    public int cellBlock = 512;

    @Description("First timestamp of the series, yyyy-MM-dd HH:mm. Required.")
    @In
    public String startDate;

    /* ---------------- stress switches, as in the original sim ---------------- */

    @Description("Apply the radiation stress factor.")
    @In
    public boolean useRadiationStress = false;

    @Description("Apply the temperature stress factor.")
    @In
    public boolean useTemperatureStress = false;

    @Description("Apply the vapour-pressure-deficit stress factor.")
    @In
    public boolean useVpdStress = false;

    @Description("Apply the soil water stress factor.")
    @In
    public boolean useWaterStress = false;

    @Description("Radiation stress parameter alpha.")
    @In
    public double alpha = 0.005;

    @Description("Radiation stress parameter theta.")
    @In
    public double theta = 0.85;

    @Description("VPD stress parameter vpd0, kPa.")
    @In
    public double vpd0 = 5.0;

    @Description("Temperature stress optimum, degrees Celsius.")
    @In
    public double t0 = 20.0;

    @Description("Temperature stress lower limit, degrees Celsius.")
    @In
    public double tl = -5.0;

    @Description("Temperature stress upper limit, degrees Celsius.")
    @In
    public double th = 45.0;

    @Description("Wilting point used by the water stress factor, m3/m3.")
    @In
    public double waterWiltingPoint = 0.17;

    @Description("Field capacity used by the water stress factor, m3/m3.")
    @In
    public double waterFieldCapacity = 0.30;

    @Description("Depth of the soil layer that evaporates, m.")
    @In
    public double evaporationDepth = 0.20;

    @Description("Readily available water depletion fraction.")
    @In
    public double depletionFraction = 0.35;

    @Description("Crop coefficient.")
    @In
    public double cropCoefficient = 0.95;

    @Description("Stress value used where a stress factor cannot be evaluated.")
    @In
    public double defaultStress = 1.0;

    @Description("Net radiation used where the input is absent, W/m2.")
    @In
    public double defaultNetRadiation = 200.0;

    /* ---------------- model options: added by this work ---------------- */

    @Description("Use the Sellers formulation for soil surface resistance.")
    @In
    public boolean useSellersSoilResistance = false;

    @Description("Coupling of the Sellers soil resistance, when it is enabled.")
    @In
    public String sellersResistanceCoupling;

    @Description("Degree of leaf opening, i.e. the leaf conductance multiplier applied to the "
            + "minimum stomatal resistance. 1.0 leaves the resistance as declared.")
    @In
    public double leafOpeningFactor = 1.0;

    @Description("Leaf resistance pathway: explicit_pft uses the per-cell resistance derived "
            + "from the vegetation cover and the PFT library; legacy_multiplier uses the "
            + "pre-existing multiplier field.")
    @In
    public String leafResistanceMode = "explicit_pft";

    @Description("Suppress transpiration at night.")
    @In
    public boolean suppressNightTranspiration = false;

    @Description("Stress factor applied to night transpiration when it is not suppressed. "
            + "The model default is 0.0; this default matches it deliberately.")
    @In
    public double nightTranspirationStress = 0.0;

    @Description("Night-time stomatal factor. 1.0 leaves night conductance unscaled.")
    @In
    public double nightStomatalFactor = 1.0;

    @Description("Incoming short-wave at or below which a step counts as night, W/m2. This same "
            + "threshold defines the day/night split of the output variables.")
    @In
    public double nightShortwaveThreshold = 5.0;

    @Description("Diffuse radiation extinction coefficient. Left unset (NaN) keeps the model's "
            + "own internal value; the campaign used 1.00.")
    @In
    public double diffuseExtinctionCoefficient = Double.NaN;

    @Description("Multiplier on the leaf resistance for cells that stay on the legacy path.")
    @In
    public double leafResistanceMultiplier = 1.0;

    @Description("Multiplier on the soil evaporation resistance.")
    @In
    public double soilEvaporationResistanceMultiplier = 1.0;

    @Description("Wind reduction factor under the canopy. NaN keeps the model's own value.")
    @In
    public double underCanopySoilWindFactor = Double.NaN;

    @Description("Multiplier applied to the leaf area index input.")
    @In
    public double laiMultiplier = 1.0;

    @Description("Read the soil water limits per cell from the assembled input, when the "
            + "declared sources provide them.")
    @In
    public boolean usePerCellSoilWaterLimits = false;

    @Description("Apply the frost gate to soil evaporation.")
    @In
    public boolean frostGateSoilEvaporation = false;

    /* ---------------- outputs ---------------- */

    @Description("Comma separated list of output variables to write. Model outputs: "
            + "evapo_transpiration, transpiration, evaporation, flux_evapo_transpiration, "
            + "flux_transpiration, flux_evaporation, stress_sun, stress_shade, "
            + "water_stress_coefficient, temperature_stress_coefficient, "
            + "evaporation_water_stress_coefficient. Day/night members, computed from the same "
            + "night definition the model uses: evapo_transpiration_day, "
            + "evapo_transpiration_night, transpiration_day, transpiration_night, "
            + "evaporation_day, evaporation_night.")
    @In
    public String outputVariables = "evapo_transpiration,transpiration,evaporation";

    @Description("true writes one file per output variable, false writes them all into one file.")
    @In
    public boolean separateOutputFiles = false;

    @Description("Output interval: hourly keeps the model time step, daily aggregates whole "
            + "days -- depths summed, fluxes and stress coefficients averaged.")
    @In
    public String outputInterval = "hourly";

    @Description("Directory the output files are written to.")
    @In
    public String outputDirectory;

    @Description("Filename prefix for the output files.")
    @In
    public String outputPrefix = "prospero";

    @Description("Keep the assembled model-ready input file and the raw model output. Useful "
            + "for checking what was actually gathered; both are deleted otherwise.")
    @In
    public boolean keepIntermediate = false;

    @Description("Directory for the intermediate files. Left unset means outputDirectory.")
    @In
    public String intermediateDirectory;

    @Description("Paths of the output files that were written.")
    @Out
    public List<String> outputFiles = new ArrayList<String>();

    /* ------------------------------------------------------------------ */

    @Execute
    public void execute() throws Exception {
        require(geometryFile, "geometryFile");
        require(startDate, "startDate");
        require(outputDirectory, "outputDirectory");

        Map<String, ProsperoMultiFileNetcdfRunner.InputSpec> inputs =
                new LinkedHashMap<String, ProsperoMultiFileNetcdfRunner.InputSpec>();
        declare(inputs, "air_temperature", airTemperature);
        declare(inputs, "wind_velocity", windVelocity);
        declare(inputs, "relative_humidity", relativeHumidity);
        declare(inputs, "shortwave_direct_radiation", shortwaveDirectRadiation);
        declare(inputs, "shortwave_diffuse_radiation", shortwaveDiffuseRadiation);
        declare(inputs, "longwave_radiation", longwaveRadiation);
        declare(inputs, "net_radiation", netRadiation);
        declare(inputs, "leaf_area_index", leafAreaIndex);
        declare(inputs, "atmospheric_pressure", atmosphericPressure);
        declare(inputs, "soil_moisture", soilMoisture);
        declare(inputs, "soil_heat_flux", soilHeatFlux);
        declare(inputs, "root_depth", rootDepth);
        declare(inputs, "canopy_height", canopyHeight);

        ProsperoMultiFileNetcdfRunner.OutputPlan plan =
                new ProsperoMultiFileNetcdfRunner.OutputPlan();
        for (String name : outputVariables.split(",")) {
            String trimmed = name.trim();
            if (!trimmed.isEmpty()) {
                plan.variables.add(trimmed);
            }
        }
        plan.separateFiles = separateOutputFiles;
        plan.interval = outputInterval == null ? "hourly" : outputInterval.trim().toLowerCase();
        plan.directory = outputDirectory;
        plan.prefix = outputPrefix;
        plan.keepIntermediate = keepIntermediate;
        plan.nightShortwaveThreshold = nightShortwaveThreshold;
        plan.validate();

        System.err.println("Prospero explicit-I/O run");
        System.err.println("  geometry: " + geometryFile);

        ProsperoMultiFileNetcdfRunner.Geometry geometry =
                ProsperoMultiFileNetcdfRunner.readGeometry(geometryFile);
        System.err.printf("  cells: %d%n", geometry.size());

        double[] minimumStomatalResistance = null;
        if (vegetationCover != null && !vegetationCover.trim().isEmpty()) {
            require(pftParameterLibrary, "pftParameterLibrary (needed with vegetationCover)");
            Map<Integer, Double> library = ProsperoMultiFileNetcdfRunner
                    .readPftLibrary(pftParameterLibrary, pftLibraryColumn);
            int[] coverCodes =
                    ProsperoMultiFileNetcdfRunner.readCoverCodes(vegetationCover, geometry);
            minimumStomatalResistance =
                    ProsperoMultiFileNetcdfRunner.resistanceFromCover(coverCodes, library);
            if (leafOpeningFactor != 1.0) {
                if (!(leafOpeningFactor > 0.0)) {
                    throw new IllegalArgumentException(
                            "leafOpeningFactor must be positive, got " + leafOpeningFactor);
                }
                for (int c = 0; c < minimumStomatalResistance.length; c++) {
                    minimumStomatalResistance[c] /= leafOpeningFactor;
                }
                System.err.printf(
                        "  leaf opening factor %.3f applied to the minimum stomatal resistance%n",
                        leafOpeningFactor);
            }
        } else if ("explicit_pft".equals(leafResistanceMode)) {
            System.err.println("  no vegetationCover declared: the model falls back to its "
                    + "per-cell legacy multiplier wherever an explicit resistance is absent");
        }

        Path intermediate = Paths.get(
                intermediateDirectory == null || intermediateDirectory.trim().isEmpty()
                        ? outputDirectory : intermediateDirectory);
        Files.createDirectories(intermediate);
        Path modelReady = intermediate.resolve(outputPrefix + "_model_ready.nc");
        Path rawOutput = intermediate.resolve(outputPrefix + "_model_output_raw.nc");

        System.err.println("  assembling the model-ready input");
        int timeLen = ProsperoMultiFileNetcdfRunner.assembleModelReady(
                inputs, geometry, minimumStomatalResistance, null, modelReady.toString());
        System.err.printf("  assembled %d time steps x %d cells%n", timeLen, geometry.size());

        ProsperoModelReadyNetcdfRunner.Args args = buildArgs(
                modelReady.toString(), rawOutput.toString());
        System.err.println("  running the validated model");
        ProsperoModelReadyNetcdfRunner.run(args);

        System.err.println("  shaping the requested outputs");
        outputFiles = ProsperoMultiFileNetcdfRunner.shapeOutputs(
                rawOutput.toString(), modelReady.toString(), plan, timeStepMinutes);

        if (!keepIntermediate) {
            Files.deleteIfExists(modelReady);
            Files.deleteIfExists(rawOutput);
        } else {
            System.err.println("  kept: " + modelReady);
            System.err.println("  kept: " + rawOutput);
        }
        for (String path : outputFiles) {
            System.err.println("  output: " + path);
        }
    }

    /*
     * Args is populated field by field, NOT by building a --flag argv and calling
     * Args.parse.
     *
     * Reason, established by test rather than by reading: Args.parse ignores an
     * unrecognised --flag silently -- it neither throws nor warns. A misspelled
     * flag would therefore leave the corresponding Args field at its default and
     * the run would complete with wrong physics and no diagnostic at all. During
     * development of this component exactly that happened: "--time-step" (the
     * real name is "--time-step-minutes") was accepted and dropped, which would
     * have left the model on its 1440-minute default while the forcing was
     * hourly. Direct field assignment makes any such mistake a compile error.
     *
     * The Args fields are package-private and this class is in the same package,
     * which is why this is possible without modifying the validated runner.
     */
    private ProsperoModelReadyNetcdfRunner.Args buildArgs(String input, String output) {
        ProsperoModelReadyNetcdfRunner.Args args = new ProsperoModelReadyNetcdfRunner.Args();
        args.input = input;
        args.output = output;
        args.startDate = org.joda.time.format.DateTimeFormat
                .forPattern("yyyy-MM-dd HH:mm").parseDateTime(startDate.trim());
        // The runner otherwise infers the year from the input FILENAME, which for
        // an assembled intermediate file carries no year. Take it from startDate,
        // which is declared, rather than leaving it to a filename guess.
        args.year = Integer.valueOf(args.startDate.getYear());
        args.timeStepMinutes = timeStepMinutes;
        args.cellBlock = cellBlock;
        args.typeOfCanopy = typeOfCanopy;
        args.rootType = rootType;
        args.canopyHeightType = canopyHeightType;
        args.rootDepth = constantRootDepth;
        args.canopyHeight = constantCanopyHeight;
        args.nightShortwaveThreshold = nightShortwaveThreshold;
        args.nightTranspirationStress = nightTranspirationStress;
        args.nightStomatalFactor = nightStomatalFactor;
        args.diffuseExtinctionCoefficient = diffuseExtinctionCoefficient;
        args.useSellersSoilResistance = useSellersSoilResistance;
        args.suppressNightTranspiration = suppressNightTranspiration;
        args.frostGateSoilEvaporation = frostGateSoilEvaporation;
        args.leafResistanceMultiplier = leafResistanceMultiplier;
        args.soilEvaporationResistanceMultiplier = soilEvaporationResistanceMultiplier;
        args.underCanopySoilWindFactor = underCanopySoilWindFactor;
        args.laiMultiplier = laiMultiplier;
        args.usePerCellSoilWaterLimits = usePerCellSoilWaterLimits;
        args.useRadiationStress = useRadiationStress;
        args.useTemperatureStress = useTemperatureStress;
        args.useVdpStress = useVpdStress;
        args.useWaterStress = useWaterStress;
        args.alpha = alpha;
        args.theta = theta;
        args.vpd0 = vpd0;
        args.t0 = t0;
        args.tl = tl;
        args.th = th;
        args.waterWiltingPoint = waterWiltingPoint;
        args.waterFieldCapacity = waterFieldCapacity;
        args.evaporationDepth = evaporationDepth;
        args.depletionFraction = depletionFraction;
        args.cropCoefficient = cropCoefficient;
        args.defaultStress = defaultStress;
        args.defaultNetRadiation = defaultNetRadiation;
        args.quietModelOutput = true;
        if (sellersResistanceCoupling != null && !sellersResistanceCoupling.trim().isEmpty()) {
            args.sellersResistanceCoupling = sellersResistanceCoupling;
        }
        // The explicit-PFT pathway is selected per cell inside the runner: a
        // finite positive minimum_stomatal_resistance in the assembled file puts
        // that cell on explicit_pft, otherwise it stays on legacy_multiplier.
        // usePerCellLeafResistance is what enables that per-cell decision.
        args.usePerCellLeafResistance = "explicit_pft".equals(leafResistanceMode);
        return args;
    }

    private static void declare(Map<String, ProsperoMultiFileNetcdfRunner.InputSpec> inputs,
            String name, String descriptor) {
        inputs.put(name, ProsperoMultiFileNetcdfRunner.InputSpec.parse(name, descriptor));
    }

    private static void require(String value, String field) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException(field + " is required");
        }
    }
}
