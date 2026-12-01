package com.delivery.dto.scheduling;
import com.delivery.domain.model.Store;
import java.util.List;
public record TravelContext(List<Store> stores) { public TravelContext { stores = List.copyOf(stores); } }
