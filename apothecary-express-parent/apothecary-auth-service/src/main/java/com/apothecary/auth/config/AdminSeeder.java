package com.apothecary.auth.config;

import com.apothecary.auth.entity.Role;
import com.apothecary.auth.entity.User;
import com.apothecary.auth.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class AdminSeeder implements CommandLineRunner {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    @Value("${app.seed.admin.email:admin@apothecary.com}")
    private String adminEmail;

    @Value("${app.seed.admin.name:Apothecary Admin}")
    private String adminName;

    @Value("${app.seed.admin.password:Admin@12345}")
    private String adminPassword;

    @Override
    public void run(String... args) {
        if (userRepository.existsByEmail(adminEmail)) {
            return;
        }

        userRepository.save(User.builder()
                .name(adminName)
                .email(adminEmail)
                .password(passwordEncoder.encode(adminPassword))
                .role(Role.ADMIN)
                .build());

        log.info("Seeded default admin account: {}", adminEmail);
    }
}
