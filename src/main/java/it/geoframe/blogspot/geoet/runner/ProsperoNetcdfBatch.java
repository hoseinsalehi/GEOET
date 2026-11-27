/*
 * GNU GPL v3 -- part of GEOframe / GEOET.
 *
 * ProsperoNetcdfBatch -- an OMS component that drives the validated NetCDF
 * runner over a whole model-ready domain (every cell, full time series),
 * discovering one input file per month from a declared year/month range.
 *
 * WHY THIS FORKS A JVM PER MONTH INSTEAD OF USING THREADS
 * ------------------------------------------------------
 * The physics chain reaches four mutable static singletons:
 *
 *     it.geoframe.blogspot.geoet.data.Parameters
 *     it.geoframe.blogspot.geoet.data.ProblemQuantities
 *     it.geoframe.blogspot.geoet.inout.InputTimeSeries
 *     it.geoframe.blogspot.geoet.transpiration.data.Leaf
 *
 * None of them is synchronised or ThreadLocal, and all four are written
 * inside ProsperoModelReadyNetcdfRunner.runOne(). Running two months in two
 * THREADS of one JVM would interleave those writes and silently corrupt the
 * numbers with no exception raised. Separate processes give each month its
 * own copy of every static field, so a parallel run is arithmetically
 * identical to running the months one at a time.
 *
 * The consequence worth stating plainly: this component contains no physics.
 * It resolves filenames, validates the file layout, forks the validated
 * entry point, and reports. The numbers come from exactly the same code path
 * the terminal runs use, which is why the class-level equivalence evidence in
 * AUDIT/03_bytecode_equivalence.csv still stands after adding this file.
 */
package it.geoframe.blogspot.geoet.runner;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import oms3.annotations.Author;
import oms3.annotations.Description;
import oms3.annotations.Execute;
import oms3.annotations.In;
import oms3.annotations.Keywords;
import oms3.annotations.Label;
import oms3.annotations.License;
import oms3.annotations.Out;
import oms3.annotations.Status;

import ucar.nc2.Dimension;
import ucar.nc2.NetcdfFile;
import ucar.nc2.NetcdfFiles;
import ucar.nc2.Variable;

@Description("Runs the validated Prospero NetCDF model over a whole model-ready domain, "
        + "one monthly input file per forked JVM, with a declarable number of workers.")
@Author(name = "GEOframe / GEOET")
@Keywords("Evapotranspiration, NetCDF, batch")
@Label("GEOET")
@Status(Status.EXPERIMENTAL)
@License("GPL v3")
public class ProsperoNetcdfBatch {

    // ---------------------------------------------------------------- inputs

    @Description("Input path template. Placeholders {year} -> 4 digits, {month} -> 2 digits. "
            + "Example: /data/hourly_nc/prospero_hourly_{year}_{month}.nc")
    @In
    public String inputTemplate;

    @Description("Output path template, same placeholders as inputTemplate. "
            + "Parent directories are created if absent.")
    @In
    public String outputTemplate;

    @Description("First calendar year to run (inclusive).")
    @In
    public int startYear;

    @Description("Last calendar year to run (inclusive). Left unset means startYear.")
    @In
    public Integer endYear;

    @Description("Months to run: \"7\", \"1,2,3\", \"1-12\", \"3-5,9\". "
            + "Left unset or empty means all twelve months.")
    @In
    public String months;

    @Description("Number of months run concurrently, each in its own JVM process. "
            + "1 means strictly sequential.")
    @In
    public int workers = 1;

    @Description("Name of the cell dimension in the input files. The model-ready inputs are a flat "
            + "cell list crossed with time, NOT a lon/lat grid: latitude and longitude are 1-D "
            + "variables along this dimension. Declared here so a layout mismatch fails loudly "
            + "before any JVM is forked.")
    @In
    public String cellDimension = "cell";

    @Description("Name of the time dimension in the input files.")
    @In
    public String timeDimension = "time";

