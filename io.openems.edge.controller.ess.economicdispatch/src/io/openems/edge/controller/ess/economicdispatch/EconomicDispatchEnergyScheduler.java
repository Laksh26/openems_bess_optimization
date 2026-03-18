package io.openems.edge.controller.ess.economicdispatch;

import static java.lang.Math.max;
import static java.lang.Math.min;
import static java.lang.Math.round;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.common.collect.ImmutableSortedMap;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import io.openems.edge.common.component.OpenemsComponent;
import io.openems.edge.energy.api.handler.EnergyScheduleHandler;
import io.openems.edge.energy.api.simulation.GlobalOptimizationContext;
import io.openems.edge.energy.api.simulation.GlobalOptimizationContext.Period;

public class EconomicDispatchEnergyScheduler {

	private static final Logger LOG = LoggerFactory.getLogger(EconomicDispatchEnergyScheduler.class);

	public static record OptimizationContext(//
			ImmutableSortedMap<ZonedDateTime, Integer> targetPowersByPeriodStart, //
			ImmutableSortedMap<ZonedDateTime, Integer> gridSalePowersByPeriodStart, //
			ImmutableSortedMap<ZonedDateTime, Integer> gridPurchasePowersByPeriodStart, //
			ImmutableSortedMap<ZonedDateTime, Integer> soePercentsByPeriodStart) {
	}

	private static record SolverResult(//
			int[] targetPowers, //
			int[] gridSalePowers, //
			int[] gridPurchasePowers, //
			int[] soePercents) {
	}

	/**
	 * Builds the {@link EnergyScheduleHandler}.
	 *
	 * @param parent         the parent {@link OpenemsComponent}
	 * @param configSupplier supplier for the controller {@link Config}
	 * @return a {@link EnergyScheduleHandler}
	 */
	public static EnergyScheduleHandler.WithOnlyOneMode buildEnergyScheduleHandler(OpenemsComponent parent,
			Supplier<Config> configSupplier) {
		return EnergyScheduleHandler.WithOnlyOneMode.<OptimizationContext, Void>create(parent) //
				.setOptimizationContext(goc -> {
					var config = configSupplier.get();
					if (config == null || !config.enabled()) {
						return null;
					}
					try {
						return buildOptimizationContext(goc, config);
					} catch (Exception e) {
						appendDiagnostic(config, "optimization failed: " + e.getClass().getSimpleName() + ": "
								+ e.getMessage());
						LOG.warn("Economic dispatch optimization failed: {}", e.getMessage());
						LOG.debug("Economic dispatch optimization stacktrace", e);
						return null;
					}
				})
				.setSimulator((id, period, gsc, coc, csc, ef, fitness) -> {
					if (coc == null) {
						return;
					}
					var targetPower = coc.targetPowersByPeriodStart().get(period.time());
					if (targetPower == null) {
						return;
					}
					ef.setEss(period.duration().convertPowerToEnergy(targetPower));
				}) //
				.build();
	}

