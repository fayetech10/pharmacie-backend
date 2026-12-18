package com.csu.pharmacie.cartes.service;

import com.csu.pharmacie.cartes.config.Session;
import com.csu.pharmacie.cartes.depot.DepotCarte;
import com.csu.pharmacie.cartes.depot.DepotLot;
import com.csu.pharmacie.cartes.regles.ColonnesProduction;
import com.csu.pharmacie.cartes.regles.FeuillesInconnu;
import com.csu.pharmacie.cartes.regles.Normalisation;
import com.csu.pharmacie.commun.web.ExceptionMetier;
import com.csu.pharmacie.entity.cartes.CarteBeneficiaire;
import com.csu.pharmacie.entity.cartes.EtatReception;
import com.csu.pharmacie.entity.cartes.LotImport;
import com.csu.pharmacie.entity.cartes.StatutCarte;
import com.csu.pharmacie.entity.cartes.StatutReceptionLot;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.InputStream;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Import des fichiers de production, en deux modes : une feuille par agent, ou une feuille
 * par enrôlement de groupe. Un import peut être relancé sans risque : les cartes déjà
 * connues, archives comprises, sont ignorées.
 */
@Service
@RequiredArgsConstructor
public class ServiceImport {

    public enum Mode { AGENTS, GROUPES }

    private final DepotCarte cartes;
    private final DepotLot lots;
    private final ServiceComptes comptes;
    private final ServiceParametres parametres;
    private final ServiceRapprochement rapprochement;
    private final ServiceNotifications notifications;
    private final ServiceJournal journal;

    public record Decompte(String nom, int nombre) {
    }

    public record ApercuFeuille(String nom, int cartes, int dejaConnues, int sansIdentifiant, int nonProduites, String erreur,
                                boolean inconnu, String agent, List<Decompte> enroleurs, int serviceRegional,
                                List<Decompte> nonReconnus) {
    }

    /** {@code id} du lot : nul pour un aperçu. */
    public record Rapport(String lotId, Mode mode, int nouvelles, int doublons, int groupesAjoutes, List<String> colonnes,
                          List<ApercuFeuille> feuilles, int enrolementsRapproches, int reclamationsRapprochees) {
    }

    public List<LotImport> historique() {
        return lots.findAllByOrderByDateImportDesc();
    }

    /** Analyse sans rien écrire. {@code inconnues} nul : les feuilles « Inconnu » sont reconnues à leur nom. */
    @Transactional(readOnly = true)
    public Rapport apercevoir(InputStream fichier, Mode mode, int ligneEntetes, Set<String> inconnues) {
        return analyser(LecteurProduction.lire(fichier, ligneEntetes), mode, inconnues).rapport(null, mode, new ServiceRapprochement.Bilan(0, 0));
    }

    @Transactional
    public Rapport importer(InputStream fichier, String nomFichier, Mode mode, int ligneEntetes, Set<String> inconnues) {
        parametres.verrouImport();
        Analyse analyse = analyser(LecteurProduction.lire(fichier, ligneEntetes), mode, inconnues);
        if (analyse.nouvelles.isEmpty() && analyse.completees.isEmpty()) {
            throw ExceptionMetier.invalide("Aucune carte nouvelle dans ce fichier : "
                    + analyse.doublons + " déjà importée(s).");
        }
        LotImport lot = lots.save(LotImport.builder()
                .nomFichier(nomFichier).mode(mode.name()).dateImport(LocalDateTime.now())
                .importePar(Session.courante().nom()).nbCartes(analyse.nouvelles.size()).nbDoublons(analyse.doublons)
                .nbIgnorees(analyse.feuilles.stream().mapToInt(f -> f.sansIdentifiant() + f.nonProduites()).sum())
                .feuilles(analyse.feuilles.stream().filter(f -> f.erreur() == null).map(ApercuFeuille::nom).toList())
                .statutReception(analyse.nouvelles.isEmpty() ? null : StatutReceptionLot.A_RECEPTIONNER)
                .build());
        analyse.nouvelles.forEach(c -> c.setLotId(lot.getId()));
        List<CarteBeneficiaire> enregistrees = cartes.saveAll(analyse.nouvelles);
        cartes.saveAll(analyse.completees);
        cartes.flush();

        ServiceRapprochement.Bilan bilan = rapprochement.apresImport(enregistrees);
        notifier(enregistrees, analyse.completees);
        journal.tracer("Production importée", nomFichier, analyse.nouvelles.size() + " carte(s), " + analyse.doublons + " doublon(s)");
        return analyse.rapport(lot.getId(), mode, bilan);
    }

    // ────────────────────────────── analyse ──────────────────────────────

