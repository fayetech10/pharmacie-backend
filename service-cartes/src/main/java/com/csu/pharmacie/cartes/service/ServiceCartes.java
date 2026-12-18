package com.csu.pharmacie.cartes.service;

import com.csu.pharmacie.cartes.config.Session;
import com.csu.pharmacie.cartes.depot.DepotCarte;
import com.csu.pharmacie.cartes.dto.CarteResume;
import com.csu.pharmacie.cartes.regles.Normalisation;
import com.csu.pharmacie.commun.web.ExceptionMetier;
import com.csu.pharmacie.entity.Role;
import com.csu.pharmacie.entity.cartes.CarteBeneficiaire;
import com.csu.pharmacie.entity.cartes.StatutCarte;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Parcours des cartes : PRODUITE → REMISE_AGENT → REMISE_BENEFICIAIRE, ou remise directe.
 *
 * <p>Une action porte sur toute la sélection ou sur rien : si une carte n'est plus dans
 * l'état attendu, l'ensemble est refusé et l'utilisateur sait lesquelles.</p>
 */
@Service
@RequiredArgsConstructor
public class ServiceCartes {

    private static final int SELECTION_MAX = 5000;
    private static final String NON_RECUES = "n'ont pas été réceptionnées par la distribution : certifiez d'abord la réception de leur lot";

    /** Une carte ne sort de la distribution qu'une fois sa réception certifiée. */
    static boolean recue(CarteBeneficiaire c) {
        return c.getReception() == null || c.getReception() == com.csu.pharmacie.entity.cartes.EtatReception.RECUE;
    }

    private final DepotCarte depot;
    private final RechercheCartes recherche;
    private final ServiceComptes comptes;
    private final ServiceNotifications notifications;
    private final ServiceJournal journal;

    public record ListeCartes(long total, List<CarteResume> cartes) {
    }

    /** Responsable de groupe qui retire les cartes ; nul si chacun retire la sienne. */
    public record Responsable(String nom, String telephone, String piece) {
    }

    public record Source(String cle, String libelle, String type, long aRemettre, long total, String detail) {
    }

    public record Etape(String libelle, LocalDateTime date, String auteur, String detail) {
    }

    public record Fiche(CarteResume carte, String prenom, String nom, String nin, String codeFamille, String matriculeAdherent,
                        Map<String, String> donnees, List<Etape> parcours) {
    }

    public record MonGroupe(String nom, long beneficiaires, long remis, List<String> responsables, List<CarteResume> cartes) {
    }

    // ────────────────────────────── lecture ──────────────────────────────

    /** Un agent ou un TSI voit ses cartes, les « Inconnu » libres et celles qu'il a enrôlées. */
    static boolean visible(CarteBeneficiaire carte, Session session) {
        return !session.estDeTerrain()
                || session.id().equals(carte.getAgentId())
                || session.id().equals(carte.getEnroleParId())
                || carte.isInconnu() && carte.getAgentId() == null;
    }

    static String texteRecherche(CarteBeneficiaire c) {
        return Normalisation.texte(java.util.stream.Stream.of(c.getNomComplet(), c.getCodeNormalise(), c.getNumeroNormalise(),
                        c.getCodeFamille(), c.getTelephone(), Normalisation.telephone(c.getTelephone()), c.getNin(),
                        c.getAdresse(), c.getSaisiePar())
                .filter(Objects::nonNull).collect(Collectors.joining(" ")));
    }

    @Transactional(readOnly = true)
    public ListeCartes lister(RechercheCartes.Filtre filtre, int page, int taille) {
        RechercheCartes.Page resultat = recherche.page(filtre, page, taille);
        return new ListeCartes(resultat.total(), resultat.cartes().stream().map(CarteResume::de).toList());
    }

    @Transactional(readOnly = true)
    public List<String> identifiants(RechercheCartes.Filtre filtre) {
        return recherche.identifiants(filtre);
    }

    /** Cartes d'un groupe choisi, pour les montrer cochées avant la remise. */
    @Transactional(readOnly = true)
    public List<CarteResume> parIdentifiants(List<String> ids) {
        if (ids == null || ids.size() > SELECTION_MAX) {
            throw ExceptionMetier.invalide("Sélection invalide.");
        }
        Session session = Session.courante();
        return depot.findAllById(ids).stream().filter(c -> visible(c, session))
                .sorted(Comparator.comparing(CarteBeneficiaire::getNomComplet)).map(CarteResume::de).toList();
    }

