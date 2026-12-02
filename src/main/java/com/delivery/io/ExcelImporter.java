package com.delivery.io;

import com.delivery.domain.model.Order;
import com.delivery.domain.model.Store;
import com.delivery.domain.model.TimeWindow;
import com.delivery.domain.model.Vehicle;
import com.delivery.dto.InitializationData;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Импорт исходных данных из Excel (XLSX) через Apache POI.
 * Ожидает листы: Stores, Orders, Vehicles, TimeWindows.
 */
public class ExcelImporter implements DataImporter<InitializationData> {

    private final DataFormatter formatter = new DataFormatter();

    @Override
    public InitializationData importData(Path path) throws Exception {
        if (path == null || !Files.exists(path)) {
            throw new IllegalArgumentException("Excel-файл не найден: " + path);
        }

        try (InputStream in = Files.newInputStream(path);
             Workbook workbook = new XSSFWorkbook(in)) {

            InitializationData data = new InitializationData();
            data.setStores(readStores(workbook.getSheet("Stores")));
            data.setOrders(readOrders(workbook.getSheet("Orders")));
            data.setVehicles(readVehicles(workbook.getSheet("Vehicles")));
            data.setTimeWindows(readTimeWindows(workbook.getSheet("TimeWindows")));
            return data;
        }
    }

    private List<Store> readStores(Sheet sheet) {
        List<Store> stores = new ArrayList<>();
        if (sheet == null) {
            return stores;
        }
        for (int r = 1; r <= sheet.getLastRowNum(); r++) {
            Row row = sheet.getRow(r);
            if (isRowEmpty(row)) {
                continue;
            }
            Store s = new Store();
            s.setId(getString(row, 0));
            s.setName(getString(row, 1));
            s.setAddress(getString(row, 2));
            s.setLatitude(getDouble(row, 3));
            s.setLongitude(getDouble(row, 4));
            stores.add(s);
        }
        return stores;
    }

    private List<Order> readOrders(Sheet sheet) {
        List<Order> orders = new ArrayList<>();
        if (sheet == null) {
            return orders;
        }
        for (int r = 1; r <= sheet.getLastRowNum(); r++) {
            Row row = sheet.getRow(r);
            if (isRowEmpty(row)) {
                continue;
            }
            Order o = new Order();
            o.setId(getString(row, 0));
            o.setProductId(getString(row, 1));
            o.setQuantity((int) Math.round(getDouble(row, 2)));
            o.setStoreId(getString(row, 3));
            o.setPriority((int) Math.round(getDouble(row, 4)));
            orders.add(o);
        }
        return orders;
    }

    private List<Vehicle> readVehicles(Sheet sheet) {
        List<Vehicle> vehicles = new ArrayList<>();
        if (sheet == null) {
            return vehicles;
        }
        for (int r = 1; r <= sheet.getLastRowNum(); r++) {
            Row row = sheet.getRow(r);
            if (isRowEmpty(row)) {
                continue;
            }
            Vehicle v = new Vehicle();
            v.setId(getString(row, 0));
            v.setCapacity(getDouble(row, 1));
            v.setCostPerKm(getDouble(row, 2));
            v.setAvailable(getBoolean(row, 3));
            vehicles.add(v);
        }
        return vehicles;
    }

    private List<TimeWindow> readTimeWindows(Sheet sheet) {
        List<TimeWindow> windows = new ArrayList<>();
        if (sheet == null) {
            return windows;
        }
        for (int r = 1; r <= sheet.getLastRowNum(); r++) {
            Row row = sheet.getRow(r);
            if (isRowEmpty(row)) {
                continue;
            }
            TimeWindow tw = new TimeWindow();
            tw.setId(getString(row, 0));
            tw.setStoreId(getString(row, 1));
            tw.setStart(getString(row, 2));
            tw.setEnd(getString(row, 3));
            windows.add(tw);
        }
        return windows;
    }

    private boolean isRowEmpty(Row row) {
        if (row == null) {
            return true;
        }
        for (int c = 0; c < row.getLastCellNum(); c++) {
            String val = getString(row, c);
            if (val != null && !val.isBlank()) {
                return false;
            }
        }
        return true;
    }

    private String getString(Row row, int col) {
        Cell cell = row.getCell(col);
        if (cell == null) {
            return null;
        }
        String text = formatter.formatCellValue(cell);
        return text != null ? text.trim() : null;
    }

    private double getDouble(Row row, int col) {
        Cell cell = row.getCell(col);
        if (cell == null) {
            return 0.0;
        }
        if (cell.getCellType() == CellType.NUMERIC) {
            return cell.getNumericCellValue();
        }
        String text = getString(row, col);
        if (text == null || text.isEmpty()) {
            return 0.0;
        }
        return Double.parseDouble(text.replace(',', '.'));
    }

    private boolean getBoolean(Row row, int col) {
        Cell cell = row.getCell(col);
        if (cell == null) {
            return false;
        }
        if (cell.getCellType() == CellType.BOOLEAN) {
            return cell.getBooleanCellValue();
        }
        String text = getString(row, col);
        return "true".equalsIgnoreCase(text) || "1".equals(text) || "да".equalsIgnoreCase(text);
    }
}