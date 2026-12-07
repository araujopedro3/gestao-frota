package br.com.gestaofrota;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Monólito modular. Cada pacote de primeiro nível é um módulo de negócio (ver package-info.java de cada um
 * e docs/ARQUITETURA.md). Um único processo serve a API REST, o front-end React compilado e os arquivos do PWA.
 */
@SpringBootApplication
public class FrotaApplication {

    public static void main(String[] args) {
        SpringApplication.run(FrotaApplication.class, args);
    }
}
