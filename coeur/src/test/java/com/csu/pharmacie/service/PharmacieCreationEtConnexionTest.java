package com.csu.pharmacie.service;

import com.csu.pharmacie.dto.PharmacieRequest;
import com.csu.pharmacie.entity.CompteurNumero;
import com.csu.pharmacie.entity.Pharmacie;
import com.csu.pharmacie.entity.Region;
import com.csu.pharmacie.entity.Role;
import com.csu.pharmacie.entity.User;
import com.csu.pharmacie.repository.CompteurNumeroRepository;
import com.csu.pharmacie.repository.PharmacieRepository;
import com.csu.pharmacie.repository.RegionRepository;
import com.csu.pharmacie.repository.StructureSanitaireRepository;
import com.csu.pharmacie.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Vérifie la création d'une pharmacie depuis l'espace Service Régional et la validité
 * des identifiants générés pour la connexion du compte Pharmacien associé.
 */
class PharmacieCreationEtConnexionTest {

    private Map<String, Pharmacie> pharmacies;
    private Map<String, User> users;
    private Map<String, CompteurNumero> compteurs;
    private Map<String, Region> regions;

    private PharmacieRepository pharmacieRepository;
    private UserRepository userRepository;
    private RegionRepository regionRepository;
    private CompteurNumeroRepository compteurNumeroRepository;
    private PasswordEncoder passwordEncoder;
    private PharmacieService pharmacieService;

    @BeforeEach
    void setUp() {
        pharmacies = new LinkedHashMap<>();
        users = new LinkedHashMap<>();
        compteurs = new LinkedHashMap<>();
        regions = new LinkedHashMap<>();

        Region thies = Region.builder().id("REG-TH").code("TH").nom("Thiès").build();
        regions.put(thies.getId(), thies);

        pharmacieRepository = mock(PharmacieRepository.class);
        userRepository = mock(UserRepository.class);
        regionRepository = mock(RegionRepository.class);
        compteurNumeroRepository = mock(CompteurNumeroRepository.class);
        passwordEncoder = new BCryptPasswordEncoder();

        when(regionRepository.findById(anyString())).thenAnswer(inv -> Optional.ofNullable(regions.get(inv.getArgument(0))));

        when(compteurNumeroRepository.findByCleForUpdate(anyString()))
                .thenAnswer(inv -> Optional.ofNullable(compteurs.get(inv.getArgument(0))));
        when(compteurNumeroRepository.saveAndFlush(any(CompteurNumero.class))).thenAnswer(inv -> {
            CompteurNumero c = inv.getArgument(0);
            compteurs.put(c.getCle(), c);
            return c;
        });
        when(compteurNumeroRepository.save(any(CompteurNumero.class))).thenAnswer(inv -> {
            CompteurNumero c = inv.getArgument(0);
            compteurs.put(c.getCle(), c);
            return c;
        });

        when(pharmacieRepository.save(any(Pharmacie.class))).thenAnswer(inv -> {
            Pharmacie p = inv.getArgument(0);
            if (p.getId() == null) {
                p.setId("PH-" + UUID.randomUUID());
            }
            pharmacies.put(p.getId(), p);
            return p;
        });
        when(pharmacieRepository.findById(anyString()))
                .thenAnswer(inv -> Optional.ofNullable(pharmacies.get(inv.getArgument(0))));
        when(pharmacieRepository.findByRegionId(anyString())).thenAnswer(inv -> {
            String reg = inv.getArgument(0);
            return pharmacies.values().stream().filter(p -> reg.equals(p.getRegionId())).toList();
        });
        when(pharmacieRepository.findByCodeIgnoreCase(anyString())).thenAnswer(inv -> {
            String code = inv.getArgument(0);
            return pharmacies.values().stream()
                    .filter(p -> p.getCode() != null && p.getCode().equalsIgnoreCase(code))
                    .findFirst();
        });

        when(userRepository.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            if (u.getId() == null) {
                u.setId("USR-" + UUID.randomUUID());
            }
            users.put(u.getId(), u);
            return u;
        });
        when(userRepository.findById(anyString()))
                .thenAnswer(inv -> Optional.ofNullable(users.get(inv.getArgument(0))));
        when(userRepository.findAllById(anyIterable())).thenAnswer(inv -> {
            Iterable<String> ids = inv.getArgument(0);
            List<User> res = new java.util.ArrayList<>();
            for (String id : ids) {
                User u = users.get(id);
                if (u != null) res.add(u);
            }
            return res;
        });
        when(userRepository.findByEmailIgnoreCase(anyString())).thenAnswer(inv -> {
            String email = inv.getArgument(0);
            return users.values().stream()
                    .filter(u -> u.getEmail() != null && u.getEmail().equalsIgnoreCase(email))
                    .findFirst();
        });
        when(userRepository.findByUsernameIgnoreCase(anyString())).thenAnswer(inv -> {
            String username = inv.getArgument(0);
            return users.values().stream()
                    .filter(u -> u.getUsername() != null && u.getUsername().equalsIgnoreCase(username))
                    .findFirst();
        });
        when(userRepository.existsByUsernameIgnoreCase(anyString())).thenAnswer(inv -> {
            String username = inv.getArgument(0);
            return users.values().stream()
                    .anyMatch(u -> u.getUsername() != null && u.getUsername().equalsIgnoreCase(username));
        });
        when(userRepository.findByPharmacieId(anyString())).thenAnswer(inv -> {
            String phId = inv.getArgument(0);
            return users.values().stream()
                    .filter(u -> phId.equals(u.getPharmacieId()))
                    .toList();
        });

