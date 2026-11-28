package ukma.jpay.audit;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AuditLogRepository extends JpaRepository<AuditLogEntity, Long> {

    List<AuditLogEntity> findByActionOrderByIdAsc(String action);

    List<AuditLogEntity> findByUsernameOrderByIdAsc(String username);

    List<AuditLogEntity> findByExceptionThrownTrueOrderByIdAsc();
}
