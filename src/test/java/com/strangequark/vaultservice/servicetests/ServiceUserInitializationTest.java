package com.strangequark.vaultservice.servicetests;

import com.strangequark.vaultservice.service.Service;
import com.strangequark.vaultservice.serviceuser.ServiceUserRole;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

public class ServiceUserInitializationTest extends BaseServiceTest {
    @Test
    void initializesDetachedOwnerlessServicesWithoutChangingExistingOwnersTest() {
        Service ownerless = serviceRepository.save(new Service("ownerless_" + UUID.randomUUID()));
        UUID superId = UUID.randomUUID();
        when(authUtility.getSuperUserId()).thenReturn(superId.toString());

        ReflectionTestUtils.invokeMethod(vaultService, "initializeServiceUsers");

        assertEquals(ServiceUserRole.OWNER, serviceUserRepository
                .findByUserIdAndServiceId(superId, ownerless.getId()).orElseThrow().getRole());
        assertTrue(serviceUserRepository.findByUserIdAndServiceId(testOwnerId, testService.getId()).isPresent());
        assertTrue(serviceUserRepository.findByUserIdAndServiceId(superId, testService.getId()).isEmpty());

        ReflectionTestUtils.invokeMethod(vaultService, "initializeServiceUsers");
        assertEquals(1, serviceUserRepository.findAllByServiceId(ownerless.getId()).size());
    }

    @Test
    void skipsInitializationWhenAuthIsDisabledOrSuperIsUnavailableTest() {
        Service ownerless = serviceRepository.save(new Service("ownerless_" + UUID.randomUUID()));
        when(authUtility.getSuperUserId()).thenReturn(null);
        ReflectionTestUtils.invokeMethod(vaultService, "initializeServiceUsers");
        assertTrue(serviceUserRepository.findAllByServiceId(ownerless.getId()).isEmpty());

        when(authUtility.getSuperUserId()).thenReturn(UUID.randomUUID().toString());
        Object enabled = ReflectionTestUtils.getField(vaultService, "authserviceIntegration");
        ReflectionTestUtils.setField(vaultService, "authserviceIntegration", false);
        try {
            ReflectionTestUtils.invokeMethod(vaultService, "initializeServiceUsers");
            assertTrue(serviceUserRepository.findAllByServiceId(ownerless.getId()).isEmpty());
        } finally {
            ReflectionTestUtils.setField(vaultService, "authserviceIntegration", enabled);
        }
    }
}
