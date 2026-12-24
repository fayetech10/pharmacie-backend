package com.csu.pharmacie.cartes.service;

import com.csu.pharmacie.cartes.config.IntercepteurAcces;
import com.csu.pharmacie.cartes.config.Session;
import com.csu.pharmacie.cartes.depot.DepotCarte;
import com.csu.pharmacie.cartes.depot.DepotCompte;
import com.csu.pharmacie.cartes.depot.DepotProfil;
import com.csu.pharmacie.cartes.regles.Normalisation;
import com.csu.pharmacie.commun.web.ExceptionMetier;
import com.csu.pharmacie.entity.Role;
import com.csu.pharmacie.entity.User;
import com.csu.pharmacie.entity.cartes.CarteBeneficiaire;
import com.csu.pharmacie.entity.cartes.ProfilCarte;
import com.csu.pharmacie.entity.cartes.TypeAgentCarte;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Comptes du suivi des cartes.
 *
 * <p>Le compte est une ligne de {@code users}, comme tous ceux de la plateforme : la connexion
 * et le changement de mot de passe restent l'affaire de service-identite. Ce service n'y
 * touche que pour les rôles {@code CARTES_*}, et n'administre jamais un compte {@code ADMIN}.</p>
 */
@Service
public class ServiceComptes {

    private static final Pattern IDENTIFIANT = Pattern.compile("[a-z0-9][a-z0-9._-]{2,39}");
    private static final Set<Role> ROLES_TERRAIN = EnumSet.of(Role.CARTES_AGENT, Role.CARTES_TSI);

    private final DepotCompte comptes;
    private final DepotProfil profils;
    private final DepotCarte cartes;
    private final PasswordEncoder encodeur;
    private final ServiceJournal journal;
    private final ServiceNotifications notifications;
    private final ServiceReclamations reclamations;
    private final com.csu.pharmacie.cartes.depot.DepotNotification depotNotifications;
    private final String motDePasseInitial;

    public ServiceComptes(DepotCompte comptes, DepotProfil profils, DepotCarte cartes, PasswordEncoder encodeur,
                          ServiceJournal journal, ServiceNotifications notifications,
                          @Lazy ServiceReclamations reclamations,
                          com.csu.pharmacie.cartes.depot.DepotNotification depotNotifications,
                          @Value("${app.cartes.mot-de-passe-initial:passer}") String motDePasseInitial) {
        this.depotNotifications = depotNotifications;
        this.comptes = comptes;
        this.profils = profils;
        this.cartes = cartes;
        this.encodeur = encodeur;
        this.journal = journal;
        this.notifications = notifications;
        this.reclamations = reclamations;
        this.motDePasseInitial = motDePasseInitial;
    }

    public record Compte(String id, String identifiant, String prenom, String nom, String nomComplet, Role role,
                         TypeAgentCarte typeAgent, String nomFeuille, String telephone, String zone, boolean actif,
                         boolean indisponible, boolean motDePasseAChanger, LocalDateTime creeLe) {
    }

    public record Demande(String identifiant, String prenom, String nom, Role role, TypeAgentCarte typeAgent,
                          String nomFeuille, String telephone, String zone, Boolean actif) {
    }

    /** Création : {@code motDePasse} n'apparaît que dans cette réponse. */
    public record Creation(Compte compte, String motDePasse, int cartesRattachees) {
    }

    public record Suggestion(String feuille, String identifiant, String prenom, String nom, String telephone, long nbCartes) {
    }

    /** Résultat ligne à ligne d'une création en série. */
    public record CreationSerie(List<Creation> crees, List<String> erreurs) {
    }

    // ────────────────────────────── lecture ──────────────────────────────

