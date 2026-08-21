package com.urbanpulse.repository;

import com.urbanpulse.model.Complaint;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * Spring Data JPA repository for {@link Complaint}.
 * CRUD and pagination come for free from JpaRepository.
 */
@Repository
public interface ComplaintRepository extends JpaRepository<Complaint, Long> {
}
