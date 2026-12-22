package com.careconnect.clinical.api;

import java.net.URI;
import java.util.List;

import com.careconnect.clinical.service.NoteAddendumService;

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
@RequestMapping("/api/encounters/{encounterId}/note/addenda")
public class NoteAddendumController {

    private final NoteAddendumService addenda;

    public NoteAddendumController(NoteAddendumService addenda) {
        this.addenda = addenda;
    }

    @PostMapping
    @DoctorOnly
    public ResponseEntity<NoteAddendumResponse> add(@PathVariable long encounterId,
                                                    @Valid @RequestBody AddAddendumRequest request,
                                                    @AuthenticationPrincipal Jwt jwt) {
        NoteAddendumResponse created = NoteAddendumResponse.from(
            addenda.add(Long.parseLong(jwt.getSubject()), encounterId, request.body()));
        return ResponseEntity.created(URI.create("/api/encounters/" + encounterId + "/note/addenda"))
            .header(HttpHeaders.CACHE_CONTROL, "no-store")
            .body(created);
    }

    @GetMapping
    @ClinicalStaff
    public ResponseEntity<List<NoteAddendumResponse>> list(@PathVariable long encounterId) {
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store")
            .body(addenda.list(encounterId).stream().map(NoteAddendumResponse::from).toList());
    }
}