    public List<Compte> lister() {
        Map<String, ProfilCarte> parId = profils.findAll().stream()
                .collect(Collectors.toMap(ProfilCarte::getUtilisateurId, Function.identity()));
        return comptes.findByRoleIn(rolesCartes()).stream()
                .map(u -> versCompte(u, parId.get(u.getId())))
                .sorted(Comparator.comparing(Compte::nomComplet, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    /** Agents et TSI : ceux à qui des cartes peuvent être rattachées. */
    public List<Compte> deTerrain() {
        return lister().stream().filter(c -> ROLES_TERRAIN.contains(c.role())).toList();
    }

    public List<Compte> tsi() {
        return lister().stream().filter(c -> c.role() == Role.CARTES_TSI).toList();
    }

    public Compte parId(String id) {
        User compte = comptes.findById(id).orElseThrow(() -> ExceptionMetier.introuvable("Compte introuvable"));
        return versCompte(compte, profils.findById(id).orElse(null));
    }

    // ────────────────────────────── écriture ──────────────────────────────

    @Transactional
    public Creation creer(Demande d) {
        verifier(d);
        String identifiant = d.identifiant() == null ? "" : d.identifiant().trim().toLowerCase(Locale.ROOT);
        if (!IDENTIFIANT.matcher(identifiant).matches()) {
            throw ExceptionMetier.invalide("Identifiant « " + identifiant + " » invalide : 3 à 40 lettres, chiffres, points ou tirets.");
        }
        String email = identifiant + "@cartes.sencsu.sn";
        if (comptes.existsByUsernameIgnoreCase(identifiant) || comptes.existsByEmailIgnoreCase(email)) {
            throw ExceptionMetier.conflit("L'identifiant « " + identifiant + " » est déjà pris.");
        }
        User compte = comptes.save(User.builder()
                .username(identifiant)
                .email(email)
                .prenom(d.prenom().trim())
                .nom(d.nom().trim())
                .telephone(Normalisation.telephone(d.telephone()))
                .role(d.role())
                .password(encodeur.encode(motDePasseInitial))
                .mustChangePassword(true)
                .actif(true)
                .createdAt(LocalDateTime.now())
                .build());
        ProfilCarte profil = new ProfilCarte();
        profil.setUtilisateurId(compte.getId());
        appliquer(profil, d);
        profils.save(profil);

        Compte cree = versCompte(compte, profil);
        int rattachees = rattacherCartes(cree);
        journal.tracer("Utilisateur créé", cree.nomComplet(), identifiant + " – " + d.role());
        if (d.role() == Role.CARTES_TSI) {
            comptes.flush();
            reclamations.affecterEnAttente();
        }
        return new Creation(cree, motDePasseInitial, rattachees);
    }

    @Transactional
    public Compte modifier(String id, Demande d) {
        verifier(d);
        User compte = administrable(id);
        boolean etaitTsiActif = compte.getRole() == Role.CARTES_TSI && compte.isActif();
        compte.setPrenom(d.prenom().trim());
        compte.setNom(d.nom().trim());
        compte.setTelephone(Normalisation.telephone(d.telephone()));
        compte.setRole(d.role());
        if (d.actif() != null) {
            compte.setActif(d.actif());
        }
        compte.setUpdatedAt(LocalDateTime.now());
        comptes.save(compte);
        ProfilCarte profil = profil(id);
        appliquer(profil, d);
        profils.save(profil);

        Compte modifie = versCompte(compte, profil);
        rattacherCartes(modifie);
        journal.tracer("Utilisateur modifié", modifie.nomComplet(), d.role() + (compte.isActif() ? "" : " – désactivé"));
        comptes.flush();
        boolean tsiActif = compte.getRole() == Role.CARTES_TSI && compte.isActif();
        if (etaitTsiActif && !tsiActif) {
            // Ses dossiers ouverts ne doivent pas rester sans personne pour les traiter.
            reclamations.repartirDossiersDe(id);
        } else if (tsiActif && !etaitTsiActif) {
            reclamations.affecterEnAttente();
        }
        return modifie;
    }

    /** Retour au mot de passe initial ; toutes les sessions ouvertes sont refusées. */
    @Transactional
    public String reinitialiserMotDePasse(String id) {
        User compte = administrable(id);
        compte.setPassword(encodeur.encode(motDePasseInitial));
        compte.setMustChangePassword(true);
        comptes.save(compte);
        ProfilCarte profil = profil(id);
        profil.setSessionsValidesApres(LocalDateTime.now());
        profils.save(profil);
        journal.tracer("Mot de passe réinitialisé", IntercepteurAcces.nom(compte), null);
        return motDePasseInitial;
    }

    /**
     * Supprime un compte du suivi des cartes. L'historique (réclamations, enrôlements, journal) garde le nom
     * de la personne. Refusé pour son propre compte et pour un agent qui a encore des cartes en main ;
     * les réclamations ouvertes d'un TSI sont réparties entre les autres TSI ; les cartes pas encore
     * remises à l'agent redeviennent « sans agent » (rattachées au prochain compte de même nom de feuille).
     */
    @Transactional
    public void supprimer(String id) {
        if (id.equals(Session.courante().id())) {
            throw ExceptionMetier.interdit("Vous ne pouvez pas supprimer votre propre compte.");
        }
        User compte = administrable(id);
        String nom = IntercepteurAcces.nom(compte);
        List<CarteBeneficiaire> enMain = cartes.findByAgentIdAndStatut(id, com.csu.pharmacie.entity.cartes.StatutCarte.REMISE_AGENT);
        if (!enMain.isEmpty()) {
            throw ExceptionMetier.conflit(nom + " a encore " + enMain.size() + " carte(s) en main, pas encore remise(s) aux bénéficiaires. "
                    + "Faites-les remettre ou récupérez-les avant de supprimer le compte ; en attendant, vous pouvez le désactiver.");
        }
        List<CarteBeneficiaire> aRecevoir = cartes.findByAgentIdAndStatut(id, com.csu.pharmacie.entity.cartes.StatutCarte.PRODUITE);
        aRecevoir.forEach(c -> {
            c.setAgentId(null);
            c.setDateAttribution(null);
        });
        cartes.saveAll(aRecevoir);
        if (compte.getRole() == Role.CARTES_TSI) {
            reclamations.repartirDossiersDe(id);
        }
        depotNotifications.supprimerPour(id);
        profils.deleteById(id);
        comptes.delete(compte);
        comptes.flush();
        journal.tracer("Utilisateur supprimé", nom, compte.getUsername() + " – " + libelleRole(compte.getRole())
                + (aRecevoir.isEmpty() ? "" : " – " + aRecevoir.size() + " carte(s) non reçue(s) remise(s) sans agent"));
    }

    /**
     * Identifiants des comptes (tous, ou d'un rôle) pour les remettre aux utilisateurs. Les mots de passe
     * sont chiffrés et illisibles : seul le mot de passe initial est indiqué, pour les comptes qui ne l'ont
     * pas encore changé.
     */
    public byte[] exporterIdentifiants(Role role) {
        List<List<?>> lignes = lister().stream().filter(c -> role == null || c.role() == role)
                .sorted(Comparator.comparing((Compte c) -> c.role().ordinal()).thenComparing(Compte::nomComplet, String.CASE_INSENSITIVE_ORDER))
                .map(c -> java.util.Arrays.asList(c.prenom(), c.nom(), c.identifiant(),
                        c.motDePasseAChanger() ? motDePasseInitial : "(personnel, déjà changé)",
                        c.motDePasseAChanger() ? "Oui" : "Non", libelleRole(c.role()),
                        c.typeAgent() == null ? null : c.typeAgent() == TypeAgentCarte.BUREAU ? "Bureau" : "Promotion",
                        c.telephone(), c.zone(), c.actif() ? "Actif" : "Désactivé", c.creeLe()))
                .collect(Collectors.toList());
        journal.tracer("Identifiants téléchargés", null, (role == null ? "tous les comptes" : libelleRole(role)) + " – " + lignes.size() + " compte(s)");
        return new Classeur().feuille("Identifiants",
                List.of("Identifiants du suivi des cartes" + (role == null ? "" : " – " + libelleRole(role)),
                        "Mot de passe initial à changer à la première connexion. Document confidentiel : à remettre en main propre."),
                List.of("Prénom", "Nom", "Identifiant", "Mot de passe", "À changer à la 1re connexion", "Rôle", "Type agent",
                        "Téléphone", "Zone", "État", "Créé le"), lignes).octets();
    }

    public static String libelleRole(Role role) {
        return role == null ? "" : switch (role) {
            case CARTES_SUPERVISEUR -> "Superviseur";
            case CARTES_DISTRIBUTION -> "Distribution";
            case CARTES_AGENT -> "Agent";
            case CARTES_TSI -> "TSI";
            default -> role.name();
        };
    }

    @Transactional
    public Compte changerDisponibilite(boolean indisponible) {
        String moi = Session.courante().id();
        ProfilCarte profil = profil(moi);
        profil.setIndisponible(indisponible);
        profils.saveAndFlush(profil);
        journal.tracer(indisponible ? "TSI indisponible" : "TSI disponible", Session.courante().nom(), null);
        if (!indisponible) {
            reclamations.affecterEnAttente();
        }
        return parId(moi);
    }

    public ProfilCarte profil(String id) {
        return profils.findById(id).orElseGet(() -> ProfilCarte.builder().utilisateurId(id).build());
    }

    // ────────────────────────────── création en série ──────────────────────────────

    /** Un agent proposé par feuille importée qui n'a pas encore de compte. */
    public List<Suggestion> suggestions() {
        Set<String> pris = new HashSet<>();
        List<Suggestion> suggestions = new ArrayList<>();
        for (Object[] ligne : cartes.feuillesSansAgent()) {
            String feuille = (String) ligne[0];
            if (feuille == null) {
                continue;
            }
            // Le nom de la feuille ne dit pas où s'arrête le prénom : dernier mot = nom, à corriger dans l'aperçu.
            String[] mots = feuille.trim().split("\\s+");
            String nom = mots[mots.length - 1];
            String prenom = mots.length == 1 ? "" : String.join(" ", List.of(mots).subList(0, mots.length - 1));
            suggestions.add(new Suggestion(feuille, identifiantLibre(prenom, nom, pris), prenom, nom, (String) ligne[1], (Long) ligne[2]));
        }
        return suggestions;
    }

    /** Premier identifiant libre de la forme {@code prenom.nom}. */
    public String identifiantLibre(String prenom, String nom, Set<String> pris) {
        String base = (Normalisation.texte(prenom).split(" ")[0] + "." + Normalisation.texte(nom).replace(" ", ""))
                .toLowerCase(Locale.ROOT).replaceAll("^\\.|\\.$", "");
        base = base.length() < 3 ? base + "agent" : base.substring(0, Math.min(36, base.length()));
        String candidat = base;
        for (int i = 2; pris.contains(candidat) || comptes.existsByUsernameIgnoreCase(candidat); i++) {
            candidat = base + i;
        }
        pris.add(candidat);
        return candidat;
    }

    // ────────────────────────────── rattachement des cartes ──────────────────────────────

    /** Rattache à un agent les cartes et saisies arrivées avant la création de son compte. */
    private int rattacherCartes(Compte agent) {
        if (!ROLES_TERRAIN.contains(agent.role()) || !agent.actif()) {
            return 0;
        }
        Set<String> noms = new LinkedHashSet<>(List.of(Normalisation.cleNom(agent.nomComplet())));
        if (agent.nomFeuille() != null) {
            noms.add(Normalisation.cleNom(agent.nomFeuille()));
        }
        noms.remove("");
        String telephone = agent.telephone() == null ? "" : agent.telephone();

        List<CarteBeneficiaire> sansAgent = cartes.sansAgentPour(noms, telephone);
        sansAgent.forEach(c -> {
            c.setAgentId(agent.id());
            c.setAgentNom(agent.nomComplet());
            c.setDateAttribution(LocalDateTime.now());
        });
        List<CarteBeneficiaire> groupes = cartes.nonReconnuesPour(noms, telephone);
        groupes.forEach(c -> {
            c.setEnroleParId(agent.id());
            c.setEnroleParNom(agent.nomComplet());
        });
        cartes.saveAll(sansAgent);
        cartes.saveAll(groupes);
        if (!sansAgent.isEmpty()) {
            notifications.envoyer(agent.id(), sansAgent.size() + " carte(s) déjà produite(s) vous sont rattachées.", "/mes-cartes?onglet=PRODUITE");
        }
        return sansAgent.size() + groupes.size();
    }

    // ────────────────────────────── interne ──────────────────────────────

    private User administrable(String id) {
        User compte = comptes.findById(id).orElseThrow(() -> ExceptionMetier.introuvable("Compte introuvable"));
        if (compte.getRole() == null || !compte.getRole().estSuiviCartes()) {
            throw ExceptionMetier.interdit("Ce compte se gère depuis l'administration de la plateforme.");
        }
        return compte;
    }

    private static void verifier(Demande d) {
        if (d.nom() == null || d.nom().isBlank() || d.prenom() == null || d.prenom().isBlank()) {
            throw ExceptionMetier.invalide("Le prénom et le nom sont obligatoires.");
        }
        if (d.role() == null || !d.role().estSuiviCartes()) {
            throw ExceptionMetier.invalide("Choisissez un rôle du suivi des cartes.");
        }
        if (d.telephone() != null && !d.telephone().isBlank() && Normalisation.telephone(d.telephone()) == null) {
            throw ExceptionMetier.invalide("Téléphone « " + d.telephone() + " » invalide.");
        }
    }

    private static void appliquer(ProfilCarte profil, Demande d) {
        profil.setTypeAgent(d.role() != Role.CARTES_AGENT ? null : d.typeAgent() == null ? TypeAgentCarte.PROMOTION : d.typeAgent());
        profil.setNomFeuille(Normalisation.videVersNul(d.nomFeuille()));
        profil.setZone(Normalisation.videVersNul(d.zone()));
    }

    private static Set<Role> rolesCartes() {
        return java.util.Arrays.stream(Role.values()).filter(Role::estSuiviCartes).collect(Collectors.toSet());
    }

    private static Compte versCompte(User u, ProfilCarte p) {
        return new Compte(u.getId(), u.getUsername(), u.getPrenom(), u.getNom(), IntercepteurAcces.nom(u), u.getRole(),
                p == null ? null : p.getTypeAgent(), p == null ? null : p.getNomFeuille(), u.getTelephone(),
                p == null ? null : p.getZone(), u.isActif(), p != null && p.isIndisponible(),
                Boolean.TRUE.equals(u.getMustChangePassword()), u.getCreatedAt());
    }
}
