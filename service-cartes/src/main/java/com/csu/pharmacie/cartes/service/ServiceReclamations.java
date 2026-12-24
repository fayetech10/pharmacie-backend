package com.csu.pharmacie.cartes.service;

import com.csu.pharmacie.cartes.config.Session;
import com.csu.pharmacie.cartes.depot.DepotCarte;
import com.csu.pharmacie.cartes.depot.DepotLigneReclamation;
import com.csu.pharmacie.cartes.depot.DepotReclamation;
import com.csu.pharmacie.cartes.dto.CarteResume;
import com.csu.pharmacie.cartes.regles.Normalisation;
import com.csu.pharmacie.commun.web.ExceptionMetier;
import com.csu.pharmacie.entity.Role;
import com.csu.pharmacie.entity.cartes.CarteBeneficiaire;
import com.csu.pharmacie.entity.cartes.LigneReclamation;
import com.csu.pharmacie.entity.cartes.ReclamationCarte;
import com.csu.pharmacie.entity.cartes.StatutLigneReclamation;
import com.csu.pharmacie.entity.cartes.StatutReclamation;
import com.csu.pharmacie.entity.cartes.TypeReclamation;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Réclamations : personnes que les agents ne retrouvent pas dans la production. */
@Service
@RequiredArgsConstructor
public class ServiceReclamations {

    /** Type de pièce d'une personne à charge qui n'en a aucune. */
    public static final String AUCUNE_PIECE = "AUCUNE";

    private final DepotReclamation depot;
    private final DepotLigneReclamation lignes;
    private final DepotCarte cartes;
    private final ServiceComptes comptes;
    private final ServiceAdherents adherents;
    private final ServiceRapprochement rapprochement;
    private final ServiceFichiers fichiers;
    private final ServiceParametres parametres;
    private final ServiceNotifications notifications;
    private final ServiceJournal journal;

    public record Paiement(Boolean adhesionPayee, LocalDate dateAdhesion, Boolean cotisationPayee, LocalDate dateCotisation,
                           String modeCotisation, String reference, String photoRecuId) {
    }

    public record Personne(String role, String lien, String prenom, String nom, String sexe, LocalDate dateNaissance,
                           String lieuNaissance, String typePiece, String numeroPiece, String telephone, String whatsapp,
                           String motif, String photoId, List<String> photosPieces) {
    }

    public record Demande(String clientId, TypeReclamation type, String region, String departement, String commune,
                          String mutuelle, String typeBeneficiaire, String denomination, String telephoneContact,
                          String observation, String adherentCode, Adherent adherentManuel, Paiement paiement,
                          List<Personne> personnes, Boolean confirmerDoublons) {
    }

    public record Doublon(String numeroPiece, String origine, String detail) {
    }

    public record Dossier(ReclamationCarte reclamation, List<LigneReclamation> personnes) {
    }

    public record Detail(ReclamationCarte reclamation, List<LigneReclamation> personnes, Map<String, List<CarteResume>> candidates) {
    }

    public record Decision(String ligneId, StatutLigneReclamation statut, String numeroCarte, String codeProduit, String commentaire) {
    }

    // ────────────────────────────── création ──────────────────────────────