	private static OptimizationContext buildOptimizationContext(GlobalOptimizationContext goc, Config config)
			throws IOException {
		var quarterPeriods = flattenToQuarterPeriods(goc);
		appendDiagnostic(config, "buildOptimizationContext periods=" + quarterPeriods.size());
		LOG.info("Economic dispatch building optimization context [periods={}]", quarterPeriods.size());
		if (quarterPeriods.isEmpty()) {
			return emptyOptimizationContext();
		}

		var ess = goc.ess();
		var totalEnergyWh = max(1, ess.totalEnergy());
		var currentEnergyWh = max(0, min(ess.currentEnergy(), totalEnergyWh));
		var nominalPowerW = max(1, min(max(ess.maxChargePower(), 0), max(ess.maxDischargePower(), 0)));
		var startSoc = max(0D, min(1D, currentEnergyWh / (double) totalEnergyWh));

		var loadForecastW = new ArrayList<Integer>(quarterPeriods.size());
		var productionForecastW = new ArrayList<Integer>(quarterPeriods.size());
		var pricesEurPerMwh = new ArrayList<Double>(quarterPeriods.size());

		double lastKnownPrice = 0D;
		for (var period : quarterPeriods) {
			int loadPower = 0;
			int productionPower = 0;
			if (period instanceof Period.WithPrediction p) {
				var prediction = p.prediction();
				loadPower = period.duration().convertEnergyToPower(prediction.consumptionPredicted());
				productionPower = period.duration().convertEnergyToPower(prediction.production());
			}
			if (period instanceof Period.WithPrice p) {
				lastKnownPrice = p.price().actual();
			}
			loadForecastW.add(loadPower);
			productionForecastW.add(productionPower);
			pricesEurPerMwh.add(lastKnownPrice);
		}

		Path tempConfigDir = null;
		try {
			tempConfigDir = Files.createTempDirectory("openems-economicdispatch-");
			writeConfigFiles(tempConfigDir, config, totalEnergyWh, nominalPowerW, startSoc, loadForecastW,
					productionForecastW, pricesEurPerMwh);
			var solverResult = runPythonAndReadResult(config, tempConfigDir, quarterPeriods.size());
			var targetPowersByPeriodStart = mapToOriginalPeriods(goc, solverResult.targetPowers());
			var gridSalePowersByPeriodStart = mapToOriginalPeriods(goc, solverResult.gridSalePowers());
			var gridPurchasePowersByPeriodStart = mapToOriginalPeriods(goc, solverResult.gridPurchasePowers());
			var soePercentsByPeriodStart = mapStateToOriginalPeriods(goc, solverResult.soePercents());
			return new OptimizationContext(ImmutableSortedMap.copyOfSorted(targetPowersByPeriodStart),
					ImmutableSortedMap.copyOfSorted(gridSalePowersByPeriodStart),
					ImmutableSortedMap.copyOfSorted(gridPurchasePowersByPeriodStart),
					ImmutableSortedMap.copyOfSorted(soePercentsByPeriodStart));
		} finally {
			deleteDirectoryQuietly(tempConfigDir);
		}
	}

	private static List<Period.Quarter> flattenToQuarterPeriods(GlobalOptimizationContext goc) {
		var result = new ArrayList<Period.Quarter>();
		goc.periods().stream().forEach(period -> {
			if (period instanceof Period.Quarter quarter) {
				result.add(quarter);
			} else if (period instanceof Period.Hour hour) {
				result.addAll(hour.quarterPeriods());
			}
		});
		return result;
	}

	private static void writeConfigFiles(Path configDir, Config config, int totalEnergyWh, int nominalPowerW,
			double startSoc, List<Integer> loadForecastW, List<Integer> productionForecastW, List<Double> pricesEurPerMwh)
			throws IOException {
		var essConfig = buildEssConfig(config, totalEnergyWh, nominalPowerW);
		Files.writeString(configDir.resolve("ESS_CONFIG.json"), essConfig.toString(), StandardCharsets.UTF_8);

		var runConfig = buildRunConfig(config, startSoc, loadForecastW, productionForecastW, pricesEurPerMwh);
		Files.writeString(configDir.resolve("RUN_CONFIG.json"), runConfig.toString(), StandardCharsets.UTF_8);
	}

	private static JsonObject buildEssConfig(Config config, int totalEnergyWh, int nominalPowerW) {
		var essData = new JsonObject();
		essData.addProperty("bess_nominal_energy_capacity_Wh", totalEnergyWh);
		essData.addProperty("round_trip_eff_at_half_nom_power", clampEfficiency(config.roundTripEfficiency()));
		essData.addProperty("inv_nominal_power_W", nominalPowerW);
		essData.addProperty("inv_charging_eff", clampEfficiency(config.inverterChargingEfficiency()));
		essData.addProperty("inv_discharging_eff", clampEfficiency(config.inverterDischargingEfficiency()));
		essData.addProperty("minimum_operation_power_W", max(0, config.minimumOperationPowerW()));

		var essDetails = new JsonObject();
		essDetails.add("ess1", essData);

		var essConfig = new JsonObject();
		essConfig.addProperty("isProd", false);
		essConfig.addProperty("isMachineGenerated", true);
		essConfig.addProperty("ess_count", 1);
		essConfig.add("ess_details", essDetails);
		return essConfig;
	}

