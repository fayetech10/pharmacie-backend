package com.csu.pharmacie.cartes.service;

import com.csu.pharmacie.cartes.config.Session;
import com.csu.pharmacie.cartes.depot.DepotCarte;
import com.csu.pharmacie.cartes.depot.DepotEnrolement;
import com.csu.pharmacie.cartes.depot.DepotFichier;
import com.csu.pharmacie.cartes.depot.DepotGroupe;
import com.csu.pharmacie.cartes.depot.DepotPersonne;
import com.csu.pharmacie.cartes.regles.Normalisation;
import com.csu.pharmacie.commun.web.ExceptionMetier;
import com.csu.pharmacie.entity.Role;
import com.csu.pharmacie.entity.cartes.DossierEnrolement;
import com.csu.pharmacie.entity.cartes.FichierCarte;
import com.csu.pharmacie.entity.cartes.GroupeEnrolement;
import com.csu.pharmacie.entity.cartes.PersonneEnrolee;
import com.csu.pharmacie.entity.cartes.TypeEnrolement;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * Suivi des enrôlements saisis par les agents, y compris hors connexion.
 *
 * <p>Ce n'est qu'un suivi : l'enrôlement officiel reste fait sur la plateforme SEN-CSU. Le
 * rapprochement avec la production dit ensuite ce qui a réellement été produit.</p>
 */
@Service
@RequiredArgsConstructor
public class ServiceEnrolements {

    private final DepotEnrolement depot;
    private final DepotPersonne personnes;
    private final DepotGroupe groupes;
    private final DepotCarte cartes;
    private final DepotFichier depotFichiers;
    private final ServiceAdherents adherents;
    private final ServiceFichiers fichiers;
    private final ServiceParametres parametres;
    private final ServiceJournal journal;

    public record Personne(String role, String lien, String prenom, String nom, String sexe, LocalDate dateNaissance,
                           String telephone, String nin, String photoId) {
    }

    /** {@code groupeClientId} + {@code lieu} ouvrent un groupe ; {@code groupeId} en continue un. */
    public record Demande(String clientId, TypeEnrolement type, LocalDate dateEnrolement, String groupeId, String groupeClientId,
                          String lieu, String adherentCode, String adherentCni, Adherent adherentManuel, String recuId,
                          List<Personne> personnes) {
    }

    public record Dossier(DossierEnrolement enrolement, List<PersonneEnrolee> personnes) {
    }

    public record GroupeDeclare(String id, String lieu, String agentNom, LocalDate date, int adhesions, int personnes, int produites) {
    }

    public record Decompte(String cle, long enroles, long produits, long reste) {
    }

    public record Statistiques(Decompte total, List<Decompte> parJour, List<Decompte> parAgent) {
    }

    // ────────────────────────────── écriture ──────────────────────────────

    /** Un envoi rejoué (même {@code clientId}) renvoie le dossier déjà créé. */
    @Transactional
    public Dossier creer(Demande d) {
        if (d.clientId() != null) {
            DossierEnrolement existant = depot.findByClientId(d.clientId()).orElse(null);
            if (existant != null) {
                return dossier(existant);
            }
        }
        Session agent = Session.courante();
        DossierEnrolement e = new DossierEnrolement();
        e.setClientId(d.clientId());
        e.setAgentId(agent.id());
        e.setAgentNom(agent.nom());
        e.setDateCreation(LocalDateTime.now());
        List<PersonneEnrolee> membres = remplir(e, d, null);
        e.setNumero(parametres.numeroSuivant("ENR"));
        depot.save(e);
        enregistrerPersonnes(e, membres);
        journal.tracer("Enrôlement saisi", e.getNumero(), membres.size() + " personne(s)");
        return new Dossier(e, membres);
    }

