package ukma.jpay.demoshop;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

interface PlayerRepository extends JpaRepository<PlayerEntity, UUID> {

    /** Locks the player, so two tabs can't spend or credit the same chips at once. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from PlayerEntity p where p.id = :id")
    Optional<PlayerEntity> findForUpdate(@Param("id") UUID id);
}
