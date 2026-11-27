package com.careconnect.scheduling.api;

import java.time.Instant;

import com.careconnect.scheduling.service.SlotView;

public record SlotResponse(Instant startTime, Instant endTime) {

    static SlotResponse from(SlotView v) {
        return new SlotResponse(v.startTime(), v.endTime());
    }
}
