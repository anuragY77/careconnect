package com.careconnect.scheduling.api;

import java.net.URI;
import java.time.Instant;
import java.util.List;

import com.careconnect.auth.service.ProviderDirectory;
import com.careconnect.scheduling.service.AvailabilityService;
import com.careconnect.scheduling.service.SlotService;

import jakarta.validation.Valid;

import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/providers")
public class ProviderAvailabilityController {

    private final ProviderDirectory providers;
    private final AvailabilityService availability;
    private final SlotService slots;

    public ProviderAvailabilityController(ProviderDirectory providers, AvailabilityService availability,
                                          SlotService slots) {
        this.providers = providers;
        this.availability = availability;
        this.slots = slots;
    }

    @GetMapping
    @SchedulingViewer
    public List<ProviderResponse> providers() {
        return providers.activeProviders().stream().map(ProviderResponse::from).toList();
    }

    @GetMapping("/{providerId}/availability")
    @SchedulingViewer
    public List<AvailabilityResponse> list(@PathVariable long providerId,
                                           @RequestParam(required = false) Instant from,
                                           @RequestParam(required = false) Instant to) {
        return availability.list(providerId, from, to).stream().map(AvailabilityResponse::from).toList();
    }

    @GetMapping("/{providerId}/slots")
    @SchedulingViewer
    public List<SlotResponse> slots(@PathVariable long providerId,
                                    @RequestParam(required = false) Instant from,
                                    @RequestParam(required = false) Instant to) {
        return slots.list(providerId, from, to).stream().map(SlotResponse::from).toList();
    }

    @PostMapping("/{providerId}/availability")
    @SchedulingStaff
    public ResponseEntity<AvailabilityResponse> create(@PathVariable long providerId,
                                                       @Valid @RequestBody CreateAvailabilityRequest request,
                                                       @AuthenticationPrincipal Jwt jwt) {
        AvailabilityResponse created = AvailabilityResponse.from(availability.create(Long.parseLong(jwt.getSubject()),
            providerId, request.startTime(), request.endTime(), request.slotMinutes()));
        return ResponseEntity.created(URI.create("/api/providers/" + providerId + "/availability/" + created.availabilityId()))
            .header(HttpHeaders.CACHE_CONTROL, "no-store")
            .body(created);
    }
}