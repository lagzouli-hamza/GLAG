package com.glag.gmaildashboard.security;

import com.glag.gmaildashboard.config.AppProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;

import java.util.List;

/**
 * Single-user access: APP_PASSWORD protects the whole site with the browser's login prompt.
 * Without it the app only starts when it is reachable from this computer alone.
 */
@Configuration
public class SecurityConfig {
    private static final int MIN_PASSWORD_LENGTH = 12;
    private static final String DEFAULT_SECRET_PREFIX = "change-me";

    private final String username;
    private final String password;

    public SecurityConfig(
            @Value("${app.username}") String username,
            @Value("${app.password}") String password,
            @Value("${server.address}") String address,
            AppProperties properties
    ) {
        this.username = username;
        this.password = password;

        boolean localOnly = List.of("127.0.0.1", "localhost", "::1").contains(address);
        if (!localOnly && password.length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalStateException("APP_PASSWORD (12 characters minimum) is required when the app is online");
        }
        String secret = properties.tokenEncryptionSecret();
        if (!localOnly && (secret.isBlank() || secret.startsWith(DEFAULT_SECRET_PREFIX))) {
            throw new IllegalStateException("TOKEN_ENCRYPTION_SECRET must be set when the app is online");
        }
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http.csrf(csrf -> csrf.disable()).cors(Customizer.withDefaults());
        if (password.isBlank()) {
            http.authorizeHttpRequests(auth -> auth.anyRequest().permitAll());
        } else {
            http.authorizeHttpRequests(auth -> auth
                            // Google asks for a public home page and privacy policy.
                            .requestMatchers("/about.html", "/privacy.html").permitAll()
                            .anyRequest().authenticated())
                    .httpBasic(Customizer.withDefaults())
                    .addFilterBefore(new LoginThrottleFilter(), BasicAuthenticationFilter.class);
        }
        return http.build();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        // Checked on every request, and the hash only ever lives in memory: the cheapest cost is enough.
        return new BCryptPasswordEncoder(4);
    }

    @Bean
    public UserDetailsService userDetailsService(PasswordEncoder encoder) {
        InMemoryUserDetailsManager users = new InMemoryUserDetailsManager();
        if (!password.isBlank()) {
            users.createUser(User.withUsername(username).password(encoder.encode(password)).roles("OWNER").build());
        }
        return users;
    }
}
