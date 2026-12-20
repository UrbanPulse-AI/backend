package com.urbanpulse.events;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, Long> {

    /** Oldest first: unpublished rows that no relay currently owns. */
    @Query("select e from OutboxEvent e where e.publishedAt is null "
            + "and (e.claimedUntil is null or e.claimedUntil < :now) order by e.id")
    List<OutboxEvent> findClaimable(@Param("now") Instant now, Pageable page);

    /**
     * Takes ownership of a row until {@code until}. Returns 1 if this relay got it,
     * 0 if another relay owns it or it was already sent: the same conditional-UPDATE
     * claim the SLA escalation job uses, so several instances can run the relay.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Transactional
    @Query("update OutboxEvent e set e.claimedUntil = :until, e.attempts = e.attempts + 1 "
            + "where e.id = :id and e.publishedAt is null and (e.claimedUntil is null or e.claimedUntil < :now)")
    int claim(@Param("id") Long id, @Param("now") Instant now, @Param("until") Instant until);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Transactional
    @Query("update OutboxEvent e set e.publishedAt = :at where e.id = :id")
    int markPublished(@Param("id") Long id, @Param("at") Instant at);

    @Modifying
    @Transactional
    @Query("delete from OutboxEvent e where e.publishedAt < :cutoff")
    int deletePublishedBefore(@Param("cutoff") Instant cutoff);

    long countByPublishedAtIsNull();
}
