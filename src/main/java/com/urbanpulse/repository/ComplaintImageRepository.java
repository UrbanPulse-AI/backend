package com.urbanpulse.repository;

import com.urbanpulse.model.ComplaintImage;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ComplaintImageRepository extends JpaRepository<ComplaintImage, Long> {

    List<ComplaintImage> findByComplaintIdOrderByUploadedAtAscIdAsc(Long complaintId);

    long countByComplaintId(Long complaintId);

    Optional<ComplaintImage> findByStoredName(String storedName);
}
