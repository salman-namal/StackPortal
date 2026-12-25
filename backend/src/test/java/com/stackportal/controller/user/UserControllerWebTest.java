package com.stackportal.controller.user;

import com.stackportal.common.exception.FieldValidationException;
import com.stackportal.common.exception.GlobalExceptionHandler;
import com.stackportal.service.user.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class UserControllerWebTest {
 private final UserService service=mock(UserService.class);private MockMvc mvc;
 @BeforeEach void setup(){var validator=new LocalValidatorFactoryBean();validator.afterPropertiesSet();mvc=MockMvcBuilders.standaloneSetup(new UserController(service)).setControllerAdvice(new GlobalExceptionHandler()).setValidator(validator).build();}
 @Test void invalidCreateReturnsFieldErrors() throws Exception {
  mvc.perform(post("/api/users").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"X\",\"username\":\"a\",\"email\":\"bad\",\"password\":\"weak\",\"roles\":[\"USER\"]}"))
   .andExpect(status().isBadRequest()).andExpect(jsonPath("$.success").value(false)).andExpect(jsonPath("$.message").value("Validation failed")).andExpect(jsonPath("$.data.email").exists()).andExpect(jsonPath("$.data.password").exists());
  verifyNoInteractions(service);
 }
 @Test void duplicateEmailUsesExistingResponseEnvelope() throws Exception {
  when(service.createUser(any())).thenThrow(new FieldValidationException("email","Email already in use"));
  mvc.perform(post("/api/users").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Test User\",\"username\":\"tester\",\"email\":\"test@example.test\",\"password\":\"Password1\",\"roles\":[\"USER\"]}"))
   .andExpect(status().isBadRequest()).andExpect(jsonPath("$.data.email").value("Email already in use"));
 }
}