    public RechercheCartes.Filtre restreindreAMoi(RechercheCartes.Filtre f) {
        return new RechercheCartes.Filtre("agent:" + Session.courante().id(), f.statut(), f.recherche(), f.champDate(), f.du(), f.au(), f.adresse());
    }

    @Transactional(readOnly = true)
    public List<CarteResume> rechercher(String saisie) {
        return recherche.beneficiaire(saisie, Session.courante(), 100).stream().map(CarteResume::de).toList();
    }

    /** Sources proposées à la distribution, avec ce qui reste à remettre. */
    @Transactional(readOnly = true)
    public List<Source> sources() {
        List<Source> sources = new ArrayList<>();
        sources.add(new Source("inconnu", "Cartes « Inconnu »", "INCONNU", depot.inconnuesLibres() + depot.inconnuesAttribuees(), 0, null));
        Map<String, long[]> parAgent = new TreeMap<>();
        for (Object[] l : depot.compterParAgent()) {
            long[] nombres = parAgent.computeIfAbsent((String) l[0], k -> new long[2]);
            nombres[1] += (Long) l[2];
            if (l[1] == StatutCarte.PRODUITE) {
                nombres[0] = (Long) l[2];
            }
        }
        comptes.deTerrain().forEach(a -> {
            long[] n = parAgent.getOrDefault(a.id(), new long[2]);
            if (n[1] > 0) {
                sources.add(new Source("agent:" + a.id(), a.nomComplet(), "AGENT", n[0], n[1], null));
            }
        });
        depot.feuillesSansAgent().stream().filter(l -> l[0] != null).forEach(l -> sources.add(new Source("feuille:" + l[0], (String) l[0],
                "FEUILLE", (Long) l[3], (Long) l[2], "Feuille sans agent")));
        depot.groupesImportes().forEach(l -> sources.add(new Source("groupe:" + l[0], (String) l[0], "GROUPE",
                (Long) l[2], (Long) l[1], null)));
        return sources;
    }

    @Transactional(readOnly = true)
    public Fiche fiche(String id) {
        CarteBeneficiaire c = depot.findById(id).orElseThrow(() -> ExceptionMetier.introuvable("Carte introuvable"));
        Session session = Session.courante();
        // Retrouvée par son code exact, une carte reste consultable : la recherche l'a déjà montrée.
        if (!visible(c, session) && session.estDeTerrain()) {
            return new Fiche(CarteResume.de(c), c.getPrenom(), c.getNom(), null, c.getCodeFamille(), null, Map.of(), parcours(c));
        }
        return new Fiche(CarteResume.de(c), c.getPrenom(), c.getNom(), c.getNin(), c.getCodeFamille(), c.getMatriculeAdherent(),
                c.getDonnees() == null ? Map.of() : c.getDonnees(), parcours(c));
    }

    private static List<Etape> parcours(CarteBeneficiaire c) {
        List<Etape> etapes = new ArrayList<>();
        if (c.getDateEnregistrement() != null) {
            etapes.add(new Etape("Bénéficiaire enregistré", c.getDateEnregistrement().atStartOfDay(), c.getSaisiePar(), null));
        }
        etapes.add(new Etape("Carte produite", c.getDateProduction(), null,
                c.getGroupeEnrolement() != null ? "Groupe « " + c.getGroupeEnrolement() + " »" : c.getAgentFeuille() == null ? null : "Feuille « " + c.getAgentFeuille() + " »"));
        if (c.getDateReception() != null) {
            etapes.add(new Etape("Réceptionnée par la distribution", c.getDateReception(), c.getReceptionPar(), null));
        } else if (c.getReception() == com.csu.pharmacie.entity.cartes.EtatReception.MANQUANTE) {
            etapes.add(new Etape("Déclarée manquante à la réception du lot", null, null, null));
        }
        if (c.getDateAttribution() != null && c.getAttribuePar() != null) {
            etapes.add(new Etape("Attribuée à " + c.getAgentNom(), c.getDateAttribution(), c.getAttribuePar(), null));
        }
        if (c.getDateRemiseAgent() != null) {
            etapes.add(new Etape("Remise à l'agent " + c.getAgentNom(), c.getDateRemiseAgent(), c.getRemisAgentPar(), null));
        }
        if (c.getDateRemiseBenef() != null) {
            String detail = c.getRetirePar() == null ? c.getObservation() : "Retirée par " + c.getRetirePar()
                    + (c.getRetireParTelephone() == null ? "" : " – " + c.getRetireParTelephone())
                    + (c.getRetireParPiece() == null ? "" : " – pièce " + c.getRetireParPiece());
            etapes.add(new Etape(c.isRemiseDirecte() ? "Remise directe au bénéficiaire" : "Remise au bénéficiaire",
                    c.getDateRemiseBenef(), c.getRemisBenefPar(), detail));
        }
        if (c.isArchivee()) {
            etapes.add(new Etape("Archivée", c.getDateArchivage(), null, null));
        }
        return etapes;
    }