	private static JsonObject buildRunConfig(Config config, double startSoc, List<Integer> loadForecastW,
			List<Integer> productionForecastW, List<Double> pricesEurPerMwh) {
		var essState = new JsonObject();
		essState.addProperty("start_soc_0_to_1", startSoc);
		essState.addProperty("start_temperature_degree_C", config.startTemperatureDegreeC());
		essState.addProperty("isAvailable", true);

		var essStates = new JsonObject();
		essStates.add("ess1", essState);

		var forecastScalers = new JsonObject();
		forecastScalers.addProperty("spot_price_EUR_per_MW", 1);
		forecastScalers.addProperty("load_W", 1);
		forecastScalers.addProperty("renewable_generation_W", 1);

		var forecasts = new JsonObject();
		forecasts.add("renewable_generation_W", toJsonArray(productionForecastW));
		forecasts.add("load_W", toJsonArray(loadForecastW));
		// The Python repository expects this key name, even though values are EUR/MWh.
		forecasts.add("spot_price_EUR_per_kWh", toJsonArray(pricesEurPerMwh));

		var runConfig = new JsonObject();
		runConfig.addProperty("isProd", false);
		runConfig.addProperty("isConfigMachineGenerated", true);
		runConfig.addProperty("resolution_min", 15);
		runConfig.addProperty("renewable_feed_in_tariff_cents_per_kWh", config.renewableFeedInTariffCentsPerKWh());
		runConfig.add("ess_states", essStates);
		runConfig.add("forecast_scalers", forecastScalers);
		runConfig.add("forecasts", forecasts);
		return runConfig;
	}

	private static SolverResult runPythonAndReadResult(Config config, Path configDir, int expectedPeriods)
			throws IOException {
		var pythonRepoPath = Path.of(config.pythonRepoPath());
		if (!Files.isDirectory(pythonRepoPath)) {
			throw new IOException("Python repository path does not exist: " + pythonRepoPath);
		}

		var resultsPath = pythonRepoPath.resolve("results");
		var resultFile = resultsPath.resolve(config.solver() + ".json");
		Files.deleteIfExists(resultFile);

		var command = List.of(config.pythonExecutable(), "bench_runner.py", "--config-path", configDir.toString(),
				"--solver", config.solver());
		appendDiagnostic(config, "starting python: " + String.join(" ", command));
		LOG.info("Economic dispatch starting Python optimizer [solver={}, periods={}, python={}, repo={}]",
				config.solver(), expectedPeriods, config.pythonExecutable(), pythonRepoPath);
		var processBuilder = new ProcessBuilder(command) //
				.directory(pythonRepoPath.toFile()) //
				.redirectErrorStream(true);

		final Process process;
		try {
			process = processBuilder.start();
		} catch (IOException e) {
			throw new IOException("Failed to start Python optimizer process", e);
		}

		final long timeoutMs = config.timeoutMs() > 0 ? config.timeoutMs() : 15000;
		final boolean finished;
		try {
			finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IOException("Interrupted while waiting for Python optimizer", e);
		}

		final var processOutput = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		if (!finished) {
			process.destroyForcibly();
			appendDiagnostic(config, "python timeout after " + timeoutMs + "ms");
			throw new IOException("Python optimizer timed out after " + timeoutMs + " ms. Output:\n" + processOutput);
		}
		if (process.exitValue() != 0) {
			appendDiagnostic(config, "python exit=" + process.exitValue());
			throw new IOException("Python optimizer failed with exit code " + process.exitValue() + ". Output:\n"
					+ processOutput);
		}
		if (!Files.exists(resultFile)) {
			appendDiagnostic(config, "python finished but result file missing: " + resultFile);
			throw new IOException("Python optimizer completed but result file was not found: " + resultFile);
		}
		appendDiagnostic(config, "python finished ok resultFile=" + resultFile);
		LOG.info("Economic dispatch Python optimizer finished successfully [resultFile={}]", resultFile);

		var resultJson = JsonParser.parseString(Files.readString(resultFile, StandardCharsets.UTF_8)).getAsJsonObject();
		return parseSolverResult(resultJson, expectedPeriods);
	}

