package com.exportautomation.security;

import com.exportautomation.entity.User;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.List;

public class UserPrincipal implements UserDetails {

    private final Long id;
    private final String loginEmail;
    private final String passwordHash;
    private final boolean enabled;

    public UserPrincipal(Long id, String loginEmail, String passwordHash, boolean enabled) {
        this.id = id;
        this.loginEmail = loginEmail;
        this.passwordHash = passwordHash;
        this.enabled = enabled;
    }

    public static UserPrincipal fromUser(User user) {
        return new UserPrincipal(
                user.getId(),
                user.getLoginEmail(),
                user.getPasswordHash(),
                user.isEnabled()
        );
    }

    public Long getId() {
        return id;
    }

    public String getLoginEmail() {
        return loginEmail;
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority("ROLE_USER"));
    }

    @Override
    public String getPassword() {
        return passwordHash;
    }

    @Override
    public String getUsername() {
        return loginEmail;
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return true;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return enabled;
    }
}
