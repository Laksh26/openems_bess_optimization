package io.openems.edge.controller.ess.economicdispatch;

import io.openems.common.test.AbstractComponentConfig;
import io.openems.common.utils.ConfigUtils;

@SuppressWarnings("all")
public class MyConfig extends AbstractComponentConfig implements Config {

	protected static class Builder {
		private String id;
		private String essId = "ess0";
		private String pythonExecutable = "python3";
		private String pythonRepoPath = "/tmp";
		private String solver = "linear_milp";
		private long timeoutMs = 15000;
		private double renewableFeedInTariffCentsPerKWh = 0.0;
		private double roundTripEfficiency = 0.95;
		private double inverterChargingEfficiency = 0.95;
		private double inverterDischargingEfficiency = 0.95;
		private int minimumOperationPowerW = 0;
		private double startTemperatureDegreeC = 25.0;

		private Builder() {
		}

		public Builder setId(String id) {
			this.id = id;
			return this;
		}

		public Builder setEssId(String essId) {
			this.essId = essId;
			return this;
		}

		public Builder setPythonRepoPath(String pythonRepoPath) {
			this.pythonRepoPath = pythonRepoPath;
			return this;
		}

		public MyConfig build() {
			return new MyConfig(this);
		}
	}

	/**
	 * Create a Config builder.
	 * 
	 * @return a {@link Builder}
	 */
	public static Builder create() {
		return new Builder();
	}

	private final Builder builder;

	private MyConfig(Builder builder) {
		super(Config.class, builder.id);
		this.builder = builder;
	}

	@Override
	public String ess_id() {
		return this.builder.essId;
	}

	@Override
	public String pythonExecutable() {
		return this.builder.pythonExecutable;
	}

	@Override
	public String pythonRepoPath() {
		return this.builder.pythonRepoPath;
	}

	@Override
	public String solver() {
		return this.builder.solver;
	}

	@Override
	public long timeoutMs() {
		return this.builder.timeoutMs;
	}

	@Override
	public double renewableFeedInTariffCentsPerKWh() {
		return this.builder.renewableFeedInTariffCentsPerKWh;
	}

	@Override
	public double roundTripEfficiency() {
		return this.builder.roundTripEfficiency;
	}

	@Override
	public double inverterChargingEfficiency() {
		return this.builder.inverterChargingEfficiency;
	}

	@Override
	public double inverterDischargingEfficiency() {
		return this.builder.inverterDischargingEfficiency;
	}

	@Override
	public int minimumOperationPowerW() {
		return this.builder.minimumOperationPowerW;
	}

	@Override
	public double startTemperatureDegreeC() {
		return this.builder.startTemperatureDegreeC;
	}

	@Override
	public String ess_target() {
		return ConfigUtils.generateReferenceTargetFilter(this.id(), this.ess_id());
	}

}
