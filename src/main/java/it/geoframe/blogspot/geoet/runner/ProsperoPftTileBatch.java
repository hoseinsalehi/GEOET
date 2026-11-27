package it.geoframe.blogspot.geoet.runner;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import oms3.annotations.Description;
import oms3.annotations.Execute;
import oms3.annotations.In;
import oms3.annotations.Out;

/** Java-only OMS scheduler for native fractional-PFT Prospero runs. */
@Description("Runs native fractional-PFT Prospero for a configurable multi-year monthly period.")
public class ProsperoPftTileBatch {

    /** Legacy aggregate settings; retained so older SIM files still run. */
    @In public String inputTemplate = "";
    @In public String inputFileTemplates = "";
    @In public String inputVariableNames = "";
    @In public String inputCoordinateVariables = "";
    @In public String inputStartTimes = "";

    /** Readable input catalog used by the final SIM. Variable syntax: data,x,y,time. */
    @In public String coordinateFile;
    @In public String timeFile;
    @In public String timeVariable = "time";
    @In public String latitudeFile;
    @In public String latitudeVariable = "latitude";
    @In public String longitudeFile;
    @In public String longitudeVariable = "longitude";
    @In public String elevationFile;
    @In public String elevationVariable = "elevation_m";

    @In public String airTemperatureFile;
    @In public String airTemperatureVariable;
    @In public String airTemperatureStartTime;
    @In public String windVelocityFile;
    @In public String windVelocityVariable;
    @In public String windVelocityStartTime;
    @In public String relativeHumidityFile;
    @In public String relativeHumidityVariable;
    @In public String relativeHumidityStartTime;
    @In public String shortwaveDirectFile;
    @In public String shortwaveDirectVariable;
    @In public String shortwaveDirectStartTime;
    @In public String shortwaveDiffuseFile;
    @In public String shortwaveDiffuseVariable;
    @In public String shortwaveDiffuseStartTime;
    @In public String longwaveRadiationFile;
    @In public String longwaveRadiationVariable;
    @In public String longwaveRadiationStartTime;
    @In public String netRadiationFile;
    @In public String netRadiationVariable;
    @In public String netRadiationStartTime;
    @In public String leafAreaIndexFile;
    @In public String leafAreaIndexVariable;
    @In public String leafAreaIndexStartTime;
    @In public String atmosphericPressureFile;
    @In public String atmosphericPressureVariable;
    @In public String atmosphericPressureStartTime;
    @In public String soilMoistureFile;
    @In public String soilMoistureVariable;
    @In public String soilMoistureStartTime;
    @In public String soilHeatFluxFile;
    @In public String soilHeatFluxVariable;
    @In public String soilHeatFluxStartTime;
    @In public String rootDepthFile;
    @In public String rootDepthVariable;
    @In public String rootDepthStartTime;
    @In public String canopyHeightFile;
    @In public String canopyHeightVariable;
    @In public String canopyHeightStartTime;
    @In public String snowWaterEquivalentFile;
    @In public String snowWaterEquivalentVariable;
    @In public String snowWaterEquivalentStartTime;

    /* Observed broadband blue-sky albedo (MCD43A3), used only when
     * useObservedAlbedo is true.  See Parameters.useObservedAlbedo. */
    @In public String surfaceAlbedoFile;
    @In public String surfaceAlbedoVariable;
    @In public String surfaceAlbedoStartTime;
    @In public String leafResistanceFile;
    @In public String leafResistanceVariable;
    @In public String leafResistanceStartTime;
    @In public String minimumStomatalResistanceFile;
    @In public String minimumStomatalResistanceVariable;
    @In public String minimumStomatalResistanceStartTime;
    @In public String timeDimension = "time";
    @In public String cellDimension = "cell";
    @In public String outputTemplate;
    @In public int startYear;
    @In public Integer endYear;
    @In public String months = "1-12";
    @In public int workers = 1;
    @In public boolean skipMissingInputs = false;
    @In public String existingOutputPolicy = "skip";
    @In public boolean dryRun = false;

    @In public String javaExecutable = Paths.get(System.getProperty("java.home"),"bin","java").toString();
    @In public String classpath = System.getProperty("java.class.path");
    @In public String logDirectory;
    @In public String fractionCache;

    @In public String landCoverRaster;
    @In public String pftTileLibrary;
    @In public String pftParameterLibrary;
    @In public String activePftClasses = "all";
    @In public String pftCellIdVariable = "cell_id";
    @In public String pftXVariable = "x_epsg3035";
    @In public String pftYVariable = "y_epsg3035";
    /** Optional CSV of inventory-derived cell PFT fractions; empty preserves raster mapping. */
    @In public String pftCellOverrideFile = "";

