package com.careconnect.clinical.repository;

import java.util.Optional;

import com.careconnect.clinical.domain.Encounter;

import org.springframework.data.jpa.repository.JpaRepository;

public interface EncounterRepository extends JpaRepository<Encounter, Long> {

    Optional<Encounter> findByAppointmentId(Long appointmentId);
}