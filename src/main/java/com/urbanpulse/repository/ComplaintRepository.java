package com.urbanpulse.repository;

import com.urbanpulse.model.Complaint;
import com.urbanpulse.model.Status;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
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

    /** Every escalated complaint, most recently escalated first. */
    List<Complaint> findByEscalatedAtIsNotNullOrderByEscalatedAtDesc();
}