    @Description("Name of the 1-D latitude variable along the cell dimension.")
    @In
    public String latitudeVariable = "latitude";

    @Description("Name of the 1-D longitude variable along the cell dimension.")
    @In
    public String longitudeVariable = "longitude";

    @Description("Cells processed per I/O block inside each month. Memory and throughput knob only; "
            + "it does not change results.")
    @In
    public int cellBlock = 512;

    @Description("Model time step in minutes. The hourly model-ready inputs are 60.")
    @In
    public int timeStepMinutes = 60;

    @Description("Extra options passed verbatim to the runner, space-separated, exactly as they "
            + "would appear on the command line. This is where the physics switches go, e.g. "
            + "--use-water-stress true --leaf-resistance-multiplier 1.0")
    @In
    public String extraOptions = "";

    /**
     * Model configuration file (2026-09-23): forwarded to every month runner as
     * {@code --config <file>}, so the configuration lives in one file that the direct
     * runner, ProsperoPftTileBatch and this component all consume identically.  Command-line
     * options in extraOptions override the file, exactly as on the direct runner.
     */
    @In
    public String modelConfigFile = "";

    @Description("Absolute path of the java executable for the forked months. "
            + "Left unset means the JVM running this simulation.")
    @In
    public String javaExecutable;

    @Description("Classpath for the forked months. Left unset means the classpath of this JVM.")
    @In
    public String classpath;

    @Description("When true, a month whose input file is absent is skipped with a warning instead "
            + "of failing the run.")
    @In
    public boolean skipMissingInputs = true;

    @Description("When true, a month whose output file already exists is left alone, so an "
            + "interrupted multi-year run can be resumed.")
    @In
    public boolean skipExistingOutputs = false;

    @Description("Directory for the per-month log files. Left unset means a logs/ directory "
            + "beside each output file.")
    @In
    public String logDirectory;

    @Description("When true, validate the dimension and variable names against every resolved "
            + "input file before forking anything.")
    @In
    public boolean validateLayout = true;

    // --------------------------------------------------------------- outputs

    @Description("Number of months that completed successfully.")
    @Out
    public int monthsCompleted;

    @Description("Number of months skipped: absent input, or output already present.")
    @Out
    public int monthsSkipped;

    @Description("Output NetCDF files written, in chronological order.")
    @Out
    public List<String> outputFiles = new ArrayList<String>();

    @Description("Number of cells found in the first validated input file.")
    @Out
    public int cellCount;

    // ------------------------------------------------------------------ main

    private static final String RUNNER =
            "it.geoframe.blogspot.geoet.runner.ProsperoModelReadyNetcdfRunner";

