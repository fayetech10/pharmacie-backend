package com.csu.pharmacie.cartes.service;

import com.csu.pharmacie.cartes.depot.DepotCarte;
import com.csu.pharmacie.cartes.depot.DepotEnrolement;
import com.csu.pharmacie.cartes.depot.DepotLigneReclamation;
import com.csu.pharmacie.cartes.depot.DepotPersonne;
import com.csu.pharmacie.cartes.depot.DepotReclamation;
import com.csu.pharmacie.cartes.regles.Normalisation;
import com.csu.pharmacie.entity.cartes.CarteBeneficiaire;
import com.csu.pharmacie.entity.cartes.LigneReclamation;
import com.csu.pharmacie.entity.cartes.PersonneEnrolee;
import com.csu.pharmacie.entity.cartes.ReclamationCarte;
import com.csu.pharmacie.entity.cartes.StatutCarte;
import com.csu.pharmacie.entity.cartes.StatutLigneReclamation;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Relie les cartes produites aux enrôlements saisis et aux réclamations en attente. */
@Service
@RequiredArgsConstructor
public class ServiceRapprochement {

    private final DepotCarte cartes;
    private final DepotPersonne personnes;
    private final DepotEnrolement enrolements;
    private final DepotLigneReclamation lignes;
    private final DepotReclamation reclamations;
    private final ServiceNotifications notifications;
    private final ServiceJournal journal;

    public record Bilan(int enrolements, int reclamations) {
    }

    /** À chaque import : seules les cartes nouvelles sont examinées. */
    @Transactional
    public Bilan apresImport(List<CarteBeneficiaire> nouvelles) {
        return new Bilan(rapprocherEnrolements(nouvelles, personnes.findByProduiteFalse()), rapprocherReclamations(nouvelles));
    }

    /** Relance complète, à la demande de l'administrateur. */
    @Transactional
    public Bilan toutRapprocher() {
        List<PersonneEnrolee> attente = personnes.findByProduiteFalse();
        Map<String, CarteBeneficiaire> candidates = new LinkedHashMap<>();
        parPaquets(attente.stream().map(PersonneEnrolee::getNin).toList(), cartes::findByNinIn)
                .forEach(c -> candidates.put(c.getId(), c));
        parPaquets(attente.stream().map(PersonneEnrolee::getNomCle).toList(), cartes::findByNomCleIn)
                .forEach(c -> candidates.put(c.getId(), c));
        List<LigneReclamation> signalees = lignes.enAttenteDeCarte();
        List<CarteBeneficiaire> signalables = new ArrayList<>(
                parPaquets(signalees.stream().map(l -> Normalisation.code(l.getNumeroCarte())).toList(), cartes::findByNumeroNormaliseIn));
        signalables.addAll(parPaquets(signalees.stream().map(l -> Normalisation.code(l.getCodeProduit())).toList(), cartes::findByCodeNormaliseIn));
        Bilan bilan = new Bilan(rapprocherEnrolements(candidates.values(), attente), rapprocherReclamations(signalables));
        journal.tracer("Rapprochement relancé", "Enrôlements", bilan.enrolements() + " personne(s), " + bilan.reclamations() + " réclamation(s)");
        return bilan;
    }

    // ────────────────────────────── enrôlements ──────────────────────────────