	private static SolverResult parseSolverResult(JsonObject resultJson, int expectedPeriods) {
		var targetPowers = new double[expectedPeriods];
		var gridSalePowers = new double[expectedPeriods];
		var gridPurchasePowers = new double[expectedPeriods];
		var soeFractions = new double[expectedPeriods];
		var hasSoe = false;

		if (!resultJson.has("solution") || !resultJson.get("solution").isJsonObject()) {
			return new SolverResult(new int[expectedPeriods], new int[expectedPeriods], new int[expectedPeriods],
					fillWithValue(expectedPeriods, -1));
		}
		var solution = resultJson.getAsJsonObject("solution");

		if (solution.has("p_dch") && solution.get("p_dch").isJsonArray()) {
			addMatrix(targetPowers, solution.getAsJsonArray("p_dch"), +1D);
		}
		if (solution.has("p_ch") && solution.get("p_ch").isJsonArray()) {
			addMatrix(targetPowers, solution.getAsJsonArray("p_ch"), -1D);
		}
		if (solution.has("p_grid_sale") && solution.get("p_grid_sale").isJsonArray()) {
			addSeries(gridSalePowers, solution.getAsJsonArray("p_grid_sale"), +1D);
		}
		if (solution.has("p_grid_purchase") && solution.get("p_grid_purchase").isJsonArray()) {
			addSeries(gridPurchasePowers, solution.getAsJsonArray("p_grid_purchase"), +1D);
		}
		if (solution.has("soe") && solution.get("soe").isJsonArray()) {
			addSeries(soeFractions, solution.getAsJsonArray("soe"), +1D);
			hasSoe = true;
		}

		return new SolverResult(roundToIntArray(targetPowers), roundToIntArray(gridSalePowers),
				roundToIntArray(gridPurchasePowers),
				hasSoe ? toSoePercentArray(soeFractions) : fillWithValue(expectedPeriods, -1));
	}

	private static void addMatrix(double[] targetPowers, JsonArray matrix, double sign) {
		for (var rowElement : matrix) {
			if (!rowElement.isJsonArray()) {
				continue;
			}
			var row = rowElement.getAsJsonArray();
			var rowSize = min(row.size(), targetPowers.length);
			for (var i = 0; i < rowSize; i++) {
				var value = row.get(i);
				if (value == null || value.isJsonNull()) {
					continue;
				}
				targetPowers[i] += sign * value.getAsDouble();
			}
		}
	}

	private static void addSeries(double[] values, JsonArray seriesOrMatrix, double sign) {
		if (seriesOrMatrix.size() == 0) {
			return;
		}

		var firstElement = seriesOrMatrix.get(0);
		if (firstElement != null && firstElement.isJsonArray()) {
			// Use first row for one-ESS setup; expected format: [[...], [...], ...].
			var row = firstElement.getAsJsonArray();
			var rowSize = min(row.size(), values.length);
			for (var i = 0; i < rowSize; i++) {
				var value = row.get(i);
				if (value == null || value.isJsonNull()) {
					continue;
				}
				values[i] += sign * value.getAsDouble();
			}
			return;
		}

		// Flat list format: [v0, v1, ...].
		var rowSize = min(seriesOrMatrix.size(), values.length);
		for (var i = 0; i < rowSize; i++) {
			var value = seriesOrMatrix.get(i);
			if (value == null || value.isJsonNull()) {
				continue;
			}
			values[i] += sign * value.getAsDouble();
		}
	}

	private static TreeMap<ZonedDateTime, Integer> mapToOriginalPeriods(GlobalOptimizationContext goc,
			int[] quarterTargetPowers) {
		var periods = goc.periods().stream().toList();
		var quarterPowerByStart = new TreeMap<ZonedDateTime, Integer>();
		var quarterIndex = 0;

		for (var period : periods) {
			if (period instanceof Period.Quarter quarter) {
				quarterPowerByStart.put(quarter.time(), valueAt(quarterTargetPowers, quarterIndex));
				quarterIndex++;
			} else if (period instanceof Period.Hour hour) {
				for (var quarterPeriod : hour.quarterPeriods()) {
					quarterPowerByStart.put(quarterPeriod.time(), valueAt(quarterTargetPowers, quarterIndex));
					quarterIndex++;
				}
			}
		}

		var byPeriodStart = new TreeMap<ZonedDateTime, Integer>();
		for (var period : periods) {
			if (period instanceof Period.Quarter quarter) {
				byPeriodStart.put(quarter.time(), quarterPowerByStart.getOrDefault(quarter.time(), 0));
			} else if (period instanceof Period.Hour hour) {
				double energyWh = 0D;
				for (var quarterPeriod : hour.quarterPeriods()) {
					energyWh += quarterPowerByStart.getOrDefault(quarterPeriod.time(), 0) / 4D;
				}
				byPeriodStart.put(hour.time(), (int) round(energyWh));
			}
		}
		return byPeriodStart;
	}

