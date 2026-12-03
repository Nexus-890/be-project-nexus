package com.group5.paymentservice.refundaccount.dto.request;

public record RefundAccountRequest(String bankCode, String accountNumber, String accountHolderName) {
    @Override public String toString() { return "RefundAccountRequest[redacted]"; }
}
