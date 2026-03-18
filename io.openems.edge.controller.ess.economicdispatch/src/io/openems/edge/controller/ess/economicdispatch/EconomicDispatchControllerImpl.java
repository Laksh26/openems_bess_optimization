package io.openems.edge.controller.ess.economicdispatch;

import static io.openems.common.utils.DateUtils.roundDownToQuarter;
import static io.openems.edge.energy.api.handler.RescheduleMode.OPTIMIZE_CURRENT_PERIOD;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

import org.osgi.service.cm.ConfigurationAdmin;
import org.osgi.service.component.ComponentContext;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.ConfigurationPolicy;
import org.osgi.service.component.annotations.Deactivate;
import org.osgi.service.component.annotations.Modified;
import org.osgi.service.component.annotations.Reference;
import org.osgi.service.metatype.annotations.Designate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.openems.common.exceptions.OpenemsError.OpenemsNamedException;
import io.openems.edge.common.component.AbstractOpenemsComponent;
import io.openems.edge.common.component.ComponentManager;
import io.openems.edge.common.component.OpenemsComponent;
import io.openems.edge.common.filter.PidFilter;
import io.openems.edge.controller.api.Controller;
import io.openems.edge.energy.api.EnergySchedulable;
import io.openems.edge.energy.api.handler.EnergyScheduleHandler;
import io.openems.edge.ess.api.ManagedSymmetricEss;

