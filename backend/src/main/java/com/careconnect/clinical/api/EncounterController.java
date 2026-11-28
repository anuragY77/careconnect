package com.careconnect.clinical.api;

import com.careconnect.clinical.service.EncounterService;

import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/encounters")
public class EncounterController {

    private final EncounterService encounters;

    public EncounterController(EncounterService encounters) {
        this.encounters = encounters;
    }

    @GetMapping("/{encounterId}")
    @ClinicalStaff
    public ResponseEntity<EncounterResponse> get(@PathVariable long encounterId) {
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store")
            .body(EncounterResponse.from(encounters.get(encounterId)));
    }
}