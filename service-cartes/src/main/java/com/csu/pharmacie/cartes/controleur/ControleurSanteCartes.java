package com.csu.pharmacie.cartes.controleur;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Sonde commune, avec vérification de la connexion PostgreSQL de Cartes. */
@RestController
@RequestMapping("/api/health")
public class ControleurSanteCartes extends com.csu.pharmacie.commun.web.ControleurSante {

    private final JdbcTemplate jdbc;

    public ControleurSanteCartes(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @GetMapping
    public Map<String, Object> sante() {
        jdbc.queryForObject("SELECT 1", Integer.class);
        return super.sante();
    }
}