@Designate(ocd = Config.class, factory = true)
@Component(//
		name = "Controller.Ess.EconomicDispatch", //
		immediate = true, //
		configurationPolicy = ConfigurationPolicy.REQUIRE //
)
public class EconomicDispatchControllerImpl extends AbstractOpenemsComponent
		implements EconomicDispatchController, Controller, OpenemsComponent, EnergySchedulable {

	private final Logger log = LoggerFactory.getLogger(EconomicDispatchControllerImpl.class);
	private final PidFilter pidFilter = new PidFilter();

	private Config config = null;
	private EnergyScheduleHandler.WithOnlyOneMode energyScheduleHandler;
	private volatile Instant lastAutoRescheduleQuarterStart = Instant.EPOCH;

	public EconomicDispatchControllerImpl() {
		super(//
				OpenemsComponent.ChannelId.values(), //
				Controller.ChannelId.values(), //
				EconomicDispatchController.ChannelId.values() //
		);
	}

	@Reference
	private ConfigurationAdmin cm;

	@Reference
	private ComponentManager componentManager;

	@Reference
	private ManagedSymmetricEss ess;

	@Activate
	private void activate(ComponentContext context, Config config) {
		super.activate(context, config.id(), config.alias(), config.enabled());
		this.energyScheduleHandler = EconomicDispatchEnergyScheduler.buildEnergyScheduleHandler(this,
				() -> this.config);
		this.applyConfig(config);
		this.markAutoRescheduleForQuarter(this.now());
		appendModifiedDiagnostic(config, "activate() called; triggering reschedule");
		this.energyScheduleHandler.triggerReschedule("EconomicDispatchControllerImpl::activate()",
				OPTIMIZE_CURRENT_PERIOD);
	}

	@Modified
	private void modified(ComponentContext context, Config config) {
		super.modified(context, config.id(), config.alias(), config.enabled());
		this.applyConfig(config);
		this.markAutoRescheduleForQuarter(this.now());
		appendModifiedDiagnostic(config, "modified() called; triggering reschedule");
		this.energyScheduleHandler.triggerReschedule("EconomicDispatchControllerImpl::modified()",
				OPTIMIZE_CURRENT_PERIOD);
	}

	@Deactivate
	protected void deactivate() {
		super.deactivate();
	}

	@Override
	public void run() throws OpenemsNamedException {
		if (this.ess == null || this.energyScheduleHandler == null) {
			this._setScheduleAvailable(false);
			this._setScheduledPeriods(0);
			this._setTargetActivePower(null);
			this._setPythonGridSalePower(null);
			this._setPythonGridPurchasePower(null);
			this._setPythonSoePercent(null);
			return;
		}

		var now = this.now();
		var thisQuarter = roundDownToQuarter(now);
		var schedule = this.energyScheduleHandler.<EconomicDispatchEnergyScheduler.OptimizationContext>getSchedule();
		this._setScheduledPeriods(schedule.size());

		var period = schedule.get(thisQuarter);
		if (period == null) {
			this._setScheduleAvailable(false);
			this._setTargetActivePower(null);
			this._setPythonGridSalePower(null);
			this._setPythonGridPurchasePower(null);
			this._setPythonSoePercent(null);
			this.maybeAutoReschedule(now);
			this.logDebug(this.log, "No schedule available");
			return;
		}

		this._setScheduleAvailable(true);
		this.updatePythonResultChannels(period.coc(), thisQuarter);
		var targetPower = period.duration().convertEnergyToPower(period.energyFlow().getEss());
		this._setTargetActivePower(targetPower);
		if (targetPower == 0) {
			this.ess.setActivePowerEquals(0);
		} else {
			ManagedSymmetricEss.setActivePowerEqualsWithPid(this.ess, targetPower, this.pidFilter);
		}
	}

	@Override
	public EnergyScheduleHandler.WithOnlyOneMode getEnergyScheduleHandler() {
		return this.energyScheduleHandler;
	}

	private void applyConfig(Config config) {
		this.config = config;

		// update filter for 'ess'
		if (OpenemsComponent.updateReferenceFilter(this.cm, this.servicePid(), "ess", config.ess_id())) {
			return;
		}
	}

	private void updatePythonResultChannels(EconomicDispatchEnergyScheduler.OptimizationContext coc,
			ZonedDateTime periodStart) {
		if (coc == null) {
			this._setPythonGridSalePower(null);
			this._setPythonGridPurchasePower(null);
			this._setPythonSoePercent(null);
			return;
		}

		this._setPythonGridSalePower(coc.gridSalePowersByPeriodStart().get(periodStart));
		this._setPythonGridPurchasePower(coc.gridPurchasePowersByPeriodStart().get(periodStart));
		var soePercent = coc.soePercentsByPeriodStart().get(periodStart);
		this._setPythonSoePercent(soePercent != null && soePercent >= 0 ? soePercent : null);
	}

	private void maybeAutoReschedule(ZonedDateTime now) {
		if (this.energyScheduleHandler == null || this.config == null || !this.config.enabled()) {
			return;
		}

		var thisQuarterStart = roundDownToQuarter(now).toInstant();
		if (thisQuarterStart.equals(this.lastAutoRescheduleQuarterStart)) {
			return;
		}

		this.lastAutoRescheduleQuarterStart = thisQuarterStart;
		appendModifiedDiagnostic(this.config, "run() no schedule available; triggering reschedule");
		this.energyScheduleHandler.triggerReschedule("EconomicDispatchControllerImpl::run() no schedule",
				OPTIMIZE_CURRENT_PERIOD);
	}

	private ZonedDateTime now() {
		var clock = this.componentManager != null ? this.componentManager.getClock() : null;
		return clock != null ? ZonedDateTime.now(clock) : ZonedDateTime.now();
	}

	private void markAutoRescheduleForQuarter(ZonedDateTime now) {
		this.lastAutoRescheduleQuarterStart = roundDownToQuarter(now).toInstant();
	}

	private static void appendModifiedDiagnostic(Config config, String message) {
		Path path = null;
		try {
			var repo = Path.of(config.pythonRepoPath());
			path = Files.isDirectory(repo)
					? repo.resolve("results").resolve("openems-economicdispatch-trace.log")
					: Path.of(System.getProperty("java.io.tmpdir"), "openems-economicdispatch-trace.log");
			Files.createDirectories(path.getParent());
			Files.writeString(path, ZonedDateTime.now() + " " + message + System.lineSeparator(),
					StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
		} catch (Exception e) {
			// Intentionally ignore: diagnostics must not break runtime behavior.
		}
	}
}
