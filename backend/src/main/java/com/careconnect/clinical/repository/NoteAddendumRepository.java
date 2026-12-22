package com.careconnect.clinical.repository;

import java.util.List;

import com.careconnect.clinical.domain.NoteAddendum;

import org.springframework.data.jpa.repository.JpaRepository;

public interface NoteAddendumRepository extends JpaRepository<NoteAddendum, Long> {

    List<NoteAddendum> findByNoteIdOrderByCreatedAtAscIdAsc(Long noteId);
}