    private static final class Analyse {
        final List<CarteBeneficiaire> nouvelles = new ArrayList<>();
        /** Cartes déjà importées par agent, auxquelles on ajoute leur groupe. */
        final List<CarteBeneficiaire> completees = new ArrayList<>();
        final List<ApercuFeuille> feuilles = new ArrayList<>();
        final Set<String> colonnes = new LinkedHashSet<>();
        int doublons;

        Rapport rapport(String lotId, Mode mode, ServiceRapprochement.Bilan bilan) {
            return new Rapport(lotId, mode, nouvelles.size(), doublons, completees.size(), List.copyOf(colonnes), feuilles,
                    bilan.enrolements(), bilan.reclamations());
        }
    }

    private Analyse analyser(List<LecteurProduction.Feuille> feuilles, Mode mode, Set<String> inconnues) {
        Analyse analyse = new Analyse();
        Annuaire annuaire = new Annuaire(comptes.deTerrain().stream().filter(ServiceComptes.Compte::actif).toList());
        Set<String> regionales = parametres.clesSaisiesRegionales();

        List<LecteurProduction.Ligne> toutes = feuilles.stream().flatMap(f -> f.produites().stream()).toList();
        Map<String, CarteBeneficiaire> parNumero = new HashMap<>();
        ServiceRapprochement.parPaquets(codes(toutes, ColonnesProduction.NUMERO), cartes::findByNumeroNormaliseIn)
                .forEach(c -> parNumero.put(c.getNumeroNormalise(), c));
        Map<String, CarteBeneficiaire> parCode = new HashMap<>();
        ServiceRapprochement.parPaquets(codes(toutes, ColonnesProduction.CODE), cartes::findByCodeNormaliseIn)
                .forEach(c -> parCode.put(c.getCodeNormalise(), c));

        for (LecteurProduction.Feuille feuille : feuilles) {
            analyse.colonnes.addAll(feuille.colonnes());
            boolean inconnu = mode == Mode.AGENTS && (inconnues == null ? FeuillesInconnu.estInconnu(feuille.nom()) : inconnues.contains(feuille.nom()));
            String telephoneFeuille = telephoneFrequent(feuille.produites());
            ServiceComptes.Compte agent = mode == Mode.GROUPES || inconnu ? null : annuaire.deLaFeuille(feuille.nom(), telephoneFeuille);
            Map<String, Integer> enroleurs = new TreeMap<>();
            Map<String, Integer> nonReconnus = new TreeMap<>();
            int retenues = 0;
            int connues = 0;
            int sansIdentifiant = 0;
            int regionalesFeuille = 0;

            for (LecteurProduction.Ligne ligne : feuille.produites()) {
                CarteBeneficiaire carte = versCarte(ligne);
                if (carte.getNumeroNormalise() == null && carte.getCodeNormalise() == null) {
                    sansIdentifiant++;
                    continue;
                }
                if (mode == Mode.AGENTS) {
                    carte.setAgentFeuille(feuille.nom());
                    carte.setFeuilleCle(Normalisation.cleNom(feuille.nom()));
                    carte.setFeuilleTelephone(telephoneFeuille);
                    carte.setInconnu(inconnu);
                    if (agent != null) {
                        carte.setAgentId(agent.id());
                        carte.setAgentNom(agent.nomComplet());
                        carte.setDateAttribution(carte.getDateProduction());
                    }
                } else {
                    rattacherGroupe(carte, feuille.nom(), annuaire, regionales);
                }

                CarteBeneficiaire existante = doublon(carte, parNumero, parCode);
                if (existante != null) {
                    if (mode == Mode.GROUPES && existante.getGroupeCle() == null && !existante.isArchivee() && existante.getId() != null) {
                        completerGroupe(existante, carte);
                        analyse.completees.add(existante);
                    } else {
                        connues++;
                        analyse.doublons++;
                        continue;
                    }
                } else {
                    analyse.nouvelles.add(carte);
                    if (carte.getNumeroNormalise() != null) {
                        parNumero.put(carte.getNumeroNormalise(), carte);
                    }
                    if (carte.getCodeNormalise() != null) {
                        parCode.putIfAbsent(carte.getCodeNormalise(), carte);
                    }
                }
                retenues++;
                if (mode == Mode.GROUPES) {
                    if (carte.isSaisieRegionale()) {
                        regionalesFeuille++;
                    } else if (carte.getEnroleParId() != null) {
                        enroleurs.merge(carte.getEnroleParNom(), 1, Integer::sum);
                    } else {
                        nonReconnus.merge(carte.getSaisiePar() != null ? carte.getSaisiePar() : carte.getSaisieTelephone(), 1, Integer::sum);
                    }
                }
            }
            analyse.feuilles.add(new ApercuFeuille(feuille.nom(), retenues, connues, sansIdentifiant, feuille.nonProduites(),
                    feuille.erreur(), inconnu, agent == null ? null : agent.nomComplet(), decomptes(enroleurs), regionalesFeuille,
                    decomptes(nonReconnus)));
        }
        return analyse;
    }

