package com.csu.pharmacie.service;

import com.csu.pharmacie.dto.DocumentComplementaireDto;
import com.csu.pharmacie.dto.FactureStructureRequest;
import com.csu.pharmacie.dto.LigneFactureStructureDto;
import com.csu.pharmacie.entity.DocumentComplementaire;
import com.csu.pharmacie.entity.FactureStructure;
import com.csu.pharmacie.entity.HistoriqueDossier;
import com.csu.pharmacie.entity.LettreGarantie;
import com.csu.pharmacie.entity.LigneFactureStructure;
import com.csu.pharmacie.entity.Regime;
import com.csu.pharmacie.entity.Role;
import com.csu.pharmacie.entity.StatutFacture;
import com.csu.pharmacie.entity.StatutLettreGarantie;
import com.csu.pharmacie.entity.StructureSanitaire;
import com.csu.pharmacie.entity.TypeStructure;
import com.csu.pharmacie.entity.User;
import com.csu.pharmacie.exception.BusinessException;
import com.csu.pharmacie.exception.ConflictException;
import com.csu.pharmacie.exception.ForbiddenException;
import com.csu.pharmacie.exception.ResourceNotFoundException;
import com.csu.pharmacie.repository.FactureStructureRepository;
import com.csu.pharmacie.repository.LettreGarantieRepository;
import com.csu.pharmacie.repository.StructureSanitaireRepository;
import com.csu.pharmacie.repository.UserRepository;
import com.csu.pharmacie.utils.NumeroGenerator;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.DateTimeException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class FactureStructureService {

    private final FactureStructureRepository factureRepository;
    private final LettreGarantieRepository lettreGarantieRepository;
    private final StructureSanitaireRepository structureRepository;
    private final UserRepository userRepository;
    private final FeuilleSoinsService feuilleSoinsService;
    private final com.csu.pharmacie.repository.PatientRepository patientRepository;
    private final FactureMensuelleBcsuService factureMensuelle;

    /**
     * Forfait « Gratuité 0-5 ans » facturé au niveau d'un POSTE DE SANTÉ : prix unitaire
     * imposé (non modifiable). Enforcé côté serveur, quel que soit le PU envoyé par le client.
     */
    public static final double FORFAIT_POSTE_ZERO_CINQ_ANS = 1400d;

    private User getCurrentUser() {
        String email = SecurityContextHolder.getContext().getAuthentication().getName();
        return userRepository.findByEmail(email)
                .orElseThrow(() -> new ResourceNotFoundException("Utilisateur non trouvé"));
    }

    /** Structure rattachée à l'agent courant (rôle STRUCTURE_SANITAIRE). */
    private StructureSanitaire getCurrentStructure(User user) {
        if (user.getStructureSanitaireId() == null) {
            throw new ForbiddenException("Aucune structure sanitaire n'est rattachée à ce compte");
        }
        return structureRepository.findById(user.getStructureSanitaireId())
                .orElseThrow(() -> new ResourceNotFoundException("Structure sanitaire non trouvée"));
    }

    /**
     * Recherche une lettre de garantie par numéro pour la facturation.
     * La structure ne peut consulter que les lettres émises par SON BCSU.
     */
    public LettreGarantie rechercherLettre(String numero) {
        LettreGarantie lettre = lettreGarantieRepository.findByNumero(numero)
                .orElseThrow(() -> new ResourceNotFoundException("Aucune lettre de garantie pour ce numéro"));
        if (lettre.getStatut() != StatutLettreGarantie.EMISE) {
            throw new BusinessException("Cette lettre de garantie n'est pas émise");
        }

        // Vérification de la validité de 30 jours
        if (lettre.getCreatedAt().isBefore(LocalDateTime.now().minusDays(30))) {
            throw new BusinessException("Cette lettre de garantie a expiré (délai de 30 jours dépassé). Le patient doit retourner au BCSU.");
        }

        return lettre;
    }

    @Transactional(readOnly = true)
    public List<FactureStructure> getAllForCurrentUser(Integer mois, Integer annee, String regimeStr) {
        User user = getCurrentUser();

        // Filtres appliqués en base (0 = pas de filtre ; regime null = tous).
        int m = (mois != null && mois > 0) ? mois : 0;
        int a = (annee != null && annee > 0) ? annee : 0;
        Regime regime = null;
        if (regimeStr != null && !regimeStr.trim().isEmpty()) {
            try {
                regime = Regime.valueOf(regimeStr.trim().toUpperCase());
            } catch (IllegalArgumentException e) {
                // Régime inconnu : on ignore le filtre (comportement historique).
            }
        }

        if (user.getRole() == Role.ADMIN || user.getRole() == Role.SERVICE_CENTRAL) {
            return stripPieces(factureRepository.findAllFiltre(m, a, regime));
        }
        if (user.getRole() == Role.SERVICE_REGIONAL) {
            if (user.getRegionId() == null) return new ArrayList<>();
            return stripPieces(factureRepository.findVisiblesParRegionFiltre(user.getRegionId(), m, a, regime));
        }
        if (user.getRole() == Role.CONTROLEUR) {
            // Le contrôleur ne consulte que les factures qui lui sont assignées nominativement
            List<FactureStructure> factures = factureRepository.findByControleurId(user.getId());
            if (factures.isEmpty() && user.getRegionId() != null) {
                // Si aucune assignation directe par id n'existe encore en base, factures visibles de sa région
                return stripPieces(factureRepository.findVisiblesParRegionFiltre(user.getRegionId(), m, a, regime));
            }
            final Regime finalRegime = regime;
            if (m > 0 || a > 0 || finalRegime != null) {
                factures = factures.stream()
                        .filter(f -> (m == 0 || f.getMois() == m))
                        .filter(f -> (a == 0 || f.getAnnee() == a))
                        .filter(f -> (finalRegime == null || f.getRegime() == finalRegime))
                        .collect(Collectors.toList());
            }
            return stripPieces(factures);
        }
        if (agentDeStructure(user)) {
            if (user.getStructureSanitaireId() == null) return new ArrayList<>();
            // Ses propres factures uniquement (les factures des PS rattachés sont dans l'onglet dédié)
            return stripPieces(factureRepository.findByStructureFiltre(user.getStructureSanitaireId(), m, a, regime));
        }
        return new ArrayList<>();
    }

    /**
     * Agent d'une structure de soins : rôle générique historique, ou rôle résolu des comptes
     * récents (poste, centre), qui sont enregistrés avec {@code POSTE_SANTE} / {@code CENTRE_SANTE}.
     * Sans ce dernier cas, les exports servis par le cœur (Excel, Word, export groupé) ne
     * trouvaient aucune facture pour un poste ou un centre : un Excel vide.
     */
    private static boolean agentDeStructure(User user) {
        return user.getRole() == Role.STRUCTURE_SANITAIRE || user.getRole() == Role.POSTE_SANTE
                || user.getRole() == Role.CENTRE_SANTE;
    }
    
    public List<FactureStructure> getAllForCurrentUser() {
        return getAllForCurrentUser(null, null, null);
    }

    /**
     * Identifiants + statuts des factures structure visibles par l'utilisateur, pour les
     * badges de notification. Même périmètre que {@link #getAllForCurrentUser()}, mais en
     * projection : aucune colonne JSONB (lignes, historique) n'est désérialisée.
     */
    @Transactional(readOnly = true)
    public List<com.csu.pharmacie.dto.FactureStatutDto> getStatutsPourBadges() {
        User user = getCurrentUser();
        if (user.getRole() == Role.ADMIN || user.getRole() == Role.SERVICE_CENTRAL) {
            return factureRepository.findAllStatuts();
        }
        if (user.getRole() == Role.SERVICE_REGIONAL || user.getRole() == Role.CONTROLEUR) {
            if (user.getRegionId() == null) return new ArrayList<>();
            return factureRepository.findStatutsVisiblesParRegion(user.getRegionId());
        }
        if (agentDeStructure(user)) {
            if (user.getStructureSanitaireId() == null) return new ArrayList<>();
            return factureRepository.findStatutsByStructure(user.getStructureSanitaireId());
        }
        return new ArrayList<>();
    }

    @Transactional
    public FactureStructure getById(String id) {
        FactureStructure facture = factureRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Facture non trouvée"));
        User user = getCurrentUser();
        if (agentDeStructure(user)
                && !java.util.Objects.equals(facture.getStructureSanitaireId(), user.getStructureSanitaireId())
                && !estFactureDePosteRattache(facture, user)) {
            throw new ForbiddenException("Accès refusé");
        }
        if (user.getRole() == Role.SERVICE_REGIONAL
                && !java.util.Objects.equals(facture.getRegionId(), user.getRegionId())) {
            throw new ForbiddenException("Accès refusé");
        }

        boolean updated = false;
        if (facture.getLignes() != null) {
            for (LigneFactureStructure ligne : facture.getLignes()) {
                if (ligne.getPatientMatricule() == null || ligne.getPatientMatricule().trim().isEmpty()) {
                    if (ligne.getPatientId() != null) {
                        final LigneFactureStructure currentLigne = ligne;
                        patientRepository.findById(ligne.getPatientId()).ifPresent(p -> {
                            String mat = (p.getNumeroAssure() != null && !p.getNumeroAssure().trim().isEmpty())
                                    ? p.getNumeroAssure()
                                    : p.getNumeroCni();
                            if (mat != null && !mat.trim().isEmpty()) {
                                currentLigne.setPatientMatricule(mat);
                            }
                        });
                        updated = true; // Flag for save
                    }
                }
            }
        }
        if (updated) {
            factureRepository.save(facture);
        }

        return facture;
    }

    @Transactional
    public FactureStructure marquerReceptionPhysique(String id) {
        User user = getCurrentUser();
        if (user.getRole() != Role.CONTROLEUR) {
            throw new ForbiddenException("Seul un contrôleur peut confirmer la réception physique");
        }
        FactureStructure facture = factureRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Facture non trouvée"));
        if (!java.util.Objects.equals(facture.getControleurId(), user.getId())) {
            throw new ForbiddenException("Cette facture ne vous est pas assignée");
        }
        if (facture.getReceptionPhysiqueLe() != null) {
            throw new ConflictException("La facture physique a déjà été réceptionnée");
        }
        LocalDateTime maintenant = LocalDateTime.now();
        String nom = ((user.getPrenom() == null ? "" : user.getPrenom()) + " "
                + (user.getNom() == null ? "" : user.getNom())).trim();
        facture.setReceptionPhysiqueParId(user.getId());
        facture.setReceptionPhysiqueParNom(nom);
        facture.setReceptionPhysiqueLe(maintenant);
        facture.setUpdatedAt(maintenant);
        ajouterHistorique(facture, user, facture.getStatut(),
                "Réception physique confirmée — facture " + facture.getNumero()
                        + " de la structure " + facture.getStructureNom());
        return factureRepository.save(facture);
    }

    @Transactional
    public FactureStructure creer(FactureStructureRequest request) {
        User user = getCurrentUser();
        if (!agentDeStructure(user)) {
            throw new ForbiddenException("Seule une structure sanitaire peut créer une facture");
        }
        StructureSanitaire structure = getCurrentStructure(user);

        LettreGarantie lettre = null;
        Regime regimeFacture;
        boolean isPS = structure.getTypeStructure() != null && structure.getTypeStructure().equalsIgnoreCase("PS");

        if (request.getLettreGarantieNumero() != null && !request.getLettreGarantieNumero().isBlank()) {
            lettre = rechercherLettre(request.getLettreGarantieNumero());
            regimeFacture = lettre.getRegime();
        } else {
            if (!isPS) {
                throw new BusinessException("Le numéro de lettre de garantie est obligatoire pour cette structure");
            }
            if (request.getRegime() == null) {
                throw new BusinessException("Le régime est obligatoire pour l'ajout d'un patient sans lettre de garantie");
            }
            if (request.getPatientNom() == null || request.getPatientNom().isBlank() ||
                request.getPatientPrenom() == null || request.getPatientPrenom().isBlank()) {
                throw new BusinessException("Le nom et prénom du patient sont obligatoires");
            }
            regimeFacture = request.getRegime();
        }

        // Note: La vérification de doublon (dejaFacturee) a été retirée pour permettre 
        // au patient d'utiliser la même lettre de garantie plusieurs fois dans le délai de 30 jours.

        LocalDate datePriseEnCharge = request.getDatePriseEnCharge();
        if (datePriseEnCharge == null && request.getLignes() != null) {
            datePriseEnCharge = request.getLignes().stream()
                    .map(LigneFactureStructureDto::getDatePriseEnCharge)
                    .filter(java.util.Objects::nonNull)
                    .findFirst()
                    .orElse(null);
        }

        YearMonth periodeFacture;
        if (datePriseEnCharge != null) {
            periodeFacture = YearMonth.from(datePriseEnCharge);
        } else if (request.getMois() != null && request.getAnnee() != null) {
            try {
                periodeFacture = YearMonth.of(request.getAnnee(), request.getMois());
            } catch (DateTimeException e) {
                throw new BusinessException("La période de facturation indiquée est invalide");
            }
        } else {
            periodeFacture = YearMonth.now();
        }
        int moisFacture = periodeFacture.getMonthValue();
        int anneeFacture = periodeFacture.getYear();

        // Les saisies du mois sont COMPILÉES dans la facture mensuelle par régime,
        // qui reste en BROUILLON : l'envoi au Service Régional est une action
        // explicite (bouton « Envoyer » / envoi mensuel), jamais automatique.
        FactureStructure facture = factureRepository
                .findByStructureSanitaireIdAndRegimeAndMoisAndAnnee(structure.getId(), regimeFacture, moisFacture, anneeFacture)
                .stream()
                .filter(f -> f.getStatut() == StatutFacture.BROUILLON || f.getStatut() == StatutFacture.REJETEE_SR || f.getStatut() == StatutFacture.REJETEE_CS)
                .findFirst()
                .orElse(null);

        boolean isNew = false;
        if (facture == null) {
            isNew = true;
            facture = FactureStructure.builder()
                    .numero(genererNumeroUnique("FS"))
                    .structureSanitaireId(structure.getId())
                    .structureNom(structure.getNom())
                    .regionId(structure.getRegionId())
                    .bcsuId(structure.getBcsuId())
                    .regime(regimeFacture)
                    .mois(moisFacture)
                    .annee(anneeFacture)
                    .lignes(new ArrayList<>())
                    .statut(StatutFacture.BROUILLON)
                    .documentsComplementaires(new ArrayList<>())
                    .createdAt(LocalDateTime.now())
                    .updatedAt(LocalDateTime.now())
                    .createdBy(user.getId())
                    .build();
        }

        List<LigneFactureStructure> nouvellesLignes = mapLignes(request.getLignes(), regimeFacture, isPS);
        
        // On enrichit chaque ligne avec les métadonnées du patient et de la lettre de garantie
        for (LigneFactureStructure ligne : nouvellesLignes) {
            if (ligne.getHeurePriseEnCharge() == null) {
                ligne.setHeurePriseEnCharge(request.getHeurePriseEnCharge());
            }
            if (lettre != null) {
                ligne.setLettreGarantieId(lettre.getId());
                ligne.setLettreGarantieNumero(lettre.getNumero());
                ligne.setPatientId(lettre.getPatientId());
                ligne.setPatientNom(lettre.getPatientNom());
                ligne.setPatientPrenom(lettre.getPatientPrenom());
                ligne.setPatientTelephone(lettre.getPatientTelephone());
                ligne.setPatientDateNaissance(request.getPatientDateNaissance() != null
                        ? request.getPatientDateNaissance() : lettre.getPatientDateNaissance());
                ligne.setPatientSexe(request.getPatientSexe() != null && !request.getPatientSexe().isBlank()
                        ? request.getPatientSexe() : lettre.getPatientSexe());
                
                String mat = request.getPatientMatricule() != null && !request.getPatientMatricule().isBlank()
                        ? request.getPatientMatricule() : lettre.getCniNumeroOcr();
                if (mat == null || mat.trim().isEmpty()) {
                    if (lettre.getPatientId() != null) {
                        mat = patientRepository.findById(lettre.getPatientId())
                                .map(p -> (p.getNumeroAssure() != null && !p.getNumeroAssure().trim().isEmpty()) ? p.getNumeroAssure() : p.getNumeroCni())
                                .orElse(null);
                    }
                }
                ligne.setPatientMatricule(mat);
            } else {
                ligne.setPatientNom(request.getPatientNom());
                ligne.setPatientPrenom(request.getPatientPrenom());
                ligne.setPatientTelephone(request.getPatientTelephone());
                ligne.setPatientDateNaissance(request.getPatientDateNaissance());
                ligne.setPatientSexe(request.getPatientSexe());
                ligne.setPatientMatricule(request.getPatientMatricule());
            }
            
            ligne.setPatientAdresse(request.getPatientAdresse());
            ligne.setPatientNumeroCni(request.getPatientNumeroCni());
            
            ligne.setService(request.getService());
            ligne.setNumeroRegistre(request.getNumeroRegistre());
            ligne.setIrcIra(request.getIrcIra());
            ligne.setIndicationCbt(request.getIndicationCbt());
            ligne.setNumeroRegistreBloc(request.getNumeroRegistreBloc());
            ligne.setDateHeureIntervention(request.getDateHeureIntervention());
            ligne.setDureeHospitalisationJours(request.getDureeHospitalisationJours());
            
            if (request.getFeuilleSoinsId() != null && !request.getFeuilleSoinsId().isBlank()) {
                ligne.setFeuilleSoinsId(request.getFeuilleSoinsId());
            }
        }

        List<LigneFactureStructure> mergedLignes = new ArrayList<>();
        if (facture.getLignes() != null) {
            mergedLignes.addAll(facture.getLignes());
        }
        mergedLignes.addAll(nouvellesLignes);
        facture.setLignes(mergedLignes);
        
        facture.setMontantTotal(sommeMontant(facture.getLignes()));
        facture.setMontantTotalBeneficiaire(sommeBeneficiaire(facture.getLignes()));
        facture.setMontantTotalSencsu(sommeSencsu(facture.getLignes()));
        
        List<DocumentComplementaire> mergedDocs = new ArrayList<>();
        if (facture.getDocumentsComplementaires() != null) {
            mergedDocs.addAll(facture.getDocumentsComplementaires());
        }
        if (request.getTicketCaisse() != null && !request.getTicketCaisse().isBlank()) {
            mergedDocs.add(DocumentComplementaire.builder()
                    .titre("Ticket de caisse")
                    .image(request.getTicketCaisse())
                    .lettreGarantieNumero(lettre != null ? lettre.getNumero() : null)
                    .build());
        }
        if (request.getDocumentsComplementaires() != null) {
            for (com.csu.pharmacie.dto.DocumentComplementaireDto dto : request.getDocumentsComplementaires()) {
                dto.setLettreGarantieNumero(lettre != null ? lettre.getNumero() : null);
            }
            mergedDocs.addAll(mapDocuments(request.getDocumentsComplementaires()));
        }
        facture.setDocumentsComplementaires(mergedDocs);
        
        facture.setUpdatedAt(LocalDateTime.now());

        if (isNew) {
            ajouterHistorique(facture, user, facture.getStatut(), "Création de la facture mensuelle " + regimeFacture.name() + " (brouillon, envoi manuel)");
        } else {
            String patientLabel = lettre != null
                    ? (lettre.getPatientPrenom() + " " + lettre.getPatientNom())
                    : (request.getPatientPrenom() + " " + request.getPatientNom());
            ajouterHistorique(facture, user, facture.getStatut(), "Ajout de prestation pour le patient " + patientLabel);
        }
        
        FactureStructure enregistree = factureRepository.save(facture);

        // Fin du circuit de la feuille de soins : on lie s'il y a un ID
        if (request.getFeuilleSoinsId() != null && !request.getFeuilleSoinsId().isBlank()) {
            com.csu.pharmacie.entity.FeuilleSoins feuille =
                    feuilleSoinsService.lierFacture(request.getFeuilleSoinsId(), enregistree, user);
            if (lettre != null) {
                for (LigneFactureStructure l : enregistree.getLignes()) {
                    if (lettre.getId().equals(l.getLettreGarantieId())) {
                        l.setFeuilleSoinsNumero(feuille.getNumero());
                    }
                }
            }
            enregistree = factureRepository.save(enregistree);
        }
        
        // Dans tous les cas, on synchronise les lignes de la facture avec les feuilles de soins correspondantes
        feuilleSoinsService.synchroniserAvecFacture(enregistree);

        return enregistree;
    }

    @Transactional
    public FactureStructure update(String id, FactureStructureRequest request) {
        FactureStructure facture = getById(id);
        User user = getCurrentUser();
        if (facture.getStatut() != StatutFacture.BROUILLON 
                && facture.getStatut() != StatutFacture.ENVOYEE 
                && facture.getStatut() != StatutFacture.REJETEE_SR) {
            throw new BusinessException("Seule une facture en brouillon, envoyée ou rejetée peut être modifiée");
        }

        List<LigneFactureStructure> lignes = mapLignes(request.getLignes(), facture.getRegime(), estPosteDeSante(facture));
        
        // Conserver les métadonnées patient existantes pour les lignes correspondantes
        for (int i = 0; i < lignes.size() && i < request.getLignes().size(); i++) {
            LigneFactureStructureDto dto = request.getLignes().get(i);
            LigneFactureStructure entity = lignes.get(i);
            
            // Si la ligne envoyée a des métadonnées spécifiques de patient, on les met à jour.
            // Sinon on peut garder celles du brouillon original
            entity.setLettreGarantieId(facture.getLignes().stream()
                    .filter(l -> l.getDesignation().equals(entity.getDesignation()))
                    .map(LigneFactureStructure::getLettreGarantieId)
                    .findFirst().orElse(null));
            entity.setLettreGarantieNumero(facture.getLignes().stream()
                    .filter(l -> l.getDesignation().equals(entity.getDesignation()))
                    .map(LigneFactureStructure::getLettreGarantieNumero)
                    .findFirst().orElse(request.getLettreGarantieNumero()));
            entity.setPatientId(facture.getLignes().stream()
                    .filter(l -> l.getDesignation().equals(entity.getDesignation()))
                    .map(LigneFactureStructure::getPatientId)
                    .findFirst().orElse(null));
            entity.setPatientNom(facture.getLignes().stream()
                    .filter(l -> l.getDesignation().equals(entity.getDesignation()))
                    .map(LigneFactureStructure::getPatientNom)
                    .findFirst().orElse(null));
            entity.setPatientPrenom(facture.getLignes().stream()
                    .filter(l -> l.getDesignation().equals(entity.getDesignation()))
                    .map(LigneFactureStructure::getPatientPrenom)
                    .findFirst().orElse(null));
            entity.setPatientTelephone(facture.getLignes().stream()
                    .filter(l -> l.getDesignation().equals(entity.getDesignation()))
                    .map(LigneFactureStructure::getPatientTelephone)
                    .findFirst().orElse(null));
            
            entity.setPatientDateNaissance(request.getPatientDateNaissance());
            entity.setPatientSexe(request.getPatientSexe());
            entity.setPatientAdresse(request.getPatientAdresse());
            entity.setPatientMatricule(request.getPatientMatricule());
            entity.setPatientNumeroCni(request.getPatientNumeroCni());
            if (entity.getHeurePriseEnCharge() == null) {
                entity.setHeurePriseEnCharge(request.getHeurePriseEnCharge() != null
                        ? request.getHeurePriseEnCharge()
                        : facture.getLignes().stream()
                                .filter(l -> l.getDesignation().equals(entity.getDesignation()))
                                .map(LigneFactureStructure::getHeurePriseEnCharge)
                                .filter(java.util.Objects::nonNull)
                                .findFirst().orElse(null));
            }
            entity.setService(request.getService());
            entity.setNumeroRegistre(request.getNumeroRegistre());
            entity.setIrcIra(request.getIrcIra());
            entity.setIndicationCbt(request.getIndicationCbt());
            entity.setNumeroRegistreBloc(request.getNumeroRegistreBloc());
            entity.setDateHeureIntervention(request.getDateHeureIntervention());
            entity.setDureeHospitalisationJours(request.getDureeHospitalisationJours());
        }

        facture.setLignes(lignes);
        facture.setMontantTotal(sommeMontant(lignes));
        facture.setMontantTotalBeneficiaire(sommeBeneficiaire(lignes));
        facture.setMontantTotalSencsu(sommeSencsu(lignes));
        facture.setTicketCaisse(request.getTicketCaisse());
        facture.setDocumentsComplementaires(mapDocuments(request.getDocumentsComplementaires()));
        // Pas d'envoi automatique : la facture garde son statut, l'envoi reste une action explicite.
        facture.setUpdatedAt(LocalDateTime.now());
        ajouterHistorique(facture, user, facture.getStatut(), "Modification de la facture mensuelle");
        
        FactureStructure enregistree = factureRepository.save(facture);
        
        // Synchroniser les lignes avec les feuilles de soins
        feuilleSoinsService.synchroniserAvecFacture(enregistree);
        
        return enregistree;
    }

    @Transactional
    public FactureStructure envoyer(String id) {
        FactureStructure facture = getById(id);
        User user = getCurrentUser();
        if (!agentDeStructure(user)) {
            throw new ForbiddenException("Seule une structure sanitaire peut envoyer une facture");
        }
        boolean correction = facture.getStatut() == StatutFacture.REJETEE_SR || facture.getStatut() == StatutFacture.REJETEE_CS;
        if (facture.getStatut() != StatutFacture.BROUILLON && !correction) {
            throw new BusinessException("La facture n'est pas dans un état permettant l'envoi");
        }
        exigerFinDuMois(facture.getMois(), facture.getAnnee());
        if (correction) {
            facture.setCommentaireRejet(null);
        }

        StructureSanitaire structure = getCurrentStructure(user);
        StatutFacture nouveauStatut;
        String actionHistorique;

        if (versDistrict(structure, facture)) {
            nouveauStatut = StatutFacture.SOUMISE_CS;
            actionHistorique = correction ? "Renvoi après correction (au district)" : "Envoi au district (0-5 ans)";
        } else {
            nouveauStatut = StatutFacture.ENVOYEE;
            actionHistorique = correction ? "Renvoi après correction (au SR)" : "Envoi au service régional";
        }

        facture.setStatut(nouveauStatut);
        if (nouveauStatut == StatutFacture.ENVOYEE) {
            assignerControleurAutomatique(facture);
        }
        facture.setUpdatedAt(LocalDateTime.now());
        ajouterHistorique(facture, user, nouveauStatut, actionHistorique);
        return factureRepository.save(facture);
    }

    /**
     * Envoi groupé « facture mensuelle » (cahier des charges) : transmet au Service
     * Régional tous les brouillons du groupe régime + mois/année de la structure courante.
     */
    @Transactional
    public List<FactureStructure> envoyerGroupe(Regime regime, int mois, int annee) {
        User user = getCurrentUser();
        if (!agentDeStructure(user)) {
            throw new ForbiddenException("Seule une structure sanitaire peut envoyer ses factures");
        }
        exigerFinDuMois(mois, annee);
        StructureSanitaire structure = getCurrentStructure(user);

        List<FactureStructure> brouillons = factureRepository
                .findByStructureSanitaireId(user.getStructureSanitaireId()).stream()
                .filter(f -> (f.getStatut() == StatutFacture.BROUILLON || f.getStatut() == StatutFacture.REJETEE_SR || f.getStatut() == StatutFacture.REJETEE_CS)
                        && f.getRegime() == regime && f.getMois() == mois && f.getAnnee() == annee)
                .collect(Collectors.toList());
        if (brouillons.isEmpty()) {
            throw new BusinessException("Aucune facture en brouillon à envoyer pour ce groupe");
        }
        for (FactureStructure facture : brouillons) {
            boolean correction = facture.getStatut() == StatutFacture.REJETEE_SR || facture.getStatut() == StatutFacture.REJETEE_CS;
            if (correction) {
                facture.setCommentaireRejet(null);
            }
            
            StatutFacture nouveauStatut;
            String actionHistorique;

            if (versDistrict(structure, facture)) {
                nouveauStatut = StatutFacture.SOUMISE_CS;
                actionHistorique = correction ? "Renvoi de la facture mensuelle après correction (au district)" : "Envoi de la facture mensuelle au district (0-5 ans)";
            } else {
                nouveauStatut = StatutFacture.ENVOYEE;
                actionHistorique = correction ? "Renvoi de la facture mensuelle après correction (au SR)" : "Envoi de la facture mensuelle au service régional";
            }

            facture.setStatut(nouveauStatut);
            if (nouveauStatut == StatutFacture.ENVOYEE) {
                assignerControleurAutomatique(facture);
            }
            facture.setUpdatedAt(LocalDateTime.now());
            ajouterHistorique(facture, user, nouveauStatut, actionHistorique);
        }
        return factureRepository.saveAll(brouillons);
    }

    /**
     * Restauration administrative : remet une facture envoyée en BROUILLON.
     * Réservé à l'ADMIN et au SERVICE_REGIONAL, sur une facture de sa région.
     */
    @Transactional
    public FactureStructure restaurerEnBrouillon(String id) {
        FactureStructure facture = getById(id);
        User user = getCurrentUser();

        if (user.getRole() != Role.ADMIN && user.getRole() != Role.SERVICE_REGIONAL) {
            throw new ForbiddenException("Seul un administrateur ou le service régional peut restaurer une facture en brouillon");
        }
        if (user.getRole() == Role.SERVICE_REGIONAL
                && !java.util.Objects.equals(facture.getRegionId(), user.getRegionId())) {
            throw new ForbiddenException("Cette facture n'appartient pas à votre région");
        }
        if (facture.getStatut() != StatutFacture.ENVOYEE
                && facture.getStatut() != StatutFacture.SOUMISE_CS) {
            throw new BusinessException(
                    "Seules les factures transmises (ENVOYEE ou SOUMISE_CS) peuvent être restaurées en brouillon");
        }

        facture.setControleurId(null);
        facture.setControleurNom(null);
        facture.setDateAssignation(null);
        facture.setCommentaireRejet(null);
        facture.setStatut(StatutFacture.BROUILLON);
        facture.setUpdatedAt(LocalDateTime.now());

        HistoriqueDossier evt = new HistoriqueDossier();
        evt.setDate(LocalDateTime.now());
        evt.setUtilisateurId(user.getId());
        evt.setUtilisateurNom(user.getPrenom() + " " + user.getNom());
        evt.setCommentaire("Restaurée en brouillon par " + user.getRole().name().toLowerCase()
                + " — envoi précédent annulé");
        facture.tracer(evt);
        return factureRepository.save(facture);
    }

    private void exigerFinDuMois(int mois, int annee) {
        if (mois <= 0 || annee <= 0) return;
        LocalDate debutMoisSuivant = YearMonth.of(annee, mois).plusMonths(1).atDay(1);
        if (LocalDate.now().isBefore(debutMoisSuivant)) {
            throw new BusinessException("L'envoi n'est possible qu'à partir du 1er du mois suivant (01/"
                    + String.format("%02d", debutMoisSuivant.getMonthValue()) + "/" + debutMoisSuivant.getYear() + ")");
        }
    }

    /** Bilan d'une clôture mensuelle automatique. */
    /**
     * @param parLaStructure factures de centres / EPS laissées à leur structure, qui les
     *                       complète par l'import de fin de mois et les transmet elle-même
     */
    public record ClotureResultat(int envoyees, int incompletes, int vides, int parLaStructure) {}

    /**
     * Clôture mensuelle AUTOMATIQUE d'une période, pour TOUTES les structures.
     *
     * <p>Transmet les factures encore en BROUILLON, non vides et dont tous les dossiers sont
     * complets : le 0-5 ans d'un poste va au district (SOUMISE_CS), le reste au service
     * régional (ENVOYEE) — exactement comme l'envoi manuel. Les factures qui ont encore des
     * dossiers « à compléter » sont <b>laissées en brouillon</b> (l'agent est invité à les
     * compléter, cf. bandeau côté client) ; les factures vides et celles déjà transmises ou
     * rejetées sont ignorées. Aucun utilisateur courant : l'action est tracée « Système ».</p>
     *
     * <p>Les factures des centres et EPS complétées par l'import de fin de mois ne sont jamais
     * envoyées ici : leur structure les transmet elle-même (cf.
     * {@link FactureMensuelleBcsuService#concerne(TypeStructure, Regime, int, int)}).</p>
     *
     * <p>Idempotente : relancer la même période ne renvoie rien de déjà transmis.</p>
     */
    @Transactional
    public ClotureResultat cloturerPeriodeAutomatique(int mois, int annee) {
        List<FactureStructure> factures = factureRepository.findAllFiltre(mois, annee, null);
        int envoyees = 0, incompletes = 0, vides = 0, parLaStructure = 0;
        for (FactureStructure facture : factures) {
            // Seuls les brouillons jamais transmis. Une facture rejetée attend une correction
            // humaine ; la renvoyer telle quelle la ferait rejeter de nouveau.
            if (facture.getStatut() != StatutFacture.BROUILLON) {
                continue;
            }
            // Facture reprise de l'ancienne application : elle garde son statut d'origine, la
            // clôture ne l'envoie pas à la place du poste.
            if (Boolean.TRUE.equals(facture.getImportee())) {
                continue;
            }
            TypeStructure type = typeDe(facture);
            // Centres et EPS (régimes à clé de rapprochement) : les prestations arrivent par
            // l'import de fin de mois, et c'est la structure qui transmet — la clôture ne part
            // pas à sa place, au risque d'envoyer une facture qu'elle n'a pas fini d'importer.
            if (factureMensuelle.concerne(type, facture.getRegime(), facture.getMois(), facture.getAnnee())) {
                parLaStructure++;
                continue;
            }
            if (facture.getLignes() == null || facture.getLignes().isEmpty()) {
                vides++;
                continue;
            }
            if (facture.getNombreDossiersACompleter() > 0) {
                incompletes++;
                continue;
            }
            boolean versDistrict = type != null && type.passeParLeDistrict(facture.getRegime());
            StatutFacture cible = versDistrict ? StatutFacture.SOUMISE_CS : StatutFacture.ENVOYEE;
            facture.setStatut(cible);
            if (cible == StatutFacture.ENVOYEE) {
                assignerControleurAutomatique(facture);
            }
            facture.setUpdatedAt(LocalDateTime.now());
            ajouterHistoriqueSysteme(facture, cible, "Clôture mensuelle automatique — "
                    + (versDistrict ? "envoi au district (0-5 ans)" : "envoi au service régional"));
            factureRepository.save(facture);
            envoyees++;
        }
        return new ClotureResultat(envoyees, incompletes, vides, parLaStructure);
    }

    /** Type de la structure émettrice : figé sur la facture, à défaut celui de la structure. */
    private TypeStructure typeDe(FactureStructure facture) {
        if (facture.getTypeStructure() != null) {
            return facture.getTypeStructure();
        }
        if (facture.getStructureSanitaireId() == null) {
            return null;
        }
        return structureRepository.findById(facture.getStructureSanitaireId())
                .map(s -> TypeStructure.depuisCode(s.getTypeStructure()))
                .orElse(null);
    }

    /** Étape d'historique posée par le serveur lui-même (clôture automatique), sans utilisateur. */
    private void ajouterHistoriqueSysteme(FactureStructure facture, StatutFacture statut, String commentaire) {
        if (facture.getHistorique() == null) {
            facture.setHistorique(new ArrayList<>());
        }
        facture.getHistorique().add(HistoriqueDossier.builder()
                .date(LocalDateTime.now())
                .utilisateurNom("Système — clôture mensuelle")
                .statut(statut.name())
                .commentaire(commentaire)
                .build());
    }

    @Transactional
    public void delete(String id) {
        FactureStructure facture = getById(id);
        User user = getCurrentUser();
        boolean estAdminOuRegion = user.getRole() == Role.SERVICE_REGIONAL || user.getRole() == Role.ADMIN;
        if (!estAdminOuRegion && facture.getStatut() != StatutFacture.BROUILLON) {
            throw new BusinessException("Seule une facture en brouillon peut être supprimée");
        }
        factureRepository.deleteById(id);
    }

    /**
     * Purge les factures de structure encore en BROUILLON (jamais envoyées).
     * Réservé au service régional (sur sa région) et à l'administrateur.
     * Les factures déjà transmises ne sont jamais concernées.
     *
     * @param structureId limite la purge à une structure (facultatif)
     * @return nombre de brouillons supprimés
     */
    @Transactional
    public int purgerBrouillons(String structureId) {
        User user = getCurrentUser();
        if (user.getRole() != Role.SERVICE_REGIONAL && user.getRole() != Role.ADMIN) {
            throw new ForbiddenException("Seul le service régional ou un administrateur peut purger les brouillons");
        }

        List<FactureStructure> candidates;
        if (structureId != null && !structureId.isBlank()) {
            candidates = factureRepository.findByStructureSanitaireId(structureId);
        } else if (user.getRole() == Role.SERVICE_REGIONAL) {
            candidates = factureRepository.findByRegionId(user.getRegionId());
        } else {
            candidates = factureRepository.findAll();
        }

        // Un SR ne purge jamais hors de sa région, même si un structureId lui est passé.
        List<FactureStructure> brouillons = candidates.stream()
                .filter(f -> f.getStatut() == StatutFacture.BROUILLON)
                .filter(f -> user.getRole() != Role.SERVICE_REGIONAL
                        || java.util.Objects.equals(f.getRegionId(), user.getRegionId()))
                .toList();

        factureRepository.deleteAll(brouillons);
        return brouillons.size();
    }

    /** Service Régional ou Contrôleur : ENVOYEE -> VALIDEE_SR. */
    @Transactional
    public FactureStructure valider(String id, String commentaire) {
        FactureStructure facture = getById(id);
        User user = getCurrentUser();
        if (user.getRole() != Role.SERVICE_REGIONAL && user.getRole() != Role.CONTROLEUR) {
            throw new ForbiddenException("Seul le service régional ou le contrôleur peut valider une facture de structure");
        }
        if (facture.getStatut() != StatutFacture.ENVOYEE) {
            throw new BusinessException("Seules les factures reçues (envoyées) peuvent être validées");
        }
        facture.setStatut(StatutFacture.VALIDEE_SR);
        facture.setUpdatedAt(LocalDateTime.now());
        ajouterHistorique(facture, user, StatutFacture.VALIDEE_SR,
                (commentaire != null && !commentaire.isBlank()) ? commentaire : "Validée par le service régional");
        return factureRepository.save(facture);
    }

    /** Attribue au contrôleur actif le moins chargé une facture régionale non encore assignée. */
    @Transactional
    public FactureStructure assignerAutomatiquement(String id) {
        User user = getCurrentUser();
        if (user.getRole() != Role.SERVICE_REGIONAL && user.getRole() != Role.ADMIN) {
            throw new ForbiddenException("Seul le service régional peut répartir les factures");
        }
        FactureStructure facture = factureRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Facture non trouvée"));
        if (user.getRole() == Role.SERVICE_REGIONAL
                && !java.util.Objects.equals(facture.getRegionId(), user.getRegionId())) {
            throw new ForbiddenException("Cette facture n'appartient pas à votre région");
        }
        if (facture.getStatut() != StatutFacture.ENVOYEE && facture.getStatut() != StatutFacture.A_TRAITER) {
            throw new BusinessException("Seules les factures en attente de traitement peuvent être assignées");
        }

        assignerControleurAutomatique(facture);
        facture.setUpdatedAt(LocalDateTime.now());
        return factureRepository.save(facture);
    }

    /** Réaffecte explicitement une facture à un contrôleur actif de sa région. */
    @Transactional
    public FactureStructure reassignerControleur(String id, String controleurId) {
        User user = getCurrentUser();
        if (user.getRole() != Role.SERVICE_REGIONAL && user.getRole() != Role.ADMIN) {
            throw new ForbiddenException("Seul le service régional peut réassigner une facture");
        }
        if (controleurId == null || controleurId.isBlank()) {
            throw new BusinessException("Le nouveau contrôleur est obligatoire");
        }
        FactureStructure facture = factureRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Facture non trouvée"));
        if (user.getRole() == Role.SERVICE_REGIONAL
                && !java.util.Objects.equals(facture.getRegionId(), user.getRegionId())) {
            throw new ForbiddenException("Cette facture n'appartient pas à votre région");
        }
        User controleur = userRepository.findById(controleurId)
                .orElseThrow(() -> new ResourceNotFoundException("Contrôleur non trouvé"));
        if (controleur.getRole() != Role.CONTROLEUR || !controleur.isActif()
                || facture.getRegionId() == null
                || !java.util.Objects.equals(controleur.getRegionId(), facture.getRegionId())) {
            throw new BusinessException("Le contrôleur doit être actif et rattaché à la région de la facture");
        }
        String ancien = facture.getControleurNom() == null || facture.getControleurNom().isBlank()
                ? "Non assigné" : facture.getControleurNom();
        String nouveau = ((controleur.getPrenom() == null ? "" : controleur.getPrenom()) + " "
                + (controleur.getNom() == null ? "" : controleur.getNom())).trim();
        LocalDateTime maintenant = LocalDateTime.now();
        facture.setControleurId(controleur.getId());
        facture.setControleurNom(nouveau);
        facture.setDateAssignation(maintenant);
        facture.setUpdatedAt(maintenant);
        ajouterHistorique(facture, user, facture.getStatut(),
                "Réassignation du contrôleur « " + ancien + " » vers « " + nouveau + " »");
        return factureRepository.save(facture);
    }

    /** Service Régional ou Contrôleur : ENVOYEE -> REJETEE_SR (motif obligatoire, renvoyée à la structure). */
    @Transactional
    public FactureStructure rejeter(String id, String motif) {
        FactureStructure facture = getById(id);
        User user = getCurrentUser();
        if (user.getRole() != Role.SERVICE_REGIONAL && user.getRole() != Role.CONTROLEUR) {
            throw new ForbiddenException("Seul le service régional ou le contrôleur peut rejeter une facture de structure");
        }
        if (facture.getStatut() != StatutFacture.ENVOYEE) {
            throw new BusinessException("Seules les factures reçues peuvent être rejetées");
        }
        if (motif == null || motif.isBlank()) {
            throw new BusinessException("Le motif de rejet est obligatoire");
        }
        facture.setStatut(StatutFacture.REJETEE_SR);
        facture.setCommentaireRejet(motif);
        facture.setUpdatedAt(LocalDateTime.now());
        ajouterHistorique(facture, user, StatutFacture.REJETEE_SR, motif);
        return factureRepository.save(facture);
    }

    /** Centre de Santé : SOUMISE_CS -> ENVOYEE (transmise au SR). */
    @Transactional
    public FactureStructure validerPoste(String id, String commentaire) {
        FactureStructure facture = getById(id);
        User user = getCurrentUser();
        if (!agentDeStructure(user)) {
            throw new ForbiddenException("Seul un centre de santé peut valider une facture de poste");
        }
        if (!estFactureDePosteRattache(facture, user)) {
            throw new ForbiddenException("Cette facture n'appartient pas à un de vos postes rattachés");
        }
        if (facture.getStatut() != StatutFacture.SOUMISE_CS) {
            throw new BusinessException("Seules les factures soumises au centre de santé peuvent être validées");
        }
        facture.setStatut(StatutFacture.ENVOYEE);
        assignerControleurAutomatique(facture);
        facture.setUpdatedAt(LocalDateTime.now());
        ajouterHistorique(facture, user, StatutFacture.ENVOYEE,
                (commentaire != null && !commentaire.isBlank()) ? commentaire : "Validée par le centre de santé et transmise au SR");
        return factureRepository.save(facture);
    }

    /** Centre de Santé : SOUMISE_CS -> REJETEE_CS (renvoyée au PS pour correction). */
    @Transactional
    public FactureStructure rejeterPoste(String id, String motif) {
        FactureStructure facture = getById(id);
        User user = getCurrentUser();
        if (!agentDeStructure(user)) {
            throw new ForbiddenException("Seul un centre de santé peut rejeter une facture de poste");
        }
        if (!estFactureDePosteRattache(facture, user)) {
            throw new ForbiddenException("Cette facture n'appartient pas à un de vos postes rattachés");
        }
        if (facture.getStatut() != StatutFacture.SOUMISE_CS) {
            throw new BusinessException("Seules les factures soumises au centre de santé peuvent être rejetées");
        }
        if (motif == null || motif.isBlank()) {
            throw new BusinessException("Le motif de rejet est obligatoire");
        }
        facture.setStatut(StatutFacture.REJETEE_CS);
        facture.setCommentaireRejet(motif);
        facture.setUpdatedAt(LocalDateTime.now());
        ajouterHistorique(facture, user, StatutFacture.REJETEE_CS, motif);
        return factureRepository.save(facture);
    }

    /** Facture (hors brouillon) émise par un poste de santé rattaché à la structure de l'utilisateur. */
    private boolean estFactureDePosteRattache(FactureStructure facture, User user) {
        if (facture.getStatut() == StatutFacture.BROUILLON || facture.getStructureSanitaireId() == null) {
            return false;
        }
        return structureRepository.findById(facture.getStructureSanitaireId())
                .map(s -> java.util.Objects.equals(s.getStructureRattachementId(), user.getStructureSanitaireId()))
                .orElse(false);
    }

    /** La facture est-elle encore modifiable (structure avant envoi / après rejet, ou service régional / admin) ? */
    private void checkModifiable(FactureStructure facture, User user) {
        if (user.getRole() == Role.SERVICE_REGIONAL || user.getRole() == Role.ADMIN) {
            return;
        }
        if (!agentDeStructure(user)) {
            throw new ForbiddenException("Seule une structure sanitaire ou le service régional peut modifier ces saisies");
        }
        if (facture.getStatut() != StatutFacture.BROUILLON
                && facture.getStatut() != StatutFacture.REJETEE_SR
                && facture.getStatut() != StatutFacture.REJETEE_CS) {
            throw new BusinessException("Les saisies ne peuvent être modifiées ou supprimées qu'avant l'envoi mensuel (ou après un rejet)");
        }
    }

    private void recalculerTotaux(FactureStructure facture) {
        List<LigneFactureStructure> lignes = facture.getLignes() == null ? new ArrayList<>() : facture.getLignes();
        facture.setMontantTotal(sommeMontant(lignes));
        facture.setMontantTotalBeneficiaire(sommeBeneficiaire(lignes));
        facture.setMontantTotalSencsu(sommeSencsu(lignes));
    }

    /**
     * Supprime la ligne d'un patient (toutes ses prestations, identifiées par le numéro
     * de lettre de garantie) d'une facture mensuelle avant l'envoi, avec ses pièces jointes.
     */
    @Transactional
    public FactureStructure supprimerPatient(String factureId, String lettreNumero) {
        return supprimerPatient(factureId, lettreNumero, null, null, null, null);
    }

    @Transactional
    public FactureStructure supprimerPatient(String factureId, String lettreNumero, String dossierId) {
        return supprimerPatient(factureId, lettreNumero, dossierId, null, null, null);
    }

    /**
     * Supprime un patient (identifié par {@code dossierId}, {@code lettreNumero}, {@code matricule} ou {@code nom/prenom})
     * d'une facture, avec ses prestations, son dossier et ses pièces jointes.
     */
    @Transactional
    public FactureStructure supprimerPatient(String factureId, String lettreNumero, String dossierId,
                                             String matricule, String nom, String prenom) {
        FactureStructure facture = getById(factureId);
        User user = getCurrentUser();
        checkModifiable(facture, user);

        boolean aCibleDossier = dossierId != null && !dossierId.isBlank();
        boolean aCibleLettre = lettreNumero != null && !lettreNumero.isBlank();
        boolean aCibleMatricule = matricule != null && !matricule.isBlank();
        boolean aCibleNom = nom != null && !nom.isBlank();
        if (!aCibleDossier && !aCibleLettre && !aCibleMatricule && !aCibleNom) {
            throw new BusinessException("Identifiant du patient requis");
        }

        List<LigneFactureStructure> lignesActuelles = facture.getLignes() == null ? new ArrayList<>() : facture.getLignes();
        List<LigneFactureStructure> restantes = lignesActuelles.stream()
                .filter(l -> {
                    if (aCibleDossier && java.util.Objects.equals(l.getDossierId(), dossierId)) return false;
                    if (aCibleLettre && java.util.Objects.equals(l.getLettreGarantieNumero(), lettreNumero)) return false;
                    if (aCibleMatricule && java.util.Objects.equals(l.getPatientMatricule(), matricule)) return false;
                    if (aCibleNom && l.getPatientNom() != null && l.getPatientNom().trim().equalsIgnoreCase(nom.trim())
                            && (prenom == null || prenom.isBlank() || (l.getPatientPrenom() != null && l.getPatientPrenom().trim().equalsIgnoreCase(prenom.trim())))) {
                        return false;
                    }
                    return true;
                })
                .collect(Collectors.toList());

        boolean dossierSupprime = false;
        java.util.Set<String> matriculesSupprimes = new java.util.HashSet<>();
        if (aCibleMatricule) matriculesSupprimes.add(matricule);
        if (facture.getDossiers() != null) {
            int avant = facture.getDossiers().size();
            facture.setDossiers(facture.getDossiers().stream()
                    .filter(d -> {
                        boolean match = (aCibleDossier && java.util.Objects.equals(d.getId(), dossierId))
                                || (aCibleLettre && java.util.Objects.equals(d.getLettreGarantieNumero(), lettreNumero))
                                || (aCibleMatricule && java.util.Objects.equals(d.getMatricule(), matricule))
                                || (aCibleNom && d.getNom() != null && d.getNom().trim().equalsIgnoreCase(nom.trim())
                                    && (prenom == null || prenom.isBlank() || (d.getPrenom() != null && d.getPrenom().trim().equalsIgnoreCase(prenom.trim()))));
                        if (match && d.getMatricule() != null && !d.getMatricule().isBlank()) {
                            matriculesSupprimes.add(d.getMatricule());
                        }
                        return !match;
                    })
                    .collect(Collectors.toList()));
            dossierSupprime = facture.getDossiers().size() < avant;
        }

        if (restantes.size() == lignesActuelles.size() && !dossierSupprime) {
            throw new ResourceNotFoundException("Aucune saisie trouvée pour ce patient");
        }

        facture.setLignes(restantes);
        if (facture.getDocumentsComplementaires() != null) {
            facture.setDocumentsComplementaires(facture.getDocumentsComplementaires().stream()
                    .filter(d -> {
                        if (aCibleLettre && java.util.Objects.equals(d.getLettreGarantieNumero(), lettreNumero)) return false;
                        if (d.getPatientMatricule() != null && matriculesSupprimes.contains(d.getPatientMatricule())) return false;
                        return true;
                    })
                    .collect(Collectors.toList()));
        }
        recalculerTotaux(facture);
        facture.setUpdatedAt(LocalDateTime.now());
        String cibleLog = aCibleLettre ? ("LG " + lettreNumero) : (aCibleDossier ? ("dossier " + dossierId) : (nom + " " + (prenom == null ? "" : prenom)).trim());
        ajouterHistorique(facture, user, facture.getStatut(), "Suppression du patient (" + cibleLog + ")");
        FactureStructure enregistree = factureRepository.save(facture);
        feuilleSoinsService.synchroniserAvecFacture(enregistree);
        return enregistree;
    }

    /**
     * Modifie les métadonnées d'une facture (numéro, régime, mois, année, statut) par le Service Régional ou l'Admin.
     */
    @Transactional
    public FactureStructure modifierMetadonneesRegion(String factureId, java.util.Map<String, Object> body) {
        FactureStructure facture = getById(factureId);
        User user = getCurrentUser();
        if (user.getRole() != Role.SERVICE_REGIONAL && user.getRole() != Role.ADMIN) {
            throw new ForbiddenException("Seul le service régional ou un administrateur peut modifier cette facture");
        }
        if (body != null) {
            Object numero = body.get("numero");
            if (numero instanceof String s && !s.isBlank()) {
                facture.setNumero(s.trim());
            }
            Object regime = body.get("regime");
            if (regime instanceof String r && !r.isBlank()) {
                try {
                    facture.setRegime(Regime.valueOf(r.trim().toUpperCase()));
                } catch (IllegalArgumentException ignored) {
                }
            }
            Object mois = body.get("mois");
            if (mois instanceof Number m && m.intValue() >= 1 && m.intValue() <= 12) {
                facture.setMois(m.intValue());
            }
            Object annee = body.get("annee");
            if (annee instanceof Number a && a.intValue() >= 2000) {
                facture.setAnnee(a.intValue());
            }
            Object statut = body.get("statut");
            if (statut instanceof String st && !st.isBlank()) {
                try {
                    facture.setStatut(StatutFacture.valueOf(st.trim().toUpperCase()));
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
        facture.setUpdatedAt(LocalDateTime.now());
        ajouterHistorique(facture, user, facture.getStatut(), "Modification de la facture par le service régional");
        return factureRepository.save(facture);
    }

    /** Modifie une prestation (ligne) d'une facture mensuelle avant l'envoi. */
    @Transactional
    public FactureStructure modifierLigne(String factureId, int index, LigneFactureStructureDto dto) {
        FactureStructure facture = getById(factureId);
        User user = getCurrentUser();
        checkModifiable(facture, user);

        if (facture.getLignes() == null || index < 0 || index >= facture.getLignes().size()) {
            throw new ResourceNotFoundException("Ligne de facture introuvable");
        }
        LigneFactureStructure ligne = facture.getLignes().get(index);
        double tauxBenef = facture.getRegime().tauxBeneficiaire();
        double tauxSencsu = facture.getRegime().tauxSencsu();

        if (dto.getDesignation() != null && !dto.getDesignation().isBlank()) {
            ligne.setDesignation(dto.getDesignation());
        }
        if (dto.getCodeActe() != null) ligne.setCodeActe(dto.getCodeActe());
        if (dto.getDatePriseEnCharge() != null) ligne.setDatePriseEnCharge(dto.getDatePriseEnCharge());
        if (dto.getHeurePriseEnCharge() != null) ligne.setHeurePriseEnCharge(dto.getHeurePriseEnCharge());
        ligne.setQuantite(dto.getQuantite() > 0 ? dto.getQuantite() : ligne.getQuantite());
        double puDemande = dto.getPrixUnitaire() >= 0 ? dto.getPrixUnitaire() : ligne.getPrixUnitaire();
        ligne.setPrixUnitaire(prixUnitaireEffectif(estPosteDeSante(facture), facture.getRegime(), puDemande));
        double montant = ligne.getQuantite() * ligne.getPrixUnitaire();
        ligne.setMontant(montant);
        ligne.setMontantBeneficiaire(montant * tauxBenef);
        ligne.setMontantSencsu(montant * tauxSencsu);

        recalculerTotaux(facture);
        facture.setUpdatedAt(LocalDateTime.now());
        ajouterHistorique(facture, user, facture.getStatut(), "Modification d'une prestation (" + ligne.getDesignation() + ")");
        FactureStructure enregistree = factureRepository.save(facture);
        feuilleSoinsService.synchroniserAvecFacture(enregistree);
        return enregistree;
    }

    /** Supprime une prestation (ligne) d'une facture mensuelle avant l'envoi. */
    @Transactional
    public FactureStructure supprimerLigne(String factureId, int index) {
        FactureStructure facture = getById(factureId);
        User user = getCurrentUser();
        checkModifiable(facture, user);

        if (facture.getLignes() == null || index < 0 || index >= facture.getLignes().size()) {
            throw new ResourceNotFoundException("Ligne de facture introuvable");
        }
        LigneFactureStructure supprimee = facture.getLignes().remove(index);
        recalculerTotaux(facture);
        facture.setUpdatedAt(LocalDateTime.now());
        ajouterHistorique(facture, user, facture.getStatut(), "Suppression d'une prestation (" + supprimee.getDesignation() + ")");
        FactureStructure enregistree = factureRepository.save(facture);
        feuilleSoinsService.synchroniserAvecFacture(enregistree);
        return enregistree;
    }

    /**
     * Factures des postes de santé polarisés (rattachés) par la structure de
     * l'utilisateur courant. Seules les factures ENVOYÉES (et suivantes) sont
     * visibles : les brouillons restent privés au poste.
     */
    /**
     * Factures des postes de santé polarisés (rattachés) par la structure de
     * l'utilisateur courant ou visibles par son rôle (ADMIN, Service Régional, Service Central).
     * Seules les factures non-brouillon sont retournées.
     */
    @Transactional(readOnly = true)
    public List<FactureStructure> getFacturesPostesRattaches(Integer mois, Integer annee, String regimeStr) {
        User user = getCurrentUser();
        List<FactureStructure> factures;

        if (user.getRole() == Role.ADMIN || user.getRole() == Role.SERVICE_CENTRAL) {
            // Admin et Service Central voient toutes les factures émises par des postes de santé.
            // Les ids des postes sont chargés en UNE requête, puis leurs factures en UNE autre
            // (auparavant : findAll() de toutes les factures + un findById par facture).
            List<String> posteIds = idsDesPostesDeSante();
            factures = posteIds.isEmpty() ? new ArrayList<>() :
                    factureRepository.findByStructureSanitaireIdIn(posteIds).stream()
                            .filter(f -> f != null && f.getStatut() != StatutFacture.BROUILLON)
                            .collect(Collectors.toList());
        } else if (user.getRole() == Role.SERVICE_REGIONAL) {
            // Service Régional : factures de sa région émises par un poste de santé.
            String regionId = user.getRegionId();
            if (regionId == null) {
                return new ArrayList<>();
            }
            Set<String> posteIds = new HashSet<>(idsDesPostesDeSante());
            factures = factureRepository.findByRegionId(regionId).stream()
                    .filter(f -> f != null && f.getStatut() != StatutFacture.BROUILLON)
                    .filter(f -> posteIds.contains(f.getStructureSanitaireId()))
                    .collect(Collectors.toList());
        } else if (agentDeStructure(user)) {
            if (user.getStructureSanitaireId() == null) {
                return new ArrayList<>();
            }
            List<String> posteIds = structureRepository.findByStructureRattachementId(user.getStructureSanitaireId()).stream()
                    .map(StructureSanitaire::getId)
                    .filter(java.util.Objects::nonNull)
                    .collect(Collectors.toList());
            if (posteIds.isEmpty()) {
                return new ArrayList<>();
            }
            // Une seule requête pour tous les postes rattachés (avant : une par poste).
            factures = factureRepository.findByStructureSanitaireIdIn(posteIds).stream()
                    .filter(f -> f != null && f.getStatut() != StatutFacture.BROUILLON)
                    .collect(Collectors.toList());
        } else {
            return new ArrayList<>();
        }

        if (mois != null && mois > 0) {
            factures = factures.stream().filter(f -> f != null && f.getMois() == mois).collect(Collectors.toList());
        }
        if (annee != null && annee > 0) {
            factures = factures.stream().filter(f -> f != null && f.getAnnee() == annee).collect(Collectors.toList());
        }
        if (regimeStr != null && !regimeStr.trim().isEmpty()) {
            try {
                Regime regimeEnum = Regime.valueOf(regimeStr.trim().toUpperCase());
                factures = factures.stream().filter(f -> f != null && f.getRegime() == regimeEnum).collect(Collectors.toList());
            } catch (IllegalArgumentException e) {
                // régime invalide : ignoré
            }
        }
        // Vue liste : les images (ticket, documents) ne sont pas affichées ici.
        return stripPieces(factures);
    }

    /**
     * Ids de toutes les structures de type « poste de santé », en UNE requête.
     * Remplace l'ancien test facture par facture, qui déclenchait un findById par ligne
     * de résultat (N+1) sur les vues Admin / Service Central / Service Régional.
     */
    private List<String> idsDesPostesDeSante() {
        return structureRepository.findByTypeStructureIgnoreCase("PS").stream()
                .map(StructureSanitaire::getId)
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toList());
    }

    // ----- Helpers -----

    /**
     * Retire les pièces jointes (images base64) des factures renvoyées en LISTE : le ticket
     * de caisse et les documents complémentaires pèsent ~50 Ko chacun et ne sont affichés
     * que sur le détail d'une facture. Sans cela, un écran listant 100 factures mensuelles
     * télécharge plusieurs Mo inutiles — pénalisant sur mobile.
     * (Équivalent de FactureService.stripPieces pour les factures de structure.)
     *
     * Les méthodes appelantes lisent en {@code readOnly} : la session ne fait aucun flush,
     * la mutation ne touche donc que les objets renvoyés, jamais la base.
     */
    private List<FactureStructure> stripPieces(List<FactureStructure> factures) {
        for (FactureStructure f : factures) {
            if (f == null) continue;
            f.setTicketCaisse(null);
            // Liste vide (et non null) : le frontend itère dessus sans test préalable.
            f.setDocumentsComplementaires(new ArrayList<>());
        }
        return factures;
    }

    private List<LigneFactureStructure> mapLignes(List<LigneFactureStructureDto> dtos, Regime regime, boolean posteDeSante) {
        double tauxBenef = regime.tauxBeneficiaire();
        double tauxSencsu = regime.tauxSencsu();
        return dtos.stream().map(dto -> {
            double prixUnitaire = prixUnitaireEffectif(posteDeSante, regime, dto.getPrixUnitaire());
            double montant = dto.getQuantite() * prixUnitaire;
            return LigneFactureStructure.builder()
                    .designation(dto.getDesignation())
                    .codeActe(dto.getCodeActe())
                    .datePriseEnCharge(dto.getDatePriseEnCharge())
                    .heurePriseEnCharge(dto.getHeurePriseEnCharge())
                    .quantite(dto.getQuantite())
                    .prixUnitaire(prixUnitaire)
                    .montant(montant)
                    .motifCesarienne(regime == Regime.CESARIENNE ? dto.getMotifCesarienne() : null)
                    .montantBeneficiaire(montant * tauxBenef)
                    .montantSencsu(montant * tauxSencsu)
                    .build();
        }).collect(Collectors.toList());
    }

    /** PU effectif d'une ligne : forfait imposé pour un poste de santé au régime 0-5 ans, sinon le PU demandé. */
    private double prixUnitaireEffectif(boolean posteDeSante, Regime regime, double puDemande) {
        if (posteDeSante && regime == Regime.ZERO_CINQ_ANS) {
            return FORFAIT_POSTE_ZERO_CINQ_ANS;
        }
        return puDemande;
    }

    /** La facture émane-t-elle d'un poste de santé (structure de type « PS ») ? */
    private boolean estPosteDeSante(FactureStructure facture) {
        if (facture.getStructureSanitaireId() == null) return false;
        return structureRepository.findById(facture.getStructureSanitaireId())
                .map(s -> "PS".equalsIgnoreCase(s.getTypeStructure()))
                .orElse(false);
    }

    /**
     * La facture passe-t-elle par le DISTRICT ? Depuis le 09/10/2026, seul le régime
     * « Enfants de moins de 5 ans » d'un poste de santé y va ; tous les autres régimes
     * (et toutes les factures des centres / EPS) vont directement au service régional.
     */
    private boolean versDistrict(StructureSanitaire structure, FactureStructure facture) {
        return structure != null && "PS".equalsIgnoreCase(structure.getTypeStructure())
                && facture.getRegime() == Regime.ZERO_CINQ_ANS;
    }

    private List<DocumentComplementaire> mapDocuments(List<DocumentComplementaireDto> dtos) {
        if (dtos == null) return new ArrayList<>();
        return dtos.stream()
                .map(dto -> DocumentComplementaire.builder()
                        .titre(dto.getTitre())
                        .image(dto.getImage())
                        .lettreGarantieNumero(dto.getLettreGarantieNumero())
                        .build())
                .collect(Collectors.toList());
    }

    private double sommeMontant(List<LigneFactureStructure> lignes) {
        return lignes.stream().mapToDouble(LigneFactureStructure::getMontant).sum();
    }

    private double sommeBeneficiaire(List<LigneFactureStructure> lignes) {
        return lignes.stream().mapToDouble(LigneFactureStructure::getMontantBeneficiaire).sum();
    }

    private double sommeSencsu(List<LigneFactureStructure> lignes) {
        return lignes.stream().mapToDouble(LigneFactureStructure::getMontantSencsu).sum();
    }

    private String genererNumeroUnique(String prefixe) {
        for (int i = 0; i < 5; i++) {
            String candidat = NumeroGenerator.generer(prefixe);
            if (factureRepository.findByNumero(candidat).isEmpty()) {
                return candidat;
            }
        }
        throw new BusinessException("Impossible de générer un numéro unique, veuillez réessayer");
    }

    private void ajouterHistorique(FactureStructure facture, User user, StatutFacture statut, String commentaire) {
        if (facture.getHistorique() == null) {
            facture.setHistorique(new ArrayList<>());
        }
        HistoriqueDossier action = HistoriqueDossier.builder()
                .date(LocalDateTime.now())
                .utilisateurId(user.getId())
                .utilisateurNom(user.getPrenom() + " " + user.getNom())
                .statut(statut.name())
                .commentaire(commentaire)
                .build();
        facture.getHistorique().add(action);
    }

    /**
     * Assigne automatiquement la facture à un contrôleur actif du SR
     * selon une répartition équitable de la charge de travail (Section 3).
     */
    private void assignerControleurAutomatique(FactureStructure facture) {
        String regionId = facture.getRegionId();
        List<User> controleurs = regionId != null 
                ? userRepository.findByRoleAndRegionId(Role.CONTROLEUR, regionId)
                : userRepository.findByRole(Role.CONTROLEUR);
        
        List<User> actifs = controleurs.stream()
                .filter(User::isActif)
                .collect(Collectors.toList());
        
        if (actifs.isEmpty()) {
            nettoyerAssignationControleurInvalide(facture, regionId);
            return;
        }

        // Si la facture a déjà un contrôleur assigné et qu'il est toujours actif (resoumission après rejet),
        // on conserve l'assignation au même contrôleur
        if (facture.getControleurId() != null) {
            boolean toujoursActif = actifs.stream().anyMatch(c -> c.getId().equals(facture.getControleurId()));
            if (toujoursActif) {
                facture.setDateAssignation(LocalDateTime.now());
                return;
            }
        }

        // Trouver le contrôleur ayant la charge active minimale
        User controleurChoisi = actifs.get(0);
        long minCharge = Long.MAX_VALUE;

        for (User c : actifs) {
            long charge = factureRepository.countByControleurIdAndStatutIn(c.getId(),
                    List.of(StatutFacture.ENVOYEE, StatutFacture.A_TRAITER, StatutFacture.EN_COURS_SR));
            if (charge < minCharge) {
                minCharge = charge;
                controleurChoisi = c;
            }
        }

        facture.setControleurId(controleurChoisi.getId());
        facture.setControleurNom(controleurChoisi.getPrenom() + " " + controleurChoisi.getNom());
        facture.setDateAssignation(LocalDateTime.now());
    }

    private void nettoyerAssignationControleurInvalide(FactureStructure facture, String regionId) {
        if (facture.getControleurId() == null) return;
        User controleurAssigne = userRepository.findById(facture.getControleurId()).orElse(null);
        boolean assignationValide = controleurAssigne != null
                && controleurAssigne.getRole() == Role.CONTROLEUR
                && controleurAssigne.isActif()
                && (regionId == null || java.util.Objects.equals(controleurAssigne.getRegionId(), regionId));
        if (!assignationValide) {
            facture.setControleurId(null);
            facture.setControleurNom(null);
            facture.setDateAssignation(null);
        }
    }

}
