package com.legatio.wallet.user;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface UserRepository extends JpaRepository<User, String> {

    Optional<User> findByEmail(String email);

    boolean existsByEmail(String email);

    @Query("select u from User u where u.id = :id and u.business.id = :businessId")
    Optional<User> findByIdAndBusinessId(@Param("id") String id, @Param("businessId") String businessId);
}
