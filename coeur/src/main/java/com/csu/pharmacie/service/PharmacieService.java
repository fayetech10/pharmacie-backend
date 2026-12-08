package com.csu.pharmacie.service;

import com.csu.pharmacie.dto.PharmacieImportResult;
import com.csu.pharmacie.dto.PharmacieRequest;
import com.csu.pharmacie.entity.*;
import com.csu.pharmacie.exception.BusinessException;
import com.csu.pharmacie.exception.ConflictException;
import com.csu.pharmacie.exception.ResourceNotFoundException;
import com.csu.pharmacie.exception.ForbiddenException;
import com.csu.pharmacie.repository.PharmacieRepository;
import com.csu.pharmacie.repository.RegionRepository;
import com.csu.pharmacie.repository.UserRepository;
import com.csu.pharmacie.utils.ExcelUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFFont;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.text.Normalizer;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class PharmacieService {

    private final PharmacieRepository pharmacieRepository;
    private final UserRepository userRepository;
    private final RegionRepository regionRepository;
    private final PasswordEncoder passwordEncoder;
    private final NumeroSequenceService numeroSequenceService;

    private User getCurrentUser() {
        String email = SecurityContextHolder.getContext().getAuthentication().getName();
        return userRepository.findByEmailIgnoreCase(email)
                .orElseThrow(() -> new ResourceNotFoundException("Utilisateur non trouvé"));
    }

    public List<Pharmacie> getAllPharmacies() {
        User user = getCurrentUser();
        // Le Service Régional ne voit que les pharmacies de sa propre région
        List<Pharmacie> pharmacies = user.getRole() == Role.SERVICE_REGIONAL
                ? pharmacieRepository.findByRegionId(user.getRegionId())
                : pharmacieRepository.findAll();
        return enrichirIdentifiantsConnexion(pharmacies);
    }

    public Pharmacie getPharmacieById(String id) {
        Pharmacie pharmacie = pharmacieRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Pharmacie non trouvée"));
        return enrichirIdentifiantConnexion(pharmacie);
    }

    @Transactional
    public Pharmacie createPharmacie(PharmacieRequest request) {
        User currentUser = getCurrentUser();
        // Un Service Régional ne peut créer une pharmacie que dans sa propre région
        if (currentUser.getRole() == Role.SERVICE_REGIONAL) {
            request.setRegionId(currentUser.getRegionId());
        }
        if (request.getNom() == null || request.getNom().isBlank()) {
            throw new BusinessException("Le nom de la pharmacie est obligatoire");
        }

        return persistPharmacieAvecCompte(
                request.getCode(), request.getNom().trim(), request.getAdresse(),
                request.getTelephone(), request.getEmail(), request.getRegionId(),
                request.getPassword());
    }

    /**
     * Crée une pharmacie ET son compte utilisateur Pharmacien associé.
     * Logique commune à la création unitaire et à l'import en masse.
     */
    private Pharmacie persistPharmacieAvecCompte(String code, String nom, String adresse,
                                                 String telephone, String email,
                                                 String regionId, String password) {
        String codeEffectif = code == null || code.isBlank()
                ? genererCodePharmacie(regionId)
                : code.trim();
        if (pharmacieRepository.findByCodeIgnoreCase(codeEffectif).isPresent()) {
            throw new ConflictException("Code pharmacie déjà utilisé");
        }

        String emailNormalise = email == null || email.isBlank() ? null : email.trim().toLowerCase(Locale.ROOT);
        if (emailNormalise != null && (userRepository.findByEmailIgnoreCase(emailNormalise).isPresent()
                || userRepository.existsByUsernameIgnoreCase(emailNormalise))) {
            throw new ConflictException("Un compte utilisateur existe déjà avec cet email");
        }

        String username = genererUsername(codeEffectif);
        String emailCompte = emailNormalise == null ? username : emailNormalise;

        // 1. Créer la pharmacie
        Pharmacie pharmacie = Pharmacie.builder()
                .code(codeEffectif)
                .nom(nom)
                .adresse(adresse)
                .telephone(telephone)
                .email(emailNormalise)
                .regionId(regionId)
                .createdAt(LocalDateTime.now())
                .actif(true)
                .build();

        pharmacie = pharmacieRepository.save(pharmacie);

        // 2. Créer l'utilisateur Pharmacien associé.
        // Sans mot de passe fourni, on applique le mot de passe générique : il devra
        // obligatoirement être changé à la première connexion.
        String rawPassword = password;
        boolean motDePasseGenerique = (rawPassword == null || rawPassword.trim().isEmpty());
        if (motDePasseGenerique) {
            rawPassword = MOT_DE_PASSE_GENERIQUE;
        }

        User user = User.builder()
                .nom(nom)
                .prenom("Responsable")
                .email(emailCompte)
                .username(username)
                .password(passwordEncoder.encode(rawPassword))
                .role(Role.PHARMACIEN)
                .pharmacieId(pharmacie.getId())
                .regionId(pharmacie.getRegionId())
                .mustChangePassword(motDePasseGenerique)
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .actif(true)
                .build();

        user = userRepository.save(user);

        // 3. Mettre à jour le responsableId de la pharmacie
        pharmacie.setResponsableId(user.getId());
        Pharmacie pharmacieEnregistree = pharmacieRepository.save(pharmacie);
        // Valeurs transitoires nécessaires à la remise des accès à l'écran de création.
        pharmacieEnregistree.setIdentifiantConnexion(user.getUsername());
        pharmacieEnregistree.setMotDePasseTemporaire(
                motDePasseGenerique ? rawPassword : null);
        return pharmacieEnregistree;
    }

    /** Code d'officine permanent, créé côté serveur pour les créations manuelles et Excel. */
    private String genererCodePharmacie(String regionId) {
        for (int tentative = 0; tentative < 1000; tentative++) {
            String code = numeroSequenceService.prochainCodeStructure(regionId, "PH");
            if (pharmacieRepository.findByCodeIgnoreCase(code).isEmpty()) {
                return code;
            }
        }
        throw new ConflictException("Impossible de générer un code pharmacie unique, veuillez réessayer");
    }

    @Transactional
    public Pharmacie updatePharmacie(String id, PharmacieRequest request) {
        Pharmacie pharmacie = pharmacieRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Pharmacie non trouvée"));
        String oldEmail = pharmacie.getEmail();

        User currentUser = getCurrentUser();
        // Un Service Régional ne peut modifier que les pharmacies de sa propre région,
        // et ne peut pas les transférer vers une autre région.
        if (currentUser.getRole() == Role.SERVICE_REGIONAL) {
            if (!Objects.equals(currentUser.getRegionId(), pharmacie.getRegionId())) {
                throw new ForbiddenException("Vous ne pouvez modifier que les pharmacies de votre région");
            }
            request.setRegionId(currentUser.getRegionId());
        }

        // Le code est facultatif à la création. Une mise à jour qui ne le fournit pas
        // conserve donc le code existant.
        if (request.getCode() != null && !request.getCode().isBlank()) {
            String nouveauCode = request.getCode().trim();
            if (!pharmacie.getCode().equalsIgnoreCase(nouveauCode)) {
                if (pharmacieRepository.findByCodeIgnoreCase(nouveauCode).isPresent()) {
                    throw new ConflictException("Code pharmacie déjà utilisé");
                }
                pharmacie.setCode(nouveauCode);
            }
        }

        String emailNormalise = request.getEmail() == null || request.getEmail().isBlank()
                ? null : request.getEmail().trim().toLowerCase(Locale.ROOT);

        pharmacie.setNom(request.getNom());
        pharmacie.setAdresse(request.getAdresse());
        pharmacie.setTelephone(request.getTelephone());
        pharmacie.setEmail(emailNormalise);
        pharmacie.setRegionId(request.getRegionId());

        Pharmacie saved = pharmacieRepository.save(pharmacie);

        // Mettre à jour l'utilisateur associé (par responsableId, pharmacieId, puis ancien email)
        resoudreCompte(saved, oldEmail).ifPresent(user -> {
            String nouvelEmailCompte = emailNormalise != null ? emailNormalise : user.getUsername();
            if (nouvelEmailCompte != null && !nouvelEmailCompte.equalsIgnoreCase(user.getEmail())) {
                if (userRepository.findByEmailIgnoreCase(nouvelEmailCompte)
                        .filter(autre -> !autre.getId().equals(user.getId()))
                        .isPresent()) {
                    throw new ConflictException("Un compte utilisateur existe déjà avec cet email");
                }
                user.setEmail(nouvelEmailCompte);
            }
            user.setNom(saved.getNom());
            user.setRegionId(saved.getRegionId());
            if (request.getPassword() != null && !request.getPassword().trim().isEmpty()) {
                user.setPassword(passwordEncoder.encode(request.getPassword()));
                user.setMustChangePassword(true);
            }
            user.setUpdatedAt(LocalDateTime.now());
            userRepository.save(user);
            saved.setIdentifiantConnexion(identifiantDeConnexion(user));
        });

        return saved;
    }

    /** Active / désactive une pharmacie et ses comptes utilisateurs associés (bloque ou rouvre la connexion). */
    @Transactional
    public Pharmacie basculerActivation(String id, boolean actif) {
        Pharmacie pharmacie = pharmacieRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Pharmacie non trouvée"));
        User currentUser = getCurrentUser();
        if (currentUser.getRole() == Role.SERVICE_REGIONAL
                && !Objects.equals(currentUser.getRegionId(), pharmacie.getRegionId())) {
            throw new ForbiddenException("Vous ne pouvez modifier que les pharmacies de votre région");
        }
        pharmacie.setActif(actif);
        Pharmacie saved = pharmacieRepository.save(pharmacie);

        List<User> comptes = userRepository.findByPharmacieId(id);
        for (User compte : comptes) {
            compte.setActif(actif);
            compte.setUpdatedAt(LocalDateTime.now());
            userRepository.save(compte);
        }
        if (saved.getResponsableId() != null && comptes.stream().noneMatch(u -> u.getId().equals(saved.getResponsableId()))) {
            userRepository.findById(saved.getResponsableId()).ifPresent(responsable -> {
                responsable.setActif(actif);
                responsable.setUpdatedAt(LocalDateTime.now());
                userRepository.save(responsable);
            });
        }

        return enrichirIdentifiantConnexion(saved);
    }

    /**
     * Réinitialise le mot de passe du compte de connexion d'une pharmacie au mot de passe
     * générique (ou crée le compte s'il n'existe pas encore). Le mot de passe temporaire
     * est renvoyé une seule fois à l'appelant.
     */
    @Transactional
    public AccesCompte reinitialiserMotDePasseCompte(String id) {
        Pharmacie pharmacie = pharmacieRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Pharmacie non trouvée"));
        User currentUser = getCurrentUser();
        if (currentUser.getRole() == Role.SERVICE_REGIONAL
                && !Objects.equals(currentUser.getRegionId(), pharmacie.getRegionId())) {
            throw new ForbiddenException("Vous ne pouvez gérer que les pharmacies de votre région");
        }

        Optional<User> existant = resoudreCompte(pharmacie, pharmacie.getEmail());
        if (existant.isPresent()) {
            User compte = existant.get();
            compte.setPassword(passwordEncoder.encode(MOT_DE_PASSE_GENERIQUE));
            compte.setMustChangePassword(true);
            compte.setUpdatedAt(LocalDateTime.now());
            compte = userRepository.save(compte);
            if (!compte.getId().equals(pharmacie.getResponsableId())) {
                pharmacie.setResponsableId(compte.getId());
                pharmacieRepository.save(pharmacie);
            }
            return new AccesCompte(compte.getId(), identifiantDeConnexion(compte), MOT_DE_PASSE_GENERIQUE, false);
        }

        String username = genererUsername(pharmacie.getCode());
        String emailSouhaite = pharmacie.getEmail() == null ? null : pharmacie.getEmail().trim().toLowerCase(Locale.ROOT);
        String emailCompte = (emailSouhaite != null && !emailSouhaite.isBlank()
                && userRepository.findByEmailIgnoreCase(emailSouhaite).isEmpty())
                ? emailSouhaite
                : username;

        User compte = userRepository.save(User.builder()
                .nom(pharmacie.getNom())
                .prenom("Responsable")
                .email(emailCompte)
                .username(username)
                .password(passwordEncoder.encode(MOT_DE_PASSE_GENERIQUE))
                .role(Role.PHARMACIEN)
                .pharmacieId(pharmacie.getId())
                .regionId(pharmacie.getRegionId())
                .actif(pharmacie.isActif())
                .mustChangePassword(true)
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build());
        pharmacie.setResponsableId(compte.getId());
        pharmacieRepository.save(pharmacie);
        return new AccesCompte(compte.getId(), identifiantDeConnexion(compte), MOT_DE_PASSE_GENERIQUE, true);
    }

    public record AccesCompte(String compteId, String identifiant, String motDePasseTemporaire, boolean compteCree) {
    }

    @Transactional
    public void deletePharmacie(String id) {
        Pharmacie pharmacie = pharmacieRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Pharmacie non trouvée"));

        User currentUser = getCurrentUser();
        // Un Service Régional ne peut supprimer que les pharmacies de sa propre région
        if (currentUser.getRole() == Role.SERVICE_REGIONAL
                && !Objects.equals(currentUser.getRegionId(), pharmacie.getRegionId())) {
            throw new ForbiddenException("Vous ne pouvez supprimer que les pharmacies de votre région");
        }

        // Supprimer l'utilisateur associé également
        for (User u : userRepository.findByPharmacieId(id)) {
            userRepository.deleteById(u.getId());
        }
        if (pharmacie.getResponsableId() != null && userRepository.existsById(pharmacie.getResponsableId())) {
            userRepository.deleteById(pharmacie.getResponsableId());
        } else if (pharmacie.getEmail() != null && !pharmacie.getEmail().isBlank()) {
            userRepository.findByEmailIgnoreCase(pharmacie.getEmail())
                    .ifPresent(user -> userRepository.deleteById(user.getId()));
        }
        pharmacieRepository.deleteById(id);
    }

    // Colonnes attendues dans le fichier Excel d'import
    private static final String[] COLONNES_IMPORT = {
            "Nom", "Adresse", "Téléphone", "Email (facultatif)", "Région (code ou nom)", "Mot de passe (facultatif)"
    };

    /**
     * Importe une liste de pharmacies depuis un fichier Excel (.xlsx).
     * Chaque ligne crée une pharmacie ET son compte Pharmacien associé.
     * L'import est tolérant aux erreurs : une ligne en échec n'interrompt pas les autres,
     * son motif est remonté dans le résultat.
     *
     * Modèle actuel : Nom | Adresse | Téléphone | Email | Région | Mot de passe.
     * Les anciens fichiers commençant par la colonne Code restent acceptés.
     */
    public PharmacieImportResult importerPharmacies(InputStream is) {
        User currentUser = getCurrentUser();
        PharmacieImportResult result = new PharmacieImportResult();

        try (BufferedInputStream bis = new BufferedInputStream(is);
             Workbook workbook = new XSSFWorkbook(bis)) {

            Sheet sheet = workbook.getSheetAt(0);
            log.info("Début de l'import de pharmacies ({} lignes)", sheet.getLastRowNum());

            Row entetes = sheet.getRow(0);
            String premiereEntete = entetes == null ? "" : trim(ExcelUtils.getCellStringValue(entetes.getCell(0)));
            boolean ancienModeleAvecCode = normaliserEntete(premiereEntete).startsWith("code");
            int decalageColonnes = ancienModeleAvecCode ? 1 : 0;

            for (int i = 1; i <= sheet.getLastRowNum(); i++) {
                Row row = sheet.getRow(i);
                if (row == null) continue;

                String code = ancienModeleAvecCode ? trim(ExcelUtils.getCellStringValue(row.getCell(0))) : "";
                String nom = trim(ExcelUtils.getCellStringValue(row.getCell(decalageColonnes)));
                String adresse = trim(ExcelUtils.getCellStringValue(row.getCell(decalageColonnes + 1)));
                String telephone = trim(ExcelUtils.getCellStringValue(row.getCell(decalageColonnes + 2)));
                String email = trim(ExcelUtils.getCellStringValue(row.getCell(decalageColonnes + 3)));
                String regionCell = trim(ExcelUtils.getCellStringValue(row.getCell(decalageColonnes + 4)));
                String password = trim(ExcelUtils.getCellStringValue(row.getCell(decalageColonnes + 5)));

                // Ignorer les lignes entièrement vides
                if (code.isEmpty() && nom.isEmpty() && adresse.isEmpty() && telephone.isEmpty()
                        && email.isEmpty() && regionCell.isEmpty() && password.isEmpty()) continue;

                int numLigne = i + 1; // numéro de ligne 1-based tel qu'affiché dans Excel
                try {
                    if (nom.isEmpty()) throw new IllegalArgumentException("le nom est obligatoire");

                    // Un Service Régional importe forcément dans sa propre région
                    String regionId = (currentUser.getRole() == Role.SERVICE_REGIONAL)
                            ? currentUser.getRegionId()
                            : resoudreRegionId(regionCell);

                    persistPharmacieAvecCompte(code, nom, adresse, telephone, email, regionId, password);
                    result.incrementerImportes();
                } catch (Exception e) {
                    String label = nom.isEmpty() ? (code.isEmpty() ? "?" : code) : nom;
                    result.ajouterErreur("Ligne " + numLigne + " (" + label + ") : " + e.getMessage());
                }
            }

            log.info("Import terminé : {} importées, {} échecs", result.getImportes(), result.getEchecs());
            return result;
        } catch (Exception e) {
            log.error("Erreur lors de la lecture du fichier Excel des pharmacies", e);
            throw new RuntimeException("Fichier Excel illisible : " + e.getMessage(), e);
        }
    }

    /**
     * Mot de passe par défaut de TOUT compte créé sans mot de passe saisi (pharmacies,
     * structures, utilisateurs). Connu de l'administrateur, qui le communique ; le titulaire
     * doit le changer à sa première connexion (mustChangePassword). « password123 » depuis le
     * 03/10/2026, à la demande de l'utilisateur — « csu2026 » auparavant.
     */
    public static final String MOT_DE_PASSE_GENERIQUE = "password123";

    /**
     * Identifiant de connexion d'une pharmacie : son code en majuscules (ex. THPH01).
     * Le code auto-généré porte déjà la région ({REGION}PH{NN}) : l'ancien préfixe
     * {code_region}.{code_pharmacie} la répétait (« th.thph01 ») et ne correspondait pas
     * au code affiché à l'écran lors de la création.
     */
    static String identifiantDeBase(String codePharmacie) {
        String base = codePharmacie == null ? ""
                : codePharmacie.replaceAll("[^A-Za-z0-9]", "").toUpperCase(Locale.ROOT);
        return base.isEmpty() ? "PH" : base;
    }

    /** {@link #identifiantDeBase}, suffixé (_2, _3…) s'il est déjà pris — y compris comme email. */
    private String genererUsername(String codePharmacie) {
        String base = identifiantDeBase(codePharmacie);
        String candidat = base;
        int suffixe = 1;
        while (userRepository.existsByUsernameIgnoreCase(candidat)
                || userRepository.findByEmailIgnoreCase(candidat).isPresent()) {
            candidat = base + "_" + (++suffixe);
        }
        return candidat;
    }

    private static String identifiantDeConnexion(User compte) {
        if (compte.getUsername() != null && !compte.getUsername().isBlank()) {
            return compte.getUsername();
        }
        return compte.getEmail() == null ? "" : compte.getEmail();
    }

    private Optional<User> resoudreCompte(Pharmacie pharmacie, String emailFallback) {
        if (pharmacie.getResponsableId() != null && !pharmacie.getResponsableId().isBlank()) {
            Optional<User> parResponsable = userRepository.findById(pharmacie.getResponsableId());
            if (parResponsable.isPresent()) {
                return parResponsable;
            }
        }
        if (pharmacie.getId() != null) {
            Optional<User> parPharmacie = userRepository.findByPharmacieId(pharmacie.getId()).stream().findFirst();
            if (parPharmacie.isPresent()) {
                return parPharmacie;
            }
        }
        if (emailFallback != null && !emailFallback.isBlank()) {
            return userRepository.findByEmailIgnoreCase(emailFallback.trim());
        }
        return Optional.empty();
    }

    private Pharmacie enrichirIdentifiantConnexion(Pharmacie pharmacie) {
        resoudreCompte(pharmacie, pharmacie.getEmail())
                .ifPresent(compte -> pharmacie.setIdentifiantConnexion(identifiantDeConnexion(compte)));
        return pharmacie;
    }

    private List<Pharmacie> enrichirIdentifiantsConnexion(List<Pharmacie> pharmacies) {
        if (pharmacies.isEmpty()) {
            return pharmacies;
        }
        Set<String> responsableIds = pharmacies.stream()
                .map(Pharmacie::getResponsableId)
                .filter(id -> id != null && !id.isBlank())
                .collect(Collectors.toSet());
        Map<String, User> parId = responsableIds.isEmpty()
                ? Map.of()
                : userRepository.findAllById(responsableIds).stream()
                        .collect(Collectors.toMap(User::getId, u -> u, (a, b) -> a));

        for (Pharmacie p : pharmacies) {
            User compte = p.getResponsableId() != null ? parId.get(p.getResponsableId()) : null;
            if (compte == null) {
                compte = resoudreCompte(p, p.getEmail()).orElse(null);
            }
            if (compte != null) {
                p.setIdentifiantConnexion(identifiantDeConnexion(compte));
            }
        }
        return pharmacies;
    }

    /**
     * PDF des identifiants de connexion des pharmacies choisies, dans l'ordre reçu (celui de
     * l'écran, recherche appliquée). Sans sélection : toutes les pharmacies visibles. Une
     * pharmacie hors du périmètre de l'utilisateur (autre région pour un SR) est ignorée.
     */
    public byte[] exporterIdentifiantsPdf(List<String> ids) {
        List<Pharmacie> visibles = getAllPharmacies();
        List<Pharmacie> pharmacies;
        if (ids == null || ids.isEmpty()) {
            pharmacies = visibles;
        } else {
            Map<String, Pharmacie> parId = visibles.stream()
                    .collect(Collectors.toMap(Pharmacie::getId, p -> p, (a, b) -> a));
            pharmacies = ids.stream().distinct().map(parId::get).filter(java.util.Objects::nonNull).toList();
        }

        Map<String, User> comptes = new java.util.HashMap<>();
        for (Pharmacie p : pharmacies) {
            resoudreCompte(p, p.getEmail()).ifPresent(u -> comptes.put(p.getId(), u));
        }
        java.util.Set<String> generiques = ExportIdentifiants.auMotDePasseGenerique(comptes.values(), passwordEncoder);
        List<IdentifiantsPdf.Ligne> lignes = pharmacies.stream().map(p -> {
            User compte = comptes.get(p.getId());
            return new IdentifiantsPdf.Ligne(p.getNom(), compte != null ? compte.getUsername() : null,
                    ExportIdentifiants.motDePasse(compte, generiques));
        }).toList();

        java.util.Set<String> regions = pharmacies.stream().map(Pharmacie::getRegionId).collect(Collectors.toSet());
        String contexte = "Pharmacies";
        if (regions.size() == 1 && regions.iterator().next() != null) {
            contexte += regionRepository.findById(regions.iterator().next())
                    .map(r -> " — Région de " + r.getNom()).orElse("");
        }
        int n = pharmacies.size();
        return IdentifiantsPdf.generer(new IdentifiantsPdf.Entete(contexte,
                n + (n > 1 ? " pharmacies" : " pharmacie"), "Pharmacie", "chaque pharmacie"), lignes);
    }

    /**
     * Export Excel des pharmacies avec leurs identifiants de connexion, destiné à être
     * remis aux officines après un import en masse. Le mot de passe n'est jamais stocké
     * en clair : la colonne indique le mot de passe générique tant qu'il n'a pas été changé.
     */
    public byte[] exporterPharmaciesExcel() {
        List<Pharmacie> pharmacies = getAllPharmacies();

        try (Workbook workbook = new XSSFWorkbook();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {

            Sheet sheet = workbook.createSheet("Pharmacies");

            XSSFCellStyle headerStyle = (XSSFCellStyle) workbook.createCellStyle();
            XSSFFont headerFont = (XSSFFont) workbook.createFont();
            headerFont.setBold(true);
            headerStyle.setFont(headerFont);

            String[] colonnes = {
                    "Code", "Nom", "Région", "Email (connexion)", "Username (connexion)",
                    "Mot de passe", "Statut du mot de passe", "Actif"
            };
            Row header = sheet.createRow(0);
            for (int c = 0; c < colonnes.length; c++) {
                org.apache.poi.ss.usermodel.Cell cell = header.createCell(c);
                cell.setCellValue(colonnes[c]);
                cell.setCellStyle(headerStyle);
            }

            Map<String, Region> regionsParId = regionRepository.findAll().stream()
                    .collect(Collectors.toMap(Region::getId, r -> r, (a, b) -> a));

            Map<String, User> comptes = new java.util.HashMap<>();
            for (Pharmacie p : pharmacies) {
                resoudreCompte(p, p.getEmail()).ifPresent(u -> comptes.put(p.getId(), u));
            }
            java.util.Set<String> generiques = ExportIdentifiants.auMotDePasseGenerique(comptes.values(), passwordEncoder);

            int ligne = 1;
            for (Pharmacie p : pharmacies) {
                User compte = comptes.get(p.getId());

                Region region = p.getRegionId() == null ? null : regionsParId.get(p.getRegionId());
                Row row = sheet.createRow(ligne++);
                row.createCell(0).setCellValue(p.getCode() != null ? p.getCode() : "");
                row.createCell(1).setCellValue(p.getNom() != null ? p.getNom() : "");
                row.createCell(2).setCellValue(region != null && region.getNom() != null ? region.getNom() : "");
                row.createCell(3).setCellValue(p.getEmail() != null ? p.getEmail() : "");
                row.createCell(4).setCellValue(compte != null && compte.getUsername() != null ? compte.getUsername() : "");
                row.createCell(5).setCellValue(ExportIdentifiants.motDePasse(compte, generiques));
                row.createCell(6).setCellValue(ExportIdentifiants.statut(compte));
                row.createCell(7).setCellValue(p.isActif() ? "Oui" : "Non");
            }

            for (int c = 0; c < colonnes.length; c++) {
                sheet.autoSizeColumn(c);
            }

            workbook.write(out);
            return out.toByteArray();
        } catch (Exception e) {
            throw new RuntimeException("Impossible de générer l'export Excel : " + e.getMessage(), e);
        }
    }

    /** Résout l'id d'une région à partir de son code ou de son nom (insensible à la casse). */
    private String resoudreRegionId(String valeur) {
        if (valeur == null || valeur.isEmpty()) {
            throw new IllegalArgumentException("la région est obligatoire");
        }
        Region region = regionRepository.findByCode(valeur)
                .orElseGet(() -> regionRepository.findAll().stream()
                        .filter(r -> r.getNom() != null && r.getNom().equalsIgnoreCase(valeur))
                        .findFirst()
                        .orElse(null));
        if (region == null) {
            throw new IllegalArgumentException("région introuvable : « " + valeur + " »");
        }
        return region.getId();
    }

    private String trim(String value) {
        return value == null ? "" : value.trim();
    }

    private String normaliserEntete(String value) {
        return Normalizer.normalize(value == null ? "" : value, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT)
                .trim();
    }

    /**
     * Génère un fichier Excel modèle (en-têtes + une ligne d'exemple) pour guider l'import.
     */
    public byte[] genererModeleImport() {
        try (Workbook workbook = new XSSFWorkbook();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {

            Sheet sheet = workbook.createSheet("Pharmacies");

            // Style d'en-tête : gras sur fond clair
            XSSFCellStyle headerStyle = (XSSFCellStyle) workbook.createCellStyle();
            XSSFFont headerFont = (XSSFFont) workbook.createFont();
            headerFont.setBold(true);
            headerStyle.setFont(headerFont);

            Row header = sheet.createRow(0);
            for (int c = 0; c < COLONNES_IMPORT.length; c++) {
                org.apache.poi.ss.usermodel.Cell cell = header.createCell(c);
                cell.setCellValue(COLONNES_IMPORT[c]);
                cell.setCellStyle(headerStyle);
            }

            // Ligne d'exemple
            Row exemple = sheet.createRow(1);
            String[] valeursExemple = {
                    "Pharmacie Guigon", "Plateau, Dakar", "33 800 00 00",
                    "contact@guigon.sn", "Dakar", ""
            };
            for (int c = 0; c < valeursExemple.length; c++) {
                exemple.createCell(c).setCellValue(valeursExemple[c]);
            }

            for (int c = 0; c < COLONNES_IMPORT.length; c++) {
                sheet.autoSizeColumn(c);
            }

            workbook.write(out);
            return out.toByteArray();
        } catch (Exception e) {
            throw new RuntimeException("Impossible de générer le modèle Excel : " + e.getMessage(), e);
        }
    }
}
