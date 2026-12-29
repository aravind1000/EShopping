package com.eshoppingzone.order.client;

import com.eshoppingzone.order.dto.AddressDto;
import org.springframework.stereotype.Component;

@Component
public class ProfileClientFallback implements ProfileClient {
    @Override
    public java.util.List<AddressDto> getAdminUserAddresses(Long userId) {
        throw new IllegalStateException("Could not load merchant pickup addresses");
    }
    @Override
    public java.util.List<AddressDto> getAddresses() {
        throw new IllegalStateException("Could not load store pickup addresses");
    }
    @Override
    public AddressDto getAddressById(Long id) {
        return null;
    }
}
