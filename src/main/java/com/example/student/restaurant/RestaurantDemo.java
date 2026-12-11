package com.example.student.restaurant;

import java.util.Map;
import java.util.Set;

import com.example.student.model.Role;
import com.example.student.model.User;
import com.example.student.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name="restaurant.demo", havingValue="true")
public class RestaurantDemo implements ApplicationRunner {
    private final UserRepository users;
    private final PasswordEncoder passwords;

    @Override
    public void run(ApplicationArguments args) {
        Map.of("visitor",Role.VISITOR,"manager",Role.MANAGER,"waiter",Role.WAITER,
                "stock",Role.STOCKKEEPER,"admin",Role.SUPER_ADMIN).forEach((name,role) -> {
            String email = name + "@example.com";
            if (!users.existsByEmail(email)) {
                User user = new User();
                user.setEmail(email);
                user.setPassword(passwords.encode("Demo2026!"));
                user.setRoles(Set.of(role));
                users.save(user);
            }
        });
    }
}
