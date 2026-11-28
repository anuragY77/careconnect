package com.careconnect.scheduling.api;

import java.net.URI;

import com.careconnect.scheduling.service.AppointmentService;
import com.careconnect.scheduling.service.CheckInResult;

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
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/appointments")
public class AppointmentController {

    private final AppointmentService appointments;

    public AppointmentController(AppointmentService appointments) {
        this.appointments = appointments;
    }

    @PostMapping
    @SchedulingStaff
    public ResponseEntity<AppointmentResponse> book(@Valid @RequestBody BookAppointmentRequest request,
                                                    @AuthenticationPrincipal Jwt jwt) {
        AppointmentResponse booked = AppointmentResponse.from(appointments.book(Long.parseLong(jwt.getSubject()),
            request.patientId(), request.providerId(), request.slotStart(), request.reason()));
        return ResponseEntity.created(URI.create("/api/appointments/" + booked.appointmentId()))
            .header(HttpHeaders.CACHE_CONTROL, "no-store")
            .body(booked);
    }

    @GetMapping("/{appointmentId}")
    @SchedulingViewer
    public ResponseEntity<AppointmentResponse> get(@PathVariable long appointmentId) {
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store")
            .body(AppointmentResponse.from(appointments.get(appointmentId)));
    }

    @PostMapping("/{appointmentId}/reschedule")
    @SchedulingStaff
    public ResponseEntity<AppointmentResponse> reschedule(@PathVariable long appointmentId,
                                                          @Valid @RequestBody RescheduleAppointmentRequest request,
                                                          @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store")
            .body(AppointmentResponse.from(appointments.reschedule(Long.parseLong(jwt.getSubject()), appointmentId,
                request.version(), request.slotStart())));
    }

    @PostMapping("/{appointmentId}/cancel")
    @SchedulingStaff
    public ResponseEntity<AppointmentResponse> cancel(@PathVariable long appointmentId,
                                                      @Valid @RequestBody CancelAppointmentRequest request,
                                                      @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store")
            .body(AppointmentResponse.from(appointments.cancel(Long.parseLong(jwt.getSubject()), appointmentId,
                request.version(), request.reason())));
    }

    @PostMapping("/{appointmentId}/check-in")
    @SchedulingStaff
    public ResponseEntity<CheckInResponse> checkIn(@PathVariable long appointmentId,
                                                   @Valid @RequestBody CheckInRequest request,
                                                   @AuthenticationPrincipal Jwt jwt) {
        CheckInResult result = appointments.checkIn(Long.parseLong(jwt.getSubject()), appointmentId, request.version());
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store").body(CheckInResponse.from(result));
    }
}