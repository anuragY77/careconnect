package com.careconnect.scheduling.service;

import java.time.Instant;

public record SlotView(Instant startTime, Instant endTime) {
}
