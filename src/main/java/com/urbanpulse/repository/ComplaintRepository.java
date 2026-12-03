package com.urbanpulse.repository;

import com.urbanpulse.model.Complaint;
import com.urbanpulse.model.Status;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;

/**
 * Spring Data JPA repository for {@link Complaint}.
 * CRUD comes from JpaRepository; optional-filter listing uses Specifications
 * (portable across H2 and Postgres, unlike nullable JPQL parameters).
 */
@Repository
public interface ComplaintRepository extends JpaRepository<Complaint, Long>, JpaSpecificationExecutor<Complaint> {

    /** Open complaints whose SLA deadline has passed, most overdue first. */
    List<Complaint> findBySlaDeadlineBeforeAndStatusNotOrderBySlaDeadlineAsc(Instant now, Status excluded);

    /** Open, overdue complaints the SLA job has not escalated yet. */
    List<Complaint> findBySlaDeadlineBeforeAndStatusNotAndEscalatedAtIsNull(Instant now, Status excluded);

    /** Complaints filed by one user, newest first. */
    List<Complaint> findByFiledByOrderByCreatedAtDesc(String filedBy);

    /**
     * Escalate one complaint only if nobody has yet. Returns 1 when this call did it,
     * 0 when another run or instance got there first, so two backend instances
     * never escalate (or notify about) the same complaint twice.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Transactional
    @Query("update Complaint c set c.escalatedAt = :at, c.escalatedTo = :to where c.id = :id and c.escalatedAt is null")
    int markEscalated(@Param("id") Long id, @Param("at") Instant at, @Param("to") String to);

    /** Every escalated complaint, most recently escalated first. */
    List<Complaint> findByEscalatedAtIsNotNullOrderByEscalatedAtDesc();
}
