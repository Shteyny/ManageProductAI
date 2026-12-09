package com.delivery.domain.model;

/** Модель предметной области Order. */
public class Order {
    private String id;
    private String productId;
    private int quantity;
    private String storeId;
    private int priority;

    public double volume;
    public String category;
    public String location;

    public Order() {}

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getProductId() { return productId; }
    public void setProductId(String productId) { this.productId = productId; }
    public int getQuantity() { return quantity; }
    public void setQuantity(int quantity) { this.quantity = quantity; }
    public String getStoreId() { return storeId; }
    public void setStoreId(String storeId) { this.storeId = storeId; }
    public int getPriority() { return priority; }
    public void setPriority(int priority) { this.priority = priority; }
}
