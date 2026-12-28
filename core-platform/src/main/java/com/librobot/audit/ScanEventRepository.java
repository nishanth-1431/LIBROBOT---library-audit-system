package com.librobot.audit;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Spring Data JPA repository for ScanEvent entities.
 * All session queries filter by tenantId to preserve multi-tenant boundaries.
 */
@Repository
public interface ScanEventRepository extends JpaRepository<ScanEvent, Long> {

    Optional<ScanEvent> findByTenantIdAndEventId(String tenantId, String eventId);

    boolean existsByTenantIdAndEventId(String tenantId, String eventId);

    boolean existsByTenantIdAndSessionIdAndBarcode(String tenantId, String sessionId, String barcode);

    @Query("SELECT DISTINCT e.barcode FROM ScanEvent e WHERE e.tenantId = :tenantId AND e.sessionId = :sessionId")
    List<String> findDistinctBarcodesByTenantIdAndSessionId(
            @Param("tenantId") String tenantId,
            @Param("sessionId") String sessionId
    );

    @Modifying
    @Query("DELETE FROM ScanEvent e WHERE e.tenantId = :tenantId AND e.sessionId = :sessionId")
    int deleteByTenantIdAndSessionId(
            @Param("tenantId") String tenantId,
            @Param("sessionId") String sessionId
    );

    long countByTenantIdAndSessionId(String tenantId, String sessionId);

    long countByTenantId(String tenantId);

    @Query("SELECT COUNT(DISTINCT e.barcode) FROM ScanEvent e WHERE e.tenantId = :tenantId AND e.sessionId = :sessionId")
    long countDistinctBarcodesByTenantIdAndSessionId(
            @Param("tenantId") String tenantId,
            @Param("sessionId") String sessionId
    );
}