        NumeroSequenceService numeroSequenceService = new NumeroSequenceService(
                compteurNumeroRepository,
                mock(StructureSanitaireRepository.class),
                regionRepository);

        pharmacieService = new PharmacieService(
                pharmacieRepository,
                userRepository,
                regionRepository,
                passwordEncoder,
                numeroSequenceService);

        User sr = User.builder()
                .id("SR-TH")
                .email("service_regional_th")
                .username("service_regional_th")
                .role(Role.SERVICE_REGIONAL)
                .regionId("REG-TH")
                .actif(true)
                .build();
        users.put(sr.getId(), sr);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(sr.getEmail(), null, List.of()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    /** Reproduit exactement la recherche de ServiceAuthentification.connecter(). */
    private User simulerConnexion(String identifiantSaisi, String motDePasse) {
        User u = users.values().stream()
                .filter(x -> x.getEmail() != null && x.getEmail().equalsIgnoreCase(identifiantSaisi))
                .findFirst()
                .or(() -> users.values().stream()
                        .filter(x -> x.getUsername() != null && x.getUsername().equalsIgnoreCase(identifiantSaisi))
                        .findFirst())
                .orElseThrow(() -> new AssertionError("Aucun compte trouvé pour l'identifiant : " + identifiantSaisi));
        assertTrue(u.isActif(), "Le compte doit être actif");
        assertTrue(passwordEncoder.matches(motDePasse, u.getPassword()),
                "Le mot de passe affiché doit correspondre au hash enregistré");
        return u;
    }

    @Test
    void creationSansEmailRetourneIdentifiantExactUtilisableALaConnexion() {
        PharmacieRequest req = new PharmacieRequest();
        req.setNom("Pharmacie Cayor");
        req.setAdresse("Thiès Nord");
        req.setTelephone("77 000 00 00");
        req.setEmail("");
        req.setRegionId("REG-TH");

        Pharmacie creee = pharmacieService.createPharmacie(req);

        assertEquals("THPH01", creee.getCode());
        assertEquals("THPH01", creee.getIdentifiantConnexion());
        assertEquals(PharmacieService.MOT_DE_PASSE_GENERIQUE, creee.getMotDePasseTemporaire());
        assertNotNull(creee.getResponsableId());

        // L'utilisateur peut se connecter exactement avec l'identifiant affiché dans la modale.
        User compte = simulerConnexion(creee.getIdentifiantConnexion(), creee.getMotDePasseTemporaire());
        assertEquals(Role.PHARMACIEN, compte.getRole());
        assertEquals(creee.getId(), compte.getPharmacieId());
        assertEquals("REG-TH", compte.getRegionId());
        assertTrue(Boolean.TRUE.equals(compte.getMustChangePassword()));
    }

    @Test
    void creationAvecPlusDeCinqCodesPreexistantsNeBloquePasLaGeneration() {
        for (int i = 1; i <= 6; i++) {
            String code = String.format("THPH%02d", i);
            pharmacies.put("OLD-" + i, Pharmacie.builder()
                    .id("OLD-" + i).code(code).nom("Ancienne " + i).regionId("REG-TH").actif(true).build());
        }

        PharmacieRequest req = new PharmacieRequest();
        req.setNom("Pharmacie Nouvelle");
        req.setRegionId("REG-TH");

        Pharmacie creee = pharmacieService.createPharmacie(req);

        assertEquals("THPH07", creee.getCode());
        assertEquals("THPH07", creee.getIdentifiantConnexion());
        simulerConnexion("THPH07", PharmacieService.MOT_DE_PASSE_GENERIQUE);
    }

    @Test
    void creationAvecEmailMajusculesPermetConnexionParEmailEtParIdentifiant() {
        PharmacieRequest req = new PharmacieRequest();
        req.setNom("Pharmacie Centrale");
        req.setEmail("Contact@Centrale.SN");
        req.setRegionId("REG-TH");

        Pharmacie creee = pharmacieService.createPharmacie(req);

        assertEquals("contact@centrale.sn", creee.getEmail());
        simulerConnexion(creee.getIdentifiantConnexion(), creee.getMotDePasseTemporaire());
        simulerConnexion("Contact@Centrale.SN", creee.getMotDePasseTemporaire());
    }

    @Test
    void desactivationEtReinitialisationGerentLeCompteEtLIdentifiant() {
        PharmacieRequest req = new PharmacieRequest();
        req.setNom("Pharmacie Mbour");
        req.setRegionId("REG-TH");
        Pharmacie creee = pharmacieService.createPharmacie(req);

        Pharmacie desactivee = pharmacieService.basculerActivation(creee.getId(), false);
        assertFalse(desactivee.isActif());
        User compteDesactive = users.get(creee.getResponsableId());
        assertFalse(compteDesactive.isActif());

        Pharmacie reactivee = pharmacieService.basculerActivation(creee.getId(), true);
        assertTrue(reactivee.isActif());
        assertTrue(users.get(creee.getResponsableId()).isActif());

        // Simulation d'un compte existant ayant changé son mot de passe : la réinitialisation
        // remet password123 et renvoie le vrai username pour la modale « Accès / Réinit ».
        compteDesactive.setPassword(passwordEncoder.encode("AncienMotDePasse123"));
        compteDesactive.setMustChangePassword(false);

        PharmacieService.AccesCompte acces = pharmacieService.reinitialiserMotDePasseCompte(creee.getId());
        assertFalse(acces.compteCree());
        assertEquals("THPH01", acces.identifiant());
        assertEquals(PharmacieService.MOT_DE_PASSE_GENERIQUE, acces.motDePasseTemporaire());
        simulerConnexion(acces.identifiant(), acces.motDePasseTemporaire());
    }
}
