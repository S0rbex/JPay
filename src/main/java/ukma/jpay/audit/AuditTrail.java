package ukma.jpay.audit;

import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/** Reading the audit log: what the admin panel's audit page and overview show. */
@Service
@Transactional(readOnly = true)
public class AuditTrail {

    /** Records per page of the audit log. */
    public static final int PAGE_SIZE = 50;

    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("occurredAt"), Sort.Order.desc("id"));

    private final AuditLogRepository repository;

    public AuditTrail(AuditLogRepository repository) {
        this.repository = repository;
    }

    /** One page of the records that match the filter, newest first. A page below zero is the first page. */
    public Page<AuditEntry> search(AuditFilter filter, int page) {
        return repository.findAll(matching(filter), PageRequest.of(Math.max(page, 0), PAGE_SIZE, NEWEST_FIRST))
                .map(AuditEntry::of);
    }

    /** The latest {@code limit} records, newest first. */
    public List<AuditEntry> recent(int limit) {
        return repository.findAll(PageRequest.of(0, limit, NEWEST_FIRST)).map(AuditEntry::of).getContent();
    }

    /** Every action code that has records, in alphabetical order. */
    public List<String> actions() {
        return repository.findDistinctActions();
    }

    /** Everyone who has records, in alphabetical order. */
    public List<String> usernames() {
        return repository.findDistinctUsernames();
    }

    private static Specification<AuditLogEntity> matching(AuditFilter filter) {
        return (root, query, builder) -> {
            List<Predicate> conditions = new ArrayList<>();
            if (filter.action() != null) {
                conditions.add(builder.equal(root.get("action"), filter.action()));
            }
            if (filter.username() != null) {
                conditions.add(builder.equal(root.get("username"), filter.username()));
            }
            if (filter.failedOnly()) {
                conditions.add(builder.isTrue(root.get("exceptionThrown")));
            }
            return builder.and(conditions.toArray(Predicate[]::new));
        };
    }
}
