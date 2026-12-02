package com.delivery;

import com.delivery.domain.enums.OrderStatus;
import com.delivery.domain.model.DeliveryPlan;
import com.delivery.domain.model.Order;
import com.delivery.domain.model.Store;
import com.delivery.domain.model.TimeWindow;
import com.delivery.domain.model.Vehicle;
import com.delivery.dto.InitializationData;
import com.delivery.dto.OptimizationResult;
import com.delivery.dto.OrderAssignmentResult;
import com.delivery.io.ReportExporter;
import com.delivery.services.optimization.OptimizationService;
import com.delivery.services.scheduling.SchedulingService;
import com.delivery.services.validation.ConstraintValidationService;
import com.delivery.services.validation.ValidationResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EndToEndPipelineTest {

    @TempDir
    Path tempDir;

    @Test
    void fullSchedulingValidationOptimizationAndExportPipeline() throws Exception {
        Store s1 = new Store();
        s1.setId("S001");
        s1.setName("Магазин №1");
        s1.setLatitude(55.751244);
        s1.setLongitude(37.618423);

        Store s2 = new Store();
        s2.setId("S002");
        s2.setName("Магазин №2");
        s2.setLatitude(55.760000);
        s2.setLongitude(37.630000);

        Order o1 = new Order();
        o1.setId("O001");
        o1.setStoreId("S001");
        o1.setQuantity(30);
        o1.setPriority(1);

        Order o2 = new Order();
        o2.setId("O002");
        o2.setStoreId("S002");
        o2.setQuantity(40);
        o2.setPriority(2);

        Order o3 = new Order();
        o3.setId("O003");
        o3.setStoreId("S002");
        o3.setQuantity(500); // Не помещается ни в одну машину
        o3.setPriority(3);

        Vehicle v1 = new Vehicle();
        v1.setId("V001");
        v1.setCapacity(100.0);
        v1.setCostPerKm(20.0);
        v1.setAvailable(true);

        Vehicle v2 = new Vehicle();
        v2.setId("V002");
        v2.setCapacity(100.0);
        v2.setCostPerKm(25.0);
        v2.setAvailable(true);

        TimeWindow tw1 = new TimeWindow();
        tw1.setId("TW001");
        tw1.setStoreId("S001");
        tw1.setStart("09:00");
        tw1.setEnd("12:00");

        TimeWindow tw2 = new TimeWindow();
        tw2.setId("TW002");
        tw2.setStoreId("S002");
        tw2.setStart("14:00");
        tw2.setEnd("17:00");

        TimeWindow tw3 = new TimeWindow();
        tw3.setId("TW003");
        tw3.setStoreId("S002");
        tw3.setStart("10:00");
        tw3.setEnd("11:00");

        InitializationData data = new InitializationData();
        data.setStores(List.of(s1, s2));
        data.setOrders(List.of(o1, o2, o3));
        data.setVehicles(List.of(v1, v2));
        data.setTimeWindows(List.of(tw1, tw2, tw3));

        // Изначально оба выполнимых заказа помещены на V001 (неравномерная загрузка V001=70%, V002=0%)
        OrderAssignmentResult r1 = new OrderAssignmentResult();
        r1.setOrderId("O001");
        r1.setStoreId("S001");
        r1.setQuantity(30);
        r1.setPriority(1);
        r1.setStatus(OrderStatus.ASSIGNED);
        r1.setVehicleId("V001");
        r1.setTimeWindowId("TW001");
        r1.setWindowStart("09:00");
        r1.setWindowEnd("12:00");

        OrderAssignmentResult r2 = new OrderAssignmentResult();
        r2.setOrderId("O002");
        r2.setStoreId("S002");
        r2.setQuantity(40);
        r2.setPriority(2);
        r2.setStatus(OrderStatus.ASSIGNED);
        r2.setVehicleId("V001");
        r2.setTimeWindowId("TW002");
        r2.setWindowStart("14:00");
        r2.setWindowEnd("17:00");

        OrderAssignmentResult r3 = new OrderAssignmentResult();
        r3.setOrderId("O003");
        r3.setStoreId("S002");
        r3.setQuantity(500);
        r3.setPriority(3);
        r3.setStatus(OrderStatus.UNPLACED);
        r3.setReason("Превышена вместимость транспорта");

        SchedulingService schedulingService = new SchedulingService();
        DeliveryPlan draft = schedulingService.createDraftPlan(List.of(r1, r2, r3));

        assertEquals(1, draft.getRoutes().size());
        assertEquals(1, draft.getUnassignedOrders().size());

        ConstraintValidationService validationService = new ConstraintValidationService();
        ValidationResult validation = validationService.validatePlan(draft, data);
        assertTrue(validation.isValid());

        OptimizationService optimizationService = new OptimizationService();
        OptimizationResult optResult = optimizationService.optimizePlan(draft, data);

        assertTrue(optResult.getAcceptedImprovements() >= 1);
        assertTrue(optResult.getFinalScore().getTotal() < optResult.getInitialScore().getTotal());

        Path csv = tempDir.resolve("out.csv");
        Path xlsx = tempDir.resolve("out.xlsx");
        ReportExporter exporter = new ReportExporter();
        exporter.exportCsv(csv, optResult.getOptimizedPlan(), validation, optResult);
        exporter.exportExcel(xlsx, optResult.getOptimizedPlan(), validation, optResult);

        assertTrue(Files.exists(csv));
        assertTrue(Files.exists(xlsx));
    }
}