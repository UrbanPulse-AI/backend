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
import java.util.Optional;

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
    @Query("update Complaint c set c.escalatedAt = :at, c.escalatedTo = :to, c.escalationLevel = 1 "
            + "where c.id = :id and c.escalatedAt is null")
    int markEscalated(@Param("id") Long id, @Param("at") Instant at, @Param("to") String to);

    /**
     * Move a complaint one step up the escalation ladder, only if it is still at
     * {@code from}. Same exactly-once idea as {@link #markEscalated}.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Transactional
    @Query("update Complaint c set c.escalationLevel = :to, c.escalatedAt = :at, c.escalatedTo = :who "
            + "where c.id = :id and c.escalationLevel = :from")
    int raiseEscalation(@Param("id") Long id, @Param("from") int from, @Param("to") int to,
                        @Param("at") Instant at, @Param("who") String who);

    /** Open complaints sitting at one escalation level whose (new) deadline has passed. */
    List<Complaint> findByEscalationLevelAndStatusNotAndSlaDeadlineBefore(int level, Status excluded, Instant now);

    Optional<Complaint> findByTicketId(String ticketId);

    /** Demo data only: give a seeded complaint a memorable ticket id (the column is otherwise never updated). */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Transactional
    @Query("update Complaint c set c.ticketId = :ticketId where c.id = :id")
    int updateTicketId(@Param("id") Long id, @Param("ticketId") String ticketId);

    /** Every escalated complaint, most recently escalated first. */
    List<Complaint> findByEscalatedAtIsNotNullOrderByEscalatedAtDesc();
}
