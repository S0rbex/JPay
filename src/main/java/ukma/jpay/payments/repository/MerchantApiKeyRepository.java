package ukma.jpay.payments.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ukma.jpay.payments.persistence.MerchantApiKeyEntity;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MerchantApiKeyRepository extends JpaRepository<MerchantApiKeyEntity, UUID> {

    @Query("select k from MerchantApiKeyEntity k join fetch k.merchant where k.keyHash = :keyHash")
    Optional<MerchantApiKeyEntity> findWithMerchantByKeyHash(@Param("keyHash") String keyHash);

    Optional<MerchantApiKeyEntity> findByMerchantId(UUID merchantId);

    @Modifying(flushAutomatically = true)
    @Query("delete from MerchantApiKeyEntity k where k.merchant.id = :merchantId")
    void deleteByMerchantId(@Param("merchantId") UUID merchantId);

    @Query("select k from MerchantApiKeyEntity k join fetch k.merchant")
    List<MerchantApiKeyEntity> findAllWithMerchant();
}
