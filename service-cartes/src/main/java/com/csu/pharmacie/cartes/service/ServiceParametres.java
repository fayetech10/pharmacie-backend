package com.csu.pharmacie.cartes.service;

import com.csu.pharmacie.cartes.depot.DepotParametre;
import com.csu.pharmacie.cartes.regles.Normalisation;
import com.csu.pharmacie.commun.web.ExceptionMetier;
import com.csu.pharmacie.entity.cartes.ParametreCarte;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.Year;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** Réglages modifiables par l'administrateur, numérotation des dossiers et verrou d'import. */
@Service
@RequiredArgsConstructor
public class ServiceParametres {

    private static final String RELANCE_AUTO = "relance.automatique";
    private static final String JOURS_DORMANCE = "relance.jours";
    private static final String FREQUENCE = "relance.frequence";
    private static final String SAISIES_REGIONALES = "saisies.regionales";
    private static final String SAISIE_MANUELLE = "saisie.manuelle.jusqu";
    private static final String SAISIES_PAR_DEFAUT = "Oumar Athie\nCheikh Fall\nOumou Sam";

    private final DepotParametre depot;
    private final JdbcTemplate jdbc;
    private final ServiceJournal journal;

    public record Parametres(boolean relanceAutomatique, int joursDormance, int frequenceRelance,
                             List<String> saisiesRegionales, LocalDateTime saisieManuelleJusqua) {
    }

    /** Champs modifiables ; {@code null} = inchangé. */
    public record Modification(Boolean relanceAutomatique, Integer joursDormance, Integer frequenceRelance,
                               List<String> saisiesRegionales) {
    }

    public Parametres lire() {
        String jusqua = valeur(SAISIE_MANUELLE, "");
        LocalDateTime fin = jusqua.isEmpty() ? null : LocalDateTime.parse(jusqua);
        return new Parametres(
                Boolean.parseBoolean(valeur(RELANCE_AUTO, "true")),
                Integer.parseInt(valeur(JOURS_DORMANCE, "30")),
                Integer.parseInt(valeur(FREQUENCE, "7")),
                valeur(SAISIES_REGIONALES, SAISIES_PAR_DEFAUT).lines().map(String::trim).filter(l -> !l.isEmpty()).toList(),
                fin != null && fin.isAfter(LocalDateTime.now()) ? fin : null);
    }

    /** Clés de nom des personnes du Service Régional : leurs saisies sont des importations directes. */
    public Set<String> clesSaisiesRegionales() {
        return lire().saisiesRegionales().stream().map(Normalisation::cleNom).collect(Collectors.toSet());
    }

    public boolean saisieManuelleAutorisee() {
        return lire().saisieManuelleJusqua() != null;
    }

    @Transactional
    public Parametres modifier(Modification m) {
        if (m.relanceAutomatique() != null) {
            ecrire(RELANCE_AUTO, m.relanceAutomatique().toString());
        }
        if (m.joursDormance() != null) {
            ecrire(JOURS_DORMANCE, borner(m.joursDormance(), "Le délai de dormance"));
        }
        if (m.frequenceRelance() != null) {
            ecrire(FREQUENCE, borner(m.frequenceRelance(), "La fréquence de relance"));
        }
        if (m.saisiesRegionales() != null) {
            ecrire(SAISIES_REGIONALES, String.join("\n", m.saisiesRegionales()));
        }
        journal.tracer("Paramètres modifiés", "Sauvegardes et relances", null);
        return lire();
    }

    /** Autorise la saisie manuelle d'un adhérent de 4 heures à 7 jours ; 0 y met fin. */
    @Transactional
    public Parametres autoriserSaisieManuelle(int heures) {
        if (heures != 0 && (heures < 4 || heures > 168)) {
            throw ExceptionMetier.invalide("L'autorisation doit durer entre 4 heures et 7 jours.");
        }
        ecrire(SAISIE_MANUELLE, heures == 0 ? "" : LocalDateTime.now().plusHours(heures).toString());
        journal.tracer(heures == 0 ? "Saisie manuelle fermée" : "Saisie manuelle autorisée", "Adhérents",
                heures == 0 ? null : heures + " h");
        return lire();
    }

    /** Numéro suivant, sans trou ni doublon : REC-2026-00001. Exige une transaction en cours. */
    @Transactional(propagation = Propagation.MANDATORY)
    public String numeroSuivant(String prefixe) {
        int annee = Year.now().getValue();
        ParametreCarte compteur = verrouiller("compteur." + prefixe + "." + annee);
        int suivant = Integer.parseInt(compteur.getValeur()) + 1;
        compteur.setValeur(String.valueOf(suivant));
        return String.format("%s-%d-%05d", prefixe, annee, suivant);
    }

    /** Un seul import à la fois : deux imports simultanés du même fichier créeraient des doublons. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void verrouImport() {
        verrouiller("verrou.import");
    }

    private ParametreCarte verrouiller(String cle) {
        // Création atomique : deux premiers appels simultanés ne se gênent pas.
        jdbc.update("insert into cartes_parametres (cle, valeur) values (?, '0') on conflict (cle) do nothing", cle);
        return depot.verrouiller(cle).orElseThrow();
    }

    private String valeur(String cle, String defaut) {
        return depot.findById(cle).map(ParametreCarte::getValeur).orElse(defaut);
    }

    private void ecrire(String cle, String valeur) {
        depot.save(new ParametreCarte(cle, valeur));
    }

    private static String borner(int jours, String libelle) {
        if (jours < 1 || jours > 365) {
            throw ExceptionMetier.invalide(libelle + " doit être compris entre 1 et 365 jours.");
        }
        return String.valueOf(jours);
    }
}