    @Transactional
    public ReclamationCarte creer(Demande d) {
        if (d.clientId() != null) {
            ReclamationCarte existante = depot.findByClientId(d.clientId()).orElse(null);
            if (existante != null) {
                return existante;
            }
        }
        if (d.type() == null || d.personnes() == null || d.personnes().isEmpty()) {
            throw ExceptionMetier.invalide("Ajoutez au moins une personne à la réclamation.");
        }
        boolean existant = d.type() == TypeReclamation.ADHERENT_EXISTANT;
        boolean parrainage = !existant && d.typeBeneficiaire() != null && !"INDIVIDUEL".equals(d.typeBeneficiaire());
        if (parrainage && (d.denomination() == null || d.denomination().isBlank())) {
            throw ExceptionMetier.invalide("Indiquez le nom du daara ou de l'école.");
        }
        if (d.commune() == null || d.commune().isBlank()) {
            throw ExceptionMetier.invalide("La commune est obligatoire.");
        }
        long nbAdherents = d.personnes().stream().filter(p -> "ADHERENT".equals(p.role())).count();
        if (!existant && !parrainage && nbAdherents != 1) {
            throw ExceptionMetier.invalide("La réclamation doit comporter un adhérent, et un seul.");
        }
        if (existant && nbAdherents > 0) {
            throw ExceptionMetier.invalide("L'adhérent est déjà connu : n'ajoutez que les personnes à charge manquantes.");
        }

        Session agent = Session.courante();
        List<LigneReclamation> personnes = new ArrayList<>();
        Adherent adherent = null;
        if (existant) {
            adherent = adherents.resoudre(d.adherentCode(), null, d.adherentManuel(), false);
            LigneReclamation reference = new LigneReclamation();
            reference.setRole("ADHERENT");
            reference.setPrenom(adherent.prenom());
            reference.setNom(adherent.nom());
            reference.setNomCle(Normalisation.cleNom(adherent.prenom(), adherent.nom()));
            reference.setSexe(adherent.sexe());
            reference.setDateNaissance(adherent.dateNaissance());
            reference.setTelephone(adherent.telephone());
            reference.setCodeImmatriculation(adherent.code());
            personnes.add(reference);
        }
        d.personnes().forEach(p -> personnes.add(versLigne(p)));

        if (!Boolean.TRUE.equals(d.confirmerDoublons())) {
            List<Doublon> doublons = verifierPieces(d.personnes().stream().map(Personne::numeroPiece).toList());
            if (!doublons.isEmpty()) {
                throw ExceptionMetier.conflit("Pièce déjà connue : " + doublons.stream()
                        .map(x -> x.numeroPiece() + " (" + x.detail() + ")").collect(Collectors.joining(" ; ")));
            }
        }

        Paiement paiement = d.paiement() == null ? new Paiement(null, null, null, null, null, null, null) : d.paiement();
        ReclamationCarte r = ReclamationCarte.builder()
                .clientId(d.clientId()).numero(parametres.numeroSuivant("REC")).type(d.type()).dateCreation(LocalDateTime.now())
                .agentId(agent.id()).agentNom(agent.nom()).region(d.region()).departement(d.departement()).commune(d.commune())
                .mutuelle(Normalisation.videVersNul(d.mutuelle())).typeBeneficiaire(existant ? null : d.typeBeneficiaire())
                .denomination(Normalisation.videVersNul(d.denomination()))
                .numeroCarteAdherent(adherent == null ? null : adherent.code())
                .telephoneContact(Normalisation.videVersNul(d.telephoneContact())).observation(Normalisation.videVersNul(d.observation()))
                .adhesionPayee(paiement.adhesionPayee()).dateAdhesion(paiement.dateAdhesion())
                .cotisationPayee(paiement.cotisationPayee()).dateCotisation(paiement.dateCotisation())
                .modeCotisation(paiement.modeCotisation()).referencePaiement(Normalisation.videVersNul(paiement.reference()))
                .photoRecuId(Normalisation.videVersNul(paiement.photoRecuId()))
                .statut(StatutReclamation.NON_AFFECTEE).vueParAgent(true)
                .nbATraiter(d.personnes().size()).build();
        depot.save(r);
        int ordre = 0;
        List<String> photos = new ArrayList<>(Arrays.asList(r.getPhotoRecuId()));
        for (LigneReclamation ligne : personnes) {
            ligne.setReclamationId(r.getId());
            ligne.setOrdre(ordre++);
            photos.add(ligne.getPhotoId());
            if (ligne.getPhotosPieces() != null) {
                photos.addAll(ligne.getPhotosPieces());
            }
        }
        lignes.saveAll(personnes);
        fichiers.rattacher(photos, ServiceFichiers.RECLAMATION, r.getId());
        journal.tracer("Réclamation envoyée", r.getNumero(), d.personnes().size() + " personne(s)");
        depot.flush();
        affecter(List.of(r), null);
        return r;
    }

    private static LigneReclamation versLigne(Personne p) {
        String prenom = ControlePersonne.majuscules(p.prenom(), "Le prénom");
        String nom = ControlePersonne.majuscules(p.nom(), "Le nom");
        String complet = prenom + " " + nom;
        ControlePersonne.identite(complet, p.sexe(), p.dateNaissance(), p.telephone(), p.photoId());
        // Une personne à charge peut n'avoir aucune pièce (jeune enfant sans extrait…) ; l'adhérent, jamais.
        boolean sansPiece = AUCUNE_PIECE.equals(p.typePiece());
        if (sansPiece && "ADHERENT".equals(p.role())) {
            throw ExceptionMetier.invalide(complet + " : l'adhérent doit présenter une pièce d'identité.");
        }
        if (!sansPiece && (p.numeroPiece() == null || p.numeroPiece().isBlank() || p.typePiece() == null)) {
            throw ExceptionMetier.invalide(complet + " : le type et le n° de pièce sont obligatoires.");
        }
        if (!"ADHERENT".equals(p.role()) && (p.lien() == null || p.lien().isBlank())) {
            throw ExceptionMetier.invalide(complet + " : indiquez le lien avec l'adhérent.");
        }
        LigneReclamation l = new LigneReclamation();
        l.setTraitable(true);
        l.setStatut(StatutLigneReclamation.A_TRAITER);
        l.setRole("ADHERENT".equals(p.role()) ? "ADHERENT" : "CHARGE");
        l.setLien(l.getRole().equals("ADHERENT") ? null : p.lien());
        l.setPrenom(prenom);
        l.setNom(nom);
        l.setNomCle(Normalisation.cleNom(prenom, nom));
        l.setSexe(p.sexe());
        l.setDateNaissance(p.dateNaissance());
        l.setLieuNaissance(p.lieuNaissance() == null ? null : Normalisation.videVersNul(p.lieuNaissance().toUpperCase()));
        l.setTypePiece(p.typePiece());
        l.setNumeroPiece(sansPiece ? null : ControlePersonne.piece(complet, p.numeroPiece(), "CNI".equals(p.typePiece())));
        l.setTelephone(Normalisation.videVersNul(p.telephone()));
        l.setWhatsapp(Normalisation.videVersNul(p.whatsapp()));
        l.setMotif(Normalisation.videVersNul(p.motif()));
        l.setPhotoId(p.photoId());
        l.setPhotosPieces(sansPiece ? List.of() : p.photosPieces());
        return l;
    }

