package com.csu.pharmacie.service;

import com.csu.pharmacie.entity.FactureVue;
import com.csu.pharmacie.entity.Role;
import com.csu.pharmacie.entity.User;
import com.csu.pharmacie.repository.FactureVueRepository;
import com.csu.pharmacie.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class FactureVueServiceTest {

    private FactureVueService service;
    private List<FactureVue> baseVues;

    @BeforeEach
    void setUp() {
        baseVues = new ArrayList<>();

        User utilisateurSr = User.builder()
                .id("user-sr")
                .email("sr@sencsu.sn")
                .role(Role.SERVICE_REGIONAL)
                .actif(true)
                .build();
        User autreUtilisateur = User.builder()
                .id("user-central")
                .email("central@sencsu.sn")
                .role(Role.SERVICE_CENTRAL)
                .actif(true)
                .build();

        FactureVueRepository factureVueRepository = (FactureVueRepository) Proxy.newProxyInstance(
                FactureVueRepository.class.getClassLoader(),
                new Class<?>[]{FactureVueRepository.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "findByUserId" -> {
                        String uid = (String) args[0];
                        yield baseVues.stream().filter(v -> uid.equals(v.getUserId())).toList();
                    }
                    case "saveAll" -> {
                        @SuppressWarnings("unchecked")
                        Iterable<FactureVue> batch = (Iterable<FactureVue>) args[0];
                        List<FactureVue> saved = new ArrayList<>();
                        batch.forEach(item -> {
                            baseVues.add(item);
                            saved.add(item);
                        });
                        yield saved;
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                }
        );

        UserRepository userRepository = (UserRepository) Proxy.newProxyInstance(
                UserRepository.class.getClassLoader(),
                new Class<?>[]{UserRepository.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "findByEmail" -> {
                        String email = (String) args[0];
                        if ("sr@sencsu.sn".equals(email)) yield Optional.of(utilisateurSr);
                        if ("central@sencsu.sn".equals(email)) yield Optional.of(autreUtilisateur);
                        yield Optional.empty();
                    }
                    case "findByUsernameIgnoreCase" -> Optional.empty();
                    default -> throw new UnsupportedOperationException(method.getName());
                }
        );

        service = new FactureVueService(factureVueRepository, userRepository);
        connecter("sr@sencsu.sn");
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private static void connecter(String email) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(email, null, List.of())
        );
    }

    @Test
    void persisteEtIsoleLesFacturesVuesParUtilisateurSansDoublons() {
        service.marquerVues(Map.of(
                "S:ENVOYEE", List.of("f-1", "f-2", "f-1"),
                "S:VALIDEE_NC", List.of("f-3")
        ));
        service.marquerVues(Map.of(
                "S:ENVOYEE", List.of("f-2", "f-4")
        ));

        Map<String, List<String>> vuesSr = service.getVuesPourUtilisateurCourant();
        assertEquals(List.of("f-1", "f-2", "f-4"), vuesSr.get("S:ENVOYEE"));
        assertEquals(List.of("f-3"), vuesSr.get("S:VALIDEE_NC"));
        assertEquals(4, baseVues.size());

        connecter("central@sencsu.sn");
        assertTrue(service.getVuesPourUtilisateurCourant().isEmpty());
    }
}
