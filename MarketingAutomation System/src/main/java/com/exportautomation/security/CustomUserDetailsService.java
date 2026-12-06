package com.exportautomation.security;

import com.exportautomation.entity.User;
import com.exportautomation.repository.UserRepository;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

@Service
public class CustomUserDetailsService implements UserDetailsService {

    private final UserRepository userRepository;

    public CustomUserDetailsService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    public UserDetails loadUserByUsername(String loginEmail) throws UsernameNotFoundException {
        if (loginEmail == null || loginEmail.isBlank()) {
            throw new UsernameNotFoundException("Login email is required");
        }
        User user = userRepository.findByLoginEmailIgnoreCase(loginEmail.trim())
                .orElseThrow(() -> new UsernameNotFoundException("User not found"));
        return UserPrincipal.fromUser(user);
    }

    public UserPrincipal loadUserById(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new UsernameNotFoundException("User not found"));
        return UserPrincipal.fromUser(user);
    }
}