    /** Pièces déjà portées par une carte, même archivée, ou par une autre réclamation. */
    @Transactional(readOnly = true)
    public List<Doublon> verifierPieces(List<String> numeros) {
        List<String> codes = numeros.stream().filter(Objects::nonNull).map(Normalisation::code).filter(Objects::nonNull).distinct().toList();
        if (codes.isEmpty()) {
            return List.of();
        }
        List<Doublon> doublons = new ArrayList<>();
        cartes.findByNinIn(codes).forEach(c -> doublons.add(new Doublon(c.getNin(), "CARTE",
                "carte de " + c.getNomComplet() + " – " + ServiceCartes.libelle(c.getStatut()).toLowerCase())));
        List<LigneReclamation> deja = lignes.findByNumeroPieceIn(codes);
        Map<String, ReclamationCarte> dossiers = parId(deja.stream().map(LigneReclamation::getReclamationId).distinct().toList());
        // Une réclamation rejetée ne bloque pas l'envoi d'une nouvelle, corrigée.
        deja.stream().filter(l -> dossiers.get(l.getReclamationId()).getStatut() != StatutReclamation.REJETEE)
                .forEach(l -> doublons.add(new Doublon(l.getNumeroPiece(), "RECLAMATION",
                        "réclamation " + dossiers.get(l.getReclamationId()).getNumero())));
        return doublons;
    }

    // ────────────────────────────── affectation ──────────────────────────────

    /**
     * Chaque dossier va au TSI disponible qui a le moins de réclamations ouvertes, puis le
     * moins au total, puis au plus ancien. {@code exclu} : TSI qui se défait de ses dossiers.
     */
    private void affecter(List<ReclamationCarte> dossiers, String exclu) {
        if (dossiers.isEmpty()) {
            return;
        }
        Map<String, long[]> charge = charge();
        List<ServiceComptes.Compte> disponibles = comptes.tsi().stream()
                .filter(t -> t.actif() && !t.indisponible() && !t.id().equals(exclu)).toList();
        Map<String, Integer> recus = new LinkedHashMap<>();
        for (ReclamationCarte r : dossiers) {
            ServiceComptes.Compte tsi = disponibles.stream().min(Comparator
                    .comparingLong((ServiceComptes.Compte t) -> charge.getOrDefault(t.id(), new long[2])[0])
                    .thenComparingLong(t -> charge.getOrDefault(t.id(), new long[2])[1])
                    .thenComparing(ServiceComptes.Compte::creeLe, Comparator.nullsFirst(Comparator.naturalOrder()))).orElse(null);
            if (tsi == null) {
                r.setTsiId(null);
                r.setTsiNom(null);
                r.setStatut(StatutReclamation.NON_AFFECTEE);
                depot.save(r);
                continue;
            }
            attribuer(r, tsi);
            long[] n = charge.computeIfAbsent(tsi.id(), k -> new long[2]);
            n[0]++;
            n[1]++;
            recus.merge(tsi.id(), 1, Integer::sum);
        }
        recus.forEach((tsi, nombre) -> notifications.envoyer(tsi, nombre + " réclamation(s) à traiter vous sont affectées.", "/reclamations"));
        int sansTsi = dossiers.size() - recus.values().stream().mapToInt(Integer::intValue).sum();
        if (sansTsi > 0) {
            notifications.envoyerAuxRoles(sansTsi + " réclamation(s) sans TSI disponible.", "/reclamations?statut=NON_AFFECTEE", Role.ADMIN);
        }
    }

    private void attribuer(ReclamationCarte r, ServiceComptes.Compte tsi) {
        r.setTsiId(tsi.id());
        r.setTsiNom(tsi.nomComplet());
        r.setDateAffectation(LocalDateTime.now());
        if (r.getStatut() == StatutReclamation.NON_AFFECTEE) {
            r.setStatut(StatutReclamation.EN_ATTENTE);
        }
        depot.save(r);
    }

    /** [ouvertes, total] par TSI. */
    public Map<String, long[]> charge() {
        Map<String, long[]> charge = new HashMap<>();
        for (Object[] l : depot.chargeParTsi()) {
            long[] n = charge.computeIfAbsent((String) l[0], k -> new long[2]);
            n[1] += (Long) l[2];
            if (((StatutReclamation) l[1]).estOuverte()) {
                n[0] += (Long) l[2];
            }
        }
        return charge;
    }

