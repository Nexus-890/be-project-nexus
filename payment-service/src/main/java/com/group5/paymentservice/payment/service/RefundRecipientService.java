package com.group5.paymentservice.payment.service;

import com.group5.common_core.exception.DomainException;
import com.group5.paymentservice.payment.dto.response.RefundRecipientView;
import com.group5.paymentservice.payment.dto.response.RefundView;
import com.group5.paymentservice.payout.qr.PayoutQrEncoder;
import com.group5.paymentservice.sellerbank.security.BankAccountCipher;
import com.group5.paymentservice.shared.exception.PaymentErrorCode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
public class RefundRecipientService {
    private static final String RECIPIENT = """
            SELECT r.id, r.status::text AS status, r.amount, r.recipient_bank_code IS NOT NULL AS locked,
                   COALESCE(r.recipient_bank_code, a.bank_code) AS bank_code,
                   COALESCE(r.recipient_account_encrypted, a.account_number_encrypted) AS account_encrypted,
                   COALESCE(r.recipient_account_last4, a.account_last4) AS account_last4,
                   COALESCE(r.recipient_holder_name, a.account_holder_name) AS holder_name
            FROM refunds r
            JOIN payment_instructions i ON i.order_id = r.order_id
            LEFT JOIN buyer_refund_accounts a ON a.buyer_id = i.buyer_id AND r.status = 'REQUESTED'
            """;

    private final JdbcTemplate jdbc;
    private final BankAccountCipher cipher;
    private final PayoutQrEncoder qr;

    public RefundRecipientService(JdbcTemplate jdbc, BankAccountCipher cipher, PayoutQrEncoder qr) {
        this.jdbc = jdbc;
        this.cipher = cipher;
        this.qr = qr;
    }

    @Transactional(readOnly = true)
    public List<RefundView> withRecipients(List<RefundView> views) {
        if (views.isEmpty()) return views;
        Map<UUID, RefundRecipientView> recipients = new HashMap<>();
        jdbc.query(RECIPIENT + " WHERE r.id = ANY (?)", row -> {
            if (row.getString("bank_code") != null) {
                recipients.put(row.getObject("id", UUID.class), new RefundRecipientView(row.getString("bank_code"),
                        row.getString("account_last4"), row.getString("holder_name"), row.getBoolean("locked")));
            }
        }, (Object) views.stream().map(RefundView::refundId).toArray(UUID[]::new));
        return views.stream().map(view -> view.withRecipient(recipients.get(view.refundId()))).toList();
    }

    public RefundView withRecipient(RefundView view) {
        return withRecipients(List.of(view)).getFirst();
    }

    @Transactional(readOnly = true)
    public byte[] transferQr(UUID refundId) {
        Recipient recipient = jdbc.query(RECIPIENT + " WHERE r.id = ?", (row, number) -> new Recipient(
                        row.getString("status"), row.getBigDecimal("amount"), row.getString("bank_code"),
                        row.getString("account_encrypted")), refundId)
                .stream().findFirst()
                .orElseThrow(() -> new DomainException(PaymentErrorCode.REFUND_NOT_FOUND));
        if (!"REQUESTED".equals(recipient.status())) throw new DomainException(PaymentErrorCode.REFUND_COMPLETED);
        if (recipient.bankCode() == null) throw new DomainException(PaymentErrorCode.REFUND_RECIPIENT_MISSING);
        String reference = "NEXUS RF " + refundId.toString().substring(0, 8).toUpperCase(Locale.ROOT);
        return qr.encode(recipient.bankCode(), cipher.decryptRefundAccount(recipient.encrypted()),
                recipient.amount(), reference);
    }

    void lockRecipient(UUID refundId) {
        jdbc.update("""
                UPDATE refunds r SET recipient_bank_code = a.bank_code,
                    recipient_account_encrypted = a.account_number_encrypted,
                    recipient_account_last4 = a.account_last4, recipient_holder_name = a.account_holder_name
                FROM payment_instructions i JOIN buyer_refund_accounts a ON a.buyer_id = i.buyer_id
                WHERE r.id = ? AND i.order_id = r.order_id AND r.recipient_bank_code IS NULL
                """, refundId);
    }

    private record Recipient(String status, BigDecimal amount, String bankCode, String encrypted) { }
}
