package com.mongolid.bankprocessor.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfig {

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
                .csrf(csrf -> csrf.ignoringRequestMatchers(new AntPathRequestMatcher("/api/upload/**")))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/api/upload/**", "/upload.html", "/static/**").permitAll()
                        .anyRequest().authenticated()
                );
        return http.build();
    }
}