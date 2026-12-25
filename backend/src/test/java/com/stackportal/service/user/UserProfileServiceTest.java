package com.stackportal.service.user;

import com.stackportal.common.exception.ApiException;
import com.stackportal.common.exception.FieldValidationException;
import com.stackportal.entity.tenant.User;
import com.stackportal.repository.tenant.RefreshTokenRepository;
import com.stackportal.repository.tenant.RoleRepository;
import com.stackportal.repository.tenant.UserRepository;
import com.stackportal.service.auth.EmailService;
import com.stackportal.tenant.context.TenantContext;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class UserProfileServiceTest {
 private final UserRepository users=mock(UserRepository.class);private final RefreshTokenRepository tokens=mock(RefreshTokenRepository.class);private final PasswordEncoder encoder=mock(PasswordEncoder.class);
 private final UserService service=new UserService(users,mock(RoleRepository.class),encoder,mock(EmailService.class),tokens,mock(com.stackportal.repository.master.TenantRepository.class),mock(com.stackportal.service.platform.TenantLoginUrlService.class));
 private final User user=new User();
 @BeforeEach void setup(){TenantContext.setTenantId(42L);user.setId(5L);user.setName("Test User");user.setEmail("test@example.test");user.setUsername("testuser");user.setPassword("hash");user.setActive(true);user.setEmailVerified(true);SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(user,"",java.util.List.of()));when(users.findById(5L)).thenReturn(Optional.of(user));}
 @AfterEach void cleanup(){TenantContext.clear();SecurityContextHolder.clearContext();}
 @Test void profileUsesAuthenticatedTenantIdentityAndStoredUsername(){var result=service.myProfile().getData();assertThat(result.getId()).isEqualTo(5L);assertThat(result.getUsername()).isEqualTo("testuser");service.updateMyProfile("Updated", "First","Last","123", "Street");assertThat(user.getName()).isEqualTo("Updated");verify(users).save(user);}
 @Test void passwordChangeRequiresCurrentAndRevokesRefreshSessions(){when(encoder.matches("Current1","hash")).thenReturn(true);when(encoder.encode("NewPass2")).thenReturn("newhash");service.changeMyPassword("Current1","NewPass2");assertThat(user.getCredentialVersion()).isEqualTo(1);assertThat(user.getPassword()).isEqualTo("newhash");verify(tokens).deleteByUser(user);}
 @Test void wrongCurrentOrWeakPasswordDoesNotMutate(){assertThatThrownBy(()->service.changeMyPassword("wrong","NewPass2")).isInstanceOf(ApiException.class);when(encoder.matches("Current1","hash")).thenReturn(true);assertThatThrownBy(()->service.changeMyPassword("Current1","weakpass")).isInstanceOf(FieldValidationException.class);assertThat(user.getCredentialVersion()).isZero();verify(tokens,never()).deleteByUser(any());}
 @Test void rejectsInvalidOrUnsupportedImages(){assertThatThrownBy(()->service.updateMyPicture(new MockMultipartFile("file","test.png","image/png",new byte[]{1,2,3}))).isInstanceOf(ApiException.class);assertThatThrownBy(()->service.updateMyPicture(new MockMultipartFile("file","test.svg","image/svg+xml",new byte[]{1,2,3}))).isInstanceOf(ApiException.class);verify(users,never()).save(any());}
 @Test void acceptsValidPngForOwnProfile(){try{var image=new java.awt.image.BufferedImage(1,1,java.awt.image.BufferedImage.TYPE_INT_RGB);var output=new java.io.ByteArrayOutputStream();javax.imageio.ImageIO.write(image,"png",output);service.updateMyPicture(new MockMultipartFile("file","photo.png","image/png",output.toByteArray()));assertThat(user.getProfilePicture()).isNotEmpty();assertThat(user.getProfilePictureType()).isEqualTo("image/png");}catch(java.io.IOException ex){throw new AssertionError(ex);}}
 @Test void refusesPlatformPrincipal(){SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("platform","",java.util.List.of()));assertThatThrownBy(()->service.myProfile()).isInstanceOf(ApiException.class);}
}
