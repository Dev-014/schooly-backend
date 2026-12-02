package com.school.erp.repository.auth;

import com.school.erp.entity.auth.AuthSession;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface AuthSessionRepository extends JpaRepository<AuthSession, Long> {

    Optional<AuthSession> findFirstByAccessTokenOrderByIdDesc(String accessToken);

    Optional<AuthSession> findFirstByRefreshTokenOrderByIdDesc(String refreshToken);

    default Optional<AuthSession> findByAccessToken(String accessToken) {
        return findFirstByAccessTokenOrderByIdDesc(accessToken);
    }

    default Optional<AuthSession> findByRefreshToken(String refreshToken) {
        return findFirstByRefreshTokenOrderByIdDesc(refreshToken);
    }

    void deleteByAccessToken(String accessToken);

    void deleteByUserId(Long userId);
}
