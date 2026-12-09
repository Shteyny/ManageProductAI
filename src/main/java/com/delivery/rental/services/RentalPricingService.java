package com.delivery.rental.services;

import com.delivery.rental.domain.RentalCar;
import java.math.BigDecimal;

public final class RentalPricingService {
    public BigDecimal quote(RentalCar car, long durationMillis) {
        long hours = Math.max(car.minimumHours(), (durationMillis + 3599999) / 3600000);
        BigDecimal day = car.daily().min(car.hourly().multiply(BigDecimal.valueOf(24)));
        return day.multiply(BigDecimal.valueOf(hours / 24))
                .add(day.min(car.hourly().multiply(BigDecimal.valueOf(hours % 24))));
    }
}
