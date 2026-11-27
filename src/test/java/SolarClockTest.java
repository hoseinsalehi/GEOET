import static org.junit.Assert.assertEquals;

import org.joda.time.DateTime;
import org.joda.time.DateTimeZone;
import org.junit.Test;

import it.geoframe.blogspot.geoet.transpiration.methods.SolarGeometry;

/**
 * The model sun must culminate at the UTC solar noon when the runner passes UTC dates
 * with clockUtcOffsetHours = 0.  Reference: NOAA solar calculator equation of time
 * (Spencer 1971 series, as in the NOAA General Solar Position spreadsheet), independent of the
 * Iqbal series used in SolarGeometry.  Defect fixed 2026-10-05: the historical code placed
 * solar noon on a UTC+1 clock, one hour late with respect to the UTC forcing.
 */
public class SolarClockTest {

	/** NOAA / Spencer equation of time, minutes. */
	private static double noaaEquationOfTimeMinutes(int dayOfYear) {
		double g = 2 * Math.PI / 365.0 * (dayOfYear - 1);
		return 229.18 * (0.000075 + 0.001868 * Math.cos(g) - 0.032077 * Math.sin(g)
				- 0.014615 * Math.cos(2 * g) - 0.040849 * Math.sin(2 * g));
	}

	/** Hour (UTC) of maximum model elevation, scanned at 1-minute resolution. */
	private static double modelNoonUtc(DateTime day, double latRad, double lonDeg, double offset) {
		SolarGeometry sg = new SolarGeometry();
		double best = -2, bestH = Double.NaN;
		for (int m = 0; m < 24 * 60; m++) {
			DateTime t = day.plusMinutes(m);
			double e = sg.getSolarElevationAngle(t, latRad, lonDeg, 3600.0, offset);
			if (e > best) { best = e; bestH = m / 60.0; }
		}
		return bestH;
	}

	@Test
	public void solarNoonOnUtcClockMatchesNoaa() {
		double[][] sites = { {45.2009, 9.0610}, {45.8444, 7.5781}, {45.1978, 10.7420} };
		int[][] days = { {2013, 1, 15}, {2013, 4, 15}, {2013, 7, 15}, {2013, 11, 3} };
		for (double[] s : sites) {
			for (int[] d : days) {
				DateTime day = new DateTime(d[0], d[1], d[2], 0, 0, DateTimeZone.UTC);
				double noaa = 12.0 - (4 * s[1] + noaaEquationOfTimeMinutes(day.getDayOfYear())) / 60.0;
				double model = modelNoonUtc(day, Math.toRadians(s[0]), s[1], 0.0);
				// two minutes: 1-minute scan plus the Iqbal vs NOAA series difference
				assertEquals("UTC solar noon at lon " + s[1] + " on " + day.toLocalDate(), noaa, model, 2.0 / 60.0);
			}
		}
	}

	@Test
	public void historicalEntryPointIsTheCetClock() {
		SolarGeometry sg = new SolarGeometry();
		DateTime t = new DateTime(2013, 7, 15, 10, 0, DateTimeZone.UTC);
		double lat = Math.toRadians(45.2), lon = 9.061;
		assertEquals(sg.getSolarElevationAngle(t, lat, lon, 3600.0, 1.0),
				sg.getSolarElevationAngle(t, lat, lon, 3600.0), 0.0);
		// the CET clock places noon exactly one hour later on the UTC time line
		DateTime day = new DateTime(2013, 7, 15, 0, 0, DateTimeZone.UTC);
		assertEquals(1.0, modelNoonUtc(day, lat, lon, 1.0) - modelNoonUtc(day, lat, lon, 0.0), 1.0 / 60.0);
	}
}