    /** Nouveau TSI, ou retour de disponibilité. */
    @Transactional
    public void affecterEnAttente() {
        if (comptes.tsi().stream().anyMatch(t -> t.actif() && !t.indisponible())) {
            affecter(depot.nonAffectees(), null);
        }
    }

    @Transactional
    public void repartirDossiersDe(String tsiId) {
        affecter(depot.ouvertesDe(tsiId), tsiId);
    }

    /** Le TSI cède ses dossiers : à un collègue, ou répartis équitablement si {@code tsiId} est nul. */
    @Transactional
    public int transferer(List<String> ids, String tsiId) {
        Session session = Session.courante();
        List<ReclamationCarte> dossiers = ouvertes(ids);
        if (session.est(Role.CARTES_TSI) && dossiers.stream().anyMatch(r -> !session.id().equals(r.getTsiId()))) {
            throw ExceptionMetier.interdit("Vous ne pouvez transférer que vos propres réclamations.");
        }
        if (tsiId == null || tsiId.isBlank()) {
            String exclu = session.est(Role.CARTES_TSI) ? session.id() : null;
            if (comptes.tsi().stream().noneMatch(t -> t.actif() && !t.indisponible() && !t.id().equals(exclu))) {
                throw ExceptionMetier.conflit("Aucun autre TSI n'est disponible pour le moment.");
            }
            affecter(dossiers, exclu);
        } else {
            ServiceComptes.Compte cible = comptes.parId(tsiId);
            if (cible.role() != Role.CARTES_TSI || !cible.actif() || cible.indisponible() || tsiId.equals(session.id())) {
                throw ExceptionMetier.invalide("Choisissez un autre TSI disponible.");
            }
            dossiers.forEach(r -> attribuer(r, cible));
            notifications.envoyer(tsiId, dossiers.size() + " réclamation(s) vous sont transférées par " + session.nom() + ".", "/reclamations");
        }
        journal.tracer("Réclamations transférées", numeros(dossiers), dossiers.get(0).getTsiNom());
        return dossiers.size();
    }

    /** Remet à plat la charge de tous les TSI sur les dossiers pas encore commencés. */
    @Transactional
    public int redistribuer() {
        List<ReclamationCarte> dossiers = depot.ouvertes().stream().filter(r -> r.getStatut() != StatutReclamation.EN_COURS).toList();
        if (comptes.tsi().stream().noneMatch(t -> t.actif() && !t.indisponible())) {
            throw ExceptionMetier.conflit("Aucun TSI n'est disponible.");
        }
        dossiers.forEach(r -> {
            r.setTsiId(null);
            r.setStatut(StatutReclamation.NON_AFFECTEE);
        });
        depot.saveAllAndFlush(dossiers);
        affecter(dossiers, null);
        journal.tracer("Réclamations redistribuées", "TSI", dossiers.size() + " dossier(s)");
        return dossiers.size();
    }

    // ────────────────────────────── lecture ──────────────────────────────

    @Transactional(readOnly = true)
    public List<Dossier> lister() {
        Session s = Session.courante();
        List<ReclamationCarte> dossiers = s.est(Role.CARTES_AGENT) ? depot.findByAgentIdOrderByDateCreationDesc(s.id())
                : s.est(Role.CARTES_TSI) ? depot.findByTsiIdOrderByDateCreationDesc(s.id()) : depot.findAllByOrderByDateCreationDesc();
        return avecPersonnes(dossiers);
    }

    private List<Dossier> avecPersonnes(List<ReclamationCarte> dossiers) {
        Map<String, List<LigneReclamation>> parDossier = ServiceRapprochement.parPaquets(
                        dossiers.stream().map(ReclamationCarte::getId).toList(), lignes::findByReclamationIdInOrderByOrdre)
                .stream().collect(Collectors.groupingBy(LigneReclamation::getReclamationId));
        return dossiers.stream().map(r -> new Dossier(r, parDossier.getOrDefault(r.getId(), List.of()))).toList();
    }

    @Transactional
    public Detail detail(String id) {
        ReclamationCarte r = accessible(id);
        Session s = Session.courante();
        if (s.est(Role.CARTES_AGENT) && !r.isVueParAgent()) {
            r.setVueParAgent(true);
            depot.save(r);
        }
        List<LigneReclamation> personnes = lignes.findByReclamationIdOrderByOrdre(id);
        Map<String, List<CarteResume>> candidates = new HashMap<>();
        if (!s.est(Role.CARTES_AGENT)) {
            personnes.stream().filter(l -> l.isTraitable() && l.getCarteId() == null).forEach(l -> candidates.put(l.getId(), candidates(l)));
        }
        return new Detail(r, personnes, candidates);
    }

