package it.geoframe.blogspot.geoet.runner;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

/**
 * --config / --dump-config: a command line dumped to a file and loaded back must give the
 * SAME Args, field by field; per-run keys are refused inside a file; unknown keys in a file
 * are refused like unknown options; command-line options override the file.
 */
public final class ConfigFileRoundTripTest {

    private static final String[] BASE = {"--input", "in.nc", "--output", "out.nc", "--year", "2013",
            "--start-date", "2013-01-01T00:00"};

    private static String[] concat(String[] a, String... b) {
        List<String> l = new ArrayList<>(java.util.Arrays.asList(a)); l.addAll(java.util.Arrays.asList(b));
        return l.toArray(new String[0]);
    }

    private static void assertSameArgs(ProsperoModelReadyNetcdfRunner.Args x, ProsperoModelReadyNetcdfRunner.Args y) throws Exception {
        int compared = 0;
        for (Field f : ProsperoModelReadyNetcdfRunner.Args.class.getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers())) continue;
            if (f.getName().startsWith("config")) continue;   // provenance of the load itself
            f.setAccessible(true);
            Object a = f.get(x), b = f.get(y);
            if (a instanceof Double && b instanceof Double) {
                assertEquals(f.getName(), ((Double) a).doubleValue(), ((Double) b).doubleValue(), 0.0);
            } else {
                assertEquals(f.getName(), deep(a), deep(b));
            }
            compared++;
        }
        assertTrue("fields compared: " + compared, compared > 50);
    }

    /** String form that expands arrays inside maps and collections (String.valueOf gives identities). */
    private static String deep(Object o) {
        if (o == null) return "null";
        if (o instanceof Object[]) return java.util.Arrays.deepToString((Object[]) o);
        if (o instanceof java.util.Map) {
            StringBuilder sb = new StringBuilder("{");
            for (Object e : ((java.util.Map<?, ?>) o).entrySet()) {
                java.util.Map.Entry<?, ?> en = (java.util.Map.Entry<?, ?>) e;
                sb.append(deep(en.getKey())).append('=').append(deep(en.getValue())).append(',');
            }
            return sb.append('}').toString();
        }
        if (o instanceof java.util.Collection) {
            StringBuilder sb = new StringBuilder("[");
            for (Object e : (java.util.Collection<?>) o) sb.append(deep(e)).append(',');
            return sb.append(']').toString();
        }
        return String.valueOf(o);
    }

    @Test
    public void dumpThenLoadReproducesTheArguments() throws Exception {
        Path dir = Files.createTempDirectory("cfg");
        Path dump = dir.resolve("dumped.cfg");
        String[] cli = concat(BASE, "--snow-surface-branch", "true", "--snow-heat-storage", "true", "--surface-state-out", dir.resolve("s.csv").toString(),
                "--conductive-ground-heat-flux", "true", "--roughness-aerodynamic-resistance", "true", "--wind-reference-height-m", "10.0",
                "--stability-correction", "true", "--stability-stable-side-only", "true", "--stability-richardson-cap", "0.15",
                "--use-nonlinear-leaf-energy-balance", "true", "--stress-on-stomatal-conductance", "true",
                "--vpd0", "3.5", "--input-coordinate-variables", "air_temperature=x,y,time;",
                "--dump-config", dump.toString());
        ProsperoModelReadyNetcdfRunner.Args fromCli = ProsperoModelReadyNetcdfRunner.Args.parse(cli);
        String text = new String(Files.readAllBytes(dump), StandardCharsets.UTF_8);
        assertTrue(text.contains("stability-richardson-cap = 0.15"));
        for (String line : text.split("\n")) {
            if (line.startsWith("#") || line.trim().isEmpty()) continue;
            String key = "--" + line.substring(0, line.indexOf('=')).trim();
            assertTrue("per-run key dumped: " + key, !ProsperoModelReadyNetcdfRunner.Args.PER_RUN_KEYS.contains(key));
        }
        ProsperoModelReadyNetcdfRunner.Args fromFile = ProsperoModelReadyNetcdfRunner.Args.parse(
                concat(BASE, "--surface-state-out", dir.resolve("s.csv").toString(), "--config", dump.toString()));
        assertSameArgs(fromCli, fromFile);
        assertEquals(dump.toString(), fromFile.configFile);
        assertEquals(64, fromFile.configSha256.length());
    }

    @Test
    public void commandLineOverridesTheFile() throws Exception {
        Path f = Files.createTempFile("cfg", ".cfg");
        Files.write(f, "vpd0 = 3.5\nuse-nonlinear-leaf-energy-balance = true\n".getBytes(StandardCharsets.UTF_8));
        ProsperoModelReadyNetcdfRunner.Args a = ProsperoModelReadyNetcdfRunner.Args.parse(concat(BASE, "--config", f.toString(), "--vpd0", "2.0"));
        assertEquals(2.0, a.vpd0, 0.0);
        assertTrue(a.useNonlinearLeafEnergyBalance);
    }

    @Test
    public void perRunAndUnknownKeysInAFileAreRefused() throws Exception {
        Path f = Files.createTempFile("cfg", ".cfg");
        Files.write(f, "output = somewhere.nc\n".getBytes(StandardCharsets.UTF_8));
        try { ProsperoModelReadyNetcdfRunner.Args.parse(concat(BASE, "--config", f.toString())); fail("per-run key accepted"); }
        catch (IllegalArgumentException expected) { assertTrue(expected.getMessage().contains("--output")); }
        Files.write(f, "suply-limited-soil-evaporation = true\n".getBytes(StandardCharsets.UTF_8));
        try { ProsperoModelReadyNetcdfRunner.Args.parse(concat(BASE, "--config", f.toString())); fail("unknown key accepted"); }
        catch (IllegalArgumentException expected) { assertTrue(expected.getMessage().contains("did you mean --supply-limited-soil-evaporation")); }
    }
}
