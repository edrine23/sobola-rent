package com.sobolarent.legal.domain;

import com.sobolarent.legal.LegalDocumentType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LegalDocumentRepository extends JpaRepository<LegalDocument, UUID> {

    /** Published versions whose date has come, newest first: the first is the one in force. */
    @Query("""
            select d from LegalDocument d
             where d.documentType = :type and d.locale = :locale
               and d.status = com.sobolarent.legal.domain.DocumentStatus.PUBLISHED and d.effectiveAt <= :now
             order by d.versionNo desc
            """)
    List<LegalDocument> findInForce(
            @Param("type") LegalDocumentType type,
            @Param("locale") String locale,
            @Param("now") Instant now,
            Limit limit);

    /** Published but not in force yet, soonest first. */
    @Query("""
            select d from LegalDocument d
             where d.documentType = :type and d.locale = :locale
               and d.status = com.sobolarent.legal.domain.DocumentStatus.PUBLISHED and d.effectiveAt > :now
             order by d.versionNo
            """)
    List<LegalDocument> findUpcoming(
            @Param("type") LegalDocumentType type,
            @Param("locale") String locale,
            @Param("now") Instant now,
            Limit limit);

    /** The newest material version in force: what everyone must have accepted. */
    @Query("""
            select max(d.versionNo) from LegalDocument d
             where d.documentType = :type and d.locale = :locale
               and d.status = com.sobolarent.legal.domain.DocumentStatus.PUBLISHED
               and d.material = true and d.effectiveAt <= :now
            """)
    Optional<Integer> findRequiredVersion(
            @Param("type") LegalDocumentType type, @Param("locale") String locale, @Param("now") Instant now);

    @Query("select max(d.versionNo) from LegalDocument d where d.documentType = :type and d.locale = :locale")
    Optional<Integer> findHighestVersion(@Param("type") LegalDocumentType type, @Param("locale") String locale);

    Optional<LegalDocument> findByDocumentTypeAndLocaleAndVersionNo(
            LegalDocumentType type, String locale, Integer versionNo);

    @Query("""
            select d from LegalDocument d
             where d.documentType = :type and d.locale = :locale
               and d.status = com.sobolarent.legal.domain.DocumentStatus.DRAFT
            """)
    Optional<LegalDocument> findDraft(@Param("type") LegalDocumentType type, @Param("locale") String locale);

    /** Every published version, newest first. */
    @Query("""
            select d from LegalDocument d
             where d.documentType = :type and d.locale = :locale
               and d.status = com.sobolarent.legal.domain.DocumentStatus.PUBLISHED
             order by d.versionNo desc
            """)
    List<LegalDocument> findHistory(@Param("type") LegalDocumentType type, @Param("locale") String locale);

    boolean existsByDocumentTypeAndStatus(LegalDocumentType type, DocumentStatus status);

    /** Material versions whose members are still being told, oldest first. */
    @Query("""
            select d.id from LegalDocument d
             where d.status = com.sobolarent.legal.domain.DocumentStatus.PUBLISHED
               and d.material = true and d.noticesCompletedAt is null
             order by d.publishedAt
            """)
    List<UUID> findIdsWithNoticesPending();
}