    @Transactional
    public Dossier modifier(String id, Demande d) {
        DossierEnrolement e = modifiable(id);
        List<PersonneEnrolee> membres = remplir(e, d, id);
        e.setDateModification(LocalDateTime.now());
        depot.save(e);
        personnes.deleteAll(personnes.findByEnrolementIdOrderByOrdre(id));
        personnes.flush();
        enregistrerPersonnes(e, membres);
        Set<String> gardees = membres.stream().map(PersonneEnrolee::getPhotoId).collect(Collectors.toCollection(HashSet::new));
        gardees.add(e.getRecuId());
        supprimerPhotos(id, gardees);
        journal.tracer("Enrôlement modifié", e.getNumero(), membres.size() + " personne(s)");
        return new Dossier(e, membres);
    }

    @Transactional
    public void supprimer(String id) {
        DossierEnrolement e = modifiable(id);
        personnes.deleteAll(personnes.findByEnrolementIdOrderByOrdre(id));
        depot.delete(e);
        supprimerPhotos(id, Set.of());
        journal.tracer("Enrôlement supprimé", e.getNumero(), e.getAgentNom());
    }

    private DossierEnrolement modifiable(String id) {
        DossierEnrolement e = accessible(id);
        if (e.getNbProduites() > 0) {
            throw ExceptionMetier.conflit("Une carte de ce dossier est déjà produite : il ne peut plus être modifié.");
        }
        return e;
    }

    private void supprimerPhotos(String enrolementId, Set<String> gardees) {
        depotFichiers.findByCibleTypeAndCibleId(ServiceFichiers.ENROLEMENT, enrolementId).stream()
                .map(FichierCarte::getId).filter(f -> !gardees.contains(f)).forEach(fichiers::supprimer);
    }

    private List<PersonneEnrolee> remplir(DossierEnrolement e, Demande d, String idActuel) {
        if (d.type() == null) {
            throw ExceptionMetier.invalide("Choisissez le type d'enrôlement.");
        }
        if (d.personnes() == null || d.personnes().isEmpty()) {
            throw ExceptionMetier.invalide("Ajoutez au moins une personne.");
        }
        if (d.recuId() == null || d.recuId().isBlank()) {
            throw ExceptionMetier.invalide("Le reçu de paiement est obligatoire.");
        }
        LocalDate date = d.dateEnrolement() == null ? LocalDate.now() : d.dateEnrolement();
        if (date.isAfter(LocalDate.now())) {
            throw ExceptionMetier.invalide("La date d'enrôlement est dans le futur.");
        }
        long nbAdherents = d.personnes().stream().filter(p -> "ADHERENT".equals(p.role())).count();
        boolean rajout = d.type() == TypeEnrolement.RAJOUT;
        if (rajout ? nbAdherents > 0 : nbAdherents != 1) {
            throw ExceptionMetier.invalide(rajout ? "Un rajout ne comporte que des personnes à charge."
                    : "L'adhésion doit comporter un adhérent, et un seul.");
        }
        List<PersonneEnrolee> membres = d.personnes().stream().map(ServiceEnrolements::versPersonne).toList();
        refuserNinConnus(membres, idActuel);

        e.setType(d.type());
        e.setDateEnrolement(date);
        e.setRecuId(d.recuId());
        e.setNbPersonnes(membres.size());
        if (rajout) {
            Adherent adherent = adherents.resoudre(d.adherentCode(), d.adherentCni(), d.adherentManuel(), true);
            e.setAdherentCode(adherent.code());
            e.setAdherentNom(Normalisation.nomComplet(adherent.prenom(), adherent.nom()));
            e.setAdherentSource(adherent.source());
        } else {
            PersonneEnrolee chef = membres.stream().filter(p -> "ADHERENT".equals(p.getRole())).findFirst().orElseThrow();
            e.setAdherentCode(null);
            e.setAdherentNom(Normalisation.nomComplet(chef.getPrenom(), chef.getNom()));
            e.setAdherentSource(null);
        }
        GroupeEnrolement groupe = d.type() == TypeEnrolement.GROUPE ? groupe(e, d) : null;
        e.setGroupeId(groupe == null ? null : groupe.getId());
        e.setLieu(groupe == null ? null : groupe.getLieu());
        return membres;
    }

