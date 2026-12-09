package ukma.jpay.demoshop;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface ChipPurchaseRepository extends JpaRepository<ChipPurchaseEntity, UUID> {

    Optional<ChipPurchaseEntity> findByPaymentIdAndPlayerId(UUID paymentId, UUID playerId);

    List<ChipPurchaseEntity> findTop20ByPlayerIdAndStateInOrderByCreatedAtDesc(
            UUID playerId, Collection<ChipPurchaseEntity.State> states);
}
