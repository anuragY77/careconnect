package com.careconnect.clinical.repository;

import java.util.Optional;

import com.careconnect.clinical.domain.ClinicalNote;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ClinicalNoteRepository extends JpaRepository<ClinicalNote, Long> {

    Optional<ClinicalNote> findByEncounterId(Long encounterId);
}