    @Execute
    public void process() throws Exception {

        require(inputTemplate, "inputTemplate");
        require(outputTemplate, "outputTemplate");

        final int lastYear = (endYear == null) ? startYear : endYear;
        if (lastYear < startYear) {
            throw new IllegalArgumentException(
                    "endYear (" + lastYear + ") precedes startYear (" + startYear + ").");
        }
        if (workers < 1) {
            throw new IllegalArgumentException("workers must be at least 1, got " + workers + ".");
        }
        if (cellBlock < 1) {
            throw new IllegalArgumentException("cellBlock must be at least 1, got " + cellBlock + ".");
        }
        if (timeStepMinutes < 1) {
            throw new IllegalArgumentException(
                    "timeStepMinutes must be at least 1, got " + timeStepMinutes + ".");
        }
        for (int i = 0; i < 2; i++) {
            String placeholder = (i == 0) ? "{year}" : "{month}";
            if (!inputTemplate.contains(placeholder)) {
                throw new IllegalArgumentException(
                        "inputTemplate lacks the " + placeholder + " placeholder: " + inputTemplate);
            }
            if (!outputTemplate.contains(placeholder)) {
                throw new IllegalArgumentException(
                        "outputTemplate lacks the " + placeholder + " placeholder: " + outputTemplate);
            }
        }

        final List<Integer> monthList = parseMonths(months);
        final String java = (javaExecutable == null || javaExecutable.isEmpty())
                ? Paths.get(System.getProperty("java.home"), "bin", "java").toString()
                : javaExecutable;
        final String cp = (classpath == null || classpath.isEmpty())
                ? System.getProperty("java.class.path")
                : classpath;

        // Enumerate and validate everything first, so a bad path or an
        // unexpected file layout is reported before any JVM is forked.
        final List<Task> tasks = new ArrayList<Task>();
        for (int year = startYear; year <= lastYear; year++) {
            for (int m = 0; m < monthList.size(); m++) {
                int month = monthList.get(m).intValue();
                Task task = new Task(year, month,
                        resolve(inputTemplate, year, month),
                        resolve(outputTemplate, year, month));
                if (!Files.isReadable(Paths.get(task.input))) {
                    if (skipMissingInputs) {
                        System.out.println("SKIP  " + task.label() + "  input absent: " + task.input);
                        monthsSkipped++;
                        continue;
                    }
                    throw new IllegalArgumentException(
                            "Missing input for " + task.label() + ": " + task.input);
                }
                if (skipExistingOutputs && Files.exists(Paths.get(task.output))) {
                    System.out.println("SKIP  " + task.label() + "  output present: " + task.output);
                    monthsSkipped++;
                    continue;
                }
                if (validateLayout) {
                    validate(task);
                }
                tasks.add(task);
            }
        }

        if (tasks.isEmpty()) {
            System.out.println("Nothing to run: 0 months resolved, " + monthsSkipped + " skipped.");
            return;
        }

        final int concurrency = Math.min(workers, tasks.size());
        System.out.println("ProsperoNetcdfBatch: " + tasks.size() + " month(s), "
                + concurrency + " concurrent JVM(s), years " + startYear + "-" + lastYear
                + (cellCount > 0 ? ", " + cellCount + " cells" : "") + ".");

        final ExecutorService pool = Executors.newFixedThreadPool(concurrency);
        final List<Future<Void>> futures = new ArrayList<Future<Void>>();
        try {
            for (int i = 0; i < tasks.size(); i++) {
                final Task task = tasks.get(i);
                final String javaExe = java;
                final String cpath = cp;
                futures.add(pool.submit(new Callable<Void>() {
                    @Override
                    public Void call() throws Exception {
                        runMonth(task, javaExe, cpath);
                        return null;
                    }
                }));
            }
        } finally {
            pool.shutdown();
        }
        pool.awaitTermination(365L, TimeUnit.DAYS);

        // Walk in submission order, so outputFiles is chronological regardless
        // of the order the workers happened to finish in.
        final List<String> failures = new ArrayList<String>();
        for (int i = 0; i < futures.size(); i++) {
            Task task = tasks.get(i);
            try {
                futures.get(i).get();
                outputFiles.add(task.output);
                monthsCompleted++;
            } catch (Exception e) {
                Throwable cause = (e.getCause() == null) ? e : e.getCause();
                failures.add(task.label() + ": " + cause.getMessage());
            }
        }

        System.out.println("ProsperoNetcdfBatch: " + monthsCompleted + " completed, "
                + monthsSkipped + " skipped, " + failures.size() + " failed.");
        if (!failures.isEmpty()) {
            // A failed month must never be mistaken for a completed one, but every
            // other month still gets its chance: each is independently re-runnable.
            StringBuilder sb = new StringBuilder("Month(s) failed:");
            for (int i = 0; i < failures.size(); i++) {
                sb.append(System.lineSeparator()).append("  ").append(failures.get(i));
            }
            throw new RuntimeException(sb.toString());
        }
    }

    // ------------------------------------------------------------- validate