    private GroupeEnrolement groupe(DossierEnrolement e, Demande d) {
        if (d.groupeId() != null && !d.groupeId().isBlank()) {
            return groupes.findById(d.groupeId()).filter(g -> e.getAgentId().equals(g.getAgentId()))
                    .orElseThrow(() -> ExceptionMetier.introuvable("Groupe introuvable"));
        }
        GroupeEnrolement ouvert = d.groupeClientId() == null ? null : groupes.findByClientId(d.groupeClientId()).orElse(null);
        if (ouvert != null) {
            if (!e.getAgentId().equals(ouvert.getAgentId())) {
                throw ExceptionMetier.introuvable("Groupe introuvable");
            }
            return ouvert;
        }
        return groupes.save(GroupeEnrolement.builder().lieu(ControlePersonne.majuscules(d.lieu(), "Le lieu du groupe"))
                .agentId(e.getAgentId()).agentNom(e.getAgentNom()).date(e.getDateEnrolement()).clientId(d.groupeClientId()).build());
    }

    private static PersonneEnrolee versPersonne(Personne p) {
        String prenom = ControlePersonne.majuscules(p.prenom(), "Le prénom");
        String nom = ControlePersonne.majuscules(p.nom(), "Le nom");
        String complet = prenom + " " + nom;
        ControlePersonne.identite(complet, p.sexe(), p.dateNaissance(), p.telephone(), p.photoId());
        boolean adherent = "ADHERENT".equals(p.role());
        if (!adherent && (p.lien() == null || p.lien().isBlank())) {
            throw ExceptionMetier.invalide(complet + " : indiquez le lien avec l'adhérent.");
        }
        PersonneEnrolee e = new PersonneEnrolee();
        e.setRole(adherent ? "ADHERENT" : "CHARGE");
        e.setLien(adherent ? null : p.lien());
        e.setPrenom(prenom);
        e.setNom(nom);
        e.setNomCle(Normalisation.cleNom(prenom, nom));
        e.setSexe(p.sexe());
        e.setDateNaissance(p.dateNaissance());
        e.setTelephone(Normalisation.videVersNul(p.telephone()));
        e.setNin(ControlePersonne.piece(complet, p.nin(), false));
        e.setPhotoId(p.photoId());
        return e;
    }

    /** Un NIN ne s'enrôle qu'une fois. Les n° d'extrait, courts, se répètent d'une commune à l'autre. */
    private void refuserNinConnus(List<PersonneEnrolee> membres, String idActuel) {
        List<String> nins = membres.stream().map(PersonneEnrolee::getNin).filter(Normalisation::ninValide).toList();
        if (nins.isEmpty()) {
            return;
        }
        if (new HashSet<>(nins).size() < nins.size()) {
            throw ExceptionMetier.conflit("Le même NIN est saisi pour deux personnes.");
        }
        cartes.findByNinIn(nins).stream().findFirst().ifPresent(c -> {
            throw ExceptionMetier.conflit("NIN déjà connu : une carte existe pour " + c.getNomComplet() + ".");
        });
        personnes.findByNinIn(nins).stream().filter(p -> !p.getEnrolementId().equals(idActuel)).findFirst().ifPresent(p -> {
            throw ExceptionMetier.conflit("NIN déjà connu : " + Normalisation.nomComplet(p.getPrenom(), p.getNom())
                    + " a déjà été enrôlé(e) le " + p.getDateEnrolement().format(Classeur.DATE) + ".");
        });
    }