    @In public String outputInterval = "daily";
    @In public String outputFileMode = "combined";
    @In public String outputProfile = "all";
    @In public String outputVariables = "";
    @In public int monthHeapGb = 4;
    @In public int timeStepMinutes = 60;
    @In public int cellBlock = 256;

    // Validated physics switches, individually declared so .sim typos fail binding.
    @In public String typeOfCanopy = "multilayer";
    @In public String rootType = "rootGrowth";
    @In public double rootDepth = -0.75;
    @In public String canopyHeightType = "canopyHeightGrowth";
    @In public double canopyHeight = 0.12;
    @In public boolean useRadiationStress = false;
    @In public boolean useWaterStress = false;
    @In public boolean usePerCellSoilWaterLimits = false;
    @In public boolean useTemperatureStress = false;
    @In public boolean useVpdStress = false;
	@In public double radiationAlpha = 0.005;
	@In public double radiationTheta = 0.85;
	@In public double vpd0 = 5.0;
    @In public double temperatureTl = -5.0;
    @In public double temperatureT0 = 20.0;
    @In public double temperatureTh = 45.0;
    @In public boolean suppressNightTranspiration = false;
    @In public double nightTranspirationStress = 0.0;
	@In public boolean neutralizeRadiationStressAtNight = false;
    @In public double leafResistanceMultiplier = 1.0;
    @In public boolean usePerCellLeafResistance = true;
    @In public double soilEvaporationResistanceMultiplier = 1.0;
    @In public double nightStomatalFactor = 0.17;
    @In public double nightShortwaveThreshold = 5.0;
    @In public double laiMultiplier = 1.0;
    @In public double diffuseExtinctionCoefficient = 1.0;
    // Below this sine of solar elevation, partition incoming direct SW as
    // diffuse SW to avoid the singular near-horizon sunlit-leaf calculation.
    // Zero preserves the historical partition exactly.
    @In public double lowSunSineThreshold = 0.0;
    @In public double underCanopySoilWindFactor = Double.NaN;
    @In public boolean useSellersSoilResistance = true;
    @In public String sellersResistanceCoupling = "replacement";
    @In public boolean frostGateSoilEvaporation = false;
    @In public boolean useSnowGate = false;
    @In public boolean useObservedAlbedo = false;
    @In public double snowGateThresholdMm = 5.0;
    @In public double snowGateMaxAirTemperatureC = Double.NaN;
    @In public boolean snowGatePreSolve = false;
    /** Snow-surface energy diagnostic; see Parameters.snowSurfaceEnergyDiagnostic. Default off. */
    @In public boolean snowSurfaceEnergyDiagnostic = false;
    @In public double snowSurfaceThresholdMm = 20.0;
    /** See Parameters.soilResistanceAtReferenceWind. Default off. */
    @In public boolean soilResistanceAtReferenceWind = false;
    @In public double windReferenceHeightM = Double.NaN;
    /** Exact leaf-temperature solve; forwarded to the child runner environment. */
    @In public boolean useNonlinearLeafEnergyBalance = false;
    /** Canopy longwave attenuation; forwarded to the child runner environment. */
    @In public boolean useCanopyLongwaveAttenuation = false;
    /** Hemispherical canopy longwave extinction coefficient (-). */
    @In public double longwaveExtinctionCoefficient = 1.0;
    /** Use the canopy's longwave convention for the canopy-to-soil stream. */
    @In public boolean consistentCanopySoilLongwave = false;
    @In public boolean allowSoilCondensation = false;
    @In public boolean useSoilEnergyBalance = false;
    @In public String urbanHoldoutAlphaFile = "";
    @In public boolean urbanZeroTileFallback = false;
    @In public boolean quietModelOutput = true;

    /**
     * Optional final runner arguments, parsed with shell-like single/double
     * quoting and appended after the typed options.  This is deliberately the
     * last part of the command: a setting here overrides the corresponding
     * typed default, allowing a SIM to expose newly added runner switches
     * without another scheduler release.
     */
    @In public String extraOptions = "";

    /**
     * MODEL CONFIGURATION FILE (2026-09-23).  When set, the child runner receives
     * {@code --config <file>} and this component passes ONLY the per-run options (input,
     * output, year, start date, resolved input-file overrides, the PFT fraction cache and
     * its read-only flag, --validate-only, --quiet-model-output) plus extraOptions.  None
     * of the physics fields above is forwarded, so the file is the single authority and an
     * OMS run is, by construction, the same model as a direct run of the runner with the
     * same file: the equivalence is tested bitwise in ConfigEquivalenceTest.  Paths the
     * scheduler itself needs (land cover raster, PFT libraries) are read from the file when
     * the corresponding field is blank.  Leave empty to keep the historical behaviour, in
     * which every physics field is forwarded explicitly.
     */
    @In public String modelConfigFile = "";