    /** Cartes qui pourraient être celle de la personne : même pièce, ou même nom et naissance compatible. */
    private List<CarteResume> candidates(LigneReclamation l) {
        Map<String, CarteBeneficiaire> trouvees = new LinkedHashMap<>();
        if (l.getNumeroPiece() != null) {
            cartes.findByNinIn(List.of(l.getNumeroPiece())).forEach(c -> trouvees.put(c.getId(), c));
        }
        cartes.findByNomCleIn(List.of(l.getNomCle())).stream()
                .filter(c -> c.getDateNaissance() == null || c.getDateNaissance().equals(l.getDateNaissance()))
                .forEach(c -> trouvees.put(c.getId(), c));
        return trouvees.values().stream().filter(c -> c.getReclamationLigneId() == null).limit(5).map(CarteResume::de).toList();
    }

    private ReclamationCarte accessible(String id) {
        Session s = Session.courante();
        return depot.findById(id)
                .filter(r -> !s.estDeTerrain() || s.id().equals(s.est(Role.CARTES_AGENT) ? r.getAgentId() : r.getTsiId()))
                .orElseThrow(() -> ExceptionMetier.introuvable("Réclamation introuvable"));
    }

    // ────────────────────────────── traitement ──────────────────────────────

    @Transactional
    public Detail traiter(String id, List<Decision> decisions) {
        ReclamationCarte r = accessible(id);
        if (r.getStatut() == StatutReclamation.REJETEE) {
            throw ExceptionMetier.conflit("Cette réclamation est rejetée : annulez d'abord le rejet pour la traiter.");
        }
        Map<String, LigneReclamation> parId = lignes.findByReclamationIdOrderByOrdre(id).stream()
                .filter(LigneReclamation::isTraitable).collect(Collectors.toMap(LigneReclamation::getId, Function.identity()));
        for (Decision d : decisions == null ? List.<Decision>of() : decisions) {
            LigneReclamation l = parId.get(d.ligneId());
            if (l == null || d.statut() == null || d.statut() == StatutLigneReclamation.CARTE_RECUE) {
                throw ExceptionMetier.invalide("Décision invalide.");
            }
            decider(l, d);
        }
        lignes.flush();
        List<LigneReclamation> toutes = List.copyOf(parId.values());
        r.setNbRetrouves((int) toutes.stream().filter(l -> l.getStatut().estRetrouve()).count());
        r.setNbNonRetrouves((int) toutes.stream().filter(l -> l.getStatut() == StatutLigneReclamation.NON_RETROUVE).count());
        r.setNbATraiter(toutes.size() - r.getNbRetrouves() - r.getNbNonRetrouves());
        boolean etaitTraitee = r.getStatut() == StatutReclamation.TRAITEE;
        boolean traitee = r.getNbATraiter() == 0;
        r.setStatut(traitee ? StatutReclamation.TRAITEE : r.getNbATraiter() < toutes.size() ? StatutReclamation.EN_COURS
                : r.getTsiId() == null ? StatutReclamation.NON_AFFECTEE : StatutReclamation.EN_ATTENTE);
        r.setDateTraitement(traitee ? LocalDateTime.now() : null);
        r.setVueParAgent(false);
        depot.save(r);
        if (traitee && !etaitTraitee) {
            notifications.envoyer(r.getAgentId(), "Réclamation " + r.getNumero() + " traitée : " + r.getNbRetrouves()
                    + " retrouvé(s), " + r.getNbNonRetrouves() + " non retrouvé(s).", "/reclamations/" + r.getId());
        }
        journal.tracer("Réclamation traitée", r.getNumero(), r.getNbRetrouves() + " retrouvé(s), " + r.getNbNonRetrouves() + " non retrouvé(s)");
        return detail(id);
    }

    /**
     * Rejet d'une réclamation aux informations non conformes. Le motif est obligatoire et transmis à
     * l'agent, qui pourra en envoyer une nouvelle, corrigée : les pièces d'une réclamation rejetée ne
     * comptent plus comme doublons. Impossible si une personne est déjà retrouvée (une carte y est liée).
     */
    @Transactional
    public Detail rejeter(String id, String motif) {
        ReclamationCarte r = accessible(id);
        Session s = Session.courante();
        if (s.est(Role.CARTES_TSI) && !s.id().equals(r.getTsiId())) {
            throw ExceptionMetier.interdit("Seul le TSI à qui la réclamation est attribuée peut la rejeter.");
        }
        if (!r.getStatut().estOuverte()) {
            throw ExceptionMetier.conflit("Cette réclamation est déjà " + (r.getStatut() == StatutReclamation.REJETEE ? "rejetée." : "traitée."));
        }
        String m = motif == null ? "" : motif.trim().replaceAll("\\s+", " ");
        if (m.length() < 5) {
            throw ExceptionMetier.invalide("Indiquez le motif du rejet : il sera transmis à l'agent.");
        }
        if (m.length() > 1000) {
            throw ExceptionMetier.invalide("Motif trop long (1000 caractères au plus).");
        }
        if (lignes.findByReclamationIdOrderByOrdre(id).stream().anyMatch(l -> l.getStatut() != null && l.getStatut().estRetrouve())) {
            throw ExceptionMetier.conflit("Une personne de cette réclamation est déjà retrouvée : remettez-la « À traiter » avant de rejeter la réclamation.");
        }
        r.setStatut(StatutReclamation.REJETEE);
        r.setMotifRejet(m);
        r.setRejetePar(s.nom());
        r.setDateTraitement(LocalDateTime.now());
        r.setVueParAgent(false);
        depot.save(r);
        notifications.envoyer(r.getAgentId(), "Réclamation " + r.getNumero() + " rejetée par " + s.nom() + " : " + m, "/reclamations/" + r.getId());
        journal.tracer("Réclamation rejetée", r.getNumero(), m);
        return detail(id);
    }