    /** Groupes importés où l'utilisateur a enrôlé des personnes. */
    @Transactional(readOnly = true)
    public List<MonGroupe> mesGroupes() {
        return depot.findByEnroleParIdAndGroupeCleIsNotNull(Session.courante().id()).stream()
                .collect(Collectors.groupingBy(CarteBeneficiaire::getGroupeEnrolement, TreeMap::new, Collectors.toList()))
                .entrySet().stream()
                .map(g -> new MonGroupe(g.getKey(), g.getValue().size(),
                        g.getValue().stream().filter(c -> c.getStatut() == StatutCarte.REMISE_BENEFICIAIRE).count(),
                        g.getValue().stream().map(CarteBeneficiaire::getRetirePar).filter(Objects::nonNull).distinct().toList(),
                        g.getValue().stream().sorted(Comparator.comparing(CarteBeneficiaire::getNomComplet)).map(CarteResume::de).toList()))
                .toList();
    }

    @Transactional(readOnly = true)
    public byte[] exporter(RechercheCartes.Filtre filtre) {
        List<String> ids = recherche.identifiants(filtre);
        List<List<?>> lignes = new ArrayList<>();
        for (int i = 0; i < ids.size(); i += 1000) {
            depot.findAllById(ids.subList(i, Math.min(ids.size(), i + 1000))).stream()
                    .sorted(Comparator.comparing(c -> c.getNomComplet() == null ? "" : c.getNomComplet()))
                    .forEach(c -> lignes.add(Arrays.asList(c.getCodeImmatriculation(), c.getNumeroCarte(), c.getPrenom(), c.getNom(), c.getSexe(),
                            c.getDateNaissance(), c.getTelephone(), c.getCommune(), c.getAdresse(), c.getQualite(), c.getAgentNom(),
                            c.getGroupeEnrolement(), libelle(c.getStatut()), c.getDateEnregistrement(), c.getDateRemiseAgent(),
                            c.getDateRemiseBenef(), c.getRetirePar())));
        }
        return new Classeur().feuille("Cartes", List.of("Code immatriculation", "N° de carte", "Prénom", "Nom", "Sexe", "Date de naissance",
                "Téléphone", "Commune", "Adresse", "Qualité", "Agent", "Groupe", "Statut", "Enregistré le", "Remise à l'agent",
                "Remise au bénéficiaire", "Retirée par"), lignes).octets();
    }

    static String libelle(StatutCarte statut) {
        return switch (statut) {
            case PRODUITE -> "Produite";
            case REMISE_AGENT -> "Reçue par l'agent";
            case REMISE_BENEFICIAIRE -> "Remise au bénéficiaire";
        };
    }

    // ────────────────────────────── distribution ──────────────────────────────

