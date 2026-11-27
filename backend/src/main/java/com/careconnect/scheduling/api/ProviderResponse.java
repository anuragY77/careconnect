package com.careconnect.scheduling.api;

import com.careconnect.auth.service.ProviderView;

public record ProviderResponse(long providerId, String fullName) {

    static ProviderResponse from(ProviderView v) {
        return new ProviderResponse(v.userId(), v.fullName());
    }
}