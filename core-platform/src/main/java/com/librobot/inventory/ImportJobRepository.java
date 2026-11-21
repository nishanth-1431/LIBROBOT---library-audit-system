package com.librobot.inventory;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Spring Data JPA repository for ImportJob entities.
 * Tracks batch Excel/CSV import history, status, and backup snapshot references.
 */
@Repository
public interface ImportJobRepository extends JpaRepository<ImportJob, String> {

    Optional<ImportJob> findTopByTenantIdOrderByCreatedAtDesc(String tenantId);

    Optional<ImportJob> findByIdAndTenantId(String id, String tenantId);

    List<ImportJob> findAllByTenantIdOrderByCreatedAtDesc(String tenantId);
}
