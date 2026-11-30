package com.strangequark.vaultservice.utility;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.nio.charset.StandardCharsets;
import java.util.NoSuchElementException;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
public class AuthUtilityErrorResponseTest {
    @Mock
    private RestTemplate restTemplate;
    @InjectMocks
    private AuthUtility authUtility;

    @Test
    void authenticationFailureIsPropagatedTest() {
        when(restTemplate.postForObject(anyString(), any(), eq(String.class)))
                .thenThrow(new ResourceAccessException("Auth unavailable"));

        Assertions.assertThrows(ResourceAccessException.class, () -> authUtility.authenticateServiceAccount());
    }

    @Test
    void emptyAuthenticationResponseIsRejectedTest() {
        when(restTemplate.postForObject(anyString(), any(), eq(String.class))).thenReturn(null);

        Assertions.assertThrows(RestClientException.class, () -> authUtility.authenticateServiceAccount());
    }

    @Test
    void emptyUserIdResponseIsRejectedTest() {
        authenticate();
        when(restTemplate.exchange(anyString(), eq(HttpMethod.POST), any(), eq(String.class)))
                .thenReturn(ResponseEntity.ok(" "));

        Assertions.assertThrows(RestClientException.class, () -> authUtility.getUserId("testUser"));
    }

    @Test
    void malformedUserIdResponseIsRejectedTest() {
        authenticate();
        when(restTemplate.exchange(anyString(), eq(HttpMethod.POST), any(), eq(String.class)))
                .thenReturn(ResponseEntity.ok("not-a-uuid"));

        Assertions.assertThrows(RestClientException.class, () -> authUtility.getUserId("testUser"));
    }

    @Test
    void userLookupNotFoundIsDistinguishedFromDependencyFailureTest() {
        authenticate();
        when(restTemplate.exchange(anyString(), eq(HttpMethod.POST), any(), eq(String.class)))
                .thenThrow(notFound());

        Assertions.assertThrows(NoSuchElementException.class, () -> authUtility.getUserId("missingUser"));
    }

    @Test
    void authenticationNotFoundRemainsDependencyFailureTest() {
        when(restTemplate.postForObject(anyString(), any(), eq(String.class))).thenThrow(notFound());

        Assertions.assertThrows(HttpClientErrorException.NotFound.class, () -> authUtility.getUserId("testUser"));
    }

    @Test
    void startupSuperUserLookupStillToleratesAuthOutageTest() {
        when(restTemplate.postForObject(anyString(), any(), eq(String.class)))
                .thenThrow(new ResourceAccessException("Auth unavailable"));

        Assertions.assertNull(authUtility.getSuperUserId());
    }

    private void authenticate() {
        when(restTemplate.postForObject(anyString(), any(), eq(String.class)))
                .thenReturn("{\"jwtToken\":\"test-jwt\"}");
    }

    private HttpClientErrorException notFound() {
        return HttpClientErrorException.create(HttpStatus.NOT_FOUND, "Not found", HttpHeaders.EMPTY,
                new byte[0], StandardCharsets.UTF_8);
    }
}
