package com.careconnect.scheduling.service;

import jakarta.validation.constraints.Min;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

@Component
@ConfigurationProperties(prefix = "careconnect.scheduling")
@Validated
public class SchedulingProperties {

    @Min(0)
    private long lateCancelHours = 24;

    @Min(0)
    private long checkInEarlyMinutes = 60;

    @Min(0)
    private long checkInLateMinutes = 120;

    public long getLateCancelHours() {
        return lateCancelHours;
    }

    public void setLateCancelHours(long lateCancelHours) {
        this.lateCancelHours = lateCancelHours;
    }

    public long getCheckInEarlyMinutes() {
        return checkInEarlyMinutes;
    }

    public void setCheckInEarlyMinutes(long checkInEarlyMinutes) {
        this.checkInEarlyMinutes = checkInEarlyMinutes;
    }

    public long getCheckInLateMinutes() {
        return checkInLateMinutes;
    }

    public void setCheckInLateMinutes(long checkInLateMinutes) {
        this.checkInLateMinutes = checkInLateMinutes;
    }
}