package com.delivery.gui;

import javax.swing.SwingUtilities;
import javax.swing.UIManager;

/**
 * Точка запуска графического интерфейса системы планирования доставки.
 */
public final class GuiLauncher {

    private GuiLauncher() {
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception ignored) {
                // Используем стандартный LookAndFeel при недоступности системного
            }
            var options = java.util.Arrays.asList(args);
            var frame = new DeliveryGuiFrame(com.delivery.config.SystemConfig.fromArgs(args),
                    !options.contains("--remote-rental"));
            frame.setVisible(true);
            if (options.contains("--start")) {
                frame.startJadeNode();
            }
        });
    }
}
