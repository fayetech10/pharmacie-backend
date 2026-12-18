package com.csu.pharmacie.cartes.config;

import com.csu.pharmacie.commun.web.ExceptionMetier;
import com.csu.pharmacie.entity.Role;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

/** Compte qui fait la requête, relu en base par {@link IntercepteurAcces}. */
public record Session(String id, String nom, Role role) {

    static final String ATTRIBUT = Session.class.getName();

    public static Session courante() {
        RequestAttributes requete = RequestContextHolder.getRequestAttributes();
        Object session = requete == null ? null : requete.getAttribute(ATTRIBUT, RequestAttributes.SCOPE_REQUEST);
        if (session instanceof Session s) {
            return s;
        }
        throw ExceptionMetier.nonAuthentifie("Authentification requise");
    }

    /** Nul dans une tâche planifiée, où personne n'est connecté. */
    public static Session couranteOuNulle() {
        return RequestContextHolder.getRequestAttributes() == null ? null : courante();
    }

    public boolean est(Role attendu) {
        return role == attendu;
    }

    /** Agent ou TSI : ne voit que ce qui le concerne. */
    public boolean estDeTerrain() {
        return role == Role.CARTES_AGENT || role == Role.CARTES_TSI;
    }
}
