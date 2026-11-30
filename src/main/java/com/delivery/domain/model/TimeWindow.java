package com.delivery.domain.model;

/** Модель предметной области TimeWindow. */
public class TimeWindow {
    private String id;
    private String storeId;
    private String start;
    private String end;

    public TimeWindow() {}

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getStoreId() { return storeId; }
    public void setStoreId(String storeId) { this.storeId = storeId; }
    public String getStart() { return start; }
    public void setStart(String start) { this.start = start; }
    public String getEnd() { return end; }
    public void setEnd(String end) { this.end = end; }
}
