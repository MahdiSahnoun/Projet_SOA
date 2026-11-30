package com.donsang.gateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;

/**
 * API Gateway HÉMA : point d'entrée unique du frontend.
 *
 * <p>Rôle : router {@code /api/**} vers le service Dons ({@code lb://dons})
 * en relayant le header {@code Authorization: Bearer} sans y toucher.
 * La validation du JWT Keycloak reste entièrement assurée par le service Dons.
 */
@SpringBootApplication
@EnableDiscoveryClient
public class GatewayApplication {

    public static void main(String[] args) {
        SpringApplication.run(GatewayApplication.class, args);
    }
}