    /**
     * Même n° de carte ; à défaut de n° d'un côté ou de l'autre, même code d'immatriculation.
     * Une carte refaite (nouveau n°, même code) n'est donc pas prise pour un doublon.
     */
    static CarteBeneficiaire doublon(CarteBeneficiaire carte, Map<String, CarteBeneficiaire> parNumero,
                                     Map<String, CarteBeneficiaire> parCode) {
        if (carte.getNumeroNormalise() != null && parNumero.containsKey(carte.getNumeroNormalise())) {
            return parNumero.get(carte.getNumeroNormalise());
        }
        CarteBeneficiaire memeCode = carte.getCodeNormalise() == null ? null : parCode.get(carte.getCodeNormalise());
        return memeCode != null && (carte.getNumeroNormalise() == null || memeCode.getNumeroNormalise() == null) ? memeCode : null;
    }

    private static CarteBeneficiaire versCarte(LecteurProduction.Ligne l) {
        String prenom = l.texte(ColonnesProduction.PRENOM);
        String nom = l.texte(ColonnesProduction.NOM);
        String nin = Normalisation.code(l.texte(ColonnesProduction.NIN));
        String saisieNom = Normalisation.videVersNul(Normalisation.nomComplet(
                l.texte(ColonnesProduction.SAISIE_PRENOM), l.texte(ColonnesProduction.SAISIE_NOM)));
        CarteBeneficiaire c = new CarteBeneficiaire();
        c.setStatut(StatutCarte.PRODUITE);
        c.setReception(EtatReception.ATTENDUE);
        c.setDateProduction(LocalDateTime.now());
        c.setNumeroCarte(l.texte(ColonnesProduction.NUMERO));
        c.setNumeroNormalise(Normalisation.code(c.getNumeroCarte()));
        c.setCodeImmatriculation(l.texte(ColonnesProduction.CODE));
        c.setCodeNormalise(Normalisation.code(c.getCodeImmatriculation()));
        c.setCodeFamille(l.texte(ColonnesProduction.FAMILLE));
        c.setMatriculeAdherent(l.texte(ColonnesProduction.MATRICULE));
        c.setPrenom(prenom);
        c.setNom(nom);
        c.setNomComplet(Normalisation.nomComplet(prenom, nom));
        c.setNomCle(Normalisation.videVersNul(Normalisation.cleNom(prenom, nom)));
        String sexe = Normalisation.texte(l.texte(ColonnesProduction.SEXE));
        c.setSexe(sexe.startsWith("F") ? "F" : sexe.startsWith("M") || sexe.startsWith("H") ? "M" : null);
        c.setDateNaissance(l.date(ColonnesProduction.NAISSANCE));
        c.setTelephone(l.texte(ColonnesProduction.TELEPHONE));
        c.setCommune(l.texte(ColonnesProduction.COMMUNE));
        c.setQualite(l.texte(ColonnesProduction.QUALITE));
        c.setAdresse(l.texte(ColonnesProduction.ADRESSE));
        c.setNin(nin);
        c.setDateEnregistrement(l.date(ColonnesProduction.ENREGISTREMENT));
        c.setSaisiePar(saisieNom);
        c.setSaisieCle(saisieNom == null ? null : Normalisation.cleNom(saisieNom));
        c.setSaisieTelephone(Normalisation.telephone(l.texte(ColonnesProduction.SAISIE_TEL)));
        c.setDonnees(new LinkedHashMap<>(l.donnees()));
        c.setTexteRecherche(ServiceCartes.texteRecherche(c));
        return c;
    }

    private static void rattacherGroupe(CarteBeneficiaire carte, String groupe, Annuaire annuaire, Set<String> regionales) {
        carte.setGroupeEnrolement(groupe);
        carte.setGroupeCle(Normalisation.texte(groupe));
        boolean vide = carte.getSaisieCle() == null && carte.getSaisieTelephone() == null;
        if (vide || regionales.contains(carte.getSaisieCle())) {
            carte.setSaisieRegionale(true);
            return;
        }
        ServiceComptes.Compte agent = annuaire.parNom(carte.getSaisieCle(), carte.getSaisieTelephone());
        if (agent != null) {
            carte.setEnroleParId(agent.id());
            carte.setEnroleParNom(agent.nomComplet());
        }
    }

