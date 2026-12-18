package com.csu.pharmacie.cartes.config;

import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Vérifie la présence des tables créées par le service identité.
 */
@Component
@RequiredArgsConstructor
public class PreparationBase implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(PreparationBase.class);

    private final JdbcTemplate jdbc;

    @Override
    public void run(String... args) {
        Integer tables = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.tables WHERE table_name = 'cartes_production'", Integer.class);
        if (tables == null || tables == 0) {
            log.error("Tables « cartes_* » absentes : démarrez service-identite (recompilé) une première fois, "
                    + "il est seul à créer le schéma.");
        }
    }
}
