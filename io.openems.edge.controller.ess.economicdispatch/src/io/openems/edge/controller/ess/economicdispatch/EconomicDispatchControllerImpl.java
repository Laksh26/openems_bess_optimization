package io.openems.edge.controller.ess.economicdispatch;

import org.osgi.service.cm.ConfigurationAdmin;
import org.osgi.service.component.ComponentContext;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.ConfigurationPolicy;
import org.osgi.service.component.annotations.Deactivate;
import org.osgi.service.component.annotations.Reference;
import org.osgi.service.metatype.annotations.Designate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.openems.common.exceptions.OpenemsError.OpenemsNamedException;
import io.openems.edge.common.component.AbstractOpenemsComponent;
import io.openems.edge.common.component.ComponentManager;
import io.openems.edge.common.component.OpenemsComponent;
import io.openems.edge.controller.api.Controller;
import io.openems.edge.energy.api.EnergySchedulable;
import io.openems.edge.energy.api.handler.EnergyScheduleHandler;

@Designate(ocd = Config.class, factory = true)
@Component(//
		name = "Controller.Ess.EconomicDispatch", //
		immediate = true, //
		configurationPolicy = ConfigurationPolicy.REQUIRE //
)
public class EconomicDispatchControllerImpl extends AbstractOpenemsComponent
		implements EconomicDispatchController, Controller, OpenemsComponent, EnergySchedulable {

	private final Logger log = LoggerFactory.getLogger(EconomicDispatchControllerImpl.class);

	private Config config = null;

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

	@Activate
	private void activate(ComponentContext context, Config config) {
		super.activate(context, config.id(), config.alias(), config.enabled());
		this.config = config;
	}

	@Deactivate
	protected void deactivate() {
		super.deactivate();
	}

	@Override
	public void run() throws OpenemsNamedException {
	}

	@Override
	public EnergyScheduleHandler getEnergyScheduleHandler() {
		// TODO Auto-generated method stub
		return null;
	}
}
