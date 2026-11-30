package com.strangequark.vaultservice.servicetests;

import com.strangequark.vaultservice.serviceuser.ServiceUser;
import com.strangequark.vaultservice.serviceuser.ServiceUserRequest;
import com.strangequark.vaultservice.serviceuser.ServiceUserRole;
import com.strangequark.vaultservice.variable.Variable;
import com.strangequark.vaultservice.variable.VariableRepository;
import com.strangequark.vaultservice.variable.VariableRequest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.ResourceAccessException;

import java.util.Collections;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

public class VaultServiceErrorResponseTest extends BaseServiceTest {
    @MockitoSpyBean
    private VariableRepository variableRepository;

    @Test
    void outsiderCannotReadServiceOrDownloadSecretsTest() {
        when(jwtUtility.extractId()).thenReturn(UUID.randomUUID().toString());

        List<ResponseEntity<?>> responses = List.of(
                vaultService.getService(testService.getName()),
                vaultService.getEnvironmentsByService(testService.getName()),
                vaultService.getVariablesByService(testService.getName()),
                vaultService.getEnvironment(testService.getName(), testEnvironment.getName()),
                vaultService.getVariablesByEnvironment(testService.getName(), testEnvironment.getName()),
                vaultService.getVariableByName(testService.getName(), testEnvironment.getName(), testVariable.getKey()),
                vaultService.downloadEnvFile(testService.getName(), testEnvironment.getName()),
                vaultService.getCurrentUserRole(testService.getName()),
                vaultService.getUsersByService(testService.getName())
        );

        for(ResponseEntity<?> response : responses)
            Assertions.assertEquals(403, response.getStatusCode().value());
    }

    @Test
    void maintainerCannotManageEnvironmentsOrDeleteServiceTest() {
        actAs(ServiceUserRole.MAINTAINER);

        List<ResponseEntity<?>> responses = List.of(
                vaultService.createEnvironment(testService.getName(), "forbidden"),
                vaultService.deleteEnvironment(testService.getName(), testEnvironment.getName()),
                vaultService.deleteService(testService.getName())
        );

        for(ResponseEntity<?> response : responses)
            Assertions.assertEquals(403, response.getStatusCode().value());
        Assertions.assertTrue(serviceRepository.findByName(testService.getName()).isPresent());
        Assertions.assertTrue(environmentRepository.findByNameAndServiceId(testEnvironment.getName(), testService.getId()).isPresent());
        Assertions.assertTrue(environmentRepository.findByNameAndServiceId("forbidden", testService.getId()).isEmpty());
    }

    @Test
    void managerCannotGrantOwnershipChangeOwnerOrAddMembersTest() {
        actAs(ServiceUserRole.MANAGER);
        when(authUtility.getUserId("testOwner")).thenReturn(testOwnerId.toString());

        List<ResponseEntity<?>> responses = List.of(
                vaultService.updateUserRole(new ServiceUserRequest(testService.getName(), "testUser", ServiceUserRole.OWNER)),
                vaultService.updateUserRole(new ServiceUserRequest(testService.getName(), "testOwner", ServiceUserRole.MAINTAINER)),
                vaultService.addUserToService(new ServiceUserRequest(testService.getName(), "anotherUser", ServiceUserRole.MAINTAINER))
        );

        for(ResponseEntity<?> response : responses)
            Assertions.assertEquals(403, response.getStatusCode().value());
        Assertions.assertEquals(ServiceUserRole.OWNER,
                serviceUserRepository.findByUserIdAndServiceId(testOwnerId, testService.getId()).orElseThrow().getRole());
        Assertions.assertEquals(ServiceUserRole.MANAGER,
                serviceUserRepository.findByUserIdAndServiceId(testUserId, testService.getId()).orElseThrow().getRole());
    }

    @Test
    void missingResourcesReturnNotFoundTest() {
        List<ResponseEntity<?>> responses = List.of(
                vaultService.getService("missing_service"),
                vaultService.getEnvironment(testService.getName(), "missing_environment"),
                vaultService.getVariableByName(testService.getName(), testEnvironment.getName(), "MISSING"),
                vaultService.deleteService("missing_service")
        );

        for(ResponseEntity<?> response : responses)
            Assertions.assertEquals(404, response.getStatusCode().value());
    }

