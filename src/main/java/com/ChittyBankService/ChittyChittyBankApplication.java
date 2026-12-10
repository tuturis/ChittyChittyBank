package com.ChittyBankService;

import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;

@SpringBootApplication
public class ChittyChittyBankApplication {

    public static void main(String[] args) {
        new SpringApplicationBuilder(ChittyChittyBankApplication.class)
            .profiles("server")
            .run(args);
    }
}
