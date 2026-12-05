package ukma.jpay.payments.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ukma.jpay.payments.persistence.CheckoutSessionEntity;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CheckoutSessionRepository extends JpaRepository<CheckoutSessionEntity, UUID> {

    @Modifying(flushAutomatically = true)
    @Query("delete from CheckoutSessionEntity s where s.payment.id = :paymentId")
    void deleteByPaymentId(@Param("paymentId") UUID paymentId);

    @Query("""
            select s from CheckoutSessionEntity s
            join fetch s.payment p
            left join fetch p.merchant
            join fetch p.provider
            where s.token = :token
            """)
    Optional<CheckoutSessionEntity> findWithPaymentByToken(@Param("token") String token);

    /**
     * Locks the session row until the transaction ends, so two clicks on "Pay" are handled one after the other
     * and the second one sees the payment already done.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from CheckoutSessionEntity s where s.token = :token")
    Optional<CheckoutSessionEntity> findForUpdateByToken(@Param("token") String token);

    @Query("""
            select s from CheckoutSessionEntity s
            join fetch s.payment p
            left join fetch p.merchant
            join fetch p.provider
            where p.id = :paymentId
            """)
    Optional<CheckoutSessionEntity> findWithPaymentByPaymentId(@Param("paymentId") UUID paymentId);

    @Query("""
            select s from CheckoutSessionEntity s
            join fetch s.payment p
            left join fetch p.merchant
            join fetch p.provider
            where p.id in :paymentIds
            """)
    List<CheckoutSessionEntity> findWithPaymentByPaymentIdIn(@Param("paymentIds") Collection<UUID> paymentIds);
}