    private void enregistrerPersonnes(DossierEnrolement e, List<PersonneEnrolee> membres) {
        List<String> photos = new ArrayList<>(List.of(e.getRecuId()));
        for (int i = 0; i < membres.size(); i++) {
            PersonneEnrolee p = membres.get(i);
            p.setEnrolementId(e.getId());
            p.setGroupeId(e.getGroupeId());
            p.setAgentId(e.getAgentId());
            p.setDateEnrolement(e.getDateEnrolement());
            p.setOrdre(i);
            photos.add(p.getPhotoId());
        }
        personnes.saveAll(membres);
        fichiers.rattacher(photos, ServiceFichiers.ENROLEMENT, e.getId());
    }

    // ────────────────────────────── lecture ──────────────────────────────

    @Transactional(readOnly = true)
    public List<Dossier> lister(LocalDate du, LocalDate au, String agentId) {
        List<DossierEnrolement> dossiers = depot.surPeriode(debut(du), fin(au), perimetre(agentId));
        Map<String, List<PersonneEnrolee>> membres = ServiceRapprochement.parPaquets(
                        dossiers.stream().map(DossierEnrolement::getId).toList(), personnes::findByEnrolementIdInOrderByOrdre)
                .stream().collect(Collectors.groupingBy(PersonneEnrolee::getEnrolementId));
        return dossiers.stream().map(e -> new Dossier(e, membres.getOrDefault(e.getId(), List.of()))).toList();
    }

    @Transactional(readOnly = true)
    public Dossier detail(String id) {
        return dossier(accessible(id));
    }

    /** Groupes de l'agent, pour en continuer un déjà commencé. */
    @Transactional(readOnly = true)
    public List<GroupeDeclare> mesGroupes() {
        return groupes.findByAgentIdOrderByDateDesc(Session.courante().id()).stream().map(g -> {
            List<DossierEnrolement> dossiers = depot.findByGroupeId(g.getId());
            return new GroupeDeclare(g.getId(), g.getLieu(), g.getAgentNom(), g.getDate(), dossiers.size(),
                    dossiers.stream().mapToInt(DossierEnrolement::getNbPersonnes).sum(),
                    dossiers.stream().mapToInt(DossierEnrolement::getNbProduites).sum());
        }).toList();
    }

    @Transactional(readOnly = true)
    public Statistiques statistiques(LocalDate du, LocalDate au, String agentId) {
        Map<String, long[]> parJour = new TreeMap<>(Comparator.reverseOrder());
        Map<String, long[]> parAgent = new TreeMap<>();
        long[] total = new long[2];
        for (DossierEnrolement e : depot.surPeriode(debut(du), fin(au), perimetre(agentId))) {
            for (long[] n : List.of(total, parJour.computeIfAbsent(e.getDateEnrolement().toString(), k -> new long[2]),
                    parAgent.computeIfAbsent(e.getAgentNom(), k -> new long[2]))) {
                n[0] += e.getNbPersonnes();
                n[1] += e.getNbProduites();
            }
        }
        return new Statistiques(decompte("Total", total),
                parJour.entrySet().stream().map(j -> decompte(j.getKey(), j.getValue())).toList(),
                parAgent.entrySet().stream().map(a -> decompte(a.getKey(), a.getValue())).toList());
    }

    @Transactional(readOnly = true)
    public byte[] exporter(LocalDate du, LocalDate au, String agentId) {
        List<List<?>> lignes = new ArrayList<>();
        for (Dossier d : lister(du, au, agentId)) {
            d.personnes().forEach(p -> lignes.add(ligneExport(d.enrolement(), p)));
        }
        return new Classeur().feuille("Enrôlements", COLONNES_EXPORT, lignes).octets();
    }

    private static final List<String> COLONNES_EXPORT = List.of("N° dossier", "Date", "Type", "Lieu", "Agent", "Adhérent",
            "Code adhérent", "Rôle", "Lien", "Prénom", "Nom", "Sexe", "Date de naissance", "Téléphone", "NIN / extrait", "Carte",
            "Code immatriculation", "Produite le");

