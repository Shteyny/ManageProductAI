
package com.delivery.agents.vehicle;

import com.delivery.agents.base.AbstractDeliveryAgent;
import com.delivery.domain.enums.AgentType;
import com.delivery.domain.model.Vehicle;

/**
 * Агент автомобиля.
 *
 * Контролирует характеристики и доступность автомобиля.
 */
public class VehicleAgent extends AbstractDeliveryAgent {

    private Vehicle vehicle;

    @Override
    protected void onStart() throws Exception {
        vehicle = getRequiredArgument(Vehicle.class);

        registerInDirectory(AgentType.VEHICLE);

        System.out.println(
                "[Vehicle] Initialized: "
                        + vehicle.getId()
                        + " | Capacity: " + vehicle.getCapacity()
                        + " | Available: " + vehicle.getAvailable()
        );
    }

    public Vehicle getVehicle() {
        return vehicle;
    }
}
