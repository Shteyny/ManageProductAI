package com.delivery.gui;

import com.delivery.agents.dispatcher.DispatcherAgent;
import com.delivery.agents.order.OrderAgent;
import com.delivery.agents.vehicle.VehicleAgent;
import com.delivery.config.SystemConfig;
import com.delivery.domain.model.DeliveryPlan;
import com.delivery.domain.model.Order;
import com.delivery.domain.model.Route;
import com.delivery.domain.model.Store;
import com.delivery.domain.model.Vehicle;
import com.delivery.dto.InitializationData;
import com.delivery.dto.ObjectiveScoreBreakdown;
import com.delivery.dto.OptimizationResult;
import com.delivery.dto.OrderAssignmentResult;
import com.delivery.infrastructure.jade.JadeContainerManager;
import com.delivery.io.ExcelImporter;
import com.delivery.io.JsonImporter;
import com.delivery.io.ReportExporter;
import com.delivery.services.cost.DeliveryCostService;
import com.delivery.services.scheduling.PlanningCommand;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.delivery.services.validation.ConstraintValidationService;
import com.delivery.services.validation.ValidationResult;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.io.File;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Графический интерфейс (Swing) для управления планированием доставки,
 * запуска JADE (сервер / клиент), динамического добавления заказов и автомобилей
 * (в том числе с удалённых клиентов) и моделирования сбоев.
 */
public class DeliveryGuiFrame extends JFrame implements GuiSyncBridge.ServerEventListener {

    private final JTextField filePathField;
    private final JTextField hostField;
    private final JTextField portField;
    private final JComboBox<String> roleCombo;
    private final JComboBox<String> breakdownVehicleCombo;
    private final JTextArea logArea;
    private final DefaultTableModel planTableModel;
    private final JLabel statusLabel;
    private final JLabel metricsLabel;

    private JadeContainerManager activeContainerManager;
    private InitializationData currentData;
    private DeliveryPlan currentPlan;
    private ValidationResult currentValidation;
    private OptimizationResult currentOptimization;

    private final ConstraintValidationService validationService = new ConstraintValidationService();
    private final DeliveryCostService costs = new DeliveryCostService();
    private final CostComparisonFrame comparison = new CostComparisonFrame();
    private final JButton optimize = new JButton("Оптимизировать план доставки");
    private final JCheckBox localRental = new JCheckBox("Локальная аренда", true);
    private final JButton finish = new JButton("Завершить доставку");
    private DeliveryPlan baseline;
    private DeliveryCostService.Cost initialCost;
    private long revision;
    private boolean starting;
    private boolean planOnStart;
    private final ReportExporter reportExporter = new ReportExporter();

    public DeliveryGuiFrame() {
        this(SystemConfig.defaultConfig(), true);
    }

