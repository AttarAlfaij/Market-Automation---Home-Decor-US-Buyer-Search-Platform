package com.exportautomation.repository;

import com.exportautomation.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByLoginEmailIgnoreCase(String loginEmail);

    boolean existsByLoginEmailIgnoreCase(String loginEmail);

    Optional<User> findFirstByLegacyOwnerTrue();

    List<User> findByEnabledTrue();
}
