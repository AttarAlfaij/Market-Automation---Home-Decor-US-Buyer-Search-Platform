package com.exportautomation.repository;

import com.exportautomation.entity.Buyer;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Repository
public interface BuyerRepository extends JpaRepository<Buyer, Long> {

    List<Buyer> findByUserId(Long userId);

    Optional<Buyer> findByIdAndUserId(Long id, Long userId);

    List<Buyer> findAllByIdInAndUserId(Collection<Long> ids, Long userId);

    Optional<Buyer> findByEmailIgnoreCase(String email);

    Optional<Buyer> findByEmailIgnoreCaseAndUserId(String email, Long userId);

    boolean existsByEmailIgnoreCase(String email);

    boolean existsByEmailIgnoreCaseAndUserId(String email, Long userId);

    boolean existsByEmailIgnoreCaseAndIdNot(String email, Long id);

    boolean existsByEmailIgnoreCaseAndIdNotAndUserId(String email, Long id, Long userId);

    @Query("SELECT b FROM Buyer b WHERE b.userId = :userId AND (" +
            "LOWER(b.buyerName) LIKE LOWER(CONCAT('%', :keyword, '%')) OR " +
            "LOWER(b.companyName) LIKE LOWER(CONCAT('%', :keyword, '%')) OR " +
            "LOWER(b.email) LIKE LOWER(CONCAT('%', :keyword, '%')) OR " +
            "LOWER(b.country) LIKE LOWER(CONCAT('%', :keyword, '%')) OR " +
            "LOWER(b.state) LIKE LOWER(CONCAT('%', :keyword, '%')) OR " +
            "LOWER(b.city) LIKE LOWER(CONCAT('%', :keyword, '%')) OR " +
            "LOWER(b.location) LIKE LOWER(CONCAT('%', :keyword, '%')) OR " +
            "LOWER(b.productName) LIKE LOWER(CONCAT('%', :keyword, '%')) OR " +
            "LOWER(b.sourcePlatform) LIKE LOWER(CONCAT('%', :keyword, '%')) OR " +
            "LOWER(b.businessType) LIKE LOWER(CONCAT('%', :keyword, '%')))")
    List<Buyer> searchByKeywordAndUserId(@Param("userId") Long userId, @Param("keyword") String keyword);

    List<Buyer> findByUserIdAndCountryIgnoreCase(Long userId, String country);

    List<Buyer> findByUserIdAndClassificationIgnoreCase(Long userId, String classification);

    List<Buyer> findByUserIdAndEmailStatusIgnoreCase(Long userId, String emailStatus);

    List<Buyer> findByUserIdAndSourcePlatformIgnoreCase(Long userId, String sourcePlatform);

    List<Buyer> findByUserIdAndBusinessTypeIgnoreCase(Long userId, String businessType);

    List<Buyer> findByUserIdAndProductNameIgnoreCase(Long userId, String productName);

    List<Buyer> findByUserIdAndClassificationIsNull(Long userId);

    @Query("SELECT b.website FROM Buyer b WHERE b.userId = :userId AND b.website IS NOT NULL")
    Set<String> findWebsiteValuesByUserId(@Param("userId") Long userId);

    @Query("SELECT b.email FROM Buyer b WHERE b.userId = :userId AND b.email IS NOT NULL")
    Set<String> findEmailValuesByUserId(@Param("userId") Long userId);

    @Query("SELECT b.website FROM Buyer b WHERE b.userId = :userId AND (b.website LIKE '%linkedin.com%' OR b.website LIKE '%facebook.com%')")
    Set<String> findSocialWebsiteValuesByUserId(@Param("userId") Long userId);

    @Query("SELECT COUNT(b) FROM Buyer b WHERE b.userId = :userId AND b.email IS NOT NULL AND (b.emailStatus IS NULL OR b.emailStatus <> 'CONTACTED')")
    long countPendingContactableByUserId(@Param("userId") Long userId);
}
