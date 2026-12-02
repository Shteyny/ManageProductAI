package com.delivery.gui;

import com.delivery.domain.model.Order;
import com.delivery.domain.model.Vehicle;

/**
 * Потокобезопасный мост между JADE DispatcherAgent (сервер) и Swing GUI.
 * Позволяет серверному окну мгновенно получать новые заказы и автомобили,
 * присланные с удалённых клиентов по ACL.
 */
public final class GuiSyncBridge {

    public interface ServerEventListener {
        void onRemoteOrderReceived(Order order, String senderAgent);
        void onRemoteVehicleReceived(Vehicle vehicle, String senderAgent);
    }

    private static volatile ServerEventListener listener;

    private GuiSyncBridge() {
    }

    public static void setListener(ServerEventListener eventListener) {
        listener = eventListener;
    }

    public static void notifyOrderReceived(Order order, String senderAgent) {
        ServerEventListener current = listener;
        if (current != null && order != null) {
            current.onRemoteOrderReceived(order, senderAgent);
        }
    }

    public static void notifyVehicleReceived(Vehicle vehicle, String senderAgent) {
        ServerEventListener current = listener;
        if (current != null && vehicle != null) {
            current.onRemoteVehicleReceived(vehicle, senderAgent);
        }
    }
}
