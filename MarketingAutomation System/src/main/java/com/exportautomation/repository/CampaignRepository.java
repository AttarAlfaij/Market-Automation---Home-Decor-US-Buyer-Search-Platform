package com.exportautomation.repository;

import com.exportautomation.entity.Campaign;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface CampaignRepository extends JpaRepository<Campaign, Long> {

    List<Campaign> findByUserId(Long userId);

    Optional<Campaign> findByIdAndUserId(Long id, Long userId);
}