    @Test
    void missingRequiredFieldsReturnBadRequestTest() {
        List<ResponseEntity<?>> responses = List.of(
                vaultService.createService(null),
                vaultService.getService(" "),
                vaultService.createEnvironment(testService.getName(), null),
                vaultService.addVariable(testService.getName(), testEnvironment.getName(), null),
                vaultService.updateVariables(testService.getName(), testEnvironment.getName(), null),
                vaultService.updateVariables(testService.getName(), testEnvironment.getName(), Collections.singletonList(null)),
                vaultService.addEnvFile(testService.getName(), testEnvironment.getName(), null),
                vaultService.addUserToService(new ServiceUserRequest(testService.getName(), "testUser", null)),
                vaultService.deleteUserFromAllServices(null)
        );

        for(ResponseEntity<?> response : responses)
            Assertions.assertEquals(400, response.getStatusCode().value());
    }

    @Test
    void authFailureReturnsBadGatewayWithoutAddingMembershipTest() {
        when(authUtility.getUserId("testUser")).thenThrow(new ResourceAccessException("private upstream detail"));

        ResponseEntity<?> response = vaultService.addUserToService(
                new ServiceUserRequest(testService.getName(), "testUser", ServiceUserRole.MAINTAINER));

        Assertions.assertEquals(502, response.getStatusCode().value());
        Assertions.assertEquals("Unable to communicate with Auth service", ReflectionTestUtils.getField(response.getBody(), "errorMessage"));
        Assertions.assertTrue(serviceUserRepository.findByUserIdAndServiceId(testUserId, testService.getId()).isEmpty());
    }

    @Test
    void missingAuthUserReturnsNotFoundTest() {
        when(authUtility.getUserId("testUser")).thenThrow(new NoSuchElementException("User not found"));

        ResponseEntity<?> response = vaultService.addUserToService(
                new ServiceUserRequest(testService.getName(), "testUser", ServiceUserRole.MAINTAINER));

        Assertions.assertEquals(404, response.getStatusCode().value());
    }

    @Test
    void unexpectedFailureReturnsGenericInternalErrorTest() {
        when(jwtUtility.extractId()).thenThrow(new IllegalStateException("private internal detail"));

        ResponseEntity<?> response = vaultService.getService(testService.getName());

        Assertions.assertEquals(500, response.getStatusCode().value());
        Assertions.assertEquals("Failed to get service", ReflectionTestUtils.getField(response.getBody(), "errorMessage"));
    }

    @Test
    void failedVariableBatchRollsBackEarlierWritesTest() {
        variableRepository.save(new Variable(testEnvironment, "SECOND", "original"));
        doThrow(new IllegalStateException("private database detail")).when(variableRepository)
                .save(argThat(variable -> variable != null && "SECOND".equals(variable.getKey())));

        VariableRequest first = new VariableRequest();
        first.setKey(testVariable.getKey());
        first.setValue("changed");
        VariableRequest second = new VariableRequest();
        second.setKey("SECOND");
        second.setValue("changed");

        ResponseEntity<?> response = vaultService.updateVariables(testService.getName(), testEnvironment.getName(), List.of(first, second));

        Assertions.assertEquals(500, response.getStatusCode().value());
        Assertions.assertEquals("testValue", variableRepository.findByEnvironmentIdAndKey(testEnvironment.getId(), testVariable.getKey()).orElseThrow().getValue());
        Assertions.assertEquals("original", variableRepository.findByEnvironmentIdAndKey(testEnvironment.getId(), "SECOND").orElseThrow().getValue());
    }

    @Test
    void bulkRemovalPermissionFailureDoesNotDeleteMembershipTest() {
        serviceUserRepository.save(new ServiceUser(testService, testUserId, ServiceUserRole.MAINTAINER));
        when(jwtUtility.extractId()).thenReturn(UUID.randomUUID().toString());

        ResponseEntity<?> response = vaultService.deleteUserFromAllServices(new ServiceUserRequest(null, "testUser", null));

        Assertions.assertEquals(403, response.getStatusCode().value());
        Assertions.assertTrue(serviceUserRepository.findByUserIdAndServiceId(testUserId, testService.getId()).isPresent());
    }

    @Test
    void invalidBootstrapUserTokenReturnsForbiddenTest() {
        ResponseEntity<?> response = vaultService.bootstrapUser(testService.getName(), "invalid-token");

        Assertions.assertEquals(403, response.getStatusCode().value());
    }

    private void actAs(ServiceUserRole role) {
        serviceUserRepository.save(new ServiceUser(testService, testUserId, role));
        when(jwtUtility.extractId()).thenReturn(testUserId.toString());
    }
}
