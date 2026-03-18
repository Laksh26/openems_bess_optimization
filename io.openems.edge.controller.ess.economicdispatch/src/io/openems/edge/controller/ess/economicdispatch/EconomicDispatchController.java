package io.openems.edge.controller.ess.economicdispatch;

import io.openems.common.types.OpenemsType;
import io.openems.edge.common.channel.Channel;
import io.openems.edge.common.channel.Doc;
import io.openems.edge.common.channel.value.Value;
import io.openems.edge.common.component.OpenemsComponent;
import io.openems.edge.controller.api.Controller;

public interface EconomicDispatchController extends Controller, OpenemsComponent {

	public enum ChannelId implements io.openems.edge.common.channel.ChannelId {
		TARGET_ACTIVE_POWER(Doc.of(OpenemsType.INTEGER) //
				.text("Scheduled ESS active power for the current period [W]")), //
		SCHEDULE_AVAILABLE(Doc.of(OpenemsType.BOOLEAN) //
				.text("True if a schedule is available for the current period")), //
		SCHEDULED_PERIODS(Doc.of(OpenemsType.INTEGER) //
				.text("Number of currently scheduled periods")), //
		PYTHON_GRID_SALE_POWER(Doc.of(OpenemsType.INTEGER) //
				.text("Python optimizer current-period grid sale power [W]")), //
		PYTHON_GRID_PURCHASE_POWER(Doc.of(OpenemsType.INTEGER) //
				.text("Python optimizer current-period grid purchase power [W]")), //
		PYTHON_SOE_PERCENT(Doc.of(OpenemsType.INTEGER) //
				.text("Python optimizer current-period state of energy [%]"));

		private final Doc doc;

		private ChannelId(Doc doc) {
			this.doc = doc;
		}

		@Override
		public Doc doc() {
			return this.doc;
		}
	}

	default Channel<Integer> getTargetActivePowerChannel() {
		return this.channel(ChannelId.TARGET_ACTIVE_POWER);
	}

	default Value<Integer> getTargetActivePower() {
		return this.getTargetActivePowerChannel().value();
	}

	default void _setTargetActivePower(Integer value) {
		this.getTargetActivePowerChannel().setNextValue(value);
	}

	default Channel<Boolean> getScheduleAvailableChannel() {
		return this.channel(ChannelId.SCHEDULE_AVAILABLE);
	}

	default Value<Boolean> getScheduleAvailable() {
		return this.getScheduleAvailableChannel().value();
	}

	default void _setScheduleAvailable(Boolean value) {
		this.getScheduleAvailableChannel().setNextValue(value);
	}

	default Channel<Integer> getScheduledPeriodsChannel() {
		return this.channel(ChannelId.SCHEDULED_PERIODS);
	}

	default Value<Integer> getScheduledPeriods() {
		return this.getScheduledPeriodsChannel().value();
	}

	default void _setScheduledPeriods(Integer value) {
		this.getScheduledPeriodsChannel().setNextValue(value);
	}

	default Channel<Integer> getPythonGridSalePowerChannel() {
		return this.channel(ChannelId.PYTHON_GRID_SALE_POWER);
	}

	default Value<Integer> getPythonGridSalePower() {
		return this.getPythonGridSalePowerChannel().value();
	}

	default void _setPythonGridSalePower(Integer value) {
		this.getPythonGridSalePowerChannel().setNextValue(value);
	}

	default Channel<Integer> getPythonGridPurchasePowerChannel() {
		return this.channel(ChannelId.PYTHON_GRID_PURCHASE_POWER);
	}

	default Value<Integer> getPythonGridPurchasePower() {
		return this.getPythonGridPurchasePowerChannel().value();
	}

	default void _setPythonGridPurchasePower(Integer value) {
		this.getPythonGridPurchasePowerChannel().setNextValue(value);
	}

	default Channel<Integer> getPythonSoePercentChannel() {
		return this.channel(ChannelId.PYTHON_SOE_PERCENT);
	}

	default Value<Integer> getPythonSoePercent() {
		return this.getPythonSoePercentChannel().value();
	}

	default void _setPythonSoePercent(Integer value) {
		this.getPythonSoePercentChannel().setNextValue(value);
	}

}