    DeliveryGuiFrame(SystemConfig defaultConfig, boolean launchLocalRental) {
        super("Delivery Multi-Agent System — Панель управления");
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setSize(1120, 720);
        setLocationRelativeTo(null);

        localRental.setSelected(launchLocalRental);

        JPanel root = new JPanel(new BorderLayout(10, 10));
        root.setBorder(new EmptyBorder(10, 10, 10, 10));

        // Верхняя панель: файл данных + сетевые параметры JADE
        JPanel topPanel = new JPanel(new GridLayout(3, 1, 6, 6));

        JPanel fileRow = new JPanel(new BorderLayout(6, 0));
        fileRow.add(new JLabel("Файл данных (JSON / XLSX):"), BorderLayout.WEST);
        filePathField = new JTextField(
                Paths.get("data", "input", "delivery-data.json").toAbsolutePath().toString()
        );
        fileRow.add(filePathField, BorderLayout.CENTER);

        JButton browseBtn = new JButton("Обзор...");
        browseBtn.addActionListener(e -> chooseInputFile());
        fileRow.add(browseBtn, BorderLayout.EAST);

        JPanel netRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        netRow.add(new JLabel("Режим:"));
        roleCombo = new JComboBox<>(new String[]{"server", "client"});
        roleCombo.setSelectedItem(defaultConfig.getRole());
        netRow.add(roleCombo);

        netRow.add(new JLabel("Хост:"));
        hostField = new JTextField(defaultConfig.getPlatformHost(), 12);
        netRow.add(hostField);

        netRow.add(new JLabel("Порт:"));
        portField = new JTextField(Integer.toString(defaultConfig.getPlatformPort()), 6);
        netRow.add(portField);

        JButton startJadeBtn = new JButton("Запустить JADE");
        startJadeBtn.addActionListener(e -> startJadeNode());
        netRow.add(startJadeBtn);

        JButton addOrderBtn = new JButton("+ Добавить заказ");
        addOrderBtn.addActionListener(e -> openAddOrderDialog());
        netRow.add(addOrderBtn);

        JButton addVehicleBtn = new JButton("+ Добавить автомобиль");
        addVehicleBtn.addActionListener(e -> openAddVehicleDialog());
        netRow.add(addVehicleBtn);

        topPanel.add(fileRow);
        topPanel.add(netRow);
        JPanel commands = new JPanel(new FlowLayout(FlowLayout.LEFT));
        commands.add(localRental);
        optimize.setEnabled(false);
        optimize.addActionListener(e -> submitPlan(true, "Оптимизация завершена"));
        commands.add(optimize);
        finish.setEnabled(false);
        finish.addActionListener(e -> finishDelivery());
        commands.add(finish);
        JButton compare = new JButton("Сравнение стоимости доставки");
        compare.addActionListener(e -> comparison.setVisible(true));
        commands.add(compare);
        topPanel.add(commands);
        root.add(topPanel, BorderLayout.NORTH);

        // Центральная область: таблица маршрутов и назначений + лог
        JSplitPane splitPane = new JSplitPane(JSplitPane.VERTICAL_SPLIT);
        splitPane.setResizeWeight(0.58);

        String[] columns = {
                "План", "Статус плана", "Маршрут", "Автомобиль",
                "Заказ", "Магазин", "Объём", "Приоритет",
                "Статус заказа", "Окно", "Интервал", "Примечание"
        };
        planTableModel = new DefaultTableModel(columns, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        JTable planTable = new JTable(planTableModel);
        planTable.setAutoCreateRowSorter(true);
        splitPane.setTopComponent(new JScrollPane(planTable));

        logArea = new JTextArea();
        logArea.setEditable(false);
        logArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        splitPane.setBottomComponent(new JScrollPane(logArea));

        root.add(splitPane, BorderLayout.CENTER);

        // Нижняя панель: действия планирования, сбоя, экспорта и строка статуса
        JPanel bottomPanel = new JPanel(new BorderLayout(6, 6));

        JPanel actionsRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        JButton runPipelineBtn = new JButton("Загрузить и спланировать");
        runPipelineBtn.addActionListener(e -> runFullPipeline());
        actionsRow.add(runPipelineBtn);

        actionsRow.add(new JLabel("Поломка автомобиля"));
        breakdownVehicleCombo = new JComboBox<>();
        breakdownVehicleCombo.setPrototypeDisplayValue("V-REMOTE");
        breakdownVehicleCombo.setEnabled(false);
        actionsRow.add(breakdownVehicleCombo);

        JButton simulateFailureBtn = new JButton("Симулировать поломку");
        simulateFailureBtn.addActionListener(e -> simulateBreakdownAndReplan());
        actionsRow.add(simulateFailureBtn);

        JButton exportBtn = new JButton("Экспорт CSV + XLSX");
        exportBtn.addActionListener(e -> exportCurrentPlan());
        actionsRow.add(exportBtn);

        JPanel statusRow = new JPanel(new BorderLayout(10, 0));
        statusLabel = new JLabel("Готово к работе");
        metricsLabel = new JLabel("Целевая функция F: —");
        statusRow.add(statusLabel, BorderLayout.WEST);
        statusRow.add(metricsLabel, BorderLayout.EAST);

        bottomPanel.add(actionsRow, BorderLayout.NORTH);
        bottomPanel.add(statusRow, BorderLayout.SOUTH);

        root.add(bottomPanel, BorderLayout.SOUTH);

        setContentPane(root);
        redirectSystemStreams();

        // Подписываемся на события сервера от удалённых клиентов
        GuiSyncBridge.setListener(this);
    }

    private void chooseInputFile() {
        JFileChooser chooser = new JFileChooser(new File("data/input"));
        chooser.setFileFilter(new FileNameExtensionFilter("JSON и Excel (*.json, *.xlsx)", "json", "xlsx"));
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            filePathField.setText(chooser.getSelectedFile().getAbsolutePath());
        }
    }

