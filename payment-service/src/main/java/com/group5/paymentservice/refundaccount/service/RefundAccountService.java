package com.group5.paymentservice.refundaccount.service;

import com.group5.common_core.exception.DomainException;
import com.group5.common_security.CurrentUser;
import com.group5.paymentservice.payout.qr.VietQrPayoutEncoder;
import com.group5.paymentservice.refundaccount.dto.request.RefundAccountRequest;
import com.group5.paymentservice.refundaccount.dto.response.RefundAccountView;
import com.group5.paymentservice.refundaccount.repository.RefundAccountRepository;
import com.group5.paymentservice.sellerbank.security.BankAccountCipher;
import com.group5.paymentservice.shared.exception.PaymentErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class RefundAccountService {
    private final RefundAccountRepository accounts;
    private final BankAccountCipher cipher;

    @Transactional(readOnly = true)
    public RefundAccountView mine(CurrentUser user) {
        return accounts.find(buyer(user).id()).orElse(null);
    }

    @Transactional
    public RefundAccountView save(CurrentUser user, RefundAccountRequest request) {
        CurrentUser buyer = buyer(user);
        validate(request);
        String number = request.accountNumber();
        String encrypted = accounts.encryptedNumber(buyer.id())
                .filter(stored -> cipher.decryptRefundAccount(stored).equals(number))
                .orElseGet(() -> cipher.encryptRefundAccount(number));
        accounts.upsert(buyer.id(), request.bankCode(), encrypted, number.substring(number.length() - 4),
                request.accountHolderName().trim());
        return accounts.find(buyer.id()).orElseThrow();
    }

    private static void validate(RefundAccountRequest request) {
        if (request == null
                || !VietQrPayoutEncoder.supportsBank(request.bankCode())
                || request.accountNumber() == null
                || !request.accountNumber().matches("[0-9]{4,25}")
                || request.accountHolderName() == null
                || request.accountHolderName().trim().isEmpty()
                || request.accountHolderName().trim().length() > 100
                || request.accountHolderName().codePoints().anyMatch(Character::isISOControl))
            throw new DomainException(PaymentErrorCode.REFUND_ACCOUNT_INVALID);
    }

    private static CurrentUser buyer(CurrentUser user) {
        if (user == null || user.id() == null) throw new DomainException(PaymentErrorCode.UNAUTHENTICATED);
        return user;
    }
}