    /**
     * Confirms the declared dimension and variable names exist and are shaped
     * the way the runner assumes: time and cell dimensions present, latitude
     * and longitude 1-D along the cell dimension.
     */
    private void validate(Task task) throws Exception {
        NetcdfFile nc = null;
        try {
            nc = NetcdfFiles.open(task.input);
            Dimension cell = nc.findDimension(cellDimension);
            if (cell == null) {
                throw new IllegalArgumentException(task.label() + ": no dimension named '"
                        + cellDimension + "' in " + task.input + ". Set cellDimension to match.");
            }
            Dimension time = nc.findDimension(timeDimension);
            if (time == null) {
                throw new IllegalArgumentException(task.label() + ": no dimension named '"
                        + timeDimension + "' in " + task.input + ". Set timeDimension to match.");
            }
            checkCellVector(nc, task, latitudeVariable, "latitudeVariable");
            checkCellVector(nc, task, longitudeVariable, "longitudeVariable");
            if (cellCount == 0) {
                cellCount = cell.getLength();
            } else if (cellCount != cell.getLength()) {
                throw new IllegalArgumentException(task.label() + ": cell count "
                        + cell.getLength() + " disagrees with " + cellCount
                        + " seen in an earlier month. The domain must be identical across months.");
            }
        } finally {
            if (nc != null) {
                nc.close();
            }
        }
    }

    private void checkCellVector(NetcdfFile nc, Task task, String name, String knob) {
        Variable v = nc.findVariable(name);
        if (v == null) {
            throw new IllegalArgumentException(task.label() + ": no variable named '" + name
                    + "' in " + task.input + ". Set " + knob + " to match.");
        }
        if (v.getRank() != 1 || !cellDimension.equals(v.getDimension(0).getShortName())) {
            throw new IllegalArgumentException(task.label() + ": variable '" + name
                    + "' must be 1-D along '" + cellDimension + "', found rank " + v.getRank()
                    + " with dimensions " + v.getDimensionsString()
                    + ". These inputs are a flat cell list, not a lon/lat grid.");
        }
    }

    // ------------------------------------------------------------ one month

    private void runMonth(Task task, String java, String cp) throws Exception {

        Path outPath = Paths.get(task.output);
        if (outPath.getParent() != null) {
            Files.createDirectories(outPath.getParent());
        }

        List<String> cmd = new ArrayList<String>();
        cmd.add(java);
        cmd.add("-cp");
        cmd.add(cp);
        cmd.add(RUNNER);
        cmd.add("--input");
        cmd.add(task.input);
        cmd.add("--output");
        cmd.add(task.output);
        cmd.add("--year");
        cmd.add(Integer.toString(task.year));
        cmd.add("--start-date");
        cmd.add(String.format(Locale.ROOT, "%04d-%02d-01 00:00", task.year, task.month));
        cmd.add("--time-step-minutes");
        cmd.add(Integer.toString(timeStepMinutes));
        cmd.add("--cell-block");
        cmd.add(Integer.toString(cellBlock));
        if (modelConfigFile != null && !modelConfigFile.trim().isEmpty()) {
            cmd.add("--config");
            cmd.add(modelConfigFile.trim());
        }
        cmd.addAll(splitOptions(extraOptions));

        Path log = logPath(task);
        if (log.getParent() != null) {
            Files.createDirectories(log.getParent());
        }

        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.redirectErrorStream(true);
        long t0 = System.currentTimeMillis();
        Process proc = pb.start();

        List<String> tail = new ArrayList<String>();
        StringBuilder all = new StringBuilder();
        BufferedReader reader = new BufferedReader(
                new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8));
        try {
            String line;
            while ((line = reader.readLine()) != null) {
                all.append(line).append(System.lineSeparator());
                tail.add(line);
                if (tail.size() > 40) {
                    tail.remove(0);
                }
            }
        } finally {
            reader.close();
            Files.write(log, all.toString().getBytes(StandardCharsets.UTF_8));
        }
        int exit = proc.waitFor();
        long seconds = (System.currentTimeMillis() - t0) / 1000L;

