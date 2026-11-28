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

    public long getLateCancelHours() {
        return lateCancelHours;
    }

    public void setLateCancelHours(long lateCancelHours) {
        this.lateCancelHours = lateCancelHours;
    }
}