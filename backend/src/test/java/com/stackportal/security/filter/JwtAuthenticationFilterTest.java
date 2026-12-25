package com.stackportal.security.filter;

import com.stackportal.security.jwt.JwtService;
import com.stackportal.service.user.UserService;
import com.stackportal.tenant.context.TenantContext;
import com.stackportal.repository.master.TenantRepository;
import com.stackportal.repository.master.PlatformUserRepository;
import com.stackportal.entity.master.Tenant;
import com.stackportal.entity.master.TenantStatus;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.Mockito.*;

class JwtAuthenticationFilterTest {

    @AfterEach
    void clearTenantContext() {
        TenantContext.clear();
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
    }

    @Test
    void rejectsAnAccessTokenAfterCredentialVersionChanges() throws Exception {
        JwtService jwt=mock(JwtService.class);UserService service=mock(UserService.class);TenantRepository tenants=mock(TenantRepository.class);
        when(jwt.extractUsername("token")).thenReturn("user@example.com");when(jwt.getTenantIdFromToken("token")).thenReturn(42L);when(jwt.getCredentialVersion("token")).thenReturn(0L);
        Tenant tenant=new Tenant();tenant.setStatus(TenantStatus.ACTIVE);when(tenants.findById(42L)).thenReturn(Optional.of(tenant));
        com.stackportal.entity.tenant.User user=new com.stackportal.entity.tenant.User();user.setEmail("user@example.com");user.setActive(true);user.setEmailVerified(true);user.setCredentialVersion(1);when(service.loadUserByUsername("user@example.com")).thenReturn(user);
        var filter=new JwtAuthenticationFilter(jwt,service,tenants,mock(PlatformUserRepository.class));var request=new MockHttpServletRequest("GET","/api/users/me");request.addHeader("Authorization","Bearer token");var response=new MockHttpServletResponse();
        filter.doFilter(request,response,(a,b)->fail("Stale credential version must not reach controller"));assertThat(response.getStatus()).isEqualTo(401);
    }

    @Test
    void rejectsAJwtWhenTheRequestTenantDoesNotMatchItsTenantClaim() throws Exception {
        JwtService jwtService = mock(JwtService.class);
        UserService userService = mock(UserService.class);
        TenantRepository tenantRepository = mock(TenantRepository.class);
        when(jwtService.extractUsername("token")).thenReturn("user@example.com");
        when(jwtService.getTenantIdFromToken("token")).thenReturn(42L);

        Tenant tenant = new Tenant();
        tenant.setStatus(TenantStatus.ACTIVE);
        when(tenantRepository.findById(42L)).thenReturn(Optional.of(tenant));
        JwtAuthenticationFilter filter = new JwtAuthenticationFilter(jwtService, userService, tenantRepository, mock(PlatformUserRepository.class));
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/users");
        request.addHeader("Authorization", "Bearer token");
        request.addHeader("X-Tenant-ID", "7");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (ignoredRequest, ignoredResponse) ->
                fail("The filter chain must not continue after a tenant mismatch"));

        assertThat(response.getStatus()).isEqualTo(403);
        verifyNoInteractions(userService);
    }
}