    @Transactional
    public int remettreAgent(List<String> ids) {
        List<CarteBeneficiaire> cartes = selection(ids,
                c -> c.getStatut() == StatutCarte.PRODUITE, "ne sont plus à remettre");
        exiger(cartes, ServiceCartes::recue, NON_RECUES);
        exiger(cartes, c -> c.getAgentId() != null, "n'ont pas d'agent : faites une remise directe");
        LocalDateTime maintenant = LocalDateTime.now();
        String auteur = Session.courante().nom();
        cartes.forEach(c -> {
            c.setStatut(StatutCarte.REMISE_AGENT);
            c.setDateRemiseAgent(maintenant);
            c.setRemisAgentPar(auteur);
        });
        depot.saveAll(cartes);
        cartes.stream().collect(Collectors.groupingBy(CarteBeneficiaire::getAgentId, Collectors.counting()))
                .forEach((agent, nombre) -> notifications.envoyer(agent,
                        "Vous avez reçu " + nombre + " carte(s) de la distribution, à remettre aux bénéficiaires.", "/mes-cartes"));
        journal.tracer("Cartes remises à l'agent", agents(cartes), cartes.size() + " carte(s)");
        return cartes.size();
    }

    /** Une erreur se corrige tant que le bénéficiaire n'a pas sa carte. */
    @Transactional
    public int annulerRemiseAgent(List<String> ids) {
        List<CarteBeneficiaire> cartes = selection(ids, c -> c.getStatut() == StatutCarte.REMISE_AGENT, "ne sont pas chez un agent");
        cartes.forEach(c -> {
            c.setStatut(StatutCarte.PRODUITE);
            c.setDateRemiseAgent(null);
            c.setRemisAgentPar(null);
        });
        depot.saveAll(cartes);
        journal.tracer("Remise à l'agent annulée", agents(cartes), cartes.size() + " carte(s)");
        return cartes.size();
    }

    @Transactional
    public int remiseDirecte(List<String> ids, Responsable responsable, String observation) {
        List<CarteBeneficiaire> cartes = selection(ids, c -> c.getStatut() == StatutCarte.PRODUITE,
                "ne sont plus à la distribution");
        exiger(cartes, ServiceCartes::recue, NON_RECUES);
        remettreBeneficiaires(cartes, true, responsable, observation);
        journal.tracer("Remise directe", responsable == null ? "Bénéficiaires" : responsable.nom(), cartes.size() + " carte(s)");
        return cartes.size();
    }

    /** Rend une carte « Inconnu » attribuée par erreur à la liste commune. */
    @Transactional
    public int desattribuer(List<String> ids) {
        List<CarteBeneficiaire> cartes = selection(ids,
                c -> c.isInconnu() && c.getAgentId() != null && c.getStatut() == StatutCarte.PRODUITE, "ne peuvent pas être désattribuées");
        String agents = agents(cartes);
        cartes.forEach(c -> {
            notifications.envoyer(c.getAgentId(), "La carte « Inconnu » de " + c.getNomComplet() + " ne vous est plus attribuée.", "/inconnues");
            c.setAgentId(null);
            c.setAgentNom(null);
            c.setAttribuePar(null);
            c.setDateAttribution(null);
        });
        depot.saveAll(cartes);
        journal.tracer("Cartes désattribuées", agents, cartes.size() + " carte(s)");
        return cartes.size();
    }

    // ────────────────────────────── agent ──────────────────────────────

    @Transactional
    public int remettreBeneficiaire(List<String> ids, Responsable responsable, String observation) {
        String moi = Session.courante().id();
        List<CarteBeneficiaire> cartes = selection(ids,
                c -> c.getStatut() == StatutCarte.REMISE_AGENT && moi.equals(c.getAgentId()), "ne sont pas entre vos mains");
        remettreBeneficiaires(cartes, false, responsable, observation);
        journal.tracer("Cartes remises aux bénéficiaires", responsable == null ? "Bénéficiaires" : responsable.nom(), cartes.size() + " carte(s)");
        return cartes.size();
    }

    @Transactional
    public CarteResume sAttribuer(String id) {
        CarteBeneficiaire carte = depot.findById(id).orElseThrow(() -> ExceptionMetier.introuvable("Carte introuvable"));
        Session moi = Session.courante();
        if (!carte.isInconnu() || carte.getAgentId() != null || carte.getStatut() != StatutCarte.PRODUITE) {
            throw ExceptionMetier.conflit("Cette carte n'est plus disponible" + (carte.getAgentNom() == null ? "." : " : " + carte.getAgentNom() + " se l'est attribuée."));
        }
        carte.setAgentId(moi.id());
        carte.setAgentNom(moi.nom());
        carte.setAttribuePar(moi.nom());
        carte.setDateAttribution(LocalDateTime.now());
        depot.save(carte);
        notifications.envoyerAuxRoles(moi.nom() + " a reconnu la carte « Inconnu » de " + carte.getNomComplet() + " : à lui remettre.",
                "/distribution?source=agent:" + moi.id(), Role.CARTES_DISTRIBUTION);
        journal.tracer("Carte « Inconnu » attribuée", carte.getNomComplet(), carte.getCodeImmatriculation());
        return CarteResume.de(carte);
    }