    /**
     * Directory for the per-tile surface/snow state carried from month to month
     * (--surface-state-out for each month, --surface-state-in from the previous month's
     * file when it exists).  Required by --snow-heat-storage, which refuses to run
     * without an out-file, so the accepted configuration cannot run through this
     * component without it.  Chaining is sequential by nature: with a state directory
     * set, workers must be 1 and months run in chronological order.  Empty = no state
     * (every month cold-starts; the runner then rejects --snow-heat-storage).
     */
    @In public String surfaceStateDirectory = "";

    @Out public int monthsCompleted;
    @Out public int monthsSkipped;
    @Out public List<String> outputFiles = new ArrayList<String>();

    @Execute
    public void process() throws Exception {
        prepareInputCatalog();
        String primaryTemplate = primaryInputTemplate();
        requireTemplate(primaryTemplate, "airTemperatureFile");
        requireTemplate(outputTemplate, "outputTemplate");
        if (configMode()) {
            // The file is authoritative; fill the scheduler's own needs from it when blank.
            final java.util.Map<String, String> cfg =
                    ProsperoModelReadyNetcdfRunner.Args.readConfigFile(modelConfigFile.trim());
            if (blank(landCoverRaster)) landCoverRaster = cfg.get("--land-cover-raster");
            if (blank(pftTileLibrary)) pftTileLibrary = cfg.get("--pft-tile-library");
            if (blank(pftParameterLibrary)) pftParameterLibrary = cfg.get("--pft-parameter-library");
            if (blank(pftCellOverrideFile) && cfg.containsKey("--pft-cell-override-file")) pftCellOverrideFile = cfg.get("--pft-cell-override-file");
            if (cfg.containsKey("--active-pft-classes")) activePftClasses = cfg.get("--active-pft-classes");
            if (cfg.containsKey("--output-interval")) outputInterval = cfg.get("--output-interval");
            if (cfg.containsKey("--time-step-minutes")) timeStepMinutes = Integer.parseInt(cfg.get("--time-step-minutes").trim());
        }
        requireReadable(landCoverRaster, "landCoverRaster");
        requireReadable(pftTileLibrary, "pftTileLibrary");
        requireReadable(pftParameterLibrary, "pftParameterLibrary");
        requireNonBlank(fractionCache, "fractionCache");
        requireNonBlank(classpath, "classpath");
        requireReadable(javaExecutable, "javaExecutable");
        if (!blank(surfaceStateDirectory) && workers != 1)
            throw new IllegalArgumentException("surfaceStateDirectory chains the snow/surface state month to month, "
                    + "so months must run in order: set workers = 1 (got " + workers + ")");
        if (workers < 1 || monthHeapGb < 1 || cellBlock < 1 || timeStepMinutes < 1) {
            throw new IllegalArgumentException("workers, monthHeapGb, cellBlock and timeStepMinutes must be positive");
        }
        if (!"daily".equals(outputInterval) && !"hourly".equals(outputInterval)) {
            throw new IllegalArgumentException("outputInterval must be daily or hourly");
        }
        if(!"combined".equals(outputFileMode)&&!"separate".equals(outputFileMode))
            throw new IllegalArgumentException("outputFileMode must be combined or separate");
        if (!"skip".equals(existingOutputPolicy) && !"overwrite".equals(existingOutputPolicy)
                && !"error".equals(existingOutputPolicy)) {
            throw new IllegalArgumentException("existingOutputPolicy must be skip, overwrite, or error");
        }
        if (!"replacement".equals(sellersResistanceCoupling)
                && !"additive".equals(sellersResistanceCoupling)) {
            throw new IllegalArgumentException("sellersResistanceCoupling must be replacement or additive");
        }

        int lastYear = endYear == null ? startYear : endYear.intValue();
        if (lastYear < startYear) throw new IllegalArgumentException("endYear precedes startYear");
        List<Integer> monthList = parseMonths(months);
        List<Task> tasks = new ArrayList<Task>();
        for (int year = startYear; year <= lastYear; year++) {
            for (Integer month : monthList) {
                Task task = new Task(year, month.intValue(),
                        resolve(primaryTemplate, year, month.intValue()),
                        resolve(outputTemplate, year, month.intValue()));
                if (!Files.isReadable(Paths.get(task.input))) {
                    if (skipMissingInputs) { monthsSkipped++; continue; }
                    throw new IllegalArgumentException("Missing input: " + task.input);
                }
                validateMappedInputs(task);
                if (!dryRun&&Files.isRegularFile(Paths.get(task.output)) && Files.size(Paths.get(task.output)) > 0L) {
                    if("skip".equals(existingOutputPolicy)){
                        System.out.println("SKIP " + task.label() + " output exists: " + task.output);
                        monthsSkipped++;continue;
                    }
                    if("error".equals(existingOutputPolicy)){
                        throw new IllegalArgumentException("Output already exists: "+task.output);
                    }
                }
                tasks.add(task);
            }
        }
        if (tasks.isEmpty()) {
            System.out.println("ProsperoPftTileBatch: nothing to run; " + monthsSkipped + " skipped.");
            return;
        }

        // The compact Java cache is shared by every month. Build/validate once
        // before worker JVMs start so there is no concurrent partial-file race.
        ensureFractionCache(tasks.get(0));
        if(dryRun){
            for(Task task:tasks)runTask(task,true);
            System.out.println("DRY RUN OK: "+tasks.size()+" month(s) deeply validated; no model output produced.");
            for(Task task:tasks)System.out.println("  "+task.label()+" -> "+task.output);
            return;
        }

        int concurrency = Math.min(workers, tasks.size());
        System.out.println("ProsperoPftTileBatch: " + tasks.size() + " month(s), "
                + concurrency + " worker process(es), years " + startYear + "-" + lastYear + ".");
        ExecutorService pool = Executors.newFixedThreadPool(concurrency);
        List<Future<Void>> futures = new ArrayList<Future<Void>>();
        try {
            for (final Task task : tasks) {
                futures.add(pool.submit(new Callable<Void>() {
                    @Override public Void call() throws Exception {
                        System.out.println("WORKER START " + task.label());
                        runTask(task,false);
                        System.out.println("WORKER DONE  " + task.label());
                        return null;
                    }
                }));
            }
        } finally {
            pool.shutdown();
        }
        pool.awaitTermination(365L, TimeUnit.DAYS);

        List<String> failures = new ArrayList<String>();
        for (int i = 0; i < futures.size(); i++) {
            Task task = tasks.get(i);
            try {
                futures.get(i).get();
                outputFiles.add(task.output);
                monthsCompleted++;
            } catch (Exception e) {
                Throwable cause = e.getCause() == null ? e : e.getCause();
                failures.add(task.label() + ": " + cause.getMessage());
            }
        }
        System.out.println("ProsperoPftTileBatch: " + monthsCompleted + " completed, "
                + monthsSkipped + " skipped, " + failures.size() + " failed.");
        if (!failures.isEmpty()) throw new RuntimeException("Failed months:\n  " + join(failures, "\n  "));
    }

