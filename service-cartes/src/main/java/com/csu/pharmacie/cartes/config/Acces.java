package com.csu.pharmacie.cartes.config;

import com.csu.pharmacie.entity.Role;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Rôles admis sur une route. Une route sans cette annotation est refusée à tous
 * ({@link IntercepteurAcces}) : l'oubli ferme, il n'ouvre pas.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface Acces {
    Role[] value();
}
