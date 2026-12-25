package com.stackportal.dto.request.user;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.Set;

@Data
public class UpdateUserRequest {

    @NotBlank
    @Size(min = 2, max = 150)
    private String name;

    @NotBlank
    @Size(min = 3, max = 150)
    private String username;

    @NotBlank
    @Email
    @Size(max = 150)
    private String email;

    @Size(max = 75) private String firstName;
    @Size(max = 75) private String lastName;
    @Size(max = 30) @jakarta.validation.constraints.Pattern(regexp = "^[+0-9() -]*$") private String phone;
    @Size(max = 500) private String address;

    private Boolean active;

    private Set<String> roles;
}

