package ukma.jpay.analysis.persistence;

import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import ukma.jpay.analysis.domain.AnalysisStatus;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public interface ImageAnalysisRepository
        extends JpaRepository<ImageAnalysisEntity, UUID>, JpaSpecificationExecutor<ImageAnalysisEntity> {

    /**
     * History filter: every argument is optional, a {@code null} one does not narrow the result.
     */
    static Specification<ImageAnalysisEntity> matching(AnalysisStatus status, String contentType) {
        List<Specification<ImageAnalysisEntity>> conditions = new ArrayList<>();
        if (status != null) {
            conditions.add((root, query, cb) -> cb.equal(root.get("status"), status));
        }
        if (contentType != null && !contentType.isBlank()) {
            conditions.add((root, query, cb) -> cb.equal(root.get("contentType"), contentType.trim()));
        }
        return conditions.isEmpty() ? Specification.unrestricted() : Specification.allOf(conditions);
    }
}
