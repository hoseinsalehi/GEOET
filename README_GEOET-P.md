# GEOET-Prospero (GEOET-P)

This branch contains GEOET-Prospero (GEOET-P), an hourly surface energy-balance evapotranspiration model built on GEOET v1.5.9 (tag `v1.5.9` of this repository). The commit on top of `v1.5.9` shows every change made to the original code. The package names (`it.geoframe.blogspot.geoet`) are those of v1.5.9; this branch is not based on the refactored `org.geoframe.geoet` code of `main`.

GEOET-P runs stand-alone on gridded NetCDF forcing, or coupled hour by hour with WHETGEO-1D and BrokerGEO in the GEOSPACE-1D structure.

## What GEOET-P adds to v1.5.9

**Surface model**
- Fractional plant-functional-type (PFT) tiles in each grid cell. The tiles come from a land-cover raster through a tile library (`data/pft/*.json`), with parameters from a PFT parameter library (`data/pft/*.csv`) and optional per-cell overrides. Non-vegetated tiles: bare soil, open water, and a sealed urban tile that evaporates only from a surface-water store.
- Non-linear leaf energy balance, with the aerodynamic resistance from the canopy to the reference height.
- Soil evaporation from a soil-surface energy balance with a Sellers (1992) soil resistance. Evaporation is limited by the water available in the topsoil, and a frost gate applies.
- Canopy and soil longwave solved in the leaf and soil energy balances, with a consistent canopy-soil longwave exchange. Shortwave at the soil includes the soil albedo.
- Soil heat flux by conduction to a reference depth with a prescribed reference temperature and dynamic thermal conductivity.
- Snow branch: an energy balance of the snow surface with a snowpack thermal resistance.
- Jarvis stresses act on stomatal conductance. VPD is in kPa and is max(0, e_s - e_a).
- Stability correction of the aerodynamic resistance and free-convection sensible heat.
- Solar geometry on a configurable clock (`solar-clock-utc-offset-hours`, default 0 = UTC).

**Input, output and configuration**
- `runner/ProsperoModelReadyNetcdfRunner`: monthly NetCDF input and output for many cells. The surface, snow and soil states are carried from month to month.
- `runner/CsvStationInput`: a GEOSPACE-1D-style csv station folder can be given instead of the NetCDF file. It gives the same results.
- One configuration file (`--config`). Command-line options override it. Every output file records the full text and SHA-256 of the configuration.
- `SubsurfaceCoupler` hook: an external soil model (WHETGEO-1D) supplies the soil moisture each hour and receives E and T.
- Unit tests in `src/test/java`, covering stability correction, solar clock, stress placement, configuration round trip and others.

## Contents of this branch besides `src/`

| Path | Content |
|---|---|
| `build.gradle` | Gradle build (Java 11). Adds netCDF-Java 5.5.3 (`cdm-core`, `netcdf4`) to the v1.5.9 dependencies. |
| `config/paper_v3_towers.cfg`, `config/paper_v3_insitu5.cfg` | Configurations of the paper runs at the flux towers and at the farm sites. |
| `config/geoetp_coupled_template.cfg` | Configuration of the coupled runs (GEOSPACE-1D csv example). |
| `data/pft/` | PFT tile libraries (with and without the urban tile), the PFT parameter library (literature values), and the per-cell tile fractions of the tower footprints. |
| `coupling/run_coupled_hourly_sg.groovy` | Hour-by-hour coupling GEOET-P + WHETGEO-1D + BrokerGEO on monthly NetCDF forcing (grid cells or stations). |
| `coupling/run_geoetp_coupled.groovy` | The same coupling for a csv station folder (see the GEOSPACE-1D example). |

## Build

```
gradle build          # or compile src/main/java with javac --release 11 against the dependency jars
```

## Run (stand-alone)

```
java -cp "<build classes or jar>:<dependency jars>/*" it.geoframe.blogspot.geoet.runner.ProsperoModelReadyNetcdfRunner \
     --config config/paper_v3_towers.cfg --input <forcing>.nc --output <output>.nc \
     [--surface-state-in <state of previous month>.csv] --surface-state-out <state>.csv
```

`--dump-config <file>` writes the configuration in effect (file + command line) without running. Paths in the configuration files are relative to the working directory. Set `land-cover-raster` to your 1 km land-cover raster (CORINE Land Cover 2012 in the paper runs).

## Run (coupled with WHETGEO-1D and BrokerGEO)

The coupling scripts run with the HortonMachine 0.11.5 libraries, which provide WHETGEO-1D, BrokerGEO and Groovy:

```
java -cp "<GEOET-P classes or jar>:<hortonmachine>/libs/*" groovy.ui.GroovyMain coupling/run_coupled_hourly_sg.groovy \
     <station> COUPLED <forcingDir> <config> none <outDir> <topbc.csv> <pftCache> <firstYear> <lastYear>
```

`PASSTHROUGH` instead of `COUPLED` installs the coupler but returns no soil moisture, which reproduces the stand-alone run. A complete, runnable example from csv files (station IT-Tor, 2019-2020), with the same inputs also run by the original GEOSPACE-1D, is in the GEOSPACE-1D repository, branch `geoetp-coupled-csv`, folder `examples/geoetp-coupled-csv`.

## Simplifications that remain

- Air density is constant (1.269 kg m-3).
- Soil moisture is prescribed from the forcing in stand-alone runs; the prognostic soil water comes from WHETGEO-1D in coupled runs.
- SWE is prescribed, not simulated.

Contact: Hossein Salehi, University of Trento.
