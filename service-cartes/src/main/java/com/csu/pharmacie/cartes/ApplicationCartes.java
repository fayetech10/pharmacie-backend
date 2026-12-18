package com.csu.pharmacie.cartes;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Suivi des cartes SEN-CSU : production, distribution, réclamations et enrôlements (port 8086).
 *
 * <p>Un seul service découpé en paquets plutôt que plusieurs : le volume (quelques centaines
 * de milliers de cartes) ne justifie pas davantage, et les rapprochements entre cartes,
 * réclamations et enrôlements tiennent ainsi dans une même transaction.</p>
 */
@SpringBootApplication
@EnableScheduling
@EntityScan("com.csu.pharmacie.entity")
@EnableJpaRepositories("com.csu.pharmacie.cartes.depot")
public class ApplicationCartes {

    public static void main(String[] args) {
        SpringApplication.run(ApplicationCartes.class, args);
    }
}