    // ────────────────────────────── interne ──────────────────────────────

    private void remettreBeneficiaires(List<CarteBeneficiaire> cartes, boolean directe, Responsable responsable, String observation) {
        if (responsable != null && (responsable.nom() == null || responsable.nom().isBlank())) {
            throw ExceptionMetier.invalide("Le nom du responsable est obligatoire.");
        }
        Session auteur = Session.courante();
        LocalDateTime maintenant = LocalDateTime.now();
        for (CarteBeneficiaire c : cartes) {
            c.setStatut(StatutCarte.REMISE_BENEFICIAIRE);
            c.setDateRemiseBenef(maintenant);
            c.setRemisBenefPar(auteur.nom());
            c.setRemisBenefParId(auteur.id());
            c.setRemiseDirecte(directe);
            c.setObservation(Normalisation.videVersNul(observation));
            if (responsable != null) {
                c.setRetirePar(responsable.nom().trim());
                c.setRetireParTelephone(Normalisation.videVersNul(responsable.telephone()));
                c.setRetireParPiece(Normalisation.videVersNul(responsable.piece()));
            }
        }
        depot.saveAll(cartes);
        String retrait = responsable == null ? "" : ", retirées par " + responsable.nom().trim();
        // Chaque agent qui a enrôlé dans un groupe importé est prévenu, sauf s'il fait lui-même la remise.
        cartes.stream().filter(c -> c.getGroupeCle() != null && c.getEnroleParId() != null && !c.getEnroleParId().equals(auteur.id()))
                .collect(Collectors.groupingBy(CarteBeneficiaire::getEnroleParId,
                        Collectors.groupingBy(CarteBeneficiaire::getGroupeEnrolement, Collectors.counting())))
                .forEach((agent, groupes) -> groupes.forEach((groupe, nombre) -> notifications.envoyer(agent,
                        "Groupe « " + groupe + " » : " + nombre + " carte(s) de vos bénéficiaires remises le "
                                + LocalDate.now().format(Classeur.DATE) + retrait + ".", "/mes-groupes")));
    }

    private List<CarteBeneficiaire> selection(List<String> ids, Predicate<CarteBeneficiaire> attendu, String refus) {
        if (ids == null || ids.isEmpty()) {
            throw ExceptionMetier.invalide("Cochez au moins une carte.");
        }
        if (ids.size() > SELECTION_MAX) {
            throw ExceptionMetier.invalide("Sélection trop grande : " + SELECTION_MAX + " cartes au plus à la fois.");
        }
        LinkedHashSet<String> distincts = new LinkedHashSet<>(ids);
        List<CarteBeneficiaire> cartes = depot.findAllById(distincts);
        if (cartes.size() != distincts.size()) {
            throw ExceptionMetier.conflit("Certaines cartes n'existent plus : actualisez la liste.");
        }
        exiger(cartes, attendu, refus);
        return cartes;
    }

    private static void exiger(List<CarteBeneficiaire> cartes, Predicate<CarteBeneficiaire> attendu, String refus) {
        List<String> refusees = cartes.stream().filter(attendu.negate()).map(CarteBeneficiaire::getNomComplet).toList();
        if (!refusees.isEmpty()) {
            throw ExceptionMetier.conflit(refusees.size() + " carte(s) " + refus + " (" + String.join(", ", refusees.subList(0, Math.min(5, refusees.size())))
                    + (refusees.size() > 5 ? "…" : "") + "). Rien n'a été enregistré.");
        }
    }

    private static String agents(List<CarteBeneficiaire> cartes) {
        return cartes.stream().map(CarteBeneficiaire::getAgentNom).filter(Objects::nonNull).distinct().collect(Collectors.joining(", "));
    }
}