    private void ensureFractionCache(Task task) throws Exception {
        System.out.println("ProsperoPftTileBatch: validating shared Java PFT fraction cache.");
        PftTileGrid.load(task.input, landCoverRaster, pftTileLibrary,
                pftParameterLibrary, activePftClasses, fractionCache,
                pftCellIdVariable, pftXVariable, pftYVariable,
                true, urbanZeroTileFallback);
    }

    private void runTask(Task task,boolean validateOnly) throws Exception {
        Path output = Paths.get(task.output);
        if (!validateOnly&&output.getParent() != null) Files.createDirectories(output.getParent());
        Path log = validateOnly?logPath(task).resolveSibling(logPath(task).getFileName().toString().replace(".log","_preflight.log")):logPath(task);
        if (log.getParent() != null) Files.createDirectories(log.getParent());

        Path partial=validateOnly?Paths.get(System.getProperty("java.io.tmpdir"),"prospero_preflight_"+task.label()+"_unused.nc"):
                output.resolveSibling(output.getFileName().toString()+".partial");
        Files.deleteIfExists(partial);
        List<String> cmd = new ArrayList<String>();
        cmd.add(javaExecutable);cmd.add("-Xms512m");cmd.add("-Xmx"+monthHeapGb+"g");
        cmd.add("-cp");cmd.add(classpath);
        cmd.add("it.geoframe.blogspot.geoet.runner.ProsperoModelReadyNetcdfRunner");
        option(cmd,"--input",task.input);option(cmd,"--output",partial.toString());
        if (!configMode()) { option(cmd,"--time-dimension",timeDimension);option(cmd,"--cell-dimension",cellDimension); }
        String resolvedInputFiles=resolveMappingTemplates(inputFileTemplates,task.year,task.month);
        if(resolvedInputFiles!=null&&!resolvedInputFiles.trim().isEmpty())option(cmd,"--input-files",resolvedInputFiles);
        if(inputVariableNames!=null&&!inputVariableNames.trim().isEmpty())option(cmd,"--input-variables",inputVariableNames);
        if(inputCoordinateVariables!=null&&!inputCoordinateVariables.trim().isEmpty())option(cmd,"--input-coordinate-variables",inputCoordinateVariables);
        String resolvedStartTimes=resolveMappingTemplates(inputStartTimes,task.year,task.month);
        if(resolvedStartTimes!=null&&!resolvedStartTimes.trim().isEmpty())option(cmd,"--input-start-times",resolvedStartTimes);
        option(cmd,"--year",task.year);option(cmd,"--start-date",String.format(Locale.ROOT,"%04d-%02d-01T00:00:00",task.year,task.month));
        if (!blank(surfaceStateDirectory) && !validateOnly) {
            final Path dir = Paths.get(surfaceStateDirectory.trim());
            Files.createDirectories(dir);
            final int py = task.month == 1 ? task.year - 1 : task.year, pm = task.month == 1 ? 12 : task.month - 1;
            final Path prev = dir.resolve(String.format(Locale.ROOT, "state_%04d_%02d.csv", py, pm));
            if (Files.isRegularFile(prev)) option(cmd,"--surface-state-in",prev.toString());
            option(cmd,"--surface-state-out",dir.resolve(String.format(Locale.ROOT, "state_%04d_%02d.csv", task.year, task.month)).toString());
        }
        if (configMode()) {
            option(cmd,"--config",modelConfigFile.trim());
            if (!blank(fractionCache)) { option(cmd,"--pft-fraction-cache",fractionCache); option(cmd,"--pft-cache-read-only",true); }
            if(validateOnly)option(cmd,"--validate-only",true);
            option(cmd,"--quiet-model-output",quietModelOutput);
            cmd.addAll(splitOptions(extraOptions));
            launch(cmd, task, log, partial, output, validateOnly);
            return;
        }
        option(cmd,"--time-step-minutes",timeStepMinutes);option(cmd,"--cell-block",cellBlock);
        option(cmd,"--output-interval",outputInterval);option(cmd,"--output-profile",outputProfile);
        if(outputVariables!=null&&!outputVariables.trim().isEmpty())option(cmd,"--output-variables",outputVariables);
        option(cmd,"--use-fractional-pft",true);option(cmd,"--land-cover-raster",landCoverRaster);
        option(cmd,"--pft-tile-library",pftTileLibrary);option(cmd,"--pft-parameter-library",pftParameterLibrary);
        option(cmd,"--active-pft-classes",activePftClasses);option(cmd,"--pft-fraction-cache",fractionCache);
        option(cmd,"--pft-cell-id-variable",pftCellIdVariable);option(cmd,"--pft-x-variable",pftXVariable);
        option(cmd,"--pft-y-variable",pftYVariable);
        if(pftCellOverrideFile!=null&&!pftCellOverrideFile.trim().isEmpty())option(cmd,"--pft-cell-override-file",pftCellOverrideFile);
        // Scheduler creates/repairs the cache once before the pool starts.
        // Month workers are strictly read-only so they can never race on it.
        option(cmd,"--pft-cache-read-only",true);
        if(validateOnly)option(cmd,"--validate-only",true);
        option(cmd,"--type-of-canopy",typeOfCanopy);option(cmd,"--root-type",rootType);option(cmd,"--root-depth",rootDepth);
        option(cmd,"--canopy-height-type",canopyHeightType);option(cmd,"--canopy-height",canopyHeight);
        option(cmd,"--use-radiation-stress",useRadiationStress);option(cmd,"--use-water-stress",useWaterStress);
        option(cmd,"--use-per-cell-soil-water-limits",usePerCellSoilWaterLimits);
        option(cmd,"--use-temperature-stress",useTemperatureStress);option(cmd,"--use-vpd-stress",useVpdStress);
		option(cmd,"--alpha",radiationAlpha);option(cmd,"--theta",radiationTheta);option(cmd,"--vpd0",vpd0);
		option(cmd,"--low-sun-sine-threshold",lowSunSineThreshold);
        option(cmd,"--tl",temperatureTl);option(cmd,"--t0",temperatureT0);option(cmd,"--th",temperatureTh);
        option(cmd,"--suppress-night-transpiration",suppressNightTranspiration);
        option(cmd,"--night-transpiration-stress",nightTranspirationStress);
		option(cmd,"--neutralize-radiation-stress-at-night",neutralizeRadiationStressAtNight);
        option(cmd,"--leaf-resistance-multiplier",leafResistanceMultiplier);
        option(cmd,"--use-per-cell-leaf-resistance",usePerCellLeafResistance);
        option(cmd,"--soil-evaporation-resistance-multiplier",soilEvaporationResistanceMultiplier);
        option(cmd,"--night-stomatal-factor",nightStomatalFactor);option(cmd,"--night-shortwave-threshold",nightShortwaveThreshold);
        option(cmd,"--lai-multiplier",laiMultiplier);option(cmd,"--diffuse-extinction-coefficient",diffuseExtinctionCoefficient);
        option(cmd,"--under-canopy-soil-wind-factor",underCanopySoilWindFactor);
        option(cmd,"--use-sellers-soil-resistance",useSellersSoilResistance);
        option(cmd,"--sellers-resistance-coupling",sellersResistanceCoupling);
        option(cmd,"--frost-gate-soil-evaporation",frostGateSoilEvaporation);
        option(cmd,"--use-snow-gate",useSnowGate);option(cmd,"--snow-gate-threshold-mm",snowGateThresholdMm);
        option(cmd,"--snow-gate-max-air-temperature-c",snowGateMaxAirTemperatureC);
        option(cmd,"--snow-gate-pre-solve",snowGatePreSolve);
        option(cmd,"--snow-surface-energy-diagnostic",snowSurfaceEnergyDiagnostic);
        option(cmd,"--snow-surface-threshold-mm",snowSurfaceThresholdMm);
        option(cmd,"--soil-resistance-at-reference-wind",soilResistanceAtReferenceWind);
        if (Double.isFinite(windReferenceHeightM)) option(cmd,"--wind-reference-height-m",windReferenceHeightM);
        option(cmd,"--consistent-canopy-soil-longwave",consistentCanopySoilLongwave);
        option(cmd,"--allow-soil-condensation",allowSoilCondensation);
        option(cmd,"--use-observed-albedo",useObservedAlbedo);
        option(cmd,"--use-soil-energy-balance",useSoilEnergyBalance);
        if (urbanHoldoutAlphaFile != null && !urbanHoldoutAlphaFile.trim().isEmpty())
            option(cmd,"--urban-holdout-alpha-file",urbanHoldoutAlphaFile);
        option(cmd,"--urban-zero-tile-fallback",urbanZeroTileFallback);
        option(cmd,"--quiet-model-output",quietModelOutput);
        // Since 2026-09-22 the runner reads these three as command-line options and no
        // longer consults the environment; forwarding them here keeps existing .sim files
        // producing the same model they did.
        option(cmd,"--use-nonlinear-leaf-energy-balance",useNonlinearLeafEnergyBalance);
        option(cmd,"--use-canopy-longwave-attenuation",useCanopyLongwaveAttenuation);
        option(cmd,"--longwave-extinction-coefficient",longwaveExtinctionCoefficient);
        cmd.addAll(splitOptions(extraOptions));
        launch(cmd, task, log, partial, output, validateOnly);
    }