    private static void completerGroupe(CarteBeneficiaire existante, CarteBeneficiaire lue) {
        existante.setGroupeEnrolement(lue.getGroupeEnrolement());
        existante.setGroupeCle(lue.getGroupeCle());
        existante.setSaisieRegionale(lue.isSaisieRegionale());
        existante.setEnroleParId(lue.getEnroleParId());
        existante.setEnroleParNom(lue.getEnroleParNom());
    }

    /** Agents retrouvés par nom de feuille, nom complet ou téléphone. */
    static final class Annuaire {
        private final Map<String, ServiceComptes.Compte> parFeuille = new HashMap<>();
        private final Map<String, ServiceComptes.Compte> parNom = new HashMap<>();
        private final Map<String, ServiceComptes.Compte> parTelephone = new HashMap<>();

        Annuaire(Collection<ServiceComptes.Compte> agents) {
            for (ServiceComptes.Compte agent : agents) {
                if (agent.nomFeuille() != null) {
                    parFeuille.putIfAbsent(Normalisation.cleNom(agent.nomFeuille()), agent);
                }
                parNom.putIfAbsent(Normalisation.cleNom(agent.nomComplet()), agent);
                String telephone = Normalisation.telephone(agent.telephone());
                if (telephone != null) {
                    parTelephone.putIfAbsent(telephone, agent);
                }
            }
        }

        ServiceComptes.Compte deLaFeuille(String feuille, String telephone) {
            ServiceComptes.Compte agent = parFeuille.get(Normalisation.cleNom(feuille));
            return agent != null ? agent : parNom(Normalisation.cleNom(feuille), telephone);
        }

        ServiceComptes.Compte parNom(String cleNom, String telephone) {
            ServiceComptes.Compte agent = cleNom == null ? null : parNom.get(cleNom);
            return agent != null || telephone == null ? agent : parTelephone.get(telephone);
        }
    }

    private static String telephoneFrequent(List<LecteurProduction.Ligne> lignes) {
        return lignes.stream().map(l -> Normalisation.telephone(l.texte(ColonnesProduction.SAISIE_TEL)))
                .filter(Objects::nonNull)
                .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()))
                .entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(null);
    }

    private static List<String> codes(List<LecteurProduction.Ligne> lignes, ColonnesProduction colonne) {
        return lignes.stream().map(l -> Normalisation.code(l.texte(colonne))).filter(Objects::nonNull).toList();
    }

    private static List<Decompte> decomptes(Map<String, Integer> nombres) {
        return nombres.entrySet().stream().map(e -> new Decompte(e.getKey(), e.getValue())).toList();
    }

    private void notifier(List<CarteBeneficiaire> nouvelles, List<CarteBeneficiaire> completees) {
        nouvelles.stream().filter(c -> c.getAgentId() != null && c.getGroupeCle() == null)
                .collect(Collectors.groupingBy(CarteBeneficiaire::getAgentId, Collectors.counting()))
                .forEach((agent, nombre) -> notifications.envoyer(agent,
                        nombre + " nouvelle(s) carte(s) produite(s) pour vous.", "/mes-cartes?onglet=PRODUITE"));
        List<CarteBeneficiaire> deGroupe = new ArrayList<>(nouvelles);
        deGroupe.addAll(completees);
        deGroupe.stream().filter(c -> c.getEnroleParId() != null)
                .collect(Collectors.groupingBy(CarteBeneficiaire::getEnroleParId,
                        Collectors.groupingBy(CarteBeneficiaire::getGroupeEnrolement, Collectors.counting())))
                .forEach((agent, groupes) -> groupes.forEach((groupe, nombre) -> notifications.envoyer(agent,
                        "Groupe « " + groupe + " » : " + nombre + " carte(s) de vos bénéficiaires sont produites et à la distribution.",
                        "/mes-groupes")));
        if (!nouvelles.isEmpty()) {
            notifications.envoyerAuxRoles(nouvelles.size() + " carte(s) importée(s) : comptez-les et certifiez leur réception avant toute remise.",
                    "/receptions", com.csu.pharmacie.entity.Role.CARTES_DISTRIBUTION);
        }
        long inconnues = nouvelles.stream().filter(CarteBeneficiaire::isInconnu).count();
        if (inconnues > 0) {
            notifications.envoyerAuxRoles(inconnues + " carte(s) « Inconnu » à identifier.", "/inconnues",
                    com.csu.pharmacie.entity.Role.CARTES_AGENT, com.csu.pharmacie.entity.Role.CARTES_TSI);
        }
    }
}
