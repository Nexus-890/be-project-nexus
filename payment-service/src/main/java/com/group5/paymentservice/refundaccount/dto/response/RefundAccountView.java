package com.group5.paymentservice.refundaccount.dto.response;

import java.time.OffsetDateTime;

public record RefundAccountView(String bankCode, String accountLast4, String accountHolderName,
        OffsetDateTime updatedAt) { }
