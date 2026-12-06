package com.exportautomation.repository;

import com.exportautomation.entity.CampaignRecipientExclusion;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

@Repository
public interface CampaignRecipientExclusionRepository extends JpaRepository<CampaignRecipientExclusion, Long> {

    boolean existsByCampaignIdAndBuyerIdAndUserId(Long campaignId, Long buyerId, Long userId);

    @Query("SELECT e.buyerId FROM CampaignRecipientExclusion e WHERE e.campaignId = :campaignId AND e.userId = :userId")
    List<Long> findBuyerIdsByCampaignIdAndUserId(@Param("campaignId") Long campaignId, @Param("userId") Long userId);

    @Query("SELECT e.buyerId FROM CampaignRecipientExclusion e WHERE e.campaignId = :campaignId AND e.userId = :userId AND e.buyerId IN :buyerIds")
    List<Long> findBuyerIdsByCampaignIdAndUserIdAndBuyerIdIn(@Param("campaignId") Long campaignId,
                                                             @Param("userId") Long userId,
                                                             @Param("buyerIds") Collection<Long> buyerIds);

    @Modifying
    @Query("DELETE FROM CampaignRecipientExclusion e WHERE e.campaignId = :campaignId AND e.userId = :userId")
    void deleteByCampaignIdAndUserId(@Param("campaignId") Long campaignId, @Param("userId") Long userId);

    @Modifying
    @Query("DELETE FROM CampaignRecipientExclusion e WHERE e.buyerId = :buyerId AND e.userId = :userId")
    void deleteByBuyerIdAndUserId(@Param("buyerId") Long buyerId, @Param("userId") Long userId);
}
