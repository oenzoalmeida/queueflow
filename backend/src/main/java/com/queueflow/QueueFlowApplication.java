package com.queueflow;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;
import org.springframework.scheduling.annotation.EnableScheduling;

@EnableScheduling // limpeza periódica da lista de tokens revogados
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
public class QueueFlowApplication {
    public static void main(String[] args) {
        SpringApplication.run(QueueFlowApplication.class, args);
    }
}
