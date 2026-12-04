package com.urbanpulse.repository;

import com.urbanpulse.model.ComplaintFeedback;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ComplaintFeedbackRepository extends JpaRepository<ComplaintFeedback, Long> {

    List<ComplaintFeedback> findByComplaintIdOrderByCreatedAtAscIdAsc(Long complaintId);

    boolean existsByComplaintIdAndCycle(Long complaintId, int cycle);

    /** Average rating over all feedback, or null when there is none. */
    @Query("select avg(f.rating) from ComplaintFeedback f")
    Double averageRating();
}
