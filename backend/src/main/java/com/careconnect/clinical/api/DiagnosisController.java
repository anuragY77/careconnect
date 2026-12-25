package com.careconnect.clinical.api;

import java.net.URI;
import java.util.List;

import com.careconnect.clinical.service.DiagnosisService;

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
@RequestMapping("/api/encounters/{encounterId}/diagnoses")
public class DiagnosisController {

    private final DiagnosisService diagnoses;

    public DiagnosisController(DiagnosisService diagnoses) {
        this.diagnoses = diagnoses;
    }

    @PostMapping
    @DoctorOnly
    public ResponseEntity<DiagnosisResponse> add(@PathVariable long encounterId,
                                                 @Valid @RequestBody AddDiagnosisRequest request,
                                                 @AuthenticationPrincipal Jwt jwt) {
        DiagnosisResponse created = DiagnosisResponse.from(
            diagnoses.add(Long.parseLong(jwt.getSubject()), encounterId, request.icd10Code(), request.primary()));
        return ResponseEntity.created(URI.create("/api/encounters/" + encounterId + "/diagnoses"))
            .header(HttpHeaders.CACHE_CONTROL, "no-store")
            .body(created);
    }

    @GetMapping
    @ClinicalStaff
    public ResponseEntity<List<DiagnosisResponse>> list(@PathVariable long encounterId) {
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store")
            .body(diagnoses.list(encounterId).stream().map(DiagnosisResponse::from).toList());
    }

    @PostMapping("/{diagnosisId}/remove")
    @DoctorOnly
    public ResponseEntity<DiagnosisResponse> remove(@PathVariable long encounterId, @PathVariable long diagnosisId,
                                                    @Valid @RequestBody RemoveDiagnosisRequest request,
                                                    @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store")
            .body(DiagnosisResponse.from(diagnoses.remove(Long.parseLong(jwt.getSubject()), encounterId,
                diagnosisId, request.version())));
    }
}