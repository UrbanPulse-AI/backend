package com.urbanpulse.repository;

import com.urbanpulse.model.StatusHistoryEntry;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface StatusHistoryRepository extends JpaRepository<StatusHistoryEntry, Long> {

    /** Oldest first, so the list reads as the complaint's story. */
    List<StatusHistoryEntry> findByComplaintIdOrderByChangedAtAscIdAsc(Long complaintId);
}
