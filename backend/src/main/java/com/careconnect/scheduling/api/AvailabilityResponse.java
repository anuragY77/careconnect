package com.careconnect.scheduling.api;

import java.time.Instant;

import com.careconnect.scheduling.domain.AvailabilityStatus;
import com.careconnect.scheduling.service.AvailabilityView;

public record AvailabilityResponse(long availabilityId, long providerId, Instant startTime, Instant endTime,
                                   int slotMinutes, int slotCount, AvailabilityStatus status) {

    static AvailabilityResponse from(AvailabilityView v) {
        return new AvailabilityResponse(v.availabilityId(), v.providerId(), v.startTime(), v.endTime(),
            v.slotMinutes(), v.slotCount(), v.status());
    }
}