
package com.delivery.agents.timewindow;

import com.delivery.agents.base.AbstractDeliveryAgent;
import com.delivery.domain.enums.AgentType;
import com.delivery.domain.model.TimeWindow;

/**
 * Агент временного окна доставки.
 *
 * Управляет отдельным временным интервалом.
 */
public class TimeWindowAgent extends AbstractDeliveryAgent {

    private TimeWindow timeWindow;

    @Override
    protected void onStart() throws Exception {
        timeWindow = getRequiredArgument(TimeWindow.class);

        registerInDirectory(AgentType.TIME_WINDOW);

        System.out.println(
                "[TimeWindow] Initialized: "
                        + timeWindow.getId()
                        + " | Store: " + timeWindow.getStoreId()
                        + " | Interval: "
                        + timeWindow.getStart()
                        + " - "
                        + timeWindow.getEnd()
        );
    }

    public TimeWindow getTimeWindow() {
        return timeWindow;
    }
}
