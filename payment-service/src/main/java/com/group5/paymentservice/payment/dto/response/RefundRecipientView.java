package com.group5.paymentservice.payment.dto.response;

public record RefundRecipientView(String bankCode, String accountLast4, String accountHolderName, boolean locked) { }