    /** Le TSI (ou l'administrateur) revient sur un rejet : la réclamation se traite de nouveau. */
    @Transactional
    public Detail annulerRejet(String id) {
        ReclamationCarte r = accessible(id);
        Session s = Session.courante();
        if (r.getStatut() != StatutReclamation.REJETEE) {
            throw ExceptionMetier.conflit("Cette réclamation n'est pas rejetée.");
        }
        if (s.est(Role.CARTES_TSI) && !s.id().equals(r.getTsiId())) {
            throw ExceptionMetier.interdit("Seul le TSI à qui la réclamation est attribuée peut annuler le rejet.");
        }
        long decidees = lignes.findByReclamationIdOrderByOrdre(id).stream()
                .filter(l -> l.isTraitable() && l.getStatut() != StatutLigneReclamation.A_TRAITER).count();
        r.setStatut(decidees > 0 ? StatutReclamation.EN_COURS : r.getTsiId() == null ? StatutReclamation.NON_AFFECTEE : StatutReclamation.EN_ATTENTE);
        r.setMotifRejet(null);
        r.setRejetePar(null);
        r.setDateTraitement(null);
        r.setVueParAgent(false);
        depot.save(r);
        notifications.envoyer(r.getAgentId(), "Le rejet de la réclamation " + r.getNumero() + " est annulé : elle est de nouveau en traitement.", "/reclamations/" + r.getId());
        journal.tracer("Rejet annulé", r.getNumero(), null);
        if (r.getTsiId() == null) {
            depot.flush();
            affecter(List.of(r), null);
        }
        return detail(id);
    }

    private void decider(LigneReclamation l, Decision d) {
        String numero = Normalisation.videVersNul(d.numeroCarte());
        String code = Normalisation.videVersNul(d.codeProduit());
        boolean retrouve = d.statut() == StatutLigneReclamation.RETROUVE_PRODUITE;
        if (retrouve && numero == null && code == null) {
            throw ExceptionMetier.invalide(Normalisation.nomComplet(l.getPrenom(), l.getNom())
                    + " : indiquez le n° de la carte ou le code d'immatriculation produit.");
        }
        boolean memeCarte = retrouve && l.getStatut().estRetrouve()
                && Objects.equals(numero, l.getNumeroCarte()) && Objects.equals(code, l.getCodeProduit());
        l.setCommentaireTsi(Normalisation.videVersNul(d.commentaire()));
        if (!memeCarte) {
            delier(l);
            l.setStatut(d.statut());
            l.setNumeroCarte(retrouve ? numero : null);
            l.setCodeProduit(retrouve ? code : null);
            l.setTraitePar(d.statut() == StatutLigneReclamation.A_TRAITER ? null : Session.courante().nom());
            l.setDateTraitement(d.statut() == StatutLigneReclamation.A_TRAITER ? null : LocalDateTime.now());
            if (retrouve) {
                lier(l);
            }
        }
        lignes.save(l);
    }

    /** Liée tout de suite si la carte est déjà importée ; sinon à l'import qui la contiendra. */
    private void lier(LigneReclamation l) {
        List<CarteBeneficiaire> trouvees = l.getNumeroCarte() == null ? List.of()
                : cartes.findByNumeroNormaliseIn(List.of(Objects.requireNonNullElse(Normalisation.code(l.getNumeroCarte()), "-")));
        if (trouvees.isEmpty() && l.getCodeProduit() != null) {
            trouvees = cartes.findByCodeNormalise(Normalisation.code(l.getCodeProduit()));
        }
        if (!trouvees.isEmpty() && !rapprochement.lierReclamation(l, trouvees.get(0))) {
            throw ExceptionMetier.conflit("La carte de " + trouvees.get(0).getNomComplet() + " est déjà liée à une autre réclamation.");
        }
    }

    private void delier(LigneReclamation l) {
        if (l.getCarteId() != null) {
            cartes.findById(l.getCarteId()).ifPresent(c -> {
                c.setReclamationLigneId(null);
                cartes.save(c);
            });
            l.setCarteId(null);
        }
    }

    // ────────────────────────────── exports ──────────────────────────────

