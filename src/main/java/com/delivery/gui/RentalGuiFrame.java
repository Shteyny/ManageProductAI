package com.delivery.gui;

import com.delivery.config.SystemConfig;
import com.delivery.infrastructure.jade.JadeContainerManager;
import com.delivery.rental.agents.RentalDispatcherAgent;
import com.delivery.rental.domain.RentalCar;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

public final class RentalGuiFrame extends JFrame {
    private final JLabel status = new JLabel("Запуск платформы аренды…");
    private final DefaultTableModel cars = new DefaultTableModel(
            new String[]{"ID", "Модель", "Категория", "Район", "Тариф в час", "Исходный статус"}, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };

    private RentalGuiFrame() {
        super("Delivery Multi-Agent System — Аренда автомобилей");
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        add(new JScrollPane(new JTable(cars)), BorderLayout.CENTER);
        add(status, BorderLayout.SOUTH);
        setSize(680, 320);
        setLocationByPlatform(true);
    }

    public static void launch(SystemConfig config) {
        SwingUtilities.invokeLater(() -> {
            var frame = new RentalGuiFrame();
            frame.setVisible(true);
            frame.startRental(config);
        });
    }

    private void startRental(SystemConfig config) {
        new SwingWorker<RentalCar[], Void>() {
            @Override
            protected RentalCar[] doInBackground() throws Exception {
                var ready = new CompletableFuture<RentalCar[]>();
                var manager = new JadeContainerManager(config);
                manager.startAgent("rental-dispatcher", RentalDispatcherAgent.class, new Object[]{ready});
                return ready.get(15, TimeUnit.SECONDS);
            }

            @Override
            protected void done() {
                try {
                    for (RentalCar car : get()) {
                        cars.addRow(new Object[]{car.id(), car.model(), car.category(), car.location(),
                                car.hourly(), car.status()});
                    }
                    status.setText("JADE запущен · " + config.getPlatformHost() + ":" + config.getPlatformPort());
                } catch (Exception error) {
                    status.setText("Ошибка запуска аренды · " + error.getMessage());
                }
            }
        }.execute();
    }
}
