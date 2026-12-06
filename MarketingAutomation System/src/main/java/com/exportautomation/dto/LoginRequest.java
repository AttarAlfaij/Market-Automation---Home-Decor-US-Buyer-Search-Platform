package com.exportautomation.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

public class LoginRequest {

    @JsonAlias({"email", "username"})
    @NotBlank(message = "Login email is required")
    @Email(message = "Login email must be a valid email address")
    private String loginEmail;

    @NotBlank(message = "Password is required")
    private String password;

    public String getLoginEmail() { return loginEmail; }
    public void setLoginEmail(String loginEmail) { this.loginEmail = loginEmail; }

    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
}
