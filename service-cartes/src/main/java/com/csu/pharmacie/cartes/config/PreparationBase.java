package com.csu.pharmacie.cartes.config;

import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Lève la contrainte CHECK figée sur {@code users.role}.
 *
 * <p>Hibernate l'a créée avec les rôles connus ce jour-là et ne la met jamais à jour : sur
 * une base en service, créer un compte {@code CARTES_*} échouerait. Le cœur la supprime
 * aussi à son démarrage, mais ce service doit pouvoir fonctionner sans lui. Idempotent.</p>
 */
@Component
@RequiredArgsConstructor
public class PreparationBase implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(PreparationBase.class);

    private final JdbcTemplate jdbc;

    @Override
    public void run(String... args) {
        try {
            jdbc.execute("ALTER TABLE users DROP CONSTRAINT IF EXISTS users_role_check");
        } catch (Exception e) {
            log.warn("Contrainte users_role_check non supprimée : {}", e.getMessage());
        }
        Integer tables = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.tables WHERE table_name = 'cartes_production'", Integer.class);
        if (tables == null || tables == 0) {
            log.error("Tables « cartes_* » absentes : démarrez service-identite (recompilé) une première fois, "
                    + "il est seul à créer le schéma.");
            return;
        }
        miseAJour();
    }

    /**
     * Évolutions du schéma, appliquées ici pour ne pas dépendre d'un redémarrage de service-identite :
     * rejet des réclamations (statut REJETEE, motif). Idempotent.
     */
    private void miseAJour() {
        try {
            jdbc.execute("ALTER TABLE cartes_reclamations ADD COLUMN IF NOT EXISTS motif_rejet VARCHAR(1000)");
            jdbc.execute("ALTER TABLE cartes_reclamations ADD COLUMN IF NOT EXISTS rejete_par VARCHAR(255)");
            // Contrainte CHECK figée par Hibernate sur les statuts connus à la création : refaite d'après l'énumération.
            String valeurs = java.util.Arrays.stream(com.csu.pharmacie.entity.cartes.StatutReclamation.values())
                    .map(v -> "'" + v.name() + "'").collect(java.util.stream.Collectors.joining(", "));
            jdbc.execute("ALTER TABLE cartes_reclamations DROP CONSTRAINT IF EXISTS cartes_reclamations_statut_check");
            jdbc.execute("ALTER TABLE cartes_reclamations ADD CONSTRAINT cartes_reclamations_statut_check CHECK (statut IN (" + valeurs + "))");
        } catch (Exception e) {
            log.error("Mise à jour du schéma des réclamations impossible : {}", e.getMessage());
        }
    }
}