    private static final List<String> COLONNES_EXPORT = List.of("N° réclamation", "Envoyée le", "Formulaire", "Agent", "Région",
            "Département", "Commune", "Type de bénéficiaire", "Dénomination", "Rôle", "Lien", "Prénom", "Nom", "Sexe", "Date de naissance",
            "Lieu de naissance", "Type de pièce", "N° de pièce", "Téléphone", "WhatsApp", "Code immatriculation", "Motif", "Adhésion payée",
            "Date adhésion", "Cotisation payée", "Date cotisation", "TSI", "Résultat", "N° de carte", "Code produit", "Commentaire TSI",
            "Motif du rejet");

    /** Une ligne par personne, les personnes à charge au-dessus de leur adhérent. */
    private static List<LigneReclamation> ordreExport(Dossier dossier) {
        return dossier.personnes().stream().sorted(Comparator.comparing((LigneReclamation l) -> "ADHERENT".equals(l.getRole()))
                .thenComparing(LigneReclamation::getOrdre)).toList();
    }

    private static List<Object> ligneExport(ReclamationCarte r, LigneReclamation l) {
        return new ArrayList<>(Arrays.asList(r.getNumero(), r.getDateCreation(), r.getType() == TypeReclamation.ADHERENT_EXISTANT ? "Adhérent existant" : "Adhérent non retrouvé",
                r.getAgentNom(), r.getRegion(), r.getDepartement(), r.getCommune(), r.getTypeBeneficiaire(), r.getDenomination(),
                "ADHERENT".equals(l.getRole()) ? "Adhérent" : "Personne à charge", l.getLien(), l.getPrenom(), l.getNom(), l.getSexe(),
                l.getDateNaissance(), l.getLieuNaissance(), libellePiece(l.getTypePiece()), l.getNumeroPiece(), l.getTelephone(), l.getWhatsapp(),
                l.getCodeImmatriculation(), l.getMotif(), r.getAdhesionPayee(), r.getDateAdhesion(), r.getCotisationPayee(), r.getDateCotisation(),
                r.getTsiNom(), r.getStatut() == StatutReclamation.REJETEE ? "Réclamation rejetée" : libelle(l), l.getNumeroCarte(),
                l.getCodeProduit(), l.getCommentaireTsi(), r.getMotifRejet()));
    }

    private static String libellePiece(String type) {
        return type == null ? null : switch (type) {
            case "CNI" -> "CNI";
            case "EXTRAIT_DE_NAISSANCE" -> "Extrait de naissance";
            case "PASSEPORT" -> "Passeport";
            case AUCUNE_PIECE -> "Aucune pièce";
            default -> "Autre";
        };
    }

    /** Format Kobo : une ligne par personne, les personnes à charge au-dessus de leur adhérent. */
    @Transactional(readOnly = true)
    public byte[] exporter(LocalDate du, LocalDate au, boolean avecPhotos) {
        List<List<?>> tableau = new ArrayList<>();
        for (Dossier dossier : surPeriode(du, au)) {
            ReclamationCarte r = dossier.reclamation();
            ordreExport(dossier).forEach(l -> {
                ServiceFichiers.Contenu photo = avecPhotos ? fichiers.lireSansControle(l.getPhotoId()) : null;
                // Excel ne sait pas afficher le WebP : la photo reste alors dans le ZIP.
                Object image = photo == null || photo.typeMime().equals("image/webp") ? null
                        : new Classeur.Image(photo.octets(), photo.typeMime().equals("image/png"));
                List<Object> ligne = ligneExport(r, l);
                ligne.add(image);
                tableau.add(ligne);
            });
        }
        List<String> colonnes = new ArrayList<>(COLONNES_EXPORT);
        colonnes.add("Photo");
        return new Classeur().feuille("Réclamations", colonnes, tableau).octets();
    }

