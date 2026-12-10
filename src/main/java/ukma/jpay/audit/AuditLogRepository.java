package ukma.jpay.audit;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface AuditLogRepository extends JpaRepository<AuditLogEntity, Long>,
        JpaSpecificationExecutor<AuditLogEntity> {

    @Query("select distinct a.action from AuditLogEntity a order by a.action")
    List<String> findDistinctActions();

    @Query("select distinct a.username from AuditLogEntity a order by a.username")
    List<String> findDistinctUsernames();
}