    void startJadeNode() {
        if (starting || activeContainerManager != null) return;
        starting = true;
        boolean launchRental = localRental.isSelected();
        String role = (String) roleCombo.getSelectedItem();
        String host = hostField.getText().trim();
        int port = parsePort(portField.getText().trim());
        boolean main = !"client".equalsIgnoreCase(role);

        new Thread(() -> {
            try {
                SystemConfig cfg = new SystemConfig(host, port, main, role, "vehicle", "V-REMOTE");
                activeContainerManager = new JadeContainerManager(cfg);
                activeContainerManager.initializeContainer();
                if (main) {
                    if (launchRental) activeContainerManager.startAgent("rental-dispatcher",
                            com.delivery.rental.agents.RentalDispatcherAgent.class);
                    var ready = new java.util.concurrent.CompletableFuture<Void>();
                    activeContainerManager.startAgent("dispatcher", DispatcherAgent.class, new Object[]{"interactive", ready});
                    ready.get(10, java.util.concurrent.TimeUnit.SECONDS);
                }
                SwingUtilities.invokeLater(() -> {
                    starting = false;
                    if (planOnStart && main) {
                        planOnStart = false;
                        replanAndRender("План сформирован");
                        return;
                    }
                    statusLabel.setText("JADE запущен (" + role + " @ " + host + ":" + port + ")");
                    appendLog("[GUI] Узел JADE готов (" + role + " @ " + host + ":" + port + "). Теперь можно добавлять заказы и автомобили.");
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    starting = false;
                    activeContainerManager = null;
                });
                appendLog("[GUI ERROR] Не удалось запустить JADE: " + ex.getMessage());
                SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(
                        this, ex.getMessage(), "Ошибка запуска JADE", JOptionPane.ERROR_MESSAGE
                ));
            }
        }, "gui-jade-starter").start();
    }

    private void openAddOrderDialog() {
        JTextField idField = new JTextField("O" + (100 + (int) (Math.random() * 899)));
        JTextField productField = new JTextField("PROD-NEW");
        JTextField qtyField = new JTextField("20");
        JTextField storeField = new JTextField(getDefaultStoreId());
        JTextField priorityField = new JTextField("1");

        JPanel panel = new JPanel(new GridLayout(5, 2, 6, 6));
        panel.add(new JLabel("ID заказа:"));
        panel.add(idField);
        panel.add(new JLabel("ID товара (productId):"));
        panel.add(productField);
        panel.add(new JLabel("Объём (quantity):"));
        panel.add(qtyField);
        panel.add(new JLabel("ID магазина (storeId):"));
        panel.add(storeField);
        panel.add(new JLabel("Приоритет (1..3):"));
        panel.add(priorityField);

        int result = JOptionPane.showConfirmDialog(
                this, panel, "Добавить новый заказ",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE
        );
        if (result != JOptionPane.OK_OPTION) {
            return;
        }

        try {
            Order order = new Order();
            order.setId(idField.getText().trim());
            order.setProductId(productField.getText().trim());
            order.setQuantity(Integer.parseInt(qtyField.getText().trim()));
            order.setStoreId(storeField.getText().trim());
            order.setPriority(Integer.parseInt(priorityField.getText().trim()));

            if (order.getId().isEmpty() || order.getQuantity() <= 0) {
                throw new IllegalArgumentException("ID заказа не должен быть пустым, а объём должен быть > 0.");
            }

            String role = (String) roleCombo.getSelectedItem();
            if ("client".equalsIgnoreCase(role)) {
                if (activeContainerManager == null) {
                    JOptionPane.showMessageDialog(
                            this,
                            "Сначала нажмите «Запустить JADE» в режиме client для подключения к серверу.",
                            "Клиент не подключён",
                            JOptionPane.WARNING_MESSAGE
                    );
                    return;
                }
                activeContainerManager.startAgent(
                        "order-" + order.getId(),
                        OrderAgent.class,
                        new Object[]{order}
                );
                appendLog("[CLIENT] Запущен агент order-" + order.getId() + " и отправлен на сервер.");
                statusLabel.setText("Заказ " + order.getId() + " отправлен на сервер");
            } else {
                ensureDataLoaded();
                addOrUpdateOrder(order);
                if (activeContainerManager != null) {
                    try {
                        activeContainerManager.startAgent(
                                "order-" + order.getId(),
                                OrderAgent.class,
                                new Object[]{order}
                        );
                    } catch (Exception ignored) {
                        // Если агент с таким именем уже есть в контейнере
                    }
                }
                replanAndRender("Добавлен новый заказ " + order.getId());
            }
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Ошибка ввода: " + ex.getMessage(), "Ошибка", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void openAddVehicleDialog() {
        JTextField idField = new JTextField("V" + (100 + (int) (Math.random() * 899)));
        JTextField capacityField = new JTextField("120.0");
        JTextField costField = new JTextField("25.0");
        JCheckBox availableCheck = new JCheckBox("Доступен (available)", true);

        JPanel panel = new JPanel(new GridLayout(4, 2, 6, 6));
        panel.add(new JLabel("ID автомобиля:"));
        panel.add(idField);
        panel.add(new JLabel("Вместимость (capacity):"));
        panel.add(capacityField);
        panel.add(new JLabel("Стоимость за км (costPerKm):"));
        panel.add(costField);
        panel.add(new JLabel("Статус:"));
        panel.add(availableCheck);

        int result = JOptionPane.showConfirmDialog(
                this, panel, "Добавить новый автомобиль",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE
        );
        if (result != JOptionPane.OK_OPTION) {
            return;
        }

        try {
            Vehicle vehicle = new Vehicle();
            vehicle.setId(idField.getText().trim());
            vehicle.setCapacity(Double.parseDouble(capacityField.getText().trim().replace(',', '.')));
            vehicle.setCostPerKm(Double.parseDouble(costField.getText().trim().replace(',', '.')));
            vehicle.setAvailable(availableCheck.isSelected());

            if (vehicle.getId().isEmpty() || vehicle.getCapacity() <= 0) {
                throw new IllegalArgumentException("ID автомобиля не должен быть пустым, а вместимость должна быть > 0.");
            }

            String role = (String) roleCombo.getSelectedItem();
            if ("client".equalsIgnoreCase(role)) {
                if (activeContainerManager == null) {
                    JOptionPane.showMessageDialog(
                            this,
                            "Сначала нажмите «Запустить JADE» в режиме client для подключения к серверу.",
                            "Клиент не подключён",
                            JOptionPane.WARNING_MESSAGE
                    );
                    return;
                }
                activeContainerManager.startAgent(
                        "vehicle-" + vehicle.getId(),
                        VehicleAgent.class,
                        new Object[]{vehicle}
                );
                appendLog("[CLIENT] Запущен агент vehicle-" + vehicle.getId() + " и отправлен на сервер.");
                statusLabel.setText("Автомобиль " + vehicle.getId() + " отправлен на сервер");
            } else {
                ensureDataLoaded();
                addOrUpdateVehicle(vehicle);
                if (activeContainerManager != null) {
                    try {
                        activeContainerManager.startAgent(
                                "vehicle-" + vehicle.getId(),
                                VehicleAgent.class,
                                new Object[]{vehicle}
                        );
                    } catch (Exception ignored) {
                        // Если агент с таким именем уже есть в контейнере
                    }
                }
                replanAndRender("Добавлен новый автомобиль " + vehicle.getId());
            }
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Ошибка ввода: " + ex.getMessage(), "Ошибка", JOptionPane.ERROR_MESSAGE);
        }
    }

    @Override
    public void onRemoteOrderReceived(Order order, String senderAgent) {
        SwingUtilities.invokeLater(() -> {
            ensureDataLoaded();
            boolean added = addOrUpdateOrder(order);
            if (added) {
                appendLog("[SERVER] Получен новый заказ " + order.getId()
                        + " (магазин=" + order.getStoreId() + ", объём=" + order.getQuantity()
                        + ") от клиента " + senderAgent);
                replanAndRender("Получен заказ " + order.getId() + " от " + senderAgent);
            }
        });
    }

    @Override
    public void onRemoteVehicleReceived(Vehicle vehicle, String senderAgent) {
        SwingUtilities.invokeLater(() -> {
            ensureDataLoaded();
            boolean added = addOrUpdateVehicle(vehicle);
            if (added) {
                appendLog("[SERVER] Получен новый автомобиль " + vehicle.getId()
                        + " (вместимость=" + vehicle.getCapacity() + ", цена/км=" + vehicle.getCostPerKm()
                        + ") от клиента " + senderAgent);
                replanAndRender("Получен автомобиль " + vehicle.getId() + " от " + senderAgent);
            }
        });
    }

    private void ensureDataLoaded() {
        if (currentData == null) {
            try {
                Path path = Paths.get(filePathField.getText().trim());
                currentData = loadDataFromFile(path);
            } catch (Exception ex) {
                currentData = new InitializationData();
                currentData.setStores(new ArrayList<>());
                currentData.setOrders(new ArrayList<>());
                currentData.setVehicles(new ArrayList<>());
                currentData.setTimeWindows(new ArrayList<>());
            }
        }
        if (currentData.getStores() == null) currentData.setStores(new ArrayList<>());
        if (currentData.getOrders() == null) currentData.setOrders(new ArrayList<>());
        if (currentData.getVehicles() == null) currentData.setVehicles(new ArrayList<>());
        if (currentData.getTimeWindows() == null) currentData.setTimeWindows(new ArrayList<>());
    }

    private boolean addOrUpdateOrder(Order order) {
        List<Order> orders = new ArrayList<>(currentData.getOrders());
        for (Order existing : orders) {
            if (existing.getId() != null && existing.getId().equals(order.getId())) {
                return false;
            }
        }
        orders.add(order);
        currentData.setOrders(orders);
        return true;
    }

    private boolean addOrUpdateVehicle(Vehicle vehicle) {
        List<Vehicle> vehicles = new ArrayList<>(currentData.getVehicles());
        for (Vehicle existing : vehicles) {
            if (existing.getId() != null && existing.getId().equals(vehicle.getId())) {
                return false;
            }
        }
        vehicles.add(vehicle);
        currentData.setVehicles(vehicles);
        return true;
    }

    private String getDefaultStoreId() {
        if (currentData != null && currentData.getStores() != null && !currentData.getStores().isEmpty()) {
            Store first = currentData.getStores().get(0);
            if (first.getId() != null && !first.getId().isBlank()) {
                return first.getId();
            }
        }
        return "S001";
    }

    private void runFullPipeline() {
        try {
            Path path = Paths.get(filePathField.getText().trim());
            currentData = loadDataFromFile(path);
            replanAndRender("План сформирован");
        } catch (Exception ex) {
            appendLog("[GUI ERROR] " + ex.getMessage());
            JOptionPane.showMessageDialog(this, ex.getMessage(), "Ошибка планирования", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void replanAndRender(String statusPrefix) {
        if ("client".equals(roleCombo.getSelectedItem())) {
            statusLabel.setText("Планирование выполняется в окне сервера");
            return;
        }
        refreshVehicleCombo();
        if (activeContainerManager == null || starting) {
            planOnStart = true;
            startJadeNode();
            return;
        }
        submitPlan(false, statusPrefix);
    }

    private void finishDelivery() {
        try {
            var controller = activeContainerManager.getContainer().getAgent("dispatcher");
            controller.putO2AObject(new PlanningCommand(null, null, result -> SwingUtilities.invokeLater(() ->
                    statusLabel.setText("Доставка завершена. Отправлены запросы на освобождение аренды"))), false);
            revision++;
            finish.setEnabled(false);
            optimize.setEnabled(false);
        } catch (Exception error) {
            statusLabel.setText(error.getMessage());
        }
    }

    private void submitPlan(boolean manual, String status) {
        long version = ++revision;
        optimize.setEnabled(false);
        finish.setEnabled(false);
        if (!manual) {
            baseline = null;
            currentPlan = null;
            currentOptimization = null;
            comparison.updateCosts(null, null);
            renderPlanTable(null);
        }
        try {
            var snapshot = new ObjectMapper().convertValue(currentData, InitializationData.class);
            var controller = activeContainerManager.getContainer().getAgent("dispatcher");
            var command = new PlanningCommand(snapshot, manual ? currentPlan : null, result ->
                    SwingUtilities.invokeLater(() -> {
                        if (version != revision) return;
                        if (result.error() != null) {
                            statusLabel.setText(result.error());
                            optimize.setEnabled(baseline != null);
                            finish.setEnabled(baseline != null);
                            return;
                        }
                        currentValidation = validationService.validatePlan(result.plan(), result.data());
                        if (manual && (!currentValidation.isValid() || !orderIds(baseline).equals(orderIds(result.plan())))) {
                            statusLabel.setText("Сравнение невозможно — изменились назначения или нарушены ограничения");
                            optimize.setEnabled(true);
                            finish.setEnabled(true);
                            return;
                        }
                        currentData = result.data();
                        currentPlan = result.plan();
                        finish.setEnabled(true);
                        currentOptimization = result.optimization();
                        if (!manual) {
                            baseline = currentPlan;
                            initialCost = costs.calculate(baseline, currentData);
                        }
                        var cost = costs.calculate(currentPlan, currentData);
                        comparison.updateCosts(initialCost, manual ? cost : null);
                        renderPlanTable(currentPlan);
                        updateMetricsLabel(currentOptimization);
                        statusLabel.setText(status + " · " + cost.total() + " ₽ · без назначения "
                                + currentPlan.getUnassignedOrders().size());
                        optimize.setEnabled(currentValidation.isValid() && !currentData.getOrders().isEmpty());
                    }));
            controller.putO2AObject(command, false);
            statusLabel.setText(manual ? "Оптимизация…" : "Планирование…");
        } catch (Exception error) {
            statusLabel.setText(error.getMessage());
            optimize.setEnabled(baseline != null);
                            finish.setEnabled(baseline != null);
        }
    }

    private List<String> orderIds(DeliveryPlan plan) {
        var assigned = plan.getRoutes().stream().flatMap(route -> route.getAssignments().stream());
        return java.util.stream.Stream.concat(assigned, plan.getUnassignedOrders().stream())
                .map(OrderAssignmentResult::getOrderId).sorted().toList();
    }

    private void simulateBreakdownAndReplan() {
        if (currentPlan == null) {
            statusLabel.setText("Сначала сформируйте план доставки");
            return;
        }

        String selectedId = (String) breakdownVehicleCombo.getSelectedItem();
        for (Vehicle car : currentData.getVehicles()) {
            if (isBreakdownCandidate(car) && car.getId().equals(selectedId)) {
                car.setAvailable(false);
                appendLog("[GUI] Смоделирована поломка автомобиля " + selectedId);
                replanAndRender("Поломка " + selectedId);
                return;
            }
        }
        statusLabel.setText("Нет доступного собственного автомобиля для моделирования поломки");
    }

    private void exportCurrentPlan() {
        if (currentPlan == null) {
            JOptionPane.showMessageDialog(this, "Сначала загрузите данные и сформируйте план.");
            return;
        }
        try {
            Path csvOut = Paths.get("data", "output", "delivery-plan.csv");
            Path xlsxOut = Paths.get("data", "output", "delivery-plan.xlsx");
            reportExporter.exportCsv(csvOut, currentPlan, currentValidation, currentOptimization);
            reportExporter.exportExcel(xlsxOut, currentPlan, currentValidation, currentOptimization);
            appendLog("[GUI] Отчёты сохранены в " + csvOut.toAbsolutePath() + " и " + xlsxOut.toAbsolutePath());
            statusLabel.setText("Экспортировано в data/output/");
        } catch (Exception ex) {
            appendLog("[GUI ERROR] Ошибка экспорта: " + ex.getMessage());
            JOptionPane.showMessageDialog(this, ex.getMessage(), "Ошибка экспорта", JOptionPane.ERROR_MESSAGE);
        }
    }

    private InitializationData loadDataFromFile(Path path) throws Exception {
        String lower = path.getFileName().toString().toLowerCase(Locale.ROOT);
        if (lower.endsWith(".xlsx")) {
            return new ExcelImporter().importData(path);
        }
        return new JsonImporter<>(InitializationData.class).importData(path);
    }

    private void refreshVehicleCombo() {
        Object selected = breakdownVehicleCombo.getSelectedItem();
        breakdownVehicleCombo.removeAllItems();
        if (currentData != null && currentData.getVehicles() != null) {
            for (Vehicle car : currentData.getVehicles()) {
                if (isBreakdownCandidate(car)) {
                    breakdownVehicleCombo.addItem(car.getId());
                }
            }
        }
        if (selected != null) {
            breakdownVehicleCombo.setSelectedItem(selected);
        }
        breakdownVehicleCombo.setEnabled(breakdownVehicleCombo.getItemCount() > 0);
    }

    private boolean isBreakdownCandidate(Vehicle car) {
        return car != null && car.rental == null && car.getAvailable()
                && car.getId() != null && !car.getId().isBlank();
    }

    private void renderPlanTable(DeliveryPlan plan) {
        planTableModel.setRowCount(0);
        if (plan == null) {
            return;
        }
        String planId = plan.getId() != null ? plan.getId() : "";
        String planStatus = plan.getStatus() != null ? plan.getStatus() : "";

        if (plan.getRoutes() != null) {
            for (Route route : plan.getRoutes()) {
                if (route.getAssignments() != null) {
                    for (OrderAssignmentResult item : route.getAssignments()) {
                        planTableModel.addRow(new Object[]{
                                planId,
                                planStatus,
                                route.getId(),
                                route.getVehicleId(),
                                item.getOrderId(),
                                item.getStoreId(),
                                item.getQuantity(),
                                item.getPriority(),
                                item.getStatus(),
                                item.getTimeWindowId(),
                                (item.getWindowStart() != null ? item.getWindowStart() : "")
                                        + "-" + (item.getWindowEnd() != null ? item.getWindowEnd() : ""),
                                item.getReason()
                        });
                    }
                }
            }
        }

        if (plan.getUnassignedOrders() != null) {
            for (OrderAssignmentResult item : plan.getUnassignedOrders()) {
                planTableModel.addRow(new Object[]{
                        planId,
                        planStatus,
                        "—",
                        "—",
                        item.getOrderId(),
                        item.getStoreId(),
                        item.getQuantity(),
                        item.getPriority(),
                        item.getStatus(),
                        "—",
                        "—",
                        item.getReason()
                });
            }
        }
    }

    private void updateMetricsLabel(OptimizationResult opt) {
        if (opt == null || opt.getFinalScore() == null) {
            metricsLabel.setText("Целевая функция F: —");
            return;
        }
        appendLog("[ACL] " + opt.getSummary());
        ObjectiveScoreBreakdown f = opt.getFinalScore();
        metricsLabel.setText(String.format(
                Locale.ROOT,
                "F=%.4f (W=%.2f, L=%.2f, G=%.2f, T=%.2f, R=%.2f)",
                f.getTotal(), f.getW(), f.getL(), f.getG(), f.getT(), f.getR()
        ));
    }

    private int parsePort(String raw) {
        try {
            return Integer.parseInt(raw);
        } catch (NumberFormatException ex) {
            return 1099;
        }
    }

    private void appendLog(String text) {
        SwingUtilities.invokeLater(() -> {
            logArea.append(text + System.lineSeparator());
            logArea.setCaretPosition(logArea.getDocument().getLength());
        });
    }

    private void redirectSystemStreams() {
        OutputStream out = new OutputStream() {
            private final StringBuilder buffer = new StringBuilder();

            @Override
            public void write(int b) {
                if (b == '\n') {
                    appendLog(buffer.toString());
                    buffer.setLength(0);
                } else if (b != '\r') {
                    buffer.append((char) b);
                }
            }
        };
        PrintStream ps = new PrintStream(out, true, StandardCharsets.UTF_8);
        System.setOut(ps);
        System.setErr(ps);
    }
}
