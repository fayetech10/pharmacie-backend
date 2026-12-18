package com.csu.pharmacie.cartes.config;

import com.csu.pharmacie.cartes.depot.DepotCompte;
import com.csu.pharmacie.cartes.depot.DepotProfil;
import com.csu.pharmacie.commun.securite.ContexteUtilisateur;
import com.csu.pharmacie.commun.web.ExceptionMetier;
import com.csu.pharmacie.entity.Role;
import com.csu.pharmacie.entity.User;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Base64;

/**
 * Contrôle d'accès du suivi des cartes, à chaque requête.
 *
 * <p>La signature du jeton a déjà été vérifiée par {@code FiltreJwt}. Ici, le compte est relu
 * en base : une désactivation, un changement de rôle ou une réinitialisation du mot de passe
 * prennent effet tout de suite, sans attendre l'expiration du jeton.</p>
 */
@Component
@RequiredArgsConstructor
public class IntercepteurAcces implements HandlerInterceptor {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final DepotCompte comptes;
    private final DepotProfil profils;

    @Value("${app.cartes.duree-session-heures:12}")
    private long dureeSessionHeures;

    @Override
    public boolean preHandle(HttpServletRequest requete, HttpServletResponse reponse, Object cible) {
        if (!(cible instanceof HandlerMethod methode)) {
            return true;
        }
        User compte = comptes.findById(ContexteUtilisateur.courant().getId())
                .orElseThrow(() -> ExceptionMetier.nonAuthentifie("Compte introuvable"));
        if (!compte.isActif()) {
            throw ExceptionMetier.nonAuthentifie("Ce compte est désactivé. Contactez votre administrateur.");
        }
        verifierAge(requete.getHeader("Authorization"), compte);
        if (Boolean.TRUE.equals(compte.getMustChangePassword())) {
            throw ExceptionMetier.interdit("Mot de passe provisoire : choisissez votre mot de passe avant d'utiliser l'application");
        }
        Acces acces = methode.getMethodAnnotation(Acces.class);
        Role role = compte.getRole();
        if (acces == null || Arrays.stream(acces.value()).noneMatch(r -> r == role)) {
            throw ExceptionMetier.interdit("Votre profil ne permet pas cette action.");
        }
        requete.setAttribute(Session.ATTRIBUT, new Session(compte.getId(), nom(compte), role));
        return true;
    }

    private void verifierAge(String entete, User compte) {
        Instant emis = emission(entete);
        if (emis.plus(Duration.ofHours(dureeSessionHeures)).isBefore(Instant.now())) {
            throw ExceptionMetier.nonAuthentifie("Session expirée");
        }
        profils.findById(compte.getId())
                .filter(p -> p.getSessionsValidesApres() != null)
                // Le jeton est daté à la seconde : un jeton émis dans la même seconde reste valable.
                .map(p -> p.getSessionsValidesApres().atZone(ZoneId.systemDefault()).toInstant().minusSeconds(1))
                .filter(emis::isBefore)
                .ifPresent(date -> {
                    throw ExceptionMetier.nonAuthentifie("Votre mot de passe a été réinitialisé : reconnectez-vous.");
                });
    }

    /** Date d'émission du jeton, déjà authentifié par {@code FiltreJwt}. */
    private static Instant emission(String entete) {
        try {
            String charge = entete.substring("Bearer ".length()).split("\\.")[1];
            return Instant.ofEpochSecond(JSON.readTree(Base64.getUrlDecoder().decode(charge)).path("iat").asLong());
        } catch (Exception e) {
            throw ExceptionMetier.nonAuthentifie("Jeton invalide");
        }
    }

    public static String nom(User compte) {
        String nom = ((compte.getPrenom() == null ? "" : compte.getPrenom()) + " "
                + (compte.getNom() == null ? "" : compte.getNom())).trim();
        return nom.isEmpty() ? compte.getUsername() : nom;
    }
}
