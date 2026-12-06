package com.exportautomation.repository;

import com.exportautomation.entity.Lead;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface LeadRepository extends JpaRepository<Lead, Long> {

    List<Lead> findByUserIdOrderByCreatedAtDesc(Long userId);

    Optional<Lead> findByIdAndUserId(Long id, Long userId);

    @Query("SELECT COUNT(l) FROM Lead l WHERE l.userId = :userId")
    long countAllLeadsByUserId(@Param("userId") Long userId);
}