    /**
     * Dossier complet (ZIP) : le classeur et toutes les photos (personnes, pièces recto/verso, reçus), avec un
     * lien cliquable par photo. Un TSI n'obtient que les réclamations qui lui sont attribuées ; l'administrateur
     * et le superviseur, toutes. Le périmètre est fixé ici, avant l'écriture de la réponse.
     */
    @Transactional
    public Telechargeable dossierComplet(LocalDate du, LocalDate au) {
        Session s = Session.courante();
        List<ReclamationCarte> base = s.est(Role.CARTES_TSI) ? depot.findByTsiIdOrderByDateCreationDesc(s.id())
                : depot.findAllByOrderByDateCreationDesc();
        List<Dossier> dossiers = avecPersonnes(base.stream()
                .filter(r -> du == null || !r.getDateCreation().toLocalDate().isBefore(du))
                .filter(r -> au == null || !r.getDateCreation().toLocalDate().isAfter(au)).toList());
        List<String> ids = new ArrayList<>();
        dossiers.forEach(d -> {
            ids.add(d.reclamation().getPhotoRecuId());
            d.personnes().forEach(l -> {
                ids.add(l.getPhotoId());
                if (l.getPhotosPieces() != null) ids.addAll(l.getPhotosPieces());
            });
        });
        ArchiveDossiers archive = new ArchiveDossiers("reclamations", fichiers, ids);
        List<List<?>> tableau = new ArrayList<>();
        for (Dossier dossier : dossiers) {
            ReclamationCarte r = dossier.reclamation();
            Classeur.Lien recu = archive.photo(r.getNumero(), "recu", r.getPhotoRecuId(), "Reçu");
            for (LigneReclamation l : ordreExport(dossier)) {
                String nom = (l.getOrdre() + 1) + "_" + l.getPrenom() + "_" + l.getNom();
                List<Object> ligne = ligneExport(r, l);
                ligne.add(archive.photo(r.getNumero(), nom, l.getPhotoId(), "Photo"));
                List<String> pieces = l.getPhotosPieces() == null ? List.of() : l.getPhotosPieces();
                for (int i = 0; i < 2; i++) {
                    String face = i == 0 ? "recto" : "verso";
                    ligne.add(i < pieces.size() ? archive.photo(r.getNumero(), nom + "_piece_" + face, pieces.get(i), "Pièce " + face) : null);
                }
                ligne.add(recu);
                tableau.add(ligne);
            }
        }
        List<String> colonnes = new ArrayList<>(COLONNES_EXPORT);
        colonnes.addAll(List.of("Photo", "Pièce recto", "Pièce verso", "Reçu de paiement"));
        byte[] classeur = new Classeur().feuille("Réclamations", colonnes, tableau).octets();
        journal.tracer("Réclamations téléchargées", null, dossiers.size() + " réclamation(s)" + (s.est(Role.CARTES_TSI) ? " (les siennes)" : ""));
        return new Telechargeable(archive.racine().replace("/", ""), sortie -> archive.ecrire(sortie, "reclamations", classeur, fichiers));
    }

    @Transactional(readOnly = true)
    public byte[] exporterPhotos(LocalDate du, LocalDate au) {
        ByteArrayOutputStream sortie = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(sortie)) {
            for (Dossier dossier : surPeriode(du, au)) {
                String racine = dossier.reclamation().getNumero() + "/";
                ajouter(zip, racine + "recu", dossier.reclamation().getPhotoRecuId());
                for (LigneReclamation l : dossier.personnes()) {
                    String nom = racine + (l.getOrdre() + 1) + "_" + Normalisation.texte(l.getPrenom() + " " + l.getNom()).replace(' ', '_');
                    ajouter(zip, nom, l.getPhotoId());
                    List<String> pieces = l.getPhotosPieces() == null ? List.of() : l.getPhotosPieces();
                    for (int i = 0; i < pieces.size(); i++) {
                        ajouter(zip, nom + "_piece" + (i + 1), pieces.get(i));
                    }
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return sortie.toByteArray();
    }

    private void ajouter(ZipOutputStream zip, String nom, String fichierId) throws IOException {
        ServiceFichiers.Contenu photo = fichiers.lireSansControle(fichierId);
        if (photo != null) {
            zip.putNextEntry(new ZipEntry(nom + "." + photo.typeMime().substring("image/".length()).replace("jpeg", "jpg")));
            zip.write(photo.octets());
            zip.closeEntry();
        }
    }

    private List<Dossier> surPeriode(LocalDate du, LocalDate au) {
        return avecPersonnes(depot.findAllByOrderByDateCreationDesc().stream()
                .filter(r -> du == null || !r.getDateCreation().toLocalDate().isBefore(du))
                .filter(r -> au == null || !r.getDateCreation().toLocalDate().isAfter(au)).toList());
    }

    private static String libelle(LigneReclamation l) {
        return l.getStatut() == null ? "Déjà produite" : switch (l.getStatut()) {
            case A_TRAITER -> "À traiter";
            case NON_RETROUVE -> "Non retrouvé";
            case RETROUVE_PRODUITE -> "Retrouvé et produite";
            case CARTE_RECUE -> "Retrouvé – carte reçue";
        };
    }

    private List<ReclamationCarte> ouvertes(List<String> ids) {
        if (ids == null || ids.isEmpty()) {
            throw ExceptionMetier.invalide("Choisissez au moins une réclamation.");
        }
        List<ReclamationCarte> dossiers = depot.findAllById(ids);
        if (dossiers.isEmpty() || dossiers.stream().anyMatch(r -> !r.getStatut().estOuverte())) {
            throw ExceptionMetier.conflit("Une réclamation déjà traitée ne peut plus changer de TSI.");
        }
        return dossiers;
    }

    private Map<String, ReclamationCarte> parId(List<String> ids) {
        return depot.findAllById(ids).stream().collect(Collectors.toMap(ReclamationCarte::getId, Function.identity()));
    }

    private static String numeros(List<ReclamationCarte> dossiers) {
        return dossiers.stream().map(ReclamationCarte::getNumero).limit(10).collect(Collectors.joining(", "));
    }
}
