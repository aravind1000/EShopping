package com.eshoppingzone.profile.service;

import com.eshoppingzone.profile.dto.AddressDto;
import com.eshoppingzone.profile.repository.UserProfileRepository;
import com.eshoppingzone.profile.entity.UserProfile;
import com.eshoppingzone.profile.service.impl.ProfileServiceImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Configuration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

@DataJpaTest(properties = {"spring.cloud.config.enabled=false", "spring.config.import=", "spring.flyway.enabled=false",
        "spring.datasource.url=jdbc:h2:mem:address-concurrency;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=15000",
        "spring.datasource.driver-class-name=org.h2.Driver", "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect"})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(ProfileServiceImpl.class)
@ContextConfiguration(classes = AddressConcurrencyTest.DatabaseConfig.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class AddressConcurrencyTest {
    @Configuration
    @EntityScan(basePackageClasses = UserProfile.class)
    @EnableJpaRepositories(basePackageClasses = UserProfileRepository.class)
    static class DatabaseConfig { }
    @Autowired ProfileService service;
    @Autowired UserProfileRepository profiles;
    @AfterEach void clean() { profiles.deleteAll(); }

    @Test
    void simultaneousFirstAddressesCreateOneProfileAndOneDefault() throws Exception {
        var executor = Executors.newFixedThreadPool(2); var ready = new CountDownLatch(2); var start = new CountDownLatch(1);
        Callable<Void> add = () -> { ready.countDown(); start.await(); service.addAddress(100L, address(false)); return null; };
        try {
            var first = executor.submit(add); var second = executor.submit(add);
            assertTrue(ready.await(5, TimeUnit.SECONDS)); start.countDown();
            first.get(20, TimeUnit.SECONDS); second.get(20, TimeUnit.SECONDS);
        } finally { start.countDown(); executor.shutdownNow(); }
        assertEquals(1, profiles.count());
        var addresses = service.getAddresses(100L);
        assertEquals(2, addresses.size()); assertEquals(1, addresses.stream().filter(a -> Boolean.TRUE.equals(a.getIsDefault())).count());
    }

    @Test
    void settingTheCurrentDefaultAgainKeepsItDefaultAfterBulkReset() {
        var first = service.addAddress(100L, address(true));
        service.addAddress(100L, address(false));
        service.setDefaultAddress(100L, first.getId());
        var addresses = service.getAddresses(100L);
        assertEquals(1, addresses.stream().filter(a -> Boolean.TRUE.equals(a.getIsDefault())).count());
        assertTrue(service.getAddressById(100L, first.getId()).getIsDefault());
    }

    private AddressDto address(boolean isDefault) {
        return AddressDto.builder().streetAddress("1 Test Street").city("City").state("State")
                .country("India").postalCode("600001").addressType("HOME").isDefault(isDefault).build();
    }
}
