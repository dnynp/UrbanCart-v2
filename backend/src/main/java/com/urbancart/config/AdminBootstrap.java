package com.urbancart.config;

import com.urbancart.user.entity.Role;
import com.urbancart.user.entity.User;
import com.urbancart.user.repository.RoleRepository;
import com.urbancart.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.regex.Pattern;

/**
 * Bootstraps the first administrator from environment variables. No default
 * credentials exist: when APP_ADMIN_EMAIL is omitted no admin is created, and
 * when it is set the password must also be supplied and meet the policy.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AdminBootstrap implements CommandLineRunner {
    private static final Pattern ADMIN_PASSWORD = Pattern.compile("^(?=.*[A-Za-z])(?=.*\\d).{12,72}$");

    private final AppProperties properties;
    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;

    @Override
    @Transactional
    public void run(String... args) {
        AppProperties.Admin admin = properties.getAdmin();
        String email = admin.getEmail() == null ? "" : admin.getEmail().trim().toLowerCase();
        String password = admin.getPassword() == null ? "" : admin.getPassword();
        if (email.isBlank() && password.isBlank()) {
            log.info("APP_ADMIN_EMAIL is not set; skipping administrator bootstrap.");
            return;
        }
        if (email.isBlank() || !email.contains("@")) {
            throw new IllegalStateException("APP_ADMIN_EMAIL must be a valid email when bootstrapping an admin.");
        }
        if (!ADMIN_PASSWORD.matcher(password).matches()) {
            throw new IllegalStateException(
                    "APP_ADMIN_PASSWORD must be 12-72 characters and include at least one letter and one number.");
        }
        if (userRepository.existsByEmailIgnoreCase(email)) {
            log.info("Administrator {} already exists; leaving the account unchanged.", email);
            return;
        }
        Role adminRole = roleRepository.findByName(Role.ADMIN)
                .orElseThrow(() -> new IllegalStateException("ADMIN role is missing; apply database migrations first."));
        String[] parts = admin.getName() == null || admin.getName().isBlank()
                ? new String[]{"UrbanCart", "Admin"} : admin.getName().trim().split("\\s+", 2);
        String firstName = parts[0].length() > 80 ? parts[0].substring(0, 80) : parts[0];
        String lastName = parts.length > 1 ? (parts[1].length() > 80 ? parts[1].substring(0, 80) : parts[1]) : "Admin";
        User user = new User();
        user.setEmail(email);
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setFirstName(firstName);
        user.setLastName(lastName);
        user.setRole(adminRole);
        user.setStatus(User.Status.ACTIVE);
        user.setEmailVerified(true);
        userRepository.save(user);
        log.info("Bootstrapped administrator account {}.", email);
    }
}
