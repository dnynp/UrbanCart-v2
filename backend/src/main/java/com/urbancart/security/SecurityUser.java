package com.urbancart.security;

import com.urbancart.user.entity.User;
import lombok.Getter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

@Getter
public class SecurityUser implements UserDetails {
    private final UUID id;
    private final String email;
    private final String password;
    private final String role;
    private final boolean active;
    private final boolean accountNonLocked;

    public SecurityUser(UUID id, String email, String password, String role, boolean active, boolean accountNonLocked) {
        this.id = id;
        this.email = email;
        this.password = password;
        this.role = role;
        this.active = active;
        this.accountNonLocked = accountNonLocked;
    }

    public static SecurityUser from(User user) {
        return new SecurityUser(
                user.getId(),
                user.getEmail(),
                user.getPasswordHash(),
                user.getRole().getName(),
                user.getStatus() == User.Status.ACTIVE,
                user.getLockedUntil() == null || user.getLockedUntil().isBefore(java.time.Instant.now())
        );
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority("ROLE_" + role));
    }

    @Override
    public String getUsername() {
        return email;
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }
}