    /**
     * Trois règles, de la plus sûre à la moins sûre : même NIN ; même n° d'extrait et même date
     * de naissance ; même nom et même date de naissance si la correspondance est unique. Chaque
     * règle parcourt toutes les cartes avant la suivante : un nom ne prend jamais la place d'un NIN.
     */
    private int rapprocherEnrolements(Collection<CarteBeneficiaire> nouvelles, List<PersonneEnrolee> attente) {
        if (attente.isEmpty() || nouvelles.isEmpty()) {
            return 0;
        }
        Set<String> prises = new HashSet<>();
        Set<String> dossiers = new HashSet<>();
        List<PersonneEnrolee> trouvees = new ArrayList<>();

        Map<String, List<CarteBeneficiaire>> parNin = indexer(nouvelles, CarteBeneficiaire::getNin);
        for (String mode : List.of("NIN", "EXTRAIT")) {
            for (PersonneEnrolee p : attente) {
                boolean nin = Normalisation.ninValide(p.getNin());
                if (p.isProduite() || p.getNin() == null || nin != mode.equals("NIN")) {
                    continue;
                }
                parNin.getOrDefault(p.getNin(), List.of()).stream()
                        .filter(c -> !prises.contains(c.getId()))
                        .filter(c -> nin || p.getDateNaissance() != null && p.getDateNaissance().equals(c.getDateNaissance()))
                        .findFirst().ifPresent(c -> lier(p, c, mode, prises, trouvees, dossiers));
            }
        }

        Map<String, List<PersonneEnrolee>> parNom = attente.stream()
                .filter(p -> !p.isProduite() && p.getDateNaissance() != null && p.getNomCle() != null)
                .collect(Collectors.groupingBy(p -> p.getNomCle() + "|" + p.getDateNaissance()));
        indexer(nouvelles, c -> c.getNomCle() == null || c.getDateNaissance() == null ? null : c.getNomCle() + "|" + c.getDateNaissance())
                .forEach((cle, homonymes) -> {
                    List<PersonneEnrolee> candidats = parNom.getOrDefault(cle, List.of());
                    List<CarteBeneficiaire> libres = homonymes.stream().filter(c -> !prises.contains(c.getId())).toList();
                    if (candidats.size() == 1 && libres.size() == 1) {
                        // Deux NIN valides et différents : ce sont deux personnes, malgré le même nom.
                        if (!ninsContraires(candidats.get(0), libres.get(0))) {
                            lier(candidats.get(0), libres.get(0), "NOM", prises, trouvees, dossiers);
                        }
                        return;
                    }
                    for (CarteBeneficiaire carte : libres) {
                        List<PersonneEnrolee> memeAgent = candidats.stream()
                                .filter(p -> !p.isProduite() && agentsDe(carte).contains(p.getAgentId()) && !ninsContraires(p, carte)).toList();
                        if (memeAgent.size() == 1) {
                            lier(memeAgent.get(0), carte, "NOM", prises, trouvees, dossiers);
                        }
                    }
                });

        personnes.saveAllAndFlush(trouvees);
        dossiers.forEach(this::recompter);
        return trouvees.size();
    }

    private void lier(PersonneEnrolee p, CarteBeneficiaire c, String mode, Set<String> prises,
                      List<PersonneEnrolee> trouvees, Set<String> dossiers) {
        p.setProduite(true);
        p.setCarteId(c.getId());
        p.setCodeImmatriculation(c.getCodeImmatriculation());
        p.setDateProduction(c.getDateProduction());
        p.setModeRapprochement(mode);
        if (c.getPhotoId() == null && p.getPhotoId() != null) {
            c.setPhotoId(p.getPhotoId());
            cartes.save(c);
        }
        prises.add(c.getId());
        trouvees.add(p);
        dossiers.add(p.getEnrolementId());
    }

    private static boolean ninsContraires(PersonneEnrolee p, CarteBeneficiaire c) {
        return Normalisation.ninValide(p.getNin()) && Normalisation.ninValide(c.getNin()) && !p.getNin().equals(c.getNin());
    }

    private static Set<String> agentsDe(CarteBeneficiaire c) {
        Set<String> agents = new HashSet<>();
        agents.add(c.getAgentId());
        agents.add(c.getEnroleParId());
        agents.remove(null);
        return agents;
    }