    private static List<Object> ligneExport(DossierEnrolement e, PersonneEnrolee p) {
        return new ArrayList<>(Arrays.asList(e.getNumero(), e.getDateEnrolement(), libelle(e.getType()), e.getLieu(),
                e.getAgentNom(), e.getAdherentNom(), e.getAdherentCode(), "ADHERENT".equals(p.getRole()) ? "Adhérent" : "Personne à charge",
                p.getLien(), p.getPrenom(), p.getNom(), p.getSexe(), p.getDateNaissance(), p.getTelephone(), p.getNin(),
                p.isProduite() ? "Produite" : "À produire", p.getCodeImmatriculation(), p.getDateProduction()));
    }

    /**
     * Dossier complet (ZIP) : le classeur, les photos des personnes et les reçus, avec un lien cliquable par
     * photo. Même périmètre que la liste : un agent n'obtient que ses propres enrôlements.
     */
    @Transactional
    public Telechargeable dossierComplet(LocalDate du, LocalDate au, String agentId) {
        List<Dossier> dossiers = lister(du, au, agentId);
        List<String> ids = new ArrayList<>();
        dossiers.forEach(d -> {
            ids.add(d.enrolement().getRecuId());
            d.personnes().forEach(p -> ids.add(p.getPhotoId()));
        });
        ArchiveDossiers archive = new ArchiveDossiers("enrolements", fichiers, ids);
        List<List<?>> lignes = new ArrayList<>();
        for (Dossier d : dossiers) {
            DossierEnrolement e = d.enrolement();
            Classeur.Lien recu = archive.photo(e.getNumero(), "recu", e.getRecuId(), "Reçu");
            for (PersonneEnrolee p : d.personnes()) {
                List<Object> ligne = ligneExport(e, p);
                ligne.add(archive.photo(e.getNumero(), (p.getOrdre() + 1) + "_" + p.getPrenom() + "_" + p.getNom(), p.getPhotoId(), "Photo"));
                ligne.add(recu);
                lignes.add(ligne);
            }
        }
        List<String> colonnes = new ArrayList<>(COLONNES_EXPORT);
        colonnes.addAll(List.of("Photo", "Reçu de paiement"));
        byte[] classeur = new Classeur().feuille("Enrôlements", colonnes, lignes).octets();
        journal.tracer("Enrôlements téléchargés", null, dossiers.size() + " dossier(s)");
        return new Telechargeable(archive.racine().replace("/", ""), sortie -> archive.ecrire(sortie, "enrolements", classeur, fichiers));
    }

    private Dossier dossier(DossierEnrolement e) {
        return new Dossier(e, personnes.findByEnrolementIdOrderByOrdre(e.getId()));
    }

    private DossierEnrolement accessible(String id) {
        Session s = Session.courante();
        return depot.findById(id).filter(e -> !s.est(Role.CARTES_AGENT) || s.id().equals(e.getAgentId()))
                .orElseThrow(() -> ExceptionMetier.introuvable("Enrôlement introuvable"));
    }

    /** Un agent ne voit que les siens, quel que soit l'agent demandé. Chaîne vide : tous. */
    private static String perimetre(String agentId) {
        Session s = Session.courante();
        return s.est(Role.CARTES_AGENT) ? s.id() : agentId == null ? "" : agentId;
    }

    private static Decompte decompte(String cle, long[] n) {
        return new Decompte(cle, n[0], n[1], n[0] - n[1]);
    }

    private static String libelle(TypeEnrolement type) {
        return switch (type) {
            case INDIVIDUEL -> "Individuel / familial";
            case RAJOUT -> "Rajout";
            case GROUPE -> "Groupe";
        };
    }

    private static LocalDate debut(LocalDate du) {
        return du == null ? LocalDate.of(2000, 1, 1) : du;
    }

    private static LocalDate fin(LocalDate au) {
        return au == null ? LocalDate.of(2999, 12, 31) : au;
    }
}
