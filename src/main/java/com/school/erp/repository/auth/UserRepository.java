package com.school.erp.repository.auth;

import com.school.erp.entity.auth.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByPhone(String phone);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("SELECT u FROM User u WHERE u.phone = :phone")
    Optional<User> findByPhoneForUpdate(String phone);
    Optional<User> findByEmail(String email);

    boolean existsByPhone(String phone);
    boolean existsByEmail(String email);

    java.util.List<User> findByPhoneIn(java.util.Collection<String> phones);
    java.util.List<User> findByEmailIn(java.util.Collection<String> emails);
}
