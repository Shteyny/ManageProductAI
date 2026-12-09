package com.delivery.gui;

import com.delivery.services.cost.DeliveryCostService.Cost;
import java.awt.*;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;

final class CostComparisonFrame extends JFrame {
    private final DefaultTableModel rows = new DefaultTableModel(
            new String[]{"Показатель", "До оптимизации", "После оптимизации"}, 0);
    private final JLabel summary = new JLabel();

    CostComparisonFrame() {
        super("Сравнение стоимости доставки");
        JTable table = new JTable(rows);
        table.setDefaultEditor(Object.class, null);
        table.setRowHeight(30);
        add(new JScrollPane(table));
        summary.setBorder(BorderFactory.createEmptyBorder(10, 12, 12, 10));
        add(summary, BorderLayout.SOUTH);
        setSize(900, 265);
        setLocationByPlatform(true);
    }

    void updateCosts(Cost before, Cost after) {
        rows.setRowCount(0);
        if (before == null) {
            summary.setText("Сформируйте первоначальный план");
            return;
        }
        rows.addRow(new Object[]{"Общая стоимость, ₽", before.total(),
                after == null ? "Оптимизация ещё не выполнена" : after.total()});
        rows.addRow(new Object[]{"Собственный транспорт, ₽", before.own(), after == null ? "—" : after.own()});
        rows.addRow(new Object[]{"Аренда транспорта, ₽", before.rental(), after == null ? "—" : after.rental()});
        rows.addRow(new Object[]{"Собственные автомобили", before.ownedCars(), after == null ? "—" : after.ownedCars()});
        rows.addRow(new Object[]{"Арендованные автомобили", before.rentedCars(), after == null ? "—" : after.rentedCars()});
        summary.setText(after == null ? "Оптимизация ещё не выполнена" :
                "Экономия " + before.saving(after) + " ₽ (" + before.percent(after)
                        + ")     Изменение количества автомобилей " + (after.count() - before.count()));
    }
}
