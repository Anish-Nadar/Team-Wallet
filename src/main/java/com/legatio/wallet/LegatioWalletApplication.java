package com.legatio.wallet;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;

@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
public class LegatioWalletApplication {

    public static void main(String[] args) {
        SpringApplication.run(LegatioWalletApplication.class, args);
    }
}
