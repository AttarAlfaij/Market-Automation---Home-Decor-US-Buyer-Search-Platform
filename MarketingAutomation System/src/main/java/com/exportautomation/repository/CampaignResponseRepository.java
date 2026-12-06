package com.exportautomation.repository;

import com.exportautomation.entity.CampaignResponse;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

@Repository
public interface CampaignResponseRepository extends JpaRepository<CampaignResponse, Long> {

    List<CampaignResponse> findByUserIdOrderByResponseDateDesc(Long userId);

    boolean existsByUserIdAndMessageId(Long userId, String messageId);

    boolean existsByUserIdAndBuyerIdAndCampaignIdAndEmailAndResponseDateBetween(
            Long userId, Long buyerId, Long campaignId, String email, LocalDateTime start, LocalDateTime end);

    @Query("SELECT COUNT(cr) FROM CampaignResponse cr WHERE cr.userId = :userId")
    long countAllResponsesByUserId(@Param("userId") Long userId);

    @Query("SELECT COUNT(cr) FROM CampaignResponse cr WHERE cr.userId = :userId AND (cr.responseType IS NULL OR LOWER(cr.responseType) <> 'auto_reply')")
    long countGenuineResponsesByUserId(@Param("userId") Long userId);
}
