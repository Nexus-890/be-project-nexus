package com.group5.userservice.iam.dto;

import com.group5.userservice.address.dto.AddressRequest;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Địa chỉ giao hàng chọn lúc đăng ký, cùng giới hạn với AddressRequest; người nhận và SĐT lấy từ hồ sơ. */
public record RegisterAddress(
        @NotBlank(message = "Address line is required")
        @Size(max = 255, message = "Address line must contain at most 255 characters")
        String addressLine,

        @NotBlank(message = "Province code is required")
        @Pattern(regexp = "^[1-9][0-9]{0,8}$", message = "Invalid province code")
        String provinceCode,

        @NotBlank(message = "Province name is required")
        @Size(max = 100, message = "Province name must contain at most 100 characters")
        String provinceName,

        @NotBlank(message = "Ward code is required")
        @Pattern(regexp = "^[1-9][0-9]{0,8}$", message = "Invalid ward code")
        String wardCode,

        @NotBlank(message = "Ward name is required")
        @Size(max = 100, message = "Ward name must contain at most 100 characters")
        String wardName
) {
    public RegisterAddress {
        addressLine = trim(addressLine);
        provinceCode = trim(provinceCode);
        provinceName = trim(provinceName);
        wardCode = trim(wardCode);
        wardName = trim(wardName);
    }

    public AddressRequest toAddressRequest(String recipientName, String phone) {
        return new AddressRequest(recipientName, phone, addressLine, provinceCode, provinceName, wardCode, wardName, true);
    }

    private static String trim(String value) {
        return value == null ? null : value.trim();
    }
}
