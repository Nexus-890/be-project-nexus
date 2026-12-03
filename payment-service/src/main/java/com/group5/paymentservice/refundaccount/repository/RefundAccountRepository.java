package com.group5.paymentservice.refundaccount.repository;

import com.group5.paymentservice.refundaccount.dto.response.RefundAccountView;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class RefundAccountRepository {
    private final JdbcTemplate jdbc;

    public Optional<RefundAccountView> find(UUID buyerId) {
        return jdbc.query("SELECT * FROM buyer_refund_accounts WHERE buyer_id=?", RefundAccountRepository::view, buyerId)
                .stream().findFirst();
    }

    public Optional<String> encryptedNumber(UUID buyerId) {
        return jdbc.queryForList("SELECT account_number_encrypted FROM buyer_refund_accounts WHERE buyer_id=? FOR UPDATE",
                String.class, buyerId).stream().findFirst();
    }

    public void upsert(UUID buyerId, String bankCode, String encrypted, String last4, String holder) {
        jdbc.update("""
                INSERT INTO buyer_refund_accounts (buyer_id, bank_code, account_number_encrypted, account_last4,
                                                   account_holder_name)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (buyer_id) DO UPDATE SET bank_code=EXCLUDED.bank_code,
                    account_number_encrypted=EXCLUDED.account_number_encrypted,
                    account_last4=EXCLUDED.account_last4, account_holder_name=EXCLUDED.account_holder_name,
                    version=buyer_refund_accounts.version+1, updated_at=now()
                """, buyerId, bankCode, encrypted, last4, holder);
    }

    private static RefundAccountView view(ResultSet row, int number) throws SQLException {
        return new RefundAccountView(row.getString("bank_code"), row.getString("account_last4"),
                row.getString("account_holder_name"), row.getObject("updated_at", OffsetDateTime.class));
    }
}