    private boolean configMode() { return modelConfigFile != null && !modelConfigFile.trim().isEmpty(); }

    private void launch(List<String> cmd, Task task, Path log, Path partial, Path output, boolean validateOnly) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.redirectErrorStream(true);
        Process process = pb.start();
        List<String> tail = new ArrayList<String>();
        BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8));
        try(BufferedWriter logWriter=Files.newBufferedWriter(log,StandardCharsets.UTF_8,
                StandardOpenOption.CREATE,StandardOpenOption.TRUNCATE_EXISTING)){
            String line;
            while ((line = reader.readLine()) != null) {
                System.out.println(task.label() + " | " + line);logWriter.write(line);logWriter.newLine();
                tail.add(line); if (tail.size() > 30) tail.remove(0);
            }
        }
        int exit = process.waitFor();
        if (exit != 0) throw new RuntimeException("Java month runner exited " + exit + "; log " + log + "\n" + join(tail, "\n"));
        if(validateOnly)return;
        if (!Files.isRegularFile(partial) || Files.size(partial) == 0L) {
            throw new RuntimeException("Java runner exited 0 but partial output is absent/empty: " + partial);
        }
        if("combined".equals(outputFileMode)){
            Files.move(partial,output,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
        }else{
            List<NetcdfOutputSplitter.Product> products=NetcdfOutputSplitter.split(partial);
            List<String> manifest=new ArrayList<String>();
            String marker=output.getFileName().toString();
            String base=marker.endsWith(".complete")?marker.substring(0,marker.length()-9):marker;
            for(NetcdfOutputSplitter.Product product:products){
                Path destination=output.resolveSibling(base+"_"+product.variable+".nc");
                Files.move(product.path,destination,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
                manifest.add(destination.toString());
            }
            Files.deleteIfExists(partial);
            Files.write(partial,manifest,StandardCharsets.UTF_8,StandardOpenOption.CREATE_NEW);
            Files.move(partial,output,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
        }
    }

    private Path logPath(Task t) {
        Path base = logDirectory == null || logDirectory.trim().isEmpty()
                ? Paths.get(t.output).getParent().resolve("logs") : Paths.get(logDirectory);
        return base.resolve(String.format(Locale.ROOT, "prospero_pft_%04d_%02d.log", t.year, t.month));
    }
    private static void option(List<String> command,String key,Object value){command.add(key);command.add(String.valueOf(value));}
    private static void requireNonBlank(String v, String n) { if (v == null || v.trim().isEmpty()) throw new IllegalArgumentException(n + " is required"); }
    private static void requireReadable(String v, String n) { requireNonBlank(v,n); if (!Files.isReadable(Paths.get(v))) throw new IllegalArgumentException(n + " is not readable: " + v); }
    private static void requireTemplate(String v, String n) { requireNonBlank(v,n); if (!v.contains("{year}") || !v.contains("{month}")) throw new IllegalArgumentException(n + " requires {year} and {month}"); }
    private static String resolve(String t, int y, int m) { return t.replace("{year}", String.format(Locale.ROOT,"%04d",y)).replace("{month}",String.format(Locale.ROOT,"%02d",m)); }
    private static String resolveMappingTemplates(String mappings,int y,int m){
        if(mappings==null||mappings.trim().isEmpty())return "";
        StringBuilder out=new StringBuilder();
        for(String token:mappings.split(";")){
            String item=token.trim();if(item.isEmpty())continue;
            String[] p=item.split("=",2);if(p.length!=2)throw new IllegalArgumentException("inputFileTemplates item must be logical=path: "+item);
            if(out.length()>0)out.append(';');out.append(p[0].trim()).append('=').append(resolve(p[1].trim(),y,m));
        }
        return out.toString();
    }

    private String primaryInputTemplate() {
        return blank(airTemperatureFile) ? inputTemplate : airTemperatureFile;
    }

    /** Builds the runner transport maps inside Java, away from the user-facing SIM. */
    private void prepareInputCatalog() {
        if (blank(airTemperatureFile)) {
            // No new catalog was supplied: preserve the legacy aggregate contract.
            return;
        }
        Map<String,String> files = new LinkedHashMap<String,String>();
        Map<String,String> variables = new LinkedHashMap<String,String>();
        Map<String,String> coordinates = new LinkedHashMap<String,String>();
        Map<String,String> starts = new LinkedHashMap<String,String>();

        files.put("time", coordinateTemplate(timeFile,"timeFile")); variables.put("time", requiredText(timeVariable,"timeVariable"));
        files.put("latitude", coordinateTemplate(latitudeFile,"latitudeFile")); variables.put("latitude", requiredText(latitudeVariable,"latitudeVariable"));
        files.put("longitude", coordinateTemplate(longitudeFile,"longitudeFile")); variables.put("longitude", requiredText(longitudeVariable,"longitudeVariable"));
        files.put("elevation", coordinateTemplate(elevationFile,"elevationFile")); variables.put("elevation", requiredText(elevationVariable,"elevationVariable"));

        addInput(files,variables,coordinates,starts,"air_temperature",airTemperatureFile,airTemperatureVariable,airTemperatureStartTime);
        addInput(files,variables,coordinates,starts,"wind_velocity",windVelocityFile,windVelocityVariable,windVelocityStartTime);
        addInput(files,variables,coordinates,starts,"relative_humidity",relativeHumidityFile,relativeHumidityVariable,relativeHumidityStartTime);
        addInput(files,variables,coordinates,starts,"shortwave_direct_radiation",shortwaveDirectFile,shortwaveDirectVariable,shortwaveDirectStartTime);
        addInput(files,variables,coordinates,starts,"shortwave_diffuse_radiation",shortwaveDiffuseFile,shortwaveDiffuseVariable,shortwaveDiffuseStartTime);
        addInput(files,variables,coordinates,starts,"longwave_radiation",longwaveRadiationFile,longwaveRadiationVariable,longwaveRadiationStartTime);
        addInput(files,variables,coordinates,starts,"net_radiation",netRadiationFile,netRadiationVariable,netRadiationStartTime);
        addInput(files,variables,coordinates,starts,"leaf_area_index",leafAreaIndexFile,leafAreaIndexVariable,leafAreaIndexStartTime);
        addInput(files,variables,coordinates,starts,"atmospheric_pressure",atmosphericPressureFile,atmosphericPressureVariable,atmosphericPressureStartTime);
        addInput(files,variables,coordinates,starts,"soil_moisture",soilMoistureFile,soilMoistureVariable,soilMoistureStartTime);
        addInput(files,variables,coordinates,starts,"soil_heat_flux",soilHeatFluxFile,soilHeatFluxVariable,soilHeatFluxStartTime);
        addInput(files,variables,coordinates,starts,"root_depth",rootDepthFile,rootDepthVariable,rootDepthStartTime);
        addInput(files,variables,coordinates,starts,"canopy_height",canopyHeightFile,canopyHeightVariable,canopyHeightStartTime);
        if (useSnowGate) addInput(files,variables,coordinates,starts,"snow_water_equivalent",snowWaterEquivalentFile,snowWaterEquivalentVariable,snowWaterEquivalentStartTime);
        if (useObservedAlbedo) addInput(files,variables,coordinates,starts,"surface_albedo",surfaceAlbedoFile,surfaceAlbedoVariable,surfaceAlbedoStartTime);
        addInput(files,variables,coordinates,starts,"leaf_resistance_multiplier",leafResistanceFile,leafResistanceVariable,leafResistanceStartTime);
        addInput(files,variables,coordinates,starts,"minimum_stomatal_resistance",minimumStomatalResistanceFile,minimumStomatalResistanceVariable,minimumStomatalResistanceStartTime);

        inputFileTemplates = mapping(files);
        inputVariableNames = mapping(variables);
        inputCoordinateVariables = mapping(coordinates);
        inputStartTimes = mapping(starts);
    }

    private static void addInput(Map<String,String> files, Map<String,String> variables,
            Map<String,String> coordinates, Map<String,String> starts, String logical,
            String file, String specification, String start) {
        requireTemplate(file, logical + "File");
        String[] parts = requiredText(specification, logical + "Variable").split(",", -1);
        if (parts.length != 4) {
            throw new IllegalArgumentException(logical + "Variable must be data,x,y,time: " + specification);
        }
        for (int i=0;i<parts.length;i++) {
            parts[i]=parts[i].trim();
            if(parts[i].isEmpty())throw new IllegalArgumentException(logical+"Variable contains an empty name: "+specification);
        }
        files.put(logical,file);
        variables.put(logical,parts[0]);
        coordinates.put(logical,parts[1]+","+parts[2]+","+parts[3]);
        if(!blank(start))starts.put(logical,start.trim());
    }

    private static String mapping(Map<String,String> values) {
        StringBuilder out=new StringBuilder();
        for(Map.Entry<String,String> entry:values.entrySet()){
            if(out.length()>0)out.append(';');
            out.append(entry.getKey()).append('=').append(entry.getValue());
        }
        return out.toString();
    }

    private String coordinateTemplate(String specific,String name){
        String value=blank(specific)?coordinateFile:specific;
        requireTemplate(value,name);return value;
    }

    private static String requiredText(String value,String name){
        requireNonBlank(value,name);return value.trim();
    }
    private static boolean blank(String value){return value==null||value.trim().isEmpty();}
    private void validateMappedInputs(Task task){
        String mappings=resolveMappingTemplates(inputFileTemplates,task.year,task.month);
        if(mappings.isEmpty())return;
        for(String token:mappings.split(";")){
            String[] p=token.split("=",2);Path path=Paths.get(p[1]);
            if(!Files.isReadable(path))throw new IllegalArgumentException("Missing input for "+p[0]+": "+path);
        }
    }
    private static String join(List<String> xs, String sep) { StringBuilder b=new StringBuilder(); for(String x:xs){if(b.length()>0)b.append(sep);b.append(x);} return b.toString(); }
    /** Split extraOptions without invoking a shell; preserves quoted paths. */
    private static List<String> splitOptions(String spec) {
        List<String> out = new ArrayList<String>();
        if (spec == null || spec.trim().isEmpty()) return out;
        StringBuilder token = new StringBuilder();
        char quote = 0;
        for (int i = 0; i < spec.length(); i++) {
            char c = spec.charAt(i);
            if (quote != 0) {
                if (c == quote) quote = 0;
                else token.append(c);
            } else if (c == '\'' || c == '"') {
                quote = c;
            } else if (Character.isWhitespace(c)) {
                if (token.length() > 0) { out.add(token.toString()); token.setLength(0); }
            } else token.append(c);
        }
        if (quote != 0) throw new IllegalArgumentException("Unbalanced quote in extraOptions: " + spec);
        if (token.length() > 0) out.add(token.toString());
        return out;
    }
    static List<Integer> parseMonths(String spec) {
        Set<Integer> out=new LinkedHashSet<Integer>();
        String s=(spec==null||spec.trim().isEmpty())?"1-12":spec;
        for(String token:s.trim().split("[\\s,]+")){String q=token.trim(); if(q.contains("-")){String[] p=q.split("-",-1); int a=Integer.parseInt(p[0]),b=Integer.parseInt(p[1]); for(int m=a;m<=b;m++)out.add(m);}else out.add(Integer.parseInt(q));}
        for(Integer m:out) if(m<1||m>12) throw new IllegalArgumentException("month outside 1..12: "+m);
        return new ArrayList<Integer>(out);
    }
    private static final class Task {
        final int year,month; final String input,output;
        Task(int y,int m,String i,String o){year=y;month=m;input=i;output=o;}
        String label(){return String.format(Locale.ROOT,"%04d-%02d",year,month);}
    }
}
