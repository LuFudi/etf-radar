package app.radar;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;

@SpringBootApplication
@EnableScheduling
public class Radar {
    public static void main(String[] args) {
        SpringApplication.run(Radar.class, args);
    }

    @Bean
    InMemoryUserDetailsManager personalAccount(@Value("${radar.password}") String password) {
        if (password.isBlank()) throw new IllegalArgumentException("请配置个人密码");
        String hash = new BCryptPasswordEncoder().encode(password);
        return new InMemoryUserDetailsManager(User.withUsername("radar")
            .password("{bcrypt}" + hash).roles("OWNER").build());
    }

    @Bean
    SecurityFilterChain access(HttpSecurity http) throws Exception {
        return http.authorizeHttpRequests(auth -> auth
                .requestMatchers("/", "/index.html", "/assets/**", "/api/session").permitAll()
                .anyRequest().authenticated())
            .formLogin(login -> login.loginPage("/").loginProcessingUrl("/login")
                .defaultSuccessUrl("/", true).failureUrl("/?error").permitAll())
            .logout(logout -> logout.logoutSuccessUrl("/"))
            .build();
    }
}
