package sa.uet.digitalwallet_system.adapter.out.persistence.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.domain.Pageable;
import sa.uet.digitalwallet_system.adapter.out.persistence.entity.TransactionJpaEntity;

import java.util.List;
import java.util.Optional;

public interface TransactionRepository extends JpaRepository<TransactionJpaEntity, Long> {

    @Query("""
            SELECT t FROM TransactionJpaEntity t
            WHERE t.sourceWalletId = :walletId OR t.targetWalletId = :walletId
            ORDER BY t.createdAt DESC, t.id DESC
            """)
    List<TransactionJpaEntity> findByWalletId(@Param("walletId") Long walletId, Pageable pageable);

    Optional<TransactionJpaEntity> findByReferenceCode(@Param("referenceCode") String referenceCode);
}
