package com.careconnect.patient.service;

import java.util.Optional;

import com.careconnect.patient.domain.PatientStatus;
import com.careconnect.patient.repository.PatientRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PatientDirectory {

    private final PatientRepository patients;

    public PatientDirectory(PatientRepository patients) {
        this.patients = patients;
    }

    @Transactional(readOnly = true)
    public Optional<PatientRef> find(long patientId) {
        return patients.findById(patientId)
            .map(p -> new PatientRef(p.getId(), p.getStatus() == PatientStatus.ACTIVE));
    }
}
