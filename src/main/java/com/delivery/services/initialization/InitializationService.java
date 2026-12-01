
package com.delivery.services.initialization;

import com.delivery.dto.AgentRegistrationData;
import com.delivery.dto.InitializationData;
import com.delivery.infrastructure.jade.AgentFactory;
import com.delivery.io.JsonImporter;
import com.delivery.infrastructure.persistence.FileStorage;
import jade.wrapper.ContainerController;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/**
 * Сервис первоначальной инициализации системы доставки.
 *
 * Отвечает за загрузку исходных данных,
 * их проверку и создание JADE-агентов.
 */
public class InitializationService {

    private static final Path DEFAULT_INPUT_PATH =
            Paths.get("data", "input", "delivery-data.json");

    private final ContainerController container;
    private final AgentFactory agentFactory;
    private final FileStorage fileStorage;
    private InitializationData initializationData;

    public InitializationService(ContainerController container) {
        if (container == null) {
            throw new IllegalArgumentException(
                    "JADE ContainerController не должен быть null."
            );
        }

        this.container = container;
        this.agentFactory = new AgentFactory();
        this.fileStorage = new FileStorage();
    }

    /**
     * Запускает процесс инициализации системы.
     *
     * @return сведения о созданных агентах
     */
    public List<AgentRegistrationData> initialize()
            throws Exception {

        System.out.println(
                "[Initialization] Starting initialization."
        );

        // 1. Проверяем наличие входного файла.
        if (!fileStorage.exists(DEFAULT_INPUT_PATH)) {
            throw new IllegalStateException(
                    "Входной файл не найден: "
                            + DEFAULT_INPUT_PATH.toAbsolutePath()
            );
        }

        System.out.println(
                "[Initialization] Input file found: "
                        + DEFAULT_INPUT_PATH.toAbsolutePath()
        );

        // 2. Загружаем JSON.
        JsonImporter<InitializationData> importer =
                new JsonImporter<>(InitializationData.class);

        InitializationData data =
                importer.importData(DEFAULT_INPUT_PATH);

        if (data == null) {
            throw new IllegalStateException(
                    "Импорт вернул пустые исходные данные."
            );
        }

        System.out.println(
                "[Initialization] JSON successfully imported."
        );

        // 3. Выводим количество загруженных сущностей.
        int storeCount = data.getStores() == null
                ? 0 : data.getStores().size();

        int orderCount = data.getOrders() == null
                ? 0 : data.getOrders().size();

        int vehicleCount = data.getVehicles() == null
                ? 0 : data.getVehicles().size();

        int timeWindowCount = data.getTimeWindows() == null
                ? 0 : data.getTimeWindows().size();

        System.out.println(
                "[Initialization] Loaded entities:"
                        + " stores=" + storeCount
                        + ", orders=" + orderCount
                        + ", vehicles=" + vehicleCount
                        + ", timeWindows=" + timeWindowCount
        );

        initializationData = data;

        // 4. Создаём агентов.
        List<AgentRegistrationData> registrations =
                agentFactory.createAgents(container, data);

        System.out.println(
                "[Initialization] Agents created: "
                        + registrations.size()
        );

        System.out.println(
                "[Initialization] Initialization completed."
        );

        return registrations;
    }

    public InitializationData getInitializationData() { return initializationData; }
}
