package com.librobot.inventory;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Spring Data JPA repository for Shelf entities.
 * Scoped by tenantId for department-to-shelf lookups and shelf inventory mapping.
 */
@Repository
public interface ShelfRepository extends JpaRepository<Shelf, Long> {

    Optional<Shelf> findByTenantIdAndCode(String tenantId, String code);

    Optional<Shelf> findByTenantIdAndDepartmentIgnoreCase(String tenantId, String department);

    List<Shelf> findAllByTenantId(String tenantId);

    boolean existsByTenantIdAndCode(String tenantId, String code);

    long countByTenantId(String tenantId);
}
