package com.careconnect.clinical.repository;

import java.util.List;
import java.util.Optional;

import com.careconnect.clinical.domain.Diagnosis;
import com.careconnect.clinical.domain.DiagnosisStatus;

import org.springframework.data.jpa.repository.JpaRepository;

public interface DiagnosisRepository extends JpaRepository<Diagnosis, Long> {

    List<Diagnosis> findByEncounterIdOrderByRecordedAtAscIdAsc(Long encounterId);

    Optional<Diagnosis> findByIdAndEncounterId(Long id, Long encounterId);

    boolean existsByEncounterIdAndIcd10CodeAndStatus(Long encounterId, String icd10Code, DiagnosisStatus status);

    boolean existsByEncounterIdAndStatusAndPrimaryDiagnosis(Long encounterId, DiagnosisStatus status,
                                                            boolean primaryDiagnosis);
}