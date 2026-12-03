package com.group5.paymentservice.refundaccount.controller;

import com.group5.common_core.model.ApiResponse;
import com.group5.common_security.CurrentUser;
import com.group5.paymentservice.refundaccount.dto.request.RefundAccountRequest;
import com.group5.paymentservice.refundaccount.dto.response.RefundAccountView;
import com.group5.paymentservice.refundaccount.service.RefundAccountService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/payments/refund-account/me")
@RequiredArgsConstructor
public class RefundAccountController {
    private final RefundAccountService accounts;

    @GetMapping
    @PreAuthorize("hasAuthority('PROFILE.VIEW')")
    public ApiResponse<RefundAccountView> mine(CurrentUser user) {
        return ApiResponse.of(accounts.mine(user));
    }

    @PutMapping
    @PreAuthorize("hasAuthority('PROFILE.UPDATE')")
    public ApiResponse<RefundAccountView> save(CurrentUser user, @RequestBody RefundAccountRequest body) {
        return ApiResponse.of(accounts.save(user, body));
    }
}