    private void recompter(String enrolementId) {
        enrolements.findById(enrolementId).ifPresent(e -> {
            List<PersonneEnrolee> membres = personnes.findByEnrolementIdOrderByOrdre(enrolementId);
            e.setNbPersonnes(membres.size());
            e.setNbProduites((int) membres.stream().filter(PersonneEnrolee::isProduite).count());
            enrolements.save(e);
        });
    }

    // ────────────────────────────── réclamations ──────────────────────────────

    private int rapprocherReclamations(Collection<CarteBeneficiaire> nouvelles) {
        Map<String, List<CarteBeneficiaire>> parNumero = indexer(nouvelles, CarteBeneficiaire::getNumeroNormalise);
        Map<String, List<CarteBeneficiaire>> parCode = indexer(nouvelles, CarteBeneficiaire::getCodeNormalise);
        int liees = 0;
        for (LigneReclamation ligne : lignes.enAttenteDeCarte()) {
            CarteBeneficiaire carte = premiere(parNumero, Normalisation.code(ligne.getNumeroCarte()));
            carte = carte != null ? carte : premiere(parCode, Normalisation.code(ligne.getCodeProduit()));
            if (carte != null && lierReclamation(ligne, carte)) {
                liees++;
            }
        }
        return liees;
    }

    /**
     * Lie une carte à la personne réclamée. Une carte qui n'avait pas d'agent revient à celui
     * qui a réclamé. Faux si la carte est déjà liée à une autre réclamation.
     */
    @Transactional
    public boolean lierReclamation(LigneReclamation ligne, CarteBeneficiaire carte) {
        if (carte.getReclamationLigneId() != null && !carte.getReclamationLigneId().equals(ligne.getId())) {
            return false;
        }
        ligne.setCarteId(carte.getId());
        ligne.setStatut(StatutLigneReclamation.CARTE_RECUE);
        lignes.save(ligne);
        carte.setReclamationLigneId(ligne.getId());
        ReclamationCarte dossier = reclamations.findById(ligne.getReclamationId()).orElseThrow();
        if (carte.getAgentId() == null && carte.getStatut() == StatutCarte.PRODUITE) {
            carte.setAgentId(dossier.getAgentId());
            carte.setAgentNom(dossier.getAgentNom());
            carte.setAttribuePar("Réclamation " + dossier.getNumero());
            carte.setDateAttribution(LocalDateTime.now());
        }
        cartes.save(carte);
        notifications.envoyer(dossier.getAgentId(), "La carte de " + carte.getNomComplet() + " (réclamation " + dossier.getNumero()
                + ") est produite.", "/reclamations/" + dossier.getId());
        return true;
    }

    // ────────────────────────────── outils ──────────────────────────────

    private static <T> T premiere(Map<String, List<T>> index, String cle) {
        List<T> trouvees = cle == null ? List.of() : index.getOrDefault(cle, List.of());
        return trouvees.isEmpty() ? null : trouvees.get(0);
    }

    private static Map<String, List<CarteBeneficiaire>> indexer(Collection<CarteBeneficiaire> cartes,
                                                                Function<CarteBeneficiaire, String> cle) {
        Map<String, List<CarteBeneficiaire>> index = new HashMap<>();
        for (CarteBeneficiaire carte : cartes) {
            String valeur = cle.apply(carte);
            if (valeur != null) {
                index.computeIfAbsent(valeur, k -> new ArrayList<>()).add(carte);
            }
        }
        return index;
    }

    /** Une clause IN par paquet de 1 000 : PostgreSQL limite le nombre de paramètres d'une requête. */
    static <T> List<T> parPaquets(Collection<String> cles, Function<Collection<String>, List<T>> requete) {
        List<String> distinctes = cles.stream().filter(Objects::nonNull).distinct().toList();
        List<T> resultat = new ArrayList<>();
        for (int i = 0; i < distinctes.size(); i += 1000) {
            resultat.addAll(requete.apply(distinctes.subList(i, Math.min(distinctes.size(), i + 1000))));
        }
        return resultat;
    }
}
