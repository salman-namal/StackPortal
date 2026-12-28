package com.stackportal.service.platform;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TenantLoginUrlServiceTest {
    @Test
    void cloudLinksIncludeTenantAndInvitationToken() {
        TenantLoginUrlService service = new TenantLoginUrlService();
        ReflectionTestUtils.setField(service, "template", "https://example.test/auth/login");
        assertEquals("https://example.test/auth/login?tenant=niazi-mart", service.loginUrl("niazi-mart"));
        assertEquals("https://example.test/auth/accept-invitation?tenant=niazi-mart&token=abc%2B123", service.invitationUrl("niazi-mart", "abc+123"));
    }

    @Test
    void localTenantSubdomainsRemainSupported() {
        TenantLoginUrlService service = new TenantLoginUrlService();
        ReflectionTestUtils.setField(service, "template", "http://{tenant}.localhost:4200/auth/login");
        assertEquals("http://stack.localhost:4200/auth/login", service.loginUrl("stack"));
    }
}
