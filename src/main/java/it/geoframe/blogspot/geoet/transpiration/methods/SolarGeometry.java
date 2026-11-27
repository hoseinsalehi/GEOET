package it.geoframe.blogspot.geoet.transpiration.methods;
import static java.lang.Math.PI;
import static java.lang.Math.cos;
import static java.lang.Math.sin;
import org.joda.time.DateTime;
import oms3.annotations.Author;
import oms3.annotations.License;

@Author(name = "Concetta D'Amato, Michele Bottazzi and Riccardo Rigon", contact = "concetta.damato@unitn.it")
@License("General Public License Version 3 (GPLv3)")

public class SolarGeometry {
	
	private int dayOfTheYear;
	private double dayAngle;
	private double equationOfTime;
	private double solarNoon;
	private double hour;
	private double hourAngleOfSun;
	private double solarDeclinationAngle;
	private double solarElevationAngle;

	/**
	 * Historical entry point: solar noon on a UTC+1 (15 deg E standard meridian) clock.
	 * Kept for the OMS components that still call it; the netCDF runner passes the
	 * clock offset explicitly through the overload below.
	 */
	public double getSolarElevationAngle(DateTime date, double latitude, double longitude, double time) {
		return getSolarElevationAngle(date, latitude, longitude, time, 1.0);
	}

	/**
	 * Solar elevation (sine) for a date whose wall-clock hour is on a clock that is
	 * clockUtcOffsetHours ahead of UTC.  The standard meridian of that clock is
	 * 15 * clockUtcOffsetHours degrees east, so solar noon on it is
	 *   12 + (4 * (15 * clockUtcOffsetHours - longitude) - EoT) / 60   [hours].
	 * The netCDF runner builds every date in UTC, so it must pass 0.0; the historical
	 * value 1.0 (CET) placed the model sun one hour late with respect to UTC forcing
	 * (defect found 2026-10-01: the first daylight hour of every day was treated as night).
	 */
	public double getSolarElevationAngle(DateTime date, double latitude, double longitude, double time,
			double clockUtcOffsetHours) {
		// from Iqbal, M. (2012). An introduction to solar radiation.
		// Latitude is in radiant, Longitude is in degrees
		
		dayOfTheYear = date.getDayOfYear();
		dayAngle = 2*PI*(dayOfTheYear-1)/365;
		equationOfTime = 0.017 + 0.4281*cos(dayAngle) - 7.351*sin(dayAngle) - 3.349*cos(2*dayAngle) - 9.7331*sin(2*dayAngle);
		solarNoon = 12 + (4*(15*clockUtcOffsetHours-longitude)-equationOfTime)/60;
		
		hour = (time == 86400)? 12.5 : (double)date.getMillisOfDay() / (1000 * (3600));
		hourAngleOfSun = PI*(hour - solarNoon)/12;
		solarDeclinationAngle = -23.4*PI*cos(2*PI*(dayOfTheYear+10)/365)/180;
		solarElevationAngle = sin(latitude)*sin(solarDeclinationAngle)+cos(latitude)*cos(solarDeclinationAngle)*cos(hourAngleOfSun);
		
		return solarElevationAngle;

	}

}
