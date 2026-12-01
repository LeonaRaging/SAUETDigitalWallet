package sa.uet.digitalwallet_system.adapter.out.persistence.entity;

import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.time.LocalDateTime;

@Entity
@Table(name = "transactions", indexes = {
        // Lịch sử giao dịch: WHERE source_wallet_id = ? OR target_wallet_id = ? ORDER BY created_at DESC.
        // Tên index trùng với digitalwallet_p1.sql để Hibernate (ddl-auto=update) không tạo bản trùng.
        // Không dùng DESC: MySQL 8.4 không áp dụng index_merge cho index có cột DESC, nên câu OR sẽ quét cả bảng.
        @Index(name = "idx_tx_source_created", columnList = "source_wallet_id, created_at"),
        @Index(name = "idx_tx_target_created", columnList = "target_wallet_id, created_at")
})
@Data
@AllArgsConstructor
@NoArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class TransactionJpaEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    Long id;

    @Column(name = "reference_code", nullable = false, unique = true, length = 36)
    String referenceCode;

    @Column(name = "type", nullable = false, length = 20)
    String type;

    @Column(name = "source_wallet_id")
    Long sourceWalletId;

    @Column(name = "target_wallet_id")
    Long targetWalletId;

    @Column(name = "linked_bank_account_id")
    Long linkedBankAccountId;

    @Column(name = "amount", nullable = false)
    Long amount;

    @Column(name = "description", length = 255)
    String description;

    @Column(name = "created_at", nullable = false, updatable = false)
    LocalDateTime createdAt;
}
