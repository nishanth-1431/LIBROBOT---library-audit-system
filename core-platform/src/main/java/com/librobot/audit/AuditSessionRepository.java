package com.librobot.audit;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Spring Data JPA repository for AuditSession entities.
 * All custom lookups enforce tenant scoping via tenantId.
 */
@Repository
public interface AuditSessionRepository extends JpaRepository<AuditSession, String> {

    Optional<AuditSession> findByIdAndTenantId(String id, String tenantId);

    List<AuditSession> findAllByTenantIdOrderByStartedAtDesc(String tenantId);

    Optional<AuditSession> findTopByTenantIdOrderByStartedAtDesc(String tenantId);

    long countByTenantIdAndStatus(String tenantId, AuditSessionStatus status);
}
