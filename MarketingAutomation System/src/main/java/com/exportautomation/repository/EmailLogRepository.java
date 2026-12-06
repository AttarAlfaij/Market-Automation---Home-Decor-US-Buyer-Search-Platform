package com.exportautomation.repository;

import com.exportautomation.entity.EmailLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

@Repository
public interface EmailLogRepository extends JpaRepository<EmailLog, Long> {

    boolean existsByBuyerIdAndCampaignIdAndStatusAndUserId(Long buyerId, Long campaignId, String status, Long userId);

    boolean existsByBuyerIdAndStatusAndUserId(Long buyerId, String status, Long userId);

    @Query("SELECT e FROM EmailLog e WHERE e.userId = :userId AND e.status = 'SENT' AND e.buyerId IS NOT NULL")
    List<EmailLog> findSentBuyerLogsByUserId(@Param("userId") Long userId);

    long countByUserIdAndStatus(Long userId, String status);

    @Query("SELECT COUNT(e) FROM EmailLog e WHERE e.userId = :userId AND e.sentAt >= :start AND e.sentAt < :end AND e.status = :status")
    long countSentAtBetweenAndStatusAndUserId(@Param("userId") Long userId,
                                              @Param("start") LocalDateTime start,
                                              @Param("end") LocalDateTime end,
                                              @Param("status") String status);

    @Query("SELECT e.status AS status, COUNT(e) AS cnt FROM EmailLog e WHERE e.userId = :userId GROUP BY e.status ORDER BY cnt DESC")
    List<StatusCountRow> countGroupedByStatusByUserId(@Param("userId") Long userId);

    @Query("SELECT e.status AS status, COUNT(e) AS cnt FROM EmailLog e "
           + "WHERE e.userId = :userId AND e.sentAt >= :start AND e.sentAt < :end "
           + "GROUP BY e.status ORDER BY cnt DESC")
    List<StatusCountRow> countGroupedByStatusBetweenAndUserId(@Param("userId") Long userId,
                                                              @Param("start") LocalDateTime start,
                                                              @Param("end") LocalDateTime end);

    @Modifying
    @Query("DELETE FROM EmailLog e WHERE e.campaignId = :campaignId AND e.userId = :userId")
    void deleteByCampaignIdAndUserId(@Param("campaignId") Long campaignId, @Param("userId") Long userId);

    /** Row of the grouped status-count queries above (status -> number of email logs). */
    interface StatusCountRow {
        String getStatus();
        long getCnt();
    }
}