        if (exit != 0) {
            StringBuilder sb = new StringBuilder("runner exited " + exit + "; log " + log);
            for (int i = 0; i < tail.size(); i++) {
                sb.append(System.lineSeparator()).append("    ").append(tail.get(i));
            }
            throw new RuntimeException(sb.toString());
        }
        if (!Files.isReadable(outPath) || Files.size(outPath) == 0L) {
            // Exit 0 with no output would otherwise be counted as a success.
            throw new RuntimeException("runner exited 0 but wrote no output: " + task.output
                    + "; log " + log);
        }
        System.out.println("OK    " + task.label() + "  " + seconds + " s  -> " + task.output);
    }

    // -------------------------------------------------------------- helpers

    private static void require(String value, String name) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException(name + " is required.");
        }
    }

    private Path logPath(Task task) {
        String name = String.format(Locale.ROOT, "prospero_%04d_%02d.log", task.year, task.month);
        if (logDirectory != null && !logDirectory.isEmpty()) {
            return Paths.get(logDirectory, name);
        }
        Path parent = Paths.get(task.output).getParent();
        return (parent == null ? Paths.get("logs") : parent.resolve("logs")).resolve(name);
    }

    static String resolve(String template, int year, int month) {
        return template
                .replace("{year}", String.format(Locale.ROOT, "%04d", year))
                .replace("{month}", String.format(Locale.ROOT, "%02d", month));
    }

    /** Accepts "7", "1,2,3", "1-12", "3-5,9" and any mix; empty means 1..12. */
    static List<Integer> parseMonths(String spec) {
        List<Integer> out = new ArrayList<Integer>();
        if (spec == null || spec.trim().isEmpty()) {
            for (int m = 1; m <= 12; m++) {
                out.add(Integer.valueOf(m));
            }
            return out;
        }
        Set<Integer> set = new LinkedHashSet<Integer>();
        String[] tokens = spec.split(",");
        for (int i = 0; i < tokens.length; i++) {
            String item = tokens[i].trim();
            if (item.isEmpty()) {
                continue;
            }
            int dash = item.indexOf('-');
            if (dash > 0) {
                int from = Integer.parseInt(item.substring(0, dash).trim());
                int to = Integer.parseInt(item.substring(dash + 1).trim());
                if (from > to) {
                    throw new IllegalArgumentException("Inverted month range: " + item);
                }
                for (int m = from; m <= to; m++) {
                    set.add(Integer.valueOf(checkMonth(m)));
                }
            } else {
                set.add(Integer.valueOf(checkMonth(Integer.parseInt(item))));
            }
        }
        if (set.isEmpty()) {
            throw new IllegalArgumentException("No months parsed from: " + spec);
        }
        out.addAll(set);
        Collections.sort(out);
        return out;
    }

    private static int checkMonth(int m) {
        if (m < 1 || m > 12) {
            throw new IllegalArgumentException("Month out of range: " + m);
        }
        return m;
    }

    /** Splits on whitespace, honouring "double quoted" values. */
    static List<String> splitOptions(String spec) {
        List<String> out = new ArrayList<String>();
        if (spec == null || spec.trim().isEmpty()) {
            return out;
        }
        StringBuilder current = new StringBuilder();
        boolean quoted = false;
        char[] chars = spec.toCharArray();
        for (int i = 0; i < chars.length; i++) {
            char c = chars[i];
            if (c == '"') {
                quoted = !quoted;
            } else if (Character.isWhitespace(c) && !quoted) {
                if (current.length() > 0) {
                    out.add(current.toString());
                    current.setLength(0);
                }
            } else {
                current.append(c);
            }
        }
        if (quoted) {
            throw new IllegalArgumentException("Unbalanced quote in extraOptions: " + spec);
        }
        if (current.length() > 0) {
            out.add(current.toString());
        }
        return out;
    }

    private static final class Task {
        final int year;
        final int month;
        final String input;
        final String output;

        Task(int year, int month, String input, String output) {
            this.year = year;
            this.month = month;
            this.input = input;
            this.output = output;
        }

        String label() {
            return String.format(Locale.ROOT, "%04d-%02d", year, month);
        }
    }
}
