package com.qalens.repository;

import com.qalens.domain.ResultAttachment;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Reached only with a result id the service has already loaded within an authorized project. */
public interface ResultAttachmentRepository extends JpaRepository<ResultAttachment, Long> {

    List<ResultAttachment> findByResultIdInOrderByIdAsc(Collection<Long> resultIds);

    Optional<ResultAttachment> findByIdAndResultId(Long id, Long resultId);

    boolean existsByResultIdAndSha256(Long resultId, String sha256);

    long countByResultId(Long resultId);
}