	private static TreeMap<ZonedDateTime, Integer> mapStateToOriginalPeriods(GlobalOptimizationContext goc,
			int[] quarterStateValues) {
		var periods = goc.periods().stream().toList();
		var quarterStateByStart = new TreeMap<ZonedDateTime, Integer>();
		var quarterIndex = 0;

		for (var period : periods) {
			if (period instanceof Period.Quarter quarter) {
				quarterStateByStart.put(quarter.time(), valueAt(quarterStateValues, quarterIndex));
				quarterIndex++;
			} else if (period instanceof Period.Hour hour) {
				for (var quarterPeriod : hour.quarterPeriods()) {
					quarterStateByStart.put(quarterPeriod.time(), valueAt(quarterStateValues, quarterIndex));
					quarterIndex++;
				}
			}
		}

		var byPeriodStart = new TreeMap<ZonedDateTime, Integer>();
		for (var period : periods) {
			if (period instanceof Period.Quarter quarter) {
				byPeriodStart.put(quarter.time(), quarterStateByStart.getOrDefault(quarter.time(), -1));
			} else if (period instanceof Period.Hour hour) {
				var hourQuarters = hour.quarterPeriods();
				if (hourQuarters.isEmpty()) {
					byPeriodStart.put(hour.time(), -1);
				} else {
					var lastQuarter = hourQuarters.get(hourQuarters.size() - 1);
					byPeriodStart.put(hour.time(), quarterStateByStart.getOrDefault(lastQuarter.time(), -1));
				}
			}
		}
		return byPeriodStart;
	}

	private static int[] roundToIntArray(double[] values) {
		var result = new int[values.length];
		for (var i = 0; i < values.length; i++) {
			result[i] = (int) round(values[i]);
		}
		return result;
	}

	private static int[] toSoePercentArray(double[] soeFractions) {
		var result = new int[soeFractions.length];
		for (var i = 0; i < soeFractions.length; i++) {
			result[i] = (int) round(clampToUnitInterval(soeFractions[i]) * 100D);
		}
		return result;
	}

	private static int[] fillWithValue(int length, int value) {
		var result = new int[length];
		for (var i = 0; i < length; i++) {
			result[i] = value;
		}
		return result;
	}

	private static int valueAt(int[] array, int index) {
		return index >= 0 && index < array.length ? array[index] : 0;
	}

	private static double clampToUnitInterval(double value) {
		return max(0D, min(1D, value));
	}

	private static OptimizationContext emptyOptimizationContext() {
		return new OptimizationContext(ImmutableSortedMap.of(), ImmutableSortedMap.of(), ImmutableSortedMap.of(),
				ImmutableSortedMap.of());
	}

	private static JsonArray toJsonArray(List<? extends Number> values) {
		var array = new JsonArray();
		for (var value : values) {
			array.add(value);
		}
		return array;
	}

	private static double clampEfficiency(double value) {
		return max(0D, min(1D, value));
	}

	private static void appendDiagnostic(Config config, String message) {
		Path path = null;
		try {
			path = resolveDiagnosticPath(config);
			Files.createDirectories(path.getParent());
			Files.writeString(path, Instant.now() + " " + message + System.lineSeparator(), StandardCharsets.UTF_8,
					StandardOpenOption.CREATE, StandardOpenOption.APPEND);
		} catch (Exception e) {
			LOG.debug("Unable to write economic dispatch diagnostic [{}]: {}", path, e.getMessage());
		}
	}

	private static Path resolveDiagnosticPath(Config config) {
		try {
			var pythonRepoPath = Path.of(config.pythonRepoPath());
			if (Files.isDirectory(pythonRepoPath)) {
				return pythonRepoPath.resolve("results").resolve("openems-economicdispatch-trace.log");
			}
		} catch (Exception e) {
			// ignore and fallback
		}
		return Path.of(System.getProperty("java.io.tmpdir"), "openems-economicdispatch-trace.log");
	}

	private static void deleteDirectoryQuietly(Path directory) {
		if (directory == null || !Files.exists(directory)) {
			return;
		}

		try (var stream = Files.walk(directory)) {
			stream.sorted(Comparator.reverseOrder()).forEach(path -> {
				try {
					Files.deleteIfExists(path);
				} catch (IOException e) {
					LOG.debug("Unable to delete temporary path [{}]: {}", path, e.getMessage());
				}
			});
		} catch (IOException e) {
			LOG.debug("Unable to clean temporary directory [{}]: {}", directory, e.getMessage());
		}
	}

	private EconomicDispatchEnergyScheduler() {
	}